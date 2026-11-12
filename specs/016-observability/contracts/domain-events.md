# Contrato: observabilidad de eventos entre módulos

Decisión: [research.md](../research.md) R5, R6, R13–R15.

## Configuración

```yaml
spring.modulith.events:
  republish-outstanding-events-on-restart: true   # FR-026
  completion-mode: update                          # explícito; la limpieza la hace el job
logging.level.org.springframework.modulith.events.support.CompletionRegisteringAdvisor: WARN
```

## Comportamiento observable

| Situación | Métricas | Logs | Requisito |
|---|---|---|---|
| `ProductCreated` publicado y procesado | `mangateca_events_published_total{type="ProductCreated"}` +1; en ≤ 30 s, `mangateca_events_completed_total{type="ProductCreated"}` +1 | líneas del oyente con el `requestId` del alta | FR-023, US4-1 |
| `UserRegistered` publicado (sin oyentes) | `published{type="UserRegistered"}` +1; sin `completed` | — | FR-023 |
| El oyente lanza una excepción | `mangateca_events_pending` +1 y `…_pending_oldest_age_seconds` > 0, en ≤ 30 s | **una** línea ERROR: `eventType=ProductCreated`, `module=inventory`, `exceptionClass=…`, `requestId` de origen; sin `productId`, sin mensaje ni traza | FR-024, FR-025, US4-2, US4-3 |
| Pendientes presentes | `/actuator/health/readiness` sigue `UP` | — | FR-015, US4-4 |
| Reinicio con pendientes | se republican; al tener éxito, `pending` baja | — | FR-026, US4-5 |
| Limpieza diaria (03:15) | completadas con `completion_date` < now − 7 d borradas; pendientes intactas | INFO con el número de filas borradas | FR-026a, US4-6 |
| El mismo evento procesado dos veces | una única fila de stock, cantidad 0 | — | FR-026b |
| BD caída durante el refresco de métricas | se conservan los últimos valores | un WARN sin datos de eventos | Edge Cases |

## Regla para oyentes futuros

Todo método `@ApplicationModuleListener` MUST ser idempotente (FR-026b) y MUST NOT registrar el
contenido del evento. Queda documentado en `docs/observability.md`.
