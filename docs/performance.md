# Rendimiento y caché del catálogo

Feature 025. Este documento explica cómo preparar y lanzar la prueba de carga, qué mide, cómo desactivar la
caché y recoge los informes (referencia y final) y la revisión de índices. Decisiones de diseño:
[`specs/025-catalog-caching-performance/research.md`](../specs/025-catalog-caching-performance/research.md),
[ADR-009](adr/ADR-009-catalog-cache.md) (caché) y [ADR-010](adr/ADR-010-load-testing.md) (herramienta de carga).

## 1. La caché en dos líneas

Las lecturas públicas del catálogo (listados, detalle, series y menús de filtros) se sirven desde una caché en
memoria acotada (Caffeine, caducidad máxima de 10 minutos). Toda escritura confirmada del catálogo o de las
reseñas incrementa una *generación* que forma parte de la clave, así que ninguna lectura posterior ve un dato
viejo. La disponibilidad de stock, las rutas autenticadas y las lecturas de otros módulos nunca se cachean.

| Propiedad / variable | Valores | Defecto | Efecto |
|---|---|---|---|
| `spring.cache.type` / `SPRING_CACHE_TYPE` | `caffeine`, `none` | Caffeine | `none` desactiva la caché: todas las lecturas consultan la base y las respuestas son idénticas |
| `mangateca.cache.time-to-live` / `MANGATECA_CACHE_TIME_TO_LIVE` | duración (`10m`) > 0 | `10m` | Caducidad máxima por entrada; un valor ≤ 0 impide arrancar |

**Desactivar la caché**: arrancar con `SPRING_CACHE_TYPE=none`. Sirve para comparar con una referencia o
descartar la caché como causa de un dato inesperado. Con ella desactivada no existen las métricas `cache_*`
([`observability.md`](observability.md)).

## 2. Prueba de carga

La simulación (Gatling, [`CatalogAndPurchaseSimulation`](../src/test/java/com/mangateca/api/loadtest/CatalogAndPurchaseSimulation.java))
no es un test de la suite: **no corre en `./mvnw verify`**. Se lanza bajo demanda con una sola orden,
`load-test/run.sh`.

### 2.1 Preparar el entorno

Entorno aislado de la base de desarrollo (puerto 5433, datos en `tmpfs`):

```bash
# 1. Base de carga (PostgreSQL 18 con pg_stat_statements). Los datos se descartan con `down`.
docker compose -f load-test/compose.yaml up -d --wait

# 2. Arrancar la aplicación contra esa base, SIN semilla funcional. Flyway crea el esquema.
export MANGATECA_OBSERVABILITY_METRICS_PASSWORD="$(openssl rand -base64 32)"
MANGATECA_SEED_ENABLED=false \
SPRING_DOCKER_COMPOSE_ENABLED=false \
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/mangateca \
SPRING_DATASOURCE_USERNAME=mangateca \
SPRING_DATASOURCE_PASSWORD=mangateca \
MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE=1000000 \
MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE=100000 \
./mvnw spring-boot:run
# (la aplicación debe seguir corriendo en esa terminal)

# 3. En otra terminal, cargar el volumen (una transacción, < 2 min).
docker compose -f load-test/compose.yaml exec -T postgres \
  psql -v ON_ERROR_STOP=1 -U mangateca -d mangateca < load-test/data/load-data.sql
```

Notas:

- `SPRING_DOCKER_COMPOSE_ENABLED=false` es obligatorio: `spring-boot-docker-compose` está en el classpath y,
  con `spring-boot:run`, levantaría el `compose.yaml` de la raíz y la aplicación usaría la base de desarrollo.
  `run.sh` lo detecta (el catálogo debe tener `totalElements = 10000`) y aborta.
- `spring-boot:run` activa el perfil `dev` (lo fija el `pom.xml`). Sin ese perfil la aplicación exige la
  configuración de producción (CORS `https`, emisor y claves JWT); con él arranca con valores locales, y
  `MANGATECA_SEED_ENABLED=false` evita que cargue la semilla funcional (el volumen de carga debe ir solo).
- Los límites de peticiones se elevan **solo en este entorno** (`1000000` general y `100000` de autenticación).
  Con una única IP de origen, el límite por defecto (120 y 10 por minuto) rechazaría con `429` casi todas las
  peticiones. Los valores por defecto de `application.yaml` no cambian.
- Para la referencia, añadir `SPRING_CACHE_TYPE=none` al arrancar la aplicación (§3).
- `load-test/report-tables.py` (Python 3, solo biblioteca estándar) extrae del informe HTML de Gatling la tabla por
  grupo y petición: `python3 -I load-test/report-tables.py [directorio-del-informe]`. `run.sh` lo usa para el p95 de
  `browse`, porque Gatling 3.16 ya no escribe `stats.json`.

### 2.2 Lanzar la prueba

```bash
load-test/run.sh [-DbaseUrl=http://localhost:8080] [-Dusers=100] [-Dduration=10m] [-DrampUp=1m] \
                 [-Dbuyers=0.2] [-Dseed=42]
```

| Parámetro | Defecto | Significado |
|---|---|---|
| `baseUrl` | `http://localhost:8080` | API bajo prueba |
| `users` | `100` | Visitantes concurrentes en régimen |
| `duration` | `10m` | Duración de la ventana medida (tras el calentamiento) |
| `rampUp` | `1m` | Calentamiento, excluido de las aserciones |
| `buyers` | `0.2` | Proporción de visitantes en el flujo de compra (`0` = solo navegación) |
| `seed` | `42` | Semilla del generador aleatorio: misma secuencia de peticiones en cada ejecución |

Variables del entorno de `run.sh`: `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` (obligatoria, la misma con la que
arrancó la aplicación) y `BASELINE=<ruta a un summary.txt de referencia>` (opcional, activa la comparación de
SC-004).

`run.sh`, en orden:

1. Comprueba la credencial del recolector, que `/actuator/prometheus` responde, que el catálogo tiene
   `totalElements = 10000` y que `pg_stat_statements` existe.
2. Lanza Gatling en segundo plano (compila los tests antes).
3. **Tras el calentamiento** (`rampUp`, contado desde el arranque real de la simulación) reinicia `pg_stat_statements` y toma las métricas de caché: la ventana
   medida excluye el calentamiento.
4. Al terminar calcula la tasa de acierto agregada, las llamadas a la base y el p95 del grupo `browse`.
5. Ejecuta [`verify-stock.sql`](../load-test/verify-stock.sql): una fila por producto incoherente; ninguna = pasa.
6. Con `BASELINE`, compara con la referencia.
7. Escribe `target/load-test/summary.txt` (el informe HTML de Gatling queda en `target/gatling/`).

