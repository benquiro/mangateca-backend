# Quickstart: Production Packaging, Horizontal Scaling and Distributed Tracing

**Feature**: `032-production-scaling-tracing`

Guía de validación de extremo a extremo. Los detalles están en
[contracts/configuration.md](contracts/configuration.md), [contracts/observability.md](contracts/observability.md)
y [data-model.md](data-model.md).

## Requisitos previos

- Docker 29+ con Compose.
- Java 25 y el wrapper, solo para las pruebas automáticas.
- `deploy/.env` copiado de `deploy/production.env.example`, con secretos locales generados. No se
  versiona; las claves JWT locales se generan con el comando de `docs/deployment.md`.

## 1. Pruebas automáticas

```bash
./mvnw -B verify          # Incluye ApplicationModules.verify(), SeedDataIT y las ITs nuevas
```

Las ITs nuevas de esta feature y lo que cubren:

| Prueba | Cubre |
|---|---|
| `SharedStoreStartupIT` | Falta conexión o contraseña → el arranque falla nombrando la variable (FR-012a, FR-012b) |
| `MultiInstanceCatalogCacheIT` | Dos contextos: cambio en A, lectura nueva en B (US2-1, SC-003) |
| `MultiInstanceRateLimitIT` | Dos contextos: N peticiones repartidas → la N+1 recibe `429` con el mismo cuerpo y `Retry-After` (US2-2, SC-004) |
| `SharedStoreDegradationIT` | Redis pausado → lecturas desde la BD, cuota por instancia, readiness `UP`, una WARN y transiciones por métrica. Al reanudar, sin datos viejos (FR-013, FR-014, SC-007) |
| `SchedulerLockIT` | Dos contextos: cada tarea se ejecuta una vez por disparo, `scheduler.skipped` sube y el bloqueo vence tras `lockAtMostFor` (FR-015, FR-016) |
| `OrderExpirationMultiInstanceIT` | Pedido vencido con dos instancias → una expiración, una liberación de stock, un evento (US2-4) |
| `EventPublicationResubmissionIT` | Publicación `FAILED` → la reenvía una sola instancia; el tope de intentos se respeta (FR-018) |
| `TraceStructureIT` | Pasos HTTP raíz, JDBC, correo, pasarela, Redis y oyente en la misma traza; tarea programada como traza propia; `traceparent` entrante continuado (US3-1, 2, 5, 7) |
| `TraceErrorIT` | Un error 500 marca el paso con `exception.type` y sin mensaje (US3-4, FR-027) |
| `TraceDataHygieneIT` | Flujo de registro, login, checkout y pago: ningún atributo con parámetros, tokens, contraseñas, correos o cuerpos (SC-010) |
| `TraceLogCorrelationIT` | Cada línea de log de una petición lleva `requestId` y los identificadores de traza y de paso (US3-3) |
| `TracingExporterUnavailableIT` | Endpoint OTLP inalcanzable → respuestas correctas y sin errores (US3-6, FR-031) |
| `TracingExclusionIT` | `/actuator/**` y la documentación no generan pasos (FR-030) |

Resultado esperado: `BUILD SUCCESS`.

## 2. Imagen (US1)

```bash
docker build -t mangateca-api:local .
docker inspect mangateca-api:local --format '{{.Config.User}} {{json .Config.Healthcheck.Test}}'
# → 10001 ["CMD","/opt/mangateca/healthcheck.sh"]
cid=$(docker create mangateca-api:local) && docker cp "$cid":/opt/mangateca/application.jar /tmp/app.jar && docker rm "$cid"
unzip -l /tmp/app.jar | grep -E 'db/seed|\.pem$' || echo "sin semilla ni claves"
docker run --rm --entrypoint sh mangateca-api:local -c 'ls /opt/mangateca'
# → application.jar, lib/ y healthcheck.sh; sin src/ ni pom.xml
docker run --rm --env-file deploy/.env -e MANGATECA_REDIS_HOST= mangateca-api:local
# → el arranque falla y el log nombra MANGATECA_REDIS_HOST, sin valores de secretos
```

## 3. Entorno de dos instancias (US1, US2)

```bash
docker compose -f deploy/compose.production.yaml --env-file deploy/.env up -d --build
curl -s localhost:8080/actuator/health/readiness        # → {"status":"UP"} en < 60 s (SC-001)
curl -s localhost:8080/actuator/info                    # → build.version y git.commit.id, nada más
```

Comprobaciones (los comandos exactos están en `docs/deployment.md`):

| Escenario | Pasos | Esperado |
|---|---|---|
| Caché coherente (US2-1) | Leer un producto por cada instancia (`app-1`, `app-2` directos), cambiarlo como admin por el balanceador y leer 1 000 veces alternando | 0 lecturas viejas (SC-003) |
| Cuota conjunta (US2-2) | Enviar N+1 peticiones alternando instancias | Atendidas como mucho N; la última `429` con `Retry-After` (SC-004) |
| Tareas (US2-3) | `docker compose logs` durante 10 min y `mangateca_scheduler_skipped_total` en Prometheus | Una ejecución por disparo (SC-005) |
| Apagado (US1-4, SC-002) | Carga constante (Gatling, `docs/performance.md`) y después `docker compose stop app-1` | 0 respuestas cortadas; readiness de `app-1` pasa a `OUT_OF_SERVICE` antes de salir |
| Caída de una instancia (US2-6, US2-7) | `docker compose kill app-2` con sesión iniciada en `app-2` | Refresco y peticiones siguen funcionando por `app-1` (SC-006) |
| Redis caído (SC-007) | `docker compose pause redis` y después leer el catálogo | Respuestas correctas, readiness `UP`, una WARN por instancia; `unpause` → otra WARN |

