# Contrato operativo: caché, métricas y prueba de carga

**Feature**: `025-catalog-caching-performance`

**Contrato HTTP**: sin cambios. Ninguna ruta, parámetro, respuesta, cabecera ni error cambia; el
OpenAPI publicado (`/v3/api-docs`) debe ser idéntico antes y después de la feature. Este documento
fija las interfaces nuevas que usan operadores y desarrolladores.

## 1. Configuración

| Propiedad / variable | Valores | Defecto | Contrato |
|----------------------|---------|---------|----------|
| `spring.cache.type` / `SPRING_CACHE_TYPE` | `caffeine`, `none` | Caffeine | `none`: ninguna lectura se sirve desde caché y las respuestas son idénticas (FR-010b) |
| `mangateca.cache.time-to-live` / `MANGATECA_CACHE_TIME_TO_LIVE` | Duración ISO o con sufijo (`10m`) > 0 | `10m` | Caducidad máxima por entrada; un valor ≤ 0 impide arrancar |

## 2. Métricas (`/actuator/prometheus`, credencial del recolector)

Publicadas por Spring Boot para cada caché; dimensiones finitas y sin PII (FR-019, FR-020):

| Métrica | Etiquetas | Significado |
|---------|-----------|-------------|
| `cache_gets_total` | `cache`, `cache_manager`, `name`, `result` = `hit` \| `miss` | Lecturas servidas desde caché / desde la base |
| `cache_puts_total` | `cache`, `cache_manager`, `name` | Entradas guardadas |
| `cache_evictions_total` | `cache`, `cache_manager`, `name` | Descartes por tamaño o caducidad |
| `cache_size` | `cache`, `cache_manager`, `name` | Entradas actuales (aprox.) |

Valores posibles de `cache`: `catalog.product-pages`, `catalog.product-details`,
`catalog.series-volumes`, `catalog.series-details`, `catalog.classification-pages`,
`review.product-ratings`. Con `spring.cache.type=none` estas métricas no existen. Las etiquetas son
las que publican Spring Boot y Micrometer (`cache.manager` sale del nombre del bean; `name` aparece
en `CacheMetricsAutoConfigurationTests` de Boot); T030 las confirma contra la salida real.

## 3. Prueba de carga (bajo demanda, fuera de `./mvnw verify`)

```text
load-test/run.sh [-DbaseUrl=http://localhost:8080] [-Dusers=100] [-Dduration=10m] [-DrampUp=1m] \
  [-Dbuyers=0.2] [-Dseed=42]
```

`run.sh` es la orden única (FR-011). En orden: comprueba la credencial del recolector, que
`/actuator/prometheus` responde y que el catálogo tiene `totalElements = 10000` (la app apunta a la base
de carga); lanza
`./mvnw -B gatling:test -Dgatling.simulationClass=com.mangateca.api.loadtest.CatalogAndPurchaseSimulation`
con los mismos argumentos; **tras el calentamiento** (`rampUp`) reinicia `pg_stat_statements` y toma
las métricas de caché; al terminar calcula la tasa de acierto agregada, las llamadas a la base y el p95
de `browse` de la ventana, y ejecuta `verify-stock.sql`. Con `BASELINE=<summary.txt>` compara además
con una ejecución de referencia (SC-004). Escribe `target/load-test/summary.txt`.

| Parámetro | Defecto | Significado |
|-----------|---------|-------------|
| `baseUrl` | `http://localhost:8080` | API bajo prueba |
| `users` | `100` | Visitantes concurrentes en régimen |
| `duration` | `10m` | Duración de la ventana medida (tras el calentamiento) |
| `rampUp` | `1m` | Calentamiento, excluido de las aserciones |
| `buyers` | `0.2` | Proporción de visitantes en el flujo de compra (`0` = solo navegación, para SC-004) |
| `seed` | `42` | Semilla del generador aleatorio; misma secuencia en cada ejecución |

Salida: informe HTML en `target/gatling/` y `target/load-test/summary.txt`. El código de salida es
distinto de 0 si falla una comprobación previa o alguna aserción de Gatling (SC-001, SC-002, SC-003
p95, SC-008), si con la caché activada la tasa de acierto agregada es < 80 % (SC-003), si
`verify-stock.sql` devuelve alguna fila (SC-009) o si, con `BASELINE`, las llamadas a la base no bajan
≥ 70 % o el p95 de `browse` no baja ≥ 50 % (SC-004). Sin series `cache_*` (caché desactivada) la tasa
de acierto es `n/a` y no se comprueba. Cada petición es una ejecución propia de su grupo (`browse`, `browse/repeat`,
`purchase`), así que los percentiles de un grupo son por petición.

`load-test/verify-stock.sql` devuelve una fila por producto que incumpla SC-009; ninguna fila = pasa.

## 4. Requisitos del entorno de carga

| Variable | Valor en la prueba | Motivo |
|----------|--------------------|--------|
| `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE` | `1000000` | Una sola IP de origen (clarify Q2) |
| `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE` | `100000` | Login de cada comprador virtual |
| `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` | Cualquiera, local (obligatoria; también en el entorno de `run.sh`) | Leer métricas de caché |
| `SPRING_CACHE_TYPE` | `none` (referencia) o sin fijar (final) | FR-015 |
| `SPRING_DOCKER_COMPOSE_ENABLED` | `false` | `spring-boot-docker-compose` está en el classpath: sin esto, `spring-boot:run` levanta el `compose.yaml` de la raíz y la app usa la base de desarrollo |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | `jdbc:postgresql://localhost:5433/mangateca` y las credenciales de `load-test/compose.yaml` | Base de carga |

La app arranca sin perfil `dev` (sin semilla). Solo para `run.sh`: `BASELINE` (ruta a un
`summary.txt` de referencia, opcional).

Los valores por defecto del límite en `application.yaml` no cambian.