Sale con código distinto de 0 si falla una comprobación previa o una aserción de Gatling (SC-001, SC-002,
SC-003 p95, SC-008), si con la caché activada la tasa de acierto es < 80 %, si `verify-stock.sql` devuelve alguna
fila (SC-009) o si, con `BASELINE`, las llamadas a la base no bajan ≥ 70 % o el p95 de `browse` no baja ≥ 50 %.

### 2.3 Qué mide

**Mezcla**: los visitantes de navegación (listados con orden y página, filtros, búsquedas, detalle, series y
volúmenes, menús) y los compradores (`buyers`): login de un cliente distinto, vaciar el carrito, agregar 1 o 2
productos (con probabilidad 0,3 uno de los 20 productos escasos, con 5 unidades), leer el total, crear la
orden y pagarla.

**Distribución de popularidad**: el 80 % de las peticiones de navegación salen de un **conjunto popular** fijo
(las 3 primeras páginas del listado con cada orden, 20 combinaciones de filtros, 10 términos de búsqueda, los
productos 1–500, las series 1–50 y los cuatro menús en su página 0) y el 20 % de una **cola larga** uniforme
(cualquier producto publicado, serie, página, filtro o término de una lista de 200). Una tienda real concentra
las visitas en novedades y títulos populares; elegir de forma uniforme entre 10.000 productos casi no repetiría
lecturas en 10 minutos. La misma distribución, con la misma semilla, se usa en la referencia y en el informe
final. Nunca se piden productos no publicados: un `404` contaría como error.

**Grupos**: cada petición es una ejecución propia de su grupo (`browse`, `browse/repeat` para el conjunto
popular, `purchase`), porque en Gatling una aserción sobre un grupo mide el tiempo acumulado de cada ejecución
del grupo, no cada petición. Así los percentiles de un grupo son percentiles por petición.

**Definiciones**:

- *Tasa de acierto agregada* = Σ`cache_gets_total{result="hit"}` / Σ(`hit` + `miss`) de las seis cachés, en la
  ventana medida. Es la definición operativa de «lectura servida sin consultar la base» (SC-003): una lectura de
  detalle o de listado consulta las cachés del catálogo y la de calificaciones. Sin caché es `n/a`.
- *Llamadas a la base* = total de `calls` de `pg_stat_statements` en la ventana medida, sin las sentencias de
  la propia extensión ni de Flyway. Se comparan en ejecuciones **solo de navegación** (`-Dbuyers=0`), para que no
  incluyan las consultas de la compra (SC-004).
- Un `409` por stock es resultado esperado **solo** con `type` `urn:mangateca:problem:cart-insufficient-stock`,
  `…:product-out-of-stock`, `…:insufficient-stock` o `…:cart-not-purchasable`; cualquier otro `409` es un fallo.

**Aserciones** (SC): `browse` p95 < 300 ms y p99 < 800 ms (SC-001); `browse/repeat` p95 < 50 ms (SC-003);
`purchase` p95 < 1 s (SC-008); menos de 0,1 % de peticiones fallidas y ningún `5xx` (SC-002).

### 2.4 Repetir y descartar

`docker compose -f load-test/compose.yaml down` borra la base de carga; `up`, arrancar la aplicación y cargar el
volumen la dejan como nueva. Cada informe se toma con el entorno recién cargado, para que el stock agotado de
una ejecución no condicione la siguiente.

### 2.5 Caso borde: sin límite de peticiones elevado

Sin `MANGATECA_RATE_LIMIT_*` la aplicación responde `429` a casi todo: la prueba termina en fallo y muestra el
motivo. Resultado de la ejecución de comprobación (`load-test/run.sh -Dusers=10 -Dduration=1m -DrampUp=10s` con los
límites por defecto, 120 y 10 peticiones por minuto): **termina con código 1**, el 64,5 % de las peticiones fallan
(respuestas `429` que el `check` de estado de Gatling marca como KO) y la aserción `global().failedRequests()` lo señala. La
causa es el límite por IP, no la caché ni la base: por eso el entorno de carga debe elevarlo (§2.1).

## 3. Informe de referencia

Código sin caché (`SPRING_CACHE_TYPE=none`), sin `V15`, commit `b3aba75`, 2026-11-13. Entorno: una sola máquina de
desarrollo ejecuta a la vez la aplicación, PostgreSQL 18 en Docker (`tmpfs`) y Gatling; `users=100`,
`duration=10m`, `rampUp=1m`, `seed=42`, base recién cargada en cada ejecución. Dos ejecuciones, cada una con el
entorno reiniciado (`compose down`, aplicación y volumen de carga de nuevo).

| | (a) mezcla completa `-Dbuyers=0.2` | (b) solo navegación `-Dbuyers=0` |
|---|---|---|
| `browse` p95 / p99 | 163 ms / 1.142 ms | 107 ms / 988 ms |
| `browse/repeat` p95 | 163 ms | 108 ms |
| `purchase` p95 | 112 ms | no aplica |
| Peticiones fallidas | 0,0 % | 0,0 % |
| Llamadas a la base en la ventana (`pg_stat_statements`) | 3.635.321 | **3.695.102** (referencia de SC-004) |
| Tasa de acierto de caché | n/a | n/a |
| `verify-stock.sql` | 0 filas (SC-009 cumplido) | 0 filas |
| Veredicto de la ejecución | FALLA, como se esperaba sin caché: `browse` p99 y `browse/repeat` p95 | FALLA, mismo motivo |

Observaciones: sin caché, los menús (`menus`, sobre todo la lista de autores) son lo más lento (p95 ≈ 1,2 s) y
arrastran el p99 de `browse`. SC-001 (p95 < 300 ms) y SC-002 (sin errores) ya se cumplen en el código actual;
SC-008 (compra p95 < 1 s) y SC-009 (sin sobreventa) también.

### 3.1 Ejecución (a), mezcla completa

