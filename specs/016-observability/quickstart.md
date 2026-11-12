# Quickstart: validar Observability

**Feature**: `016-observability`. Contratos: [correlation-id](contracts/correlation-id.md),
[management-endpoints](contracts/management-endpoints.md), [domain-events](contracts/domain-events.md),
[openapi-delta](contracts/openapi-delta.md).

## Requisitos previos

- Enmienda v6.0.0 y `ADR-007-observability.md` fusionados en `main` (FR-027) antes de validar US3.
- Docker en marcha (Compose de desarrollo y Testcontainers).
- `jq` y `curl`.

## 1. Verificación automatizada

```bash
./mvnw verify
```

Esperado: compilación sin advertencias, `ModularityTests` en verde, los IT de la feature en verde
(`CorrelationIdIT`, `HealthProbesIT`, `MetricsEndpointIT`, `BusinessMetricsIT`, `EventObservabilityIT`,
`EventRepublicationIT`, `ObservabilityPrivacyIT`) y `SeedDataIT` sin publicaciones pendientes tras cargar la semilla.

## 2. Arranque local

```bash
export MANGATECA_OBSERVABILITY_METRICS_PASSWORD='elige-una-local'   # nunca en el repositorio
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

## 3. Correlación (US1)

```bash
# Generado
curl -si localhost:8080/api/v1/products/00000000-0000-0000-0000-000000000000 | grep -i x-request-id
# Esperado: X-Request-Id: <uuid>, y el cuerpo 404 con "requestId" igual

# Reutilizado
curl -si -H 'X-Request-Id: demo-123' localhost:8080/api/v1/products | grep -i x-request-id
# Esperado: X-Request-Id: demo-123

# Inválido (inyección de líneas)
curl -si -H $'X-Request-Id: a\r\nfake' localhost:8080/api/v1/products | grep -i x-request-id
# Esperado: un UUID nuevo; 200

# Rechazo de seguridad
curl -si localhost:8080/api/v1/orders | grep -iE 'HTTP/|x-request-id'
# Esperado: 401 con X-Request-Id; el cuerpo lleva "requestId"
```

Filtrar los logs de la consola por el id `demo-123`: aparecen solo la línea de acceso y las líneas de
esa petición, sin query string.

Propagación asíncrona: crear un producto como admin con `X-Request-Id: alta-1` (credenciales en
`docs/seed-data.md`) y comprobar que las líneas de `StockLevelInitializer`/inventario llevan
`requestId: alta-1`.

## 4. Salud (US2)

```bash
curl -s localhost:8080/actuator/health/liveness   # {"status":"UP"}
curl -s localhost:8080/actuator/health/readiness  # {"status":"UP","components":{…}}
docker compose stop postgres
curl -si localhost:8080/actuator/health/readiness # 503; liveness sigue 200
docker compose start postgres
curl -s localhost:8080/actuator/health/readiness  # UP de nuevo, sin reiniciar
curl -s localhost:8080/actuator/info | jq         # build.version y git.commit.id; sin env/java/os
```

## 5. Métricas (US3)

```bash
curl -si localhost:8080/actuator/prometheus | head -1                 # 401
curl -s -u metrics:"$MANGATECA_OBSERVABILITY_METRICS_PASSWORD" localhost:8080/actuator/prometheus \
  | grep -E '^mangateca_|^http_server_requests_seconds_count' | head -30
```

Ejecutar un flujo de compra y un pago rechazado (escenarios semilla en `docs/seed-data.md`) y volver a
leer: suben `mangateca_orders_created_total`,
`mangateca_payments_total{outcome="approved"}` y `{outcome="declined"}`. Ningún valor de tag contiene
`@` ni UUIDs.

## 6. Eventos (US4)

Los fallos de oyente se validan en `EventObservabilityIT`: un oyente de prueba que falla y comprueba
`pending`, `oldest.age`, la línea ERROR y la limpieza de 7 días. Manualmente, en local:

```bash
curl -s -u metrics:"$MANGATECA_OBSERVABILITY_METRICS_PASSWORD" localhost:8080/actuator/prometheus \
  | grep -E '^mangateca_events_'
```

Tras arrancar con la semilla: `mangateca_events_pending 0.0`.

Cadencia (SC-004): con una publicación pendiente (un oyente que falle o una fila de
`event_publication` con `completion_date` nula insertada en la BD local), `mangateca_events_pending`
sube en ≤ 30 s sin invocar nada; en los tests la programación está desactivada y no se comprueba.

## 7. Sobrecoste (SC-007, manual)

```bash
for b in main 016-observability; do
  git switch -q $b && ./mvnw -q spring-boot:run -Dspring-boot.run.profiles=dev & sleep 25
  for i in $(seq 1000); do curl -s -o /dev/null -w '%{time_total}\n' localhost:8080/api/v1/products; done \
    | awk -v b=$b '{s+=$1} END {print b, s/NR}'
  kill %1; wait
done
```

Esperado: la media de la rama de la feature ≤ 1,05 × la de `main`.
