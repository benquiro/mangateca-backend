# Contract: Traces, Log Correlation and New Metrics

**Feature**: `032-production-scaling-tracing` | FR-013, FR-021…FR-032

## Traces

**Export**:
- Format: OTLP/HTTP to `${OTEL_EXPORTER_OTLP_ENDPOINT}/v1/traces`.
- Propagation: W3C `traceparent`/`tracestate` on inbound HTTP requests (FR-029).

**Sampling** (FR-028):
- The decision is made once, at the trace root: an inbound `traceparent` or the local root.
- Every child span inherits it, including async listeners.
- The ratio comes from `MANGATECA_TRACING_SAMPLING_PROBABILITY`.

### Spans

| Span | Parent | Required attributes | Forbidden |
|---|---|---|---|
| HTTP server `<METHOD> <route template>` | inbound context or none | `http.request.method`, route template (`uri`), `http.response.status_code` (`status`), `outcome`, `exception.type` on error | `http.url` / concrete path, query string, headers, bodies |
| JDBC `query` | current span | `jdbc.query` with `?` placeholders | bind parameter values (`jdbc.params[*]`) |
| `mangateca.mail.send` | listener span | `type` (mail type enum) | recipient, subject, body |
| `mangateca.payment.gateway` | current span | `operation` = `charge` \| `find` \| `refund` | payment token, amounts, references |
| HTTP client (simulated webhook delivery) | delivery task | method, `uri` template, status | signature headers, body |
| Redis command | current span | command name | command arguments (keys and values) |
| Async event listener | the span that published the event (FR-024) | listener/observation name | event payload |
| `tasks.scheduled.execution` (`task <bean>.<method>`) | none (new trace) | `code.function` (class and method) | — |

- **Errors** (FR-027): the span status is `ERROR` and the attribute `exception.type` holds the fully
  qualified class name. The span carries no exception message and no stack trace.
- **Unhandled errors**: a `500` handled by the global `@RestControllerAdvice` also marks the HTTP server
  span as an error.
- **Paths that produce no spans** (FR-030): `/actuator/**`, `/v3/api-docs/**`, `/swagger-ui/**`. Spring
  Security filter spans are disabled everywhere.
- **Resource attributes**: `service.name=mangateca-api` and `service.instance.id=<HOSTNAME>`.

**Collector unavailable** (FR-031): spans are queued in a bounded buffer and exported in batches off the
request thread; when the buffer is full they are dropped. Clients see no error and no added latency.

## Log correlation (FR-025)

Every ECS log line emitted while a request, listener or scheduled task is running carries these fields:

| Field | Source | Notes |
|---|---|---|
| `requestId` | existing (feature 016) | Unchanged |
| `traceId` | Micrometer Tracing MDC `traceId` | 32-character hex trace ID, pinned by `TraceLogCorrelationIT` |
| `spanId` | Micrometer Tracing MDC `spanId` | 16-character hex span ID, pinned by `TraceLogCorrelationIT` |

**From a log line to its trace**: copy the trace ID, then open Grafana → Explore → Tempo → *TraceQL* and
search by trace ID (SC-009).

## New metrics (FR-013, FR-021)

Metrics stay per instance. Prometheus scrapes each instance separately, so the `instance` label tells them
apart.

| Metric | Type | Tags (finite, no PII) | Meaning |
|---|---|---|---|
| `mangateca.shared_store.available` | gauge | — | 1 when this instance sees Redis as available, otherwise 0 |
| `mangateca.shared_store.transitions` | counter | `state` = `down` \| `up` | Changes of availability, one per transition |
| `mangateca.shared_store.failures` | counter | `operation` = `cache_generation` \| `cache_invalidation` \| `rate_limit` | Redis commands that failed or were skipped while down |
| `mangateca.scheduler.skipped` | counter | `task` = lock name (6 values) | Scheduled runs skipped because another instance held the lock |
| `mangateca.mail.send` | timer (from the observation) | `type`, `error` | Duration of outgoing mail; existing `mangateca.mail.sent/failures` are unchanged |
| `mangateca.payment.gateway` | timer (from the observation) | `operation`, `error` | Duration of gateway calls |

**Changed behaviour**:
- `http.server.requests` is no longer recorded for `/actuator/**` or the API docs (FR-030).
- `mangateca.events.pending` and `mangateca.events.pending.oldest.age` report the same table-wide value on
  every instance, so aggregate them with `max()`, not `sum()`.

## Log lines (one per transition, WARN)

| Event | Message (stable) | Extra fields |
|---|---|---|
| Redis lost | `Almacén compartido no disponible: se degrada a base de datos y límite por instancia` | `exception.type` |
| Redis back | `Almacén compartido recuperado` | — |