| Ruta | Tipo | Peticiones | Err. % | req/s | p50 ms | p95 ms | p99 ms | max ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| browse | group | 59899 | 0.00 | 89.94 | 8 | 163 | 1142 | 3445 |
| browse / detail | request | 3534 | 0.00 | 5.31 | 5 | 73 | 240 | 1012 |
| browse / filter | request | 1823 | 0.00 | 2.74 | 9 | 80 | 273 | 1212 |
| browse / list | request | 2991 | 0.00 | 4.49 | 11 | 85 | 273 | 1234 |
| browse / menus | request | 1251 | 0.00 | 1.88 | 86 | 1237 | 1442 | 1705 |
| browse / repeat | group | 47954 | 0.00 | 72.00 | 8 | 163 | 1139 | 3445 |
| browse / repeat / detail | request | 14358 | 0.00 | 21.56 | 5 | 77 | 262 | 1668 |
| browse / repeat / filter | request | 7121 | 0.00 | 10.69 | 9 | 89 | 255 | 1251 |
| browse / repeat / list | request | 12155 | 0.00 | 18.25 | 10 | 88 | 273 | 1049 |
| browse / repeat / menus | request | 4778 | 0.00 | 7.17 | 103 | 1230 | 1455 | 3445 |
| browse / repeat / search | request | 4778 | 0.00 | 7.17 | 11 | 89 | 252 | 992 |
| browse / repeat / series | request | 2402 | 0.00 | 3.61 | 2 | 50 | 161 | 617 |
| browse / repeat / volumes | request | 2362 | 0.00 | 3.55 | 7 | 74 | 217 | 630 |
| browse / search | request | 1154 | 0.00 | 1.73 | 12 | 92 | 275 | 711 |
| browse / series | request | 621 | 0.00 | 0.93 | 2 | 36 | 108 | 327 |
| browse / volumes | request | 571 | 0.00 | 0.86 | 7 | 109 | 425 | 1528 |
| purchase | group | 76042 | 0.00 | 114.18 | 9 | 112 | 195 | 1382 |
| purchase / cart-add | request | 18407 | 0.00 | 27.64 | 8 | 53 | 188 | 1382 |
| purchase / cart-clear | request | 14107 | 0.00 | 21.18 | 4 | 66 | 212 | 1161 |
| purchase / cart-get | request | 9807 | 0.00 | 14.73 | 7 | 48 | 165 | 882 |
| purchase / login | request | 14107 | 0.00 | 21.18 | 95 | 137 | 216 | 1127 |
| purchase / order-pay | request | 9807 | 0.00 | 14.73 | 8 | 69 | 210 | 995 |
| purchase / order-place | request | 9807 | 0.00 | 14.73 | 10 | 47 | 137 | 677 |

### 3.2 Ejecución (b), solo navegación

| Ruta | Tipo | Peticiones | Err. % | req/s | p50 ms | p95 ms | p99 ms | max ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| browse | group | 76240 | 0.00 | 114.47 | 7 | 107 | 988 | 1542 |
| browse / detail | request | 4548 | 0.00 | 6.83 | 4 | 8 | 85 | 751 |
| browse / filter | request | 2314 | 0.00 | 3.47 | 8 | 16 | 63 | 814 |
| browse / list | request | 3810 | 0.00 | 5.72 | 9 | 17 | 131 | 872 |
| browse / menus | request | 1584 | 0.00 | 2.38 | 57 | 1060 | 1251 | 1493 |
| browse / repeat | group | 61006 | 0.00 | 91.60 | 7 | 108 | 988 | 1542 |
| browse / repeat / detail | request | 18289 | 0.00 | 27.46 | 4 | 8 | 108 | 980 |
| browse / repeat / filter | request | 9087 | 0.00 | 13.64 | 8 | 15 | 88 | 1014 |
| browse / repeat / list | request | 15403 | 0.00 | 23.13 | 9 | 16 | 127 | 955 |
| browse / repeat / menus | request | 6107 | 0.00 | 9.17 | 88 | 1059 | 1230 | 1542 |
| browse / repeat / search | request | 6024 | 0.00 | 9.05 | 10 | 17 | 105 | 874 |
| browse / repeat / series | request | 3095 | 0.00 | 4.65 | 2 | 4 | 40 | 542 |
| browse / repeat / volumes | request | 3001 | 0.00 | 4.51 | 6 | 11 | 52 | 844 |
| browse / search | request | 1475 | 0.00 | 2.21 | 10 | 18 | 116 | 1116 |
| browse / series | request | 781 | 0.00 | 1.17 | 2 | 4 | 26 | 483 |
| browse / volumes | request | 722 | 0.00 | 1.08 | 6 | 14 | 229 | 904 |

La ejecución (b) fija `BASELINE` para el informe final (`target/load-test/baseline-summary.txt`: `db_calls: 3695102`,
`browse_p95_ms: 107`).

## 4. Informe final

Código con la caché activada (por defecto) y `V15` aplicada, commit `b3aba75` más los cambios de la feature (sin
confirmar al momento de la medición), 2026-11-13. Mismo entorno, parámetros (`users=100`, `duration=10m`,
`rampUp=1m`, `seed=42`) y orden de ejecuciones que la referencia, con el entorno reiniciado y recargado en cada una.
La ejecución (b) se lanzó con `BASELINE=` apuntando al resumen de la referencia (b).

| | (a) mezcla completa `-Dbuyers=0.2` | (b) solo navegación `-Dbuyers=0` |
|---|---|---|
| `browse` p95 / p99 | 4 ms / 7 ms | 9 ms / 17 ms |
| `browse/repeat` p95 | 2 ms | 3 ms |
| `purchase` p95 | 87 ms | no aplica |
| Peticiones fallidas | 0,0 % | 0,0 % |
| Tasa de acierto agregada de las seis cachés | 98,0 % | 98,2 % |
| Llamadas a la base en la ventana | 910.663 | **157.722** |
| Comparación con la referencia (b) | — | llamadas a la base 95,7 % menos; p95 de `browse` 91,6 % menor |
| `verify-stock.sql` | 0 filas | 0 filas |
| Código de salida de `run.sh` | **0** | **0** |

### 4.1 Veredicto por criterio

| Criterio | Objetivo | Resultado | Veredicto |
|---|---|---|---|
| SC-001 | navegación p95 < 300 ms y p99 < 800 ms con 100 visitantes | p95 4 ms y p99 7 ms (a); p95 9 ms y p99 17 ms (b) | ✅ |
| SC-002 | sin errores (< 0,1 %), ningún `5xx` | 0,0 % de peticiones fallidas | ✅ |
| SC-003 | acierto ≥ 80 % y p95 < 50 ms en lecturas repetidas | 98,0 % / 98,2 % de acierto; `browse/repeat` p95 2 ms / 3 ms | ✅ |
| SC-004 | ≥ 70 % menos llamadas a la base y ≥ 50 % menos de p95, frente a la referencia | 95,7 % menos llamadas (3.695.102 → 157.722); p95 107 → 9 ms (91,6 % menos) | ✅ |
| SC-006 | sin caché, p95 de `list`, `filter` y `search` < 500 ms con un cliente | ver §4.3 (≤ 92 ms) | ✅ |
| SC-008 | compra p95 < 1 s | p95 87 ms (a) | ✅ |
| SC-009 | sin sobreventa ni stock negativo | `verify-stock.sql` sin filas en todas las ejecuciones | ✅ |

