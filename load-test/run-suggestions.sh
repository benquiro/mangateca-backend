#!/usr/bin/env bash
# Simulacion de sugerencias de busqueda sobre la semilla (feature 034, SC-003: p95 < 300 ms).
#
#   load-test/run-suggestions.sh [-DbaseUrl=http://localhost:8080] [-Dusers=20] [-Dduration=1m] [-DrampUp=15s]
#
# La aplicacion debe estar en marcha con la semilla cargada (mangateca.seed.enabled=true, ver docs/seed-data.md). Las
# aserciones de Gatling fallan si el p95 de las sugerencias supera 300 ms o falla mas del 0,1 % de las peticiones; el
# codigo de salida es el de Maven. Informe en target/gatling/.
set -euo pipefail

cd "$(dirname "$0")/.."

BASE_URL=http://localhost:8080
for arg in "$@"; do
  case "$arg" in
    -DbaseUrl=*) BASE_URL=${arg#-DbaseUrl=} ;;
  esac
done

curl -fsS "$BASE_URL/api/v1/search-suggestions?q=one" > /dev/null \
  || { echo "ERROR: $BASE_URL/api/v1/search-suggestions no responde: arranca la aplicacion con la semilla" >&2; exit 2; }

exec ./mvnw -B test-compile gatling:test -Dgatling.simulationClass=com.mangateca.api.loadtest.SearchSuggestionsSimulation "$@"
