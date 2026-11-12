# Contrato: endpoints de gestión (Actuator)

Decisión: [research.md](../research.md) R1, R8–R11. Exposición:
`management.endpoints.web.exposure.include: health,info,prometheus`. `prometheus` solo tras fusionar la
enmienda v6.0.0 (FR-027).

| Endpoint | Acceso | Antes | Después | Requisito |
|---|---|---|---|---|
| `GET /actuator/health` | anónimo | estado + componentes, sin detalles | sin cambios | FR-016 |
| `GET /actuator/health/liveness` | anónimo | no existía | `livenessState` | FR-012, FR-013 |
| `GET /actuator/health/readiness` | anónimo | no existía | `readinessState` + `db` | FR-012, FR-014 |
| `GET /actuator/info` | anónimo | `{}` (todo desactivado) | `build` + `git` (simple) | FR-016a |
| `GET /actuator/prometheus` | credencial del recolector | no existía | métricas en formato Prometheus/OpenMetrics | FR-021, FR-022 |
| Cualquier otro `/actuator/**` | — | 401/404 | sin cambios (no expuesto) | FR-028 |

## Salud

| Situación | `/liveness` | `/readiness` |
|---|---|---|
| Arrancado, BD disponible | 200 `{"status":"UP"}` | 200 `{"status":"UP","components":{"db":{"status":"UP"},"readinessState":{"status":"UP"}}}` |
| BD sin respuesta | 200 `UP` | 503 `{"status":"DOWN", …}` |
| BD recuperada (sin reiniciar) | 200 `UP` | 200 `UP` |
| Arrancando (antes de `ApplicationReadyEvent`) | 200 `UP` | 503 `OUT_OF_SERVICE` |
| Publicaciones de eventos pendientes | sin efecto | sin efecto (FR-015) |

Las respuestas muestran `status` y `components.*.status`; nunca `details` (versión de PostgreSQL,
`validationQuery`, hosts ni mensajes de error, FR-016).

## Info

```json
{
  "build": {"artifact":"api","name":"api","version":"0.0.1-SNAPSHOT","group":"com.mangateca","time":"…"},
  "git": {"branch":"…","commit":{"id":"abc1234","time":"…"}}
}
```

Nunca `env`, `java`, `os` ni `process` (FR-016a). Sin directorio `.git` en el build, `git` se omite.

## Prometheus

| Petición | Respuesta |
|---|---|
| Sin credencial configurada, con o sin `Authorization` | 401 o 403 *Problem Details*; ninguna métrica |
| Credencial configurada, sin `Authorization` | 401 *Problem Details* con `requestId` |
| `Authorization: Basic` con usuario o contraseña incorrectos | 401 *Problem Details* |
| `Authorization: Bearer <JWT de ADMIN>` | 401 *Problem Details*: los JWT de usuario no sirven |
| `Authorization: Basic` correcto | 200 `text/plain;version=0.0.4` u `application/openmetrics-text` |
| Credencial del recolector contra cualquier `/api/v1/**` | igual que sin autenticar: la cadena del recolector solo cubre `/actuator/prometheus` |

Series mínimas presentes con la credencial correcta (ver [data-model.md](../data-model.md) §5):
`http_server_requests_seconds_*`, `jvm_memory_used_bytes`, `jvm_threads_live_threads`,
`process_uptime_seconds`, `hikaricp_connections_active`, `mangateca_orders_created_total`,
`mangateca_payments_total{outcome=…}`, `mangateca_orders_cancelled_total{reason=…}`,
`mangateca_auth_login_failures_total`, `mangateca_auth_lockouts_total`,
`mangateca_events_published_total{type=…}`, `mangateca_events_completed_total{type=…}`,
`mangateca_events_pending`, `mangateca_events_pending_oldest_age_seconds`.

Los contadores de negocio se registran al arrancar con valor 0 (cada `outcome` y cada `reason`), para
que la serie exista antes del primer suceso.