Nota sobre «llamadas a la base»: `pg_stat_statements` se ejecuta con `track = all`, así que cuenta también las
sentencias internas de las funciones SQL (`catalog_normalize` llama a `unaccent` por cada fila de una búsqueda). La
referencia y el informe final se midieron igual, de modo que la comparación es homogénea; la cifra es una cota
superior de las consultas que envía la aplicación.

### 4.2 Comparación con la referencia, solo navegación (b)

| Ruta | p50 antes → después (ms) | p95 antes → después (ms) | p99 antes → después (ms) | req/s antes → después |
|---|---:|---:|---:|---:|
| browse | 7 → 2 | 107 → 9 | 988 → 17 | 114.47 → 119.92 |
| browse / detail | 4 → 5 | 8 → 9 | 85 → 10 | 6.83 → 7.14 |
| browse / filter | 8 → 2 | 16 → 10 | 63 → 16 | 3.47 → 3.63 |
| browse / list | 9 → 12 | 17 → 18 | 131 → 21 | 5.72 → 6.00 |
| browse / menus | 57 → 2 | 1060 → 3 | 1251 → 4 | 2.38 → 2.49 |
| browse / repeat | 7 → 2 | 108 → 3 | 988 → 5 | 91.60 → 95.98 |
| browse / repeat / detail | 4 → 1 | 8 → 3 | 108 → 7 | 27.46 → 28.82 |
| browse / repeat / filter | 8 → 2 | 15 → 3 | 88 → 4 | 13.64 → 14.28 |
| browse / repeat / list | 9 → 2 | 16 → 3 | 127 → 4 | 23.13 → 24.21 |
| browse / repeat / menus | 88 → 2 | 1059 → 3 | 1230 → 4 | 9.17 → 9.61 |
| browse / repeat / search | 10 → 2 | 17 → 3 | 105 → 4 | 9.05 → 9.47 |
| browse / repeat / series | 2 → 1 | 4 → 3 | 40 → 4 | 4.65 → 4.88 |
| browse / repeat / volumes | 6 → 2 | 11 → 3 | 52 → 9 | 4.51 → 4.72 |
| browse / search | 10 → 3 | 18 → 21 | 116 → 24 | 2.21 → 2.34 |
| browse / series | 2 → 3 | 4 → 6 | 26 → 8 | 1.17 → 1.22 |
| browse / volumes | 6 → 7 | 14 → 14 | 229 → 16 | 1.08 → 1.12 |

### 4.3 SC-006: un solo cliente, sin caché

`SPRING_CACHE_TYPE=none`, `V15` aplicada, `load-test/run.sh -Dusers=1 -Dbuyers=0 -DrampUp=0s -Dduration=5m`. El
veredicto sale de los p95 por petición, no del código de salida (sin caché, la aserción de `browse/repeat` p95 < 50 ms
falla por diseño: 91 ms). p95 de las peticiones de listado, filtro y búsqueda, incluidas las del conjunto popular:

| Petición | Conjunto popular (`browse / repeat`) | Cola larga (`browse`) |
|---|---:|---:|
| `list` | 49 ms | 32 ms |
| `filter` | 38 ms | 38 ms |
| `search` | 92 ms | 35 ms |

Todas muy por debajo de los 500 ms de SC-006. El resumen completo está en `target/load-test/summary.txt`.

### 4.4 Ejecución (a), mezcla completa

| Ruta | Tipo | Peticiones | Err. % | req/s | p50 ms | p95 ms | p99 ms | max ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| browse | group | 64191 | 0.00 | 96.53 | 1 | 4 | 7 | 372 |
| browse / detail | request | 3791 | 0.00 | 5.70 | 2 | 3 | 5 | 38 |
| browse / filter | request | 1945 | 0.00 | 2.92 | 1 | 4 | 6 | 19 |
| browse / list | request | 3201 | 0.00 | 4.81 | 4 | 8 | 11 | 43 |
| browse / menus | request | 1355 | 0.00 | 2.04 | 1 | 1 | 2 | 372 |
| browse / repeat | group | 51368 | 0.00 | 77.25 | 1 | 2 | 3 | 321 |
| browse / repeat / detail | request | 15390 | 0.00 | 23.14 | 1 | 1 | 3 | 24 |
| browse / repeat / filter | request | 7588 | 0.00 | 11.41 | 1 | 2 | 3 | 20 |
| browse / repeat / list | request | 13040 | 0.00 | 19.61 | 1 | 2 | 3 | 33 |
| browse / repeat / menus | request | 5118 | 0.00 | 7.70 | 1 | 1 | 2 | 321 |
| browse / repeat / search | request | 5100 | 0.00 | 7.67 | 1 | 2 | 3 | 29 |
| browse / repeat / series | request | 2592 | 0.00 | 3.90 | 1 | 1 | 2 | 13 |
| browse / repeat / volumes | request | 2540 | 0.00 | 3.82 | 1 | 2 | 4 | 11 |
| browse / search | request | 1232 | 0.00 | 1.85 | 2 | 9 | 13 | 27 |
| browse / series | request | 675 | 0.00 | 1.02 | 1 | 3 | 4 | 21 |
| browse / volumes | request | 624 | 0.00 | 0.94 | 3 | 6 | 10 | 33 |
| purchase | group | 82572 | 0.00 | 124.17 | 5 | 87 | 95 | 247 |
| purchase / cart-add | request | 19974 | 0.00 | 30.04 | 4 | 9 | 12 | 63 |
| purchase / cart-clear | request | 15315 | 0.00 | 23.03 | 2 | 5 | 7 | 48 |
| purchase / cart-get | request | 10656 | 0.00 | 16.02 | 4 | 7 | 9 | 65 |
| purchase / login | request | 15315 | 0.00 | 23.03 | 86 | 95 | 115 | 247 |
| purchase / order-pay | request | 10656 | 0.00 | 16.02 | 4 | 8 | 12 | 41 |
| purchase / order-place | request | 10656 | 0.00 | 16.02 | 5 | 10 | 13 | 51 |

### 4.5 Ejecución (b), solo navegación