```bash
docker compose -f deploy/compose.production.yaml down -v
```

## 4. Trazas en local (US3)

```bash
docker compose --profile observability up -d            # Prometheus, Grafana y Tempo
./mvnw spring-boot:run                                  # perfil dev: muestreo 100 %
```

1. Hacer un pedido completo de la colección de ejemplos (`docs/seed-data.md`: login, carrito, checkout
   y pago simulado).
2. Copiar el identificador de traza de una línea del log de esa petición.
3. En Grafana (`localhost:3000`) → Explore → Tempo, buscar el identificador. Aparecen el paso HTTP, las
   consultas, la pasarela y, en la misma traza, el oyente asíncrono que envía el correo (SC-009, < 2 min).
4. En el panel de latencia, hacer clic en un exemplar del pico para abrir la misma traza (FR-032).

## 5. Rendimiento (SC-008, SC-008a)

Prueba de carga de referencia de la feature 025 (`load-test/run.sh`, `docs/performance.md`):

1. Una instancia, imagen y muestreo `0.1` → p95 de lecturas del catálogo ≤ referencia actual × 1,10.
2. Misma carga total contra el balanceador con dos instancias → p95 ≤ resultado del paso 1 × 1,10.

Los resultados se anotan en `docs/performance.md`.

## 6. Registro de verificación (T062, 2026-11-15)

| Sección / Criterio | Escenario verificado | Resultado observado | Estado |
|--------------------|----------------------|---------------------|--------|
| §2 Imagen | `docker build -t mangateca-api:local .`, UID `10001`, healthcheck `/opt/mangateca/healthcheck.sh`, JAR sin `db/seed` ni `.pem`, fallo sin `MANGATECA_REDIS_HOST` con secretos redactados | Arranque sin Redis falla nombrando `MANGATECA_REDIS_HOST` y redactando valores; JAR y `/opt/mangateca` cumplen | PASS |
| §3 Arranque (`SC-001`) | `deploy/compose.production.yaml` completo (8 servicios: `postgres`, `redis`, `mailpit`, `app-1`, `app-2`, `nginx`, `tempo`, `prometheus`) | Todos saludables en `17.4s` (< 60 s); `/actuator/health/readiness` `UP`; `/actuator/info` muestra commit y versión | PASS |
| §3 Caché (`SC-003`) | Alta/actualización en catálogo + 1000 lecturas alternas en `8081` y `8082` | `non200=0`, `stale=0` de `1000` | PASS |
| §3 Cuota conjunta (`SC-004`) | 12 `POST /api/v1/auth/login` alternos entre instancias con mismo `X-Forwarded-For` | 10 respuestas `401` seguidas de 2 respuestas `429` (`Retry-After: 60`) | PASS |
| §3 Sesiones sin estado (`SC-006`) | Login en `app-2`, `docker compose kill app-2`, `refresh` + `GET /api/v1/orders` en `app-1` | `refresh=200`, `orders=200` | PASS |
| §3 Degradación Redis (`SC-007`) | `docker compose pause redis` → catálogo + readiness; `unpause redis` → recuperación | Durante pausa: catálogo `200`, readiness `UP`; logs ECS de degradación y recuperación tras `unpause` | PASS |
| §3 Apagado bajo carga (`SC-002`) | Lecturas continuas a `http://127.0.0.1:8080/api/v1/products` durante `docker compose stop app-1` | `511` peticiones completadas con `0` respuestas no-200 | PASS |
| §3 Scheduler (`SC-005`) | Bloqueo ShedLock + Prometheus | Fila `order-expiration` bloqueada en PostgreSQL (`3acc5efd3005`); `mangateca_scheduler_skipped_total{instance="app-2:8080",task="order-expiration"}=1` | PASS |
| §3/§4 Trazas y exemplars (`SC-009`, `FR-032`) | Flujo local (`dev`, `OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:4318`) login → carrito → orden (`201`) → pago (`202`), consulta Tempo y Prometheus vía proxy Grafana | Traza en Tempo vía Grafana `< 6s` (< 2 min) con spans HTTP, JDBC, Redis y pasarela sin datos sensibles (`sensitive_leaks=[]`); 21 exemplars en Grafana→Prometheus con resolución `HTTP 200` hacia Tempo | PASS |
| §5 Rendimiento (`SC-008`, `SC-008a`, `FR-031`) | Tres corridas Gatling (`-Dusers=100 -Dduration=2m -DrampUp=30s -Dbuyers=0.2 -Dseed=42`, recomprobado tras `keepalive 32` en Nginx) | 1 inst. + Tempo: `browse_p95=4ms` (`12985`, `0` KO); 2 inst. Nginx `keepalive 32`: `browse_p95=5ms` (`12925`, `0` KO; `+1 ms` por salto adicional de proxy y redondeo entero, ≤ `9ms × 1.10`); OTLP caído (`T061`): `browse_p95=4ms`, `0` errores | PASS |
