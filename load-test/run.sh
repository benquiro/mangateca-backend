#!/usr/bin/env bash
# Orden unica de la prueba de carga (feature 025, FR-011, FR-013). Ver docs/performance.md y
# specs/025-catalog-caching-performance/contracts/operations.md §3.
#
#   load-test/run.sh [-DbaseUrl=http://localhost:8080] [-Dusers=100] [-Dduration=10m] [-DrampUp=1m] \
#                    [-Dbuyers=0.2] [-Dseed=42]
#
# Entorno: MANGATECA_OBSERVABILITY_METRICS_PASSWORD (obligatoria), BASELINE=<summary.txt de referencia> (opcional),
# MANGATECA_OBSERVABILITY_METRICS_USERNAME (por defecto "metrics"), LOAD_TEST_DB_USER (por defecto "mangateca").
#
# Escribe target/load-test/summary.txt. Termina con codigo distinto de 0 si falla una comprobacion previa, una
# asercion de Gatling, la tasa de acierto de la cache (< 80 %), la coherencia del stock o la comparacion con BASELINE.
set -euo pipefail

cd "$(dirname "$0")/.."

SIMULATION=com.mangateca.api.loadtest.CatalogAndPurchaseSimulation
COMPOSE=(docker compose -f load-test/compose.yaml)
DB_USER=${LOAD_TEST_DB_USER:-mangateca}
METRICS_USER=${MANGATECA_OBSERVABILITY_METRICS_USERNAME:-metrics}
OUT_DIR=target/load-test
mkdir -p "$OUT_DIR"

BASE_URL=http://localhost:8080
RAMP_UP=1m
for arg in "$@"; do
  case "$arg" in
    -DbaseUrl=*) BASE_URL=${arg#-DbaseUrl=} ;;
    -DrampUp=*) RAMP_UP=${arg#-DrampUp=} ;;
  esac
done

fail() {
  echo "ERROR: $*" >&2
  exit 2
}

to_seconds() {
  case "$1" in
    *h) echo $(( ${1%h} * 3600 )) ;;
    *m) echo $(( ${1%m} * 60 )) ;;
    *s) echo "${1%s}" ;;
    *) echo "$1" ;;
  esac
}

metrics() {
  curl -fsS -u "$METRICS_USER:$MANGATECA_OBSERVABILITY_METRICS_PASSWORD" "$BASE_URL/actuator/prometheus"
}