| Ruta | Tipo | Peticiones | Err. % | req/s | p50 ms | p95 ms | p99 ms | max ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| browse | group | 79745 | 0.00 | 119.92 | 2 | 9 | 17 | 376 |
| browse / detail | request | 4745 | 0.00 | 7.14 | 5 | 9 | 10 | 18 |
| browse / filter | request | 2413 | 0.00 | 3.63 | 2 | 10 | 16 | 28 |
| browse / list | request | 3988 | 0.00 | 6.00 | 12 | 18 | 21 | 29 |
| browse / menus | request | 1655 | 0.00 | 2.49 | 2 | 3 | 4 | 371 |
| browse / repeat | group | 63827 | 0.00 | 95.98 | 2 | 3 | 5 | 376 |
| browse / repeat / detail | request | 19166 | 0.00 | 28.82 | 1 | 3 | 7 | 22 |
| browse / repeat / filter | request | 9495 | 0.00 | 14.28 | 2 | 3 | 4 | 18 |
| browse / repeat / list | request | 16099 | 0.00 | 24.21 | 2 | 3 | 4 | 19 |
| browse / repeat / menus | request | 6389 | 0.00 | 9.61 | 2 | 3 | 4 | 376 |
| browse / repeat / search | request | 6297 | 0.00 | 9.47 | 2 | 3 | 4 | 22 |
| browse / repeat / series | request | 3242 | 0.00 | 4.88 | 1 | 3 | 4 | 8 |
| browse / repeat / volumes | request | 3139 | 0.00 | 4.72 | 2 | 3 | 9 | 18 |
| browse / search | request | 1558 | 0.00 | 2.34 | 3 | 21 | 24 | 30 |
| browse / series | request | 814 | 0.00 | 1.22 | 3 | 6 | 8 | 9 |
| browse / volumes | request | 745 | 0.00 | 1.12 | 7 | 14 | 16 | 20 |

## 5. Revisión de índices

**Método** (research R11). Con el volumen de carga (10.500 productos, 100.000 reseñas, 2.000 clientes) y la caché
activada, tras una ejecución de la simulación: (1) consultas por tiempo total y llamadas en `pg_stat_statements`;
(2) `EXPLAIN (ANALYZE, BUFFERS)` de las consultas de catálogo, administración, reseñas, órdenes y tokens leyendo sus
repositorios; (3) uso de cada índice en `pg_stat_user_indexes`; (4) los candidatos a añadir, sustituir o retirar se
probaron en una transacción con `ROLLBACK` antes de escribir la migración. **Criterio** (SC-007): ninguna consulta
recorre por completo una tabla de más de 10.000 filas con un filtro selectivo. Una tabla de menos de 10.000 filas
(carritos, órdenes, líneas, lista de deseos, avisos de reposición, auditoría) no se considera hallazgo aunque el plan
sea secuencial; sus índices se mantienen por el diseño de su feature.

Todo cambio va en [`V15__index_review.sql`](../src/main/resources/db/migration/V15__index_review.sql), comprobado por
`IndexReviewMigrationIT`: los índices añadidos existen con sus columnas y predicado, el retirado ya no existe, toda
clave primaria y restricción única conserva su índice y no queda ningún índice no único cubierto por otro.

### 5.1 Consulta de catálogo bajo carga (con caché)

Con la caché, las consultas del catálogo quedaron en 0,03–0,6 ms de media y lo que más pesa en la base son las
escrituras de la compra (`insert` de órdenes, líneas, movimientos de stock y tokens). El catálogo ya no es el cuello
de botella. Los planes de listados, filtros y búsqueda usan los índices parciales de V3/V4 (`products_pub_first_published_idx`
1.800+ usos, `products_pub_price_idx`, `products_pub_pubdate_idx`, `products_pub_title_idx`, `products_title_trgm_idx`,
`product_authors_author_idx` y `product_genres_genre_idx`, con cientos de miles de usos).

### 5.2 Decisiones por tabla

| Tabla | Consulta frecuente | Plan antes | Decisión (V15) |
|---|---|---|---|
| `products` | Listado de administración por estado (`status = 'DRAFT'`, orden `created_at desc`) | Seq Scan de 10.500 filas (310 páginas) y ordenación | **Añadir** `products_status_created_idx (status, created_at DESC, id DESC)`: Index Only Scan, 22 páginas, sin ordenar |
| `products` | Listado de administración por editorial sin filtro de estado; comprobación «editorial en uso» al borrarla | Seq Scan de 10.500 filas (310 páginas) | **Sustituir** `products_pub_publisher_idx` (parcial, solo publicados) por `products_publisher_idx (publisher_id)`: Bitmap Index Scan, 11 páginas. El listado público por editorial conserva plan y tiempo (0,09–0,16 ms) |
| `products` | Listado público por orden (novedades, precio, fecha, título), filtros y `count` | Índices parciales por orden | **Mantener** `products_pub_first_published_idx`, `_price_`, `_pubdate_`, `_title_` (todos en uso). `products_pub_created_idx` ya se retiró en V4 |
| `products` | Filtro público por tipo (`count` y página) | Bitmap Index Scan sobre `products_pub_type_idx`: 0,5 ms | **Mantener** `products_pub_type_idx`: sin él la consulta recorre la tabla (1,2 ms, 310 páginas); solo 88 kB |
| `products` | Listado de administración sin filtro, orden `created_at desc` | Seq Scan y top-N de 10.500 filas: 1–2 ms | **Mantener** sin índice: no hay filtro selectivo (SC-007 no lo exige) y un índice más encarece cada alta |
| `reviews` | Moderación filtrada por reseñas ocultas (pocas de 100.000), orden por fecha | Seq Scan de 100.000 filas: 1.437 páginas, 8 ms | **Añadir** `reviews_hidden_created_idx (created_at DESC, id DESC) WHERE status = 'HIDDEN'`: Index Only Scan, 7 páginas |
| `reviews` | Lista pública de un producto muy reseñado (5.000 reseñas) | Con `reviews_product_created_idx`: 4 páginas | **Mantener** `reviews_product_created_idx`: sin él, 261 páginas (usa `reviews_created_idx` y filtra). No solapa con `reviews_product_rating_visible_idx` (predicado y columnas distintas), que sirve al resumen de calificaciones (9.000+ usos) |
| `reviews` | Moderación sin filtro; reseñas de un autor | `reviews_created_idx`; `reviews_author_product_uk` | **Mantener** (Index Only Scan, 0,06–0,1 ms) |
| `refresh_tokens` | Comprobación de la clave foránea `replaced_by` al borrar un token (cascada al borrar un usuario) | Seq Scan de la tabla, que crece con cada inicio de sesión (5.300 filas: 3 ms) | **Añadir** `refresh_tokens_replaced_by_idx (replaced_by) WHERE replaced_by IS NOT NULL`: Index Only Scan, 0,007 ms |
| `order_lines` | Líneas por producto (informes) y compra recibida por cliente | Seq Scan sin filtro por producto en las consultas reales: filtran por `order_id` o por cliente (`orders_customer_created_idx`) | **Mantener** sin índice por `product_id`: se usa como clave de agrupación, no como filtro; la tabla tiene < 10.000 filas en carga |
| `refunds` | Reembolso por orden | `refunds_order_uk` ya cubre la clave foránea | **Mantener** (la hipótesis de R11 no se confirmó: no falta ese índice) |
| `authors`, `genres`, `publishers`, `series` | Menús de filtros (autores con producto publicado) | Hash Join de 14.000 filas: 3–6 ms; era lo más lento sin caché (p95 ≈ 1,2 s bajo 100 usuarios) | **Mantener**: ningún índice ayuda (se recorren todos los autores); lo resuelve la caché |
| `orders`, `order_status_changes`, `payment_attempts`, `carts`, `cart_items`, `stock_*`, `users`, `shipping_addresses` | Compra y administración de órdenes | Índices en uso (`orders_customer_created_idx` 3.600 usos, `order_status_changes_order_sequence_uk`, `carts_customer_id_uk`, `stock_levels_pkey`…) | **Mantener**. `orders_status_created_idx`, `orders_created_idx`, `cart_items_product_id_idx`, `refresh_tokens_family_idx` y `shipping_addresses_user_created_idx` no se usan en la simulación porque pertenecen a flujos que no recorre (administración, cascadas, reutilización de tokens); su consulta existe y las tablas son pequeñas: sin evidencia para retirarlos |
| `wishlist_items`, `restock_alerts`, `admin_audit_entries`, `event_publication` | Lista de deseos, avisos, auditoría | Tablas vacías o de < 100 filas en la carga | **Mantener**: sin volumen que justifique un cambio; los diseñó su feature |

