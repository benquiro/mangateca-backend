# Quickstart: validar Performance & Caching del catálogo

**Feature**: `025-catalog-caching-performance`

Guía de validación. Contratos en [contracts/operations.md](contracts/operations.md); estructuras en
[data-model.md](data-model.md); decisiones en [research.md](research.md).

## 1. Suite habitual (frescura y regresión)

```bash
./mvnw -B verify
```

Debe pasar completa, incluidos:

- `CatalogCacheIT` (caché activada): User Story 1 (segunda lectura idéntica y sin consultas, mismo
  resultado anónimo y autenticado, errores no guardados) y User Story 2 (precio, despublicar,
  publicar, renombrar y borrar clasificaciones, cambio revertido sin efecto, disponibilidad nunca en
  caché, carrito y checkout con datos actuales).
- `ProductRatingsCacheIT` (caché activada): crear, editar, borrar, ocultar y mostrar una reseña se ve
  en la lectura siguiente del detalle y del listado.
- `CatalogCacheDisabledIT`: con `spring.cache.type=none` las respuestas son idénticas.
- `ModularityTests`, `SeedDataIT` y el resto de la suite, sin cambios de comportamiento.

Para contar consultas en los tests se usa el contador de sentencias de Hibernate
(`hibernate.generate_statistics` solo en esos tests, `QueryCounter`).

## 2. Comprobación manual rápida (perfil `dev`)

```bash
export MANGATECA_OBSERVABILITY_METRICS_PASSWORD=local-dev   # para poder leer las métricas
./mvnw spring-boot:run
curl -s 'http://localhost:8080/api/v1/products?size=5' > /tmp/a.json
curl -s 'http://localhost:8080/api/v1/products?size=5' > /tmp/b.json
diff /tmp/a.json /tmp/b.json                # sin diferencias
curl -s -u metrics:$MANGATECA_OBSERVABILITY_METRICS_PASSWORD \
  http://localhost:8080/actuator/prometheus | grep 'cache_gets_total{.*catalog.product-pages'
```

Esperado: un `miss` y un `hit` en `catalog.product-pages`. Cambiar el precio de un producto como
administrador (credenciales en `docs/seed-data.md`) y repetir la lectura: el precio nuevo aparece en
la primera petición.

## 3. Prueba de carga

### 3.1 Preparar el entorno

```bash
docker compose -f load-test/compose.yaml up -d          # PostgreSQL en tmpfs + pg_stat_statements
export MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE=1000000
export MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE=100000
export MANGATECA_OBSERVABILITY_METRICS_PASSWORD=local-load-test
export SPRING_DOCKER_COMPOSE_ENABLED=false                 # si no, se levanta compose.yaml de la raíz
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/mangateca
export SPRING_DATASOURCE_USERNAME=…  SPRING_DATASOURCE_PASSWORD=…   # las de load-test/compose.yaml
# Arrancar la app contra la base de carga con MANGATECA_SEED_ENABLED=false (spring-boot:run activa el perfil dev;
# sin él la app exige CORS https y claves JWT). Orden exacta en docs/performance.md
# Cargar el volumen una vez migrada la base y antes de cualquier lectura:
docker compose -f load-test/compose.yaml exec -T postgres \
  psql -v ON_ERROR_STOP=1 -U mangateca -d mangateca < load-test/data/load-data.sql
```

Esperado: 10.000 productos publicados; `GET /api/v1/products` responde `totalElements = 10000`.

### 3.2 Informe de referencia (antes de la caché y de `V15`)

Con el código anterior a la caché, o con `SPRING_CACHE_TYPE=none` y sin `V15`, dos ejecuciones, cada
una con el entorno recién cargado (3.1):

```bash
load-test/run.sh                    # mezcla completa: SC-001, SC-002, SC-008, SC-009
load-test/run.sh -Dbuyers=0         # solo navegación: llamadas a la base y p95 para SC-004
```

`run.sh` reinicia `pg_stat_statements`, lanza Gatling, ejecuta `verify-stock.sql` y deja el resumen en
`target/load-test/summary.txt` (contracts/operations.md §3). Sin caché, la aserción de
`browse/repeat` puede fallar: la referencia se registra igual. Registrar en `docs/performance.md`:
percentiles por grupo, errores, llamadas a la base y veredicto.

### 3.3 Informe final (caché activada y `V15` aplicada)

Reiniciar el entorno (`docker compose -f load-test/compose.yaml down`, volver a 3.1) y repetir las dos
ejecuciones de 3.2 sin `SPRING_CACHE_TYPE`; la de solo navegación con
`BASELINE=<summary.txt de la referencia -Dbuyers=0> load-test/run.sh -Dbuyers=0`, que compara SC-004.
Las dos MUST terminar con código 0.

Esperado:

| Criterio | Comprobación |
|----------|--------------|
| SC-001 | Aserciones `browse`: p95 < 300 ms, p99 < 800 ms (percentiles por petición) |
| SC-002 | Errores < 0,1 %, ningún 5xx |
| SC-003 | Grupo `browse/repeat` p95 < 50 ms; tasa de acierto **agregada** de las seis cachés ≥ 80 % en la ventana (`summary.txt`) |
| SC-004 | En las ejecuciones `-Dbuyers=0`: llamadas a la base ≥ 70 % menos y p95 `browse` ≥ 50 % menor que la referencia |
| SC-008 | Aserciones `purchase`: p95 < 1 s, ningún 5xx |
| SC-009 | `verify-stock.sql` devuelve 0 filas (`run.sh` falla si no) |

### 3.3b SC-006 (un solo cliente, caché desactivada)

```bash
SPRING_CACHE_TYPE=none   # en la app, con V15 aplicada
load-test/run.sh -Dusers=1 -Dbuyers=0 -DrampUp=0s -Dduration=5m
```

Esperado: p95 de `list`, `filter` y `search` < 500 ms en el informe. El código de salida no cuenta:
sin caché, la aserción de `browse/repeat` falla por diseño.

### 3.4 Sin elevar el límite (caso borde)

Arrancar sin las variables `MANGATECA_RATE_LIMIT_*` y ejecutar `load-test/run.sh -Dusers=10
-Dduration=1m`: termina con fallo y el informe muestra respuestas `429`.

## 4. Revisión de índices

Con el volumen cargado y tras 3.3:

```bash
psql … -c "select query, calls, total_exec_time from pg_stat_statements order by total_exec_time desc limit 50"
psql … -c "select relname, indexrelname, idx_scan from pg_stat_user_indexes order by idx_scan"
```

Esperado (SC-007): `EXPLAIN (ANALYZE)` de cada consulta revisada sin recorrido secuencial sobre
tablas > 10.000 filas con filtro selectivo; `docs/performance.md` lista por tabla las consultas, el
índice que las sirve y cada índice añadido o retirado con su motivo; ningún índice de clave primaria
o unicidad retirado.

## 5. Semilla

```bash
./mvnw -B verify -Dtest=SeedDataIT
```

Debe pasar con `V15` aplicada; la semilla no cambia (R13).