# "hits misses" sumados sobre todas las caches, o "none" si no hay series cache_* (cache desactivada).
cache_totals() {
  metrics | awk '
    /^cache_gets_total\{/ { n++; if ($0 ~ /result="hit"/) h += $NF; else if ($0 ~ /result="miss"/) m += $NF }
    END { if (n == 0) print "none"; else printf "%d %d\n", h, m }'
}

psql_db() {
  "${COMPOSE[@]}" exec -T postgres psql -v ON_ERROR_STOP=1 -U "$DB_USER" -d mangateca "$@"
}

# --- (0) Comprobaciones previas ---------------------------------------------------------------------------------
[ -n "${MANGATECA_OBSERVABILITY_METRICS_PASSWORD:-}" ] \
  || fail "define MANGATECA_OBSERVABILITY_METRICS_PASSWORD (la misma con la que arranco la aplicacion)"
metrics > /dev/null || fail "$BASE_URL/actuator/prometheus no responde con la credencial del recolector"
total=$(curl -fsS "$BASE_URL/api/v1/products?size=1" | jq -r '.page.totalElements')
[ "$total" = "10000" ] \
  || fail "el catalogo tiene totalElements=$total y se esperaban 10000: la aplicacion no apunta a la base de carga o falta cargar load-test/data/load-data.sql"
psql_db -At -c "SELECT 1 FROM pg_stat_statements LIMIT 1" > /dev/null \
  || fail "pg_stat_statements no esta disponible: levanta la base con load-test/compose.yaml"

# --- (1) Gatling en segundo plano -------------------------------------------------------------------------------
GATLING_LOG=$OUT_DIR/gatling.log
: > "$GATLING_LOG"
./mvnw -B test-compile gatling:test -Dgatling.simulationClass="$SIMULATION" "$@" > "$GATLING_LOG" 2>&1 &
GATLING_PID=$!

# --- (2) Ventana medida: tras el calentamiento ------------------------------------------------------------------
echo "Esperando a que arranque la simulacion (compilacion incluida)..."
# La consola de Gatling imprime un bloque de progreso cada 5 s ("5s elapsed"): su primera aparicion marca el
# arranque real de la simulacion (la simulacion cuenta el calentamiento desde su propio arranque).
until grep -q "s elapsed" "$GATLING_LOG"; do
  kill -0 "$GATLING_PID" 2> /dev/null || break
  sleep 1
done
WARMUP_SECONDS=$(to_seconds "$RAMP_UP")
if kill -0 "$GATLING_PID" 2> /dev/null; then
  REMAINING=$(( WARMUP_SECONDS > 5 ? WARMUP_SECONDS - 5 : 0 ))
  echo "Calentamiento de ${WARMUP_SECONDS}s..."
  sleep "$REMAINING"
  psql_db -At -c "SELECT pg_stat_statements_reset()" > /dev/null
  START_TOTALS=$(cache_totals)
  echo "Ventana medida iniciada."
else
  START_TOTALS=none
fi

# --- (3) Esperar a Gatling ---------------------------------------------------------------------------------------
GATLING_EXIT=0
wait "$GATLING_PID" || GATLING_EXIT=$?
END_TOTALS=$(cache_totals || echo none)

# --- (4) Tasa de acierto agregada --------------------------------------------------------------------------------
HIT_RATE=n/a
HIT_RATE_OK=1
if [ "$START_TOTALS" != none ] && [ "$END_TOTALS" != none ]; then
  read -r start_hits start_misses <<< "$START_TOTALS"
  read -r end_hits end_misses <<< "$END_TOTALS"
  hits=$(( end_hits - start_hits ))
  misses=$(( end_misses - start_misses ))
  if [ $(( hits + misses )) -gt 0 ]; then
    HIT_RATE=$(awk -v h="$hits" -v m="$misses" 'BEGIN { printf "%.1f", 100 * h / (h + m) }')
    awk -v r="$HIT_RATE" 'BEGIN { exit !(r >= 80) }' || HIT_RATE_OK=0
  else
    HIT_RATE=0.0
    HIT_RATE_OK=0
  fi
fi

# --- (5) Llamadas a la base en la ventana ------------------------------------------------------------------------
DB_CALLS=$(psql_db -At -c "SELECT coalesce(sum(calls), 0)::bigint FROM pg_stat_statements
  WHERE query NOT ILIKE '%pg_stat_statements%' AND query NOT ILIKE '%flyway_schema_history%'")

# --- (6) Coherencia del stock (SC-009) ---------------------------------------------------------------------------
STOCK_ROWS_FILE=$OUT_DIR/stock-problems.txt
psql_db -At -F '|' < load-test/verify-stock.sql > "$STOCK_ROWS_FILE"
STOCK_ROWS=$(wc -l < "$STOCK_ROWS_FILE" | tr -d ' ')

# --- (7) p95 del grupo browse (de las paginas del informe: Gatling 3.16 no escribe stats.json) ------------------------------------------------------------------------------------
BROWSE_P95=n/a
LATEST_REPORT=$(ls -dt target/gatling/*/ 2> /dev/null | head -1 || true)
if [ -n "$LATEST_REPORT" ]; then
  BROWSE_P95=$(python3 -I load-test/report-tables.py --p95 browse "$LATEST_REPORT")
fi

# --- (8) Comparacion con la referencia (SC-004) ------------------------------------------------------------------
COMPARISON=n/a
COMPARISON_OK=1
if [ -n "${BASELINE:-}" ]; then
  [ -f "$BASELINE" ] || fail "BASELINE=$BASELINE no existe"
  base_calls=$(awk -F': ' '$1 == "db_calls" { print $2 }' "$BASELINE")
  base_p95=$(awk -F': ' '$1 == "browse_p95_ms" { print $2 }' "$BASELINE")
  [ -n "$base_calls" ] && [ -n "$base_p95" ] || fail "BASELINE no tiene db_calls y browse_p95_ms"
  COMPARISON=$(awk -v c="$DB_CALLS" -v bc="$base_calls" -v p="$BROWSE_P95" -v bp="$base_p95" 'BEGIN {
    printf "llamadas a la base %.1f%% menos, p95 browse %.1f%% menor", 100 * (1 - c / bc), 100 * (1 - p / bp) }')
  awk -v c="$DB_CALLS" -v bc="$base_calls" -v p="$BROWSE_P95" -v bp="$base_p95" \
    'BEGIN { exit !(c <= 0.3 * bc && p <= 0.5 * bp) }' || COMPARISON_OK=0
fi

# --- Resumen -----------------------------------------------------------------------------------------------------
VERDICT=PASS
[ "$GATLING_EXIT" -eq 0 ] || VERDICT=FAIL
[ "$HIT_RATE_OK" -eq 1 ] || VERDICT=FAIL
[ "$STOCK_ROWS" -eq 0 ] || VERDICT=FAIL
[ "$COMPARISON_OK" -eq 1 ] || VERDICT=FAIL

{
  echo "date: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "commit: $(git rev-parse --short HEAD 2> /dev/null || echo n/a)"
  echo "arguments: $*"
  if [ "$START_TOTALS" = none ]; then echo "cache: sin series cache_* (desactivada)"; else echo "cache: activa"; fi
  echo "gatling_exit: $GATLING_EXIT"
  echo "hit_rate_percent: $HIT_RATE"
  echo "db_calls: $DB_CALLS"
  echo "browse_p95_ms: $BROWSE_P95"
  echo "stock_problem_rows: $STOCK_ROWS"
  echo "baseline_comparison: $COMPARISON"
  echo "report: ${LATEST_REPORT:-n/a}"
  echo "verdict: $VERDICT"
} | tee "$OUT_DIR/summary.txt"

[ "$VERDICT" = PASS ]