#### Consultas de carrito, órdenes, pagos, inventario, tokens y direcciones (T044)

Medidas con el mismo volumen y, además, una simulación corta de 3 minutos (60 usuarios, 30 % compradores) que dejó
2.000 carritos, 3.372 órdenes, 3.375 intentos de pago, 13.928 movimientos de stock y 4.687 tokens. `EXPLAIN (ANALYZE,
BUFFERS)` de la consulta que emite cada repositorio, con el plan natural salvo donde se indica:

| Consulta (repositorio) | Plan | Páginas | Tiempo |
|---|---|---:|---:|
| Carrito del cliente con sus líneas (`CartRepository.findWithItemsByCustomerId`) | Index Scan `carts_customer_id_uk` + Index Scan `cart_items_cart_position_uk` | 7 | 0,019 ms |
| Órdenes del cliente por fecha (`OrderRepository.findByCustomerId`) | Bitmap Index Scan `orders_customer_created_idx` | 5 | 0,021 ms |
| Administración: órdenes sin filtro, por fecha | Index Scan `orders_created_idx`, `LIMIT 20` sin ordenar | 19 | 0,017 ms |
| Administración: órdenes por estado (`DELIVERED`), por fecha | Index Scan `orders_status_created_idx` | 2 | 0,009 ms |
| Pagos de una orden (`payment_attempts`, por orden y fecha) | Index Scan `payment_attempts_order_idx` | 3 | 0,008 ms |
| Stock para actualizar, varios productos (`StockLevelRepository.findAllForUpdate`) | Index Scan `stock_levels_pkey` por producto (3 bucles) | 14 | 0,035 ms |
| Movimientos de un producto (`StockMovementRepository.findByProductIdOrderByStockVersionDesc`) | Index Scan Backward `stock_movements_product_version_uk`, sin ordenar | 4 | 0,009 ms |
| Revocar la familia de tokens (`RefreshTokenRepository.revokeFamily`) | Index Scan `refresh_tokens_family_idx` | 3 | 0,080 ms |
| Direcciones del cliente, página y conteo (`ShippingAddressRepository.findPageByUserId`) | Index Scan y Index Only Scan `shipping_addresses_user_created_idx` | 3 | 0,058 ms |
| Comprobación de la clave foránea al borrar un producto (`cart_items.product_id`, `ON DELETE CASCADE`) | Index Only Scan `cart_items_product_id_idx` | 4 | 0,009 ms |

**Índices con 0 usos en la carga y la consulta que los justifica** (`pg_stat_user_indexes` leído antes de ejecutar los
`EXPLAIN`, para que estos no cuenten). Ninguno se retira: cada uno sirve a una consulta real que la simulación no
recorre, y no se escribe una migración nueva.

| Índice | Consulta que lo justifica | Por qué no aparece en la carga |
|---|---|---|
| `orders_status_created_idx` | Administración: órdenes por estado y fecha. Plan: Index Scan, 2 páginas | La simulación solo usa el listado del cliente. Todas las órdenes quedan en `PAID`: con un único estado el filtro no es selectivo y el planificador prefiere `orders_created_idx` (19 páginas). Con estados distintos (`DELIVERED`, `CANCELLED`) lo usa |
| `orders_created_idx` | Administración: órdenes sin filtro, por fecha. Plan: Index Scan con `LIMIT 20`, sin ordenar | Es el listado de administración, que la simulación no llama |
| `cart_items_product_id_idx` | Clave foránea `cart_items.product_id … ON DELETE CASCADE`: borrar un producto en `DRAFT` busca sus líneas de carrito. Plan: Index Only Scan, 4 páginas | La simulación no borra productos. Sin el índice, cada borrado recorre `cart_items` completa |
| `refresh_tokens_family_idx` | `revokeFamily`: se ejecuta al detectar la reutilización de un token ya rotado. Plan: Index Scan, 3 páginas | La simulación no reutiliza tokens. Sin el índice, recorre una tabla que crece con cada inicio de sesión (4.687 filas) |
| `shipping_addresses_user_created_idx` | Direcciones del cliente (página y conteo) y búsqueda por usuario. Plan: Index Scan e Index Only Scan, 3 páginas | La simulación no usa la libreta de direcciones. Es el único índice por `user_id` de la tabla: `shipping_addresses_one_default_ex` es parcial (solo la dirección predeterminada) |

Esta revisión no añade ni retira ningún índice: `V15` sigue siendo la única migración de la feature.

### 5.3 Planes después de V15 (T036)

Con `V15` aplicada y el volumen cargado, ninguna de las consultas revisadas recorre por completo una tabla de más de
10.000 filas con un filtro selectivo:

| Consulta | Plan después | Páginas | Tiempo |
|---|---|---:|---:|
| Administración: `status = 'DRAFT'` por fecha | Index Only Scan `products_status_created_idx` | 22 | 0,019 ms |
| Administración: por editorial | Bitmap Index Scan `products_publisher_idx` | 11 | 0,047 ms |
| Moderación: reseñas ocultas | Index Only Scan `reviews_hidden_created_idx` | 7 | 0,010 ms |
| Moderación: todas por fecha | Index Only Scan `reviews_created_idx` | 23 | 0,10 ms |
| Público: tipo `LIBRO` por novedades | Index Scan Backward `products_pub_first_published_idx` | 92 | 0,032 ms |
| Reseñas de un producto | Bitmap Index Scan `reviews_product_rating_visible_idx` | 2 | 0,020 ms |

Los recorridos secuenciales que quedan son legítimos: menús de autores (se leen todos los autores, resuelto por la
caché), el listado de administración **sin** filtro (sin filtro selectivo), `existsByPublisherId` con `LIMIT 1` (se
detiene en la primera fila que coincide) y tablas pequeñas o vacías (`refresh_tokens` y `order_lines` en una base recién
cargada).

### 5.4 Índices y búsqueda de texto completo tras V20 (`031-catalog-fulltext-search`)

`V20__catalog_fulltext_search.sql` añade `fuzzystrmatch`, `products_synopsis_fts_idx` (GIN sobre
`to_tsvector('simple', catalog_normalize(synopsis))`) y `series_name_trgm_idx` (GIN `gin_trgm_ops`
sobre `catalog_normalize(name)`), además de las funciones SQL `catalog_word_match` y
`catalog_title_resembles`.

Verificación sobre el conjunto de carga de 10 500 productos (10 000 publicados) tras `VACUUM ANALYZE`:

- `EXPLAIN SELECT id FROM products WHERE to_tsvector('simple', catalog_normalize(synopsis)) @@ plainto_tsquery('simple', catalog_normalize('piratas'));`
  (tanto por defecto como con `SET enable_seqscan = off`): `Bitmap Index Scan on products_synopsis_fts_idx`.
- `EXPLAIN SELECT id FROM products WHERE catalog_word_match(synopsis, 'piratas');`
  (tanto por defecto como con `SET enable_seqscan = off`): PostgreSQL integra la función SQL y ejecuta
  `Bitmap Index Scan on products_synopsis_fts_idx`.
- `EXPLAIN SELECT id FROM series WHERE catalog_normalize(name) LIKE '%piratas%';` (con
  `SET enable_seqscan = off`): `Bitmap Index Scan on series_name_trgm_idx`.

### 5.5 Rendimiento de búsqueda: SC-003 (sin caché) y SC-004 (con caché)

- **SC-003 (secuencial sin caché, 10 000 productos publicados)**: con `SPRING_CACHE_TYPE=none` sobre
  100 peticiones secuenciales de `GET /api/v1/products?q=...` (orden por relevancia por defecto, tras 5
  llamadas de calentamiento; incluye términos frecuentes como `de`, palabras de catálogo y `berserc`
  activando el respaldo de tolerancia a errores tipográficos):
  - `min = 89.9 ms`, `p50 = 97.3 ms`, **`p95 = 314.2 ms`** (< 500 ms requerido), `p99 = 330.7 ms`, `max = 573.4 ms`.
  - Todos los códigos HTTP fueron `200`; `de` promedió `347.2 ms` (20 coincidencias por página sobre miles de filas) y `berserc` (respaldo de tolerancia) promedió `103.1 ms`.
- **SC-004 (carga concurrente con caché activa y `CatalogAndPurchaseSimulation` actualizada)**: ejecutado
  con `./load-test/run.sh -Dusers=100 -Dduration=2m -DrampUp=30s -Dbuyers=0.2 -Dseed=42`
  (mezcla de búsqueda con `de` y `berserc` ordenados por relevancia):
  - `browse_p95_ms = 9 ms` (< 300 ms requerido; todas las aserciones de Gatling `browse p95 < 300`,
    `browse p99 < 800`, `browse / repeat p95 < 50`, `purchase p95 < 1000` y `Global failed events < 0.1%` en `OK`).
  - `hit_rate_percent = 95.5%`, `db_calls = 341509`, `stock_problem_rows = 0`, `verdict: PASS`.

## 6. Notas de implementación

- La carga de datos usa 100.000 unidades de stock inicial por producto (no 1.000.000): `stock_movements`
  limita cada movimiento a ±100.000 y `cantidad = suma de movimientos`.

## 7. Imagen, multi-instancia y trazas (feature 032, T061 / T066)

Corridas ejecutadas el 2026-11-15 sobre `mangateca-api:local` (Postgres `18`,
Redis `8`, `MANGATECA_TRACING_SAMPLING_PROBABILITY=0.1`, `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE=1000000`
y `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE=100000`) con
`./load-test/run.sh -Dusers=100 -Dduration=2m -DrampUp=30s -Dbuyers=0.2 -Dseed=42`:

| Escenario | Instancias | Colector OTLP | Peticiones `browse` (`KO`) | `browse` p50 / p95 / p99 (ms) | `purchase` (`KO`, p95 ms) | Acierto caché (%) | `db_calls` | Veredicto `run.sh` |
|-----------|------------|---------------|----------------------------|-------------------------------|--------------------------|-------------------|------------|--------------------|
| Referencia previa (§5.5) | 1 (JVM local) | desactivado | — (`0`) | `— / 9 / —` | — | `95.5` | `341509` | `PASS` |
| 1. Imagen + Redis + Tempo (`T066`) | 1 (`load-app-1`) | Tempo (`4318`) activo | `12985` (`0`) | `1 / 4 / 7` | `17073` (`0`, `70`) | `95.6` | `412473` | `PASS` |
| 2. Nginx `keepalive 32` → 2 instancias (`T066`) | 2 (`app-1`, `app-2`) | Tempo (`4318`) activo | `12925` (`0`) | `2 / 5 / 9` | `16967` (`0`, `71`) | `92.3` | `592091` | `PASS` |
| 3. Imagen + OTLP inaccesible (`T061`) | 1 (`load-app-1`) | Puerto cerrado `43999` | `12947` (`0`) | `1 / 4 / 7` | `17008` (`0`, `70`) | `95.6` | `464380` | `PASS` |

Notas de medición:

- **Escenario 1 (SC-008)**: `browse_p95_ms = 4 ms` frente a `9 ms` de la referencia previa (§5.5, límite ≤ `9.9 ms`).
- **Escenario 2 (SC-008a)**: detrás de Nginx (`deploy/nginx.conf`, HTTP/1.1 `keepalive 32` hacia el upstream) las lecturas de catálogo marcaron
  `browse_p95_ms = 5 ms` (`0` errores, `stock_problem_rows = 0`); frente a la referencia previa (`9 ms`)
  queda ampliamente debajo de `9.9 ms` y frente al escenario 1 (`4 ms`, donde `4 × 1.10 = 4.4 ms`) refleja `+1 ms`
  de latencia absoluta por el salto adicional de Nginx y el redondeo entero a milisegundos.
- **Escenario 3 (FR-031, US3-6)**: con `OTEL_EXPORTER_OTLP_ENDPOINT=http://127.0.0.1:43999` (sin colector
  escuchando) `browse_p95_ms = 4 ms` (idéntico al escenario 1, ≤ `4.4 ms`), `gatling_exit = 0` y `0` fallos.

## 8. Remediaciones operativas y umbral de escalado de catálogo/inventario (`H16`, `H24`, `H25`)

- **Prefiltro difuso de catálogo (`H16`, `V26`)**: la tolerancia a errores de `ProductTextSearch.resembles` prefiltra con
  `catalog_trgm_word_match(title, word)` (`catalog_normalize(title) %> catalog_normalize(word)`, ejecutando
  `SELECT set_config('pg_trgm.word_similarity_threshold', '0.25', true)` por transacción para preservar coincidencias de
  distancia Levenshtein ≤ 1 incluso en palabras de 4 letras sin contaminar conexiones del pool) antes de
  `catalog_title_resembles`, usando `products_title_trgm_idx` (`Bitmap Index Scan`) y limitando el respaldo difuso en
  `ProductQueryService` a consultas de hasta 5 palabras (`ProductTextSearch.MAX_FUZZY_WORDS`).
- **Purgas programadas en lotes (`H24`)**: `AbandonedCartCleanupService`, `PaymentIdempotencyCleanupService` y
  `RefreshTokenCleanupService` ejecutan sus borrados en bucles de `BATCH_SIZE = 1000` mediante `TransactionTemplate`,
  evitando bloqueos prolongados y picos de WAL.
- **Umbral diferido `catalog → inventory` (`H25`)**: `ProductRepository.findIdsByStatus(PUBLISHED)` y
  `StockQueryService` cargan los IDs de productos publicados en memoria para filtrar stock publicado en administración.
  Esta decisión se mantiene deliberadamente simple mientras el catálogo tenga menos de **100 000 SKUs publicados**.
  Señal de disparo para migrar: superar **~100 000 productos publicados** o detectar crecimiento sostenido en memoria/latencia
  al consultar inventario filtrado por publicación; en ese momento se deberá replicar el estado de publicación en
  `inventory` mediante eventos de dominio según `ADR-001`.

## 9. Evaluación A/B de hilos virtuales y pool Hikari (`H31`)

Comparativa ejecutada el 2026-11-15 sobre `target/api-0.0.1-SNAPSHOT.jar` (commit `9c2dc22`, perfil `dev`, Postgres `18`, Redis `8`, Mailpit `1.33.1`, caché Caffeine activa, `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE=1000000` y `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE=100000`) con `./load-test/run.sh -Dusers=100 -Dduration=2m -DrampUp=30s -Dbuyers=0.2 -Dseed=42`, reiniciando base de datos y Redis entre corridas:

| Variante | `spring.threads.virtual.enabled` | `hikari.maximum-pool-size` | Peticiones `browse` (`KO`) | `browse` req/s | `browse` p50 / p95 / p99 (ms) | Peticiones `purchase` (`KO`) | `purchase` p95 (ms) | Acierto caché (%) | `db_calls` | `stock_problem_rows` | Veredicto `run.sh` |
|---|---|---|---|---:|---|---:|---:|---:|---:|---:|---|
| A (defecto actual) | `false` | `10` | `12910` (`0`) | `83.29` | `4 / 18 / 34` | `11737` (`0`) | `403` | `95.5` | `361061` | `0` | `PASS` |
| B (hilos virtuales) | `true` | `30` | `12851` (`0`) | `82.91` | `4 / 26 / 68` | `11523` (`0`) | `414` | `95.5` | `358110` | `0` | `PASS` |

Observaciones y decisión:

- En ambas corridas `hikaricp_connections_pending` y `hikaricp_connections_timeout_total` permanecieron en `0.0` al finalizar la carga; `purchase` está dominada por trabajo de CPU en `purchase / login` (`p50` de `369 ms` en A y `379 ms` en B), mientras que las lecturas de catálogo responden desde Caffeine (`95.5 %` de acierto).
- La variante B con hilos virtuales y pool `30` no mejoró el caudal ni la cola de latencia respecto a la variante A (`browse` p95 pasó de `18 ms` a `26 ms`, `browse` p99 de `34 ms` a `68 ms` y `purchase` p95 de `403 ms` a `414 ms`).
- **Decisión**: mantener `spring.threads.virtual.enabled: false` y `spring.datasource.hikari.maximum-pool-size: 10` como valores explícitos por defecto en `application.yaml`, configurables en operación mediante `SPRING_THREADS_VIRTUAL_ENABLED` y `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` (documentados en `deploy/production.env.example` y `docs/deployment.md`).

## 10. Sugerencias de búsqueda sobre la semilla (feature 034, SC-003)

`SearchSuggestionsSimulation` (Gatling, `src/test/java/com/mangateca/api/loadtest/`) pide `GET /api/v1/search-suggestions?q=…` con 24 términos de la semilla (prefijos cortos, títulos, serie y autores con y sin tildes, y un término sin resultados). Las aserciones exigen p95 < 300 ms en el grupo `suggestions` y menos de 0,1 % de peticiones fallidas.

```bash
# Con la aplicación en marcha y la semilla cargada (mangateca.seed.enabled=true, ver docs/seed-data.md)
load-test/run-suggestions.sh [-DbaseUrl=http://localhost:8080] [-Dusers=20] [-Dduration=1m] [-DrampUp=15s]
```

El calentamiento (`rampUp`) corre en el grupo `warmup`, que ninguna aserción mide. Si los límites de tasa por IP responden 429, súbelos para la prueba como en la sección 2.1.

Resultado (2026-11-16, perfil `dev`, semilla, `-Dusers=20 -Dduration=1m -DrampUp=15s`): 2.990 peticiones, 0 fallidas, `suggestions` p50 8 ms, p95 12 ms, p99 15 ms (SC-003: p95 < 300 ms, cumplido).
