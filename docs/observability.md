# Observabilidad

Guía de la feature 016: cómo seguir una petición en los logs, qué comprueban las sondas de salud, qué
métricas existen y cómo se vigilan los eventos entre módulos. Decisiones de diseño:
[`specs/016-observability/research.md`](../specs/016-observability/research.md) y
[ADR-007](adr/ADR-007-observability.md).

## 1. Identificador de correlación (`X-Request-Id`)

- Cada respuesta lleva la cabecera `X-Request-Id`, también las de error de seguridad (401), de CORS (403)
  y las de `/actuator/**`.
- Si la petición trae `X-Request-Id` **y** cumple `[A-Za-z0-9._-]{1,64}`, se reutiliza tal cual. Si no
  (vacío, más de 64 caracteres, espacios, saltos de línea u otros símbolos), se descarta sin error y se
  genera un UUID v4. La unicidad de un valor enviado por el cliente es responsabilidad del cliente.
- Todo *Problem Details* (`application/problem+json`) incluye la propiedad `requestId` con el mismo valor.
- CORS: la cabecera se acepta en peticiones y se expone en respuestas (`Access-Control-Expose-Headers`).

**Seguir una petición**: tome el valor de `X-Request-Id` de la respuesta y filtre los logs (JSON ECS) por
el campo `requestId`:

```bash
./mvnw spring-boot:run | jq -c 'select(.requestId == "<valor>")'
```

Aparecen la línea de acceso, las líneas de los oyentes asíncronos que la petición disparó y, si la
petición falló, el error. Cada ejecución programada recibe su propio `requestId`.

## 2. Campos de log añadidos

| Campo | Cuándo |
|---|---|
| `requestId` | Toda línea emitida durante una petición, una ejecución programada o una tarea asíncrona |
| `traceId` | Identificador de traza OTel (32 hex) en peticiones, tareas programadas y oyentes asíncronos |
| `spanId` | Identificador de paso OTel (16 hex) activo al emitir la línea |
| `userId` | Peticiones autenticadas con JWT; es el `sub` (UUID), nunca el correo |
| `http.method`, `http.route`, `http.status`, `duration_ms` | Línea de acceso (logger `com.mangateca.api.access`), una por petición fuera de `/actuator/**`. `http.route` es la plantilla (`/api/v1/products/{id}`) o `UNKNOWN` si ninguna ruta coincide |
| `eventType`, `module`, `exceptionClass` | Línea ERROR de un oyente de eventos que falla |

Nunca se registran: query string, cuerpos, cabeceras `Authorization` o `Cookie`, correos, contraseñas,
tokens, contenido de eventos ni mensajes de excepciones de oyentes.

**De una línea de log a la traza (SC-009)**: copie el valor de `traceId` del JSON ECS y búsquelo en Grafana → **Explore** → **Tempo** (*TraceQL* / *Search by Trace ID*).

## 3. Sondas de salud

| Ruta | Comprueba | Respuesta |
|---|---|---|
| `/actuator/health/liveness` | Estado del proceso | 200 `UP` mientras viva; no depende de la BD |
| `/actuator/health/readiness` | Estado de disponibilidad y base de datos | 200 `UP`; 503 si la BD no responde. Se recupera sola al volver la BD |
| `/actuator/info` | Versión y commit | `build.version`, `git.commit.id`, `git.branch`, `git.commit.time` |

Con la base de datos caída o colgada, `readiness` pasa a 503 en pocos segundos: el pool espera 5 s por una
conexión y 2 s por su validación (`spring.datasource.hikari.*`). **Límite conocido**: no hay `socketTimeout`
para no cortar consultas ni migraciones largas, así que si la BD se cuelga con la conexión abierta justo
mientras la sonda usa una conexión recién validada, esa sonda puede tardar más; el orquestador debe darle a
`readiness` un timeout propio (p. ej. 5 s), que cuenta como fallo.

**Compromiso aceptado**: esos 5 s valen para toda la aplicación, no solo para la sonda (el valor por defecto
de Hikari es 30 s). Si el pool está agotado más de 5 s, una petición falla en lugar de esperar; y al arrancar
con la BD aún levantándose, la aplicación se rinde antes. Si un despliegue lo necesita, se puede subir con
`SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT` sin tocar el código. `DatasourceTimeoutConfigTests` comprueba
que `application.yaml` carga estos valores.

Son anónimas y no muestran detalles. Un orquestador usa `liveness` para decidir reinicios y `readiness`
para decidir si enviar tráfico. Las publicaciones de eventos pendientes **no** afectan a la salud.

## 4. Métricas (`/actuator/prometheus`)

El endpoint exige HTTP Basic con la credencial del recolector (Constitución V, v6.0.0). Fuera de `dev`,
la contraseña se aporta con la variable de entorno `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` y
**nunca se versiona**; el usuario por defecto es `metrics` (`mangateca.observability.metrics.username`).
En el perfil exclusivo `dev`, `application-dev.yaml` fija por defecto `mangateca-local` (listo para
Prometheus local sin pasos previos en la terminal de la app). Sin contraseña el endpoint se niega a
todos y el arranque deja un WARN que lo dice. Un JWT no autentica aquí y esta credencial no
autentica en `/api/v1/**`.

La contraseña **MUST** ser un secreto aleatorio de alta entropía (p. ej. `openssl rand -base64 32`): se
compara en tiempo constante con su SHA-256, sin el hash lento de las contraseñas de usuario, para que cada
*scrape* sea barato; la resistencia a la adivinación la da su longitud. Si el endpoint queda expuesto
fuera de la red interna, conviene limitarlo también por red.

```bash
curl -u "metrics:$MANGATECA_OBSERVABILITY_METRICS_PASSWORD" http://localhost:8080/actuator/prometheus
```

| Serie (Prometheus) | Tags | Significado |
|---|---|---|
| `http_server_requests_seconds_*` | `method`, `uri` (plantilla), `status`, `outcome` | Peticiones HTTP; las rutas sin coincidencia colapsan en una sola serie |
| `jvm_*`, `process_*`, `hikaricp_*` | — | JVM, proceso y pool de conexiones |
| `mangateca_orders_placed_total` | — | Órdenes creadas desde un carrito |
| `mangateca_payments_total` | `outcome` = `approved`/`declined` | Intentos de pago |
| `mangateca_orders_cancelled_total` | `reason` = `customer`/`expired`/`admin` | Órdenes canceladas |
| `mangateca_auth_login_failures_total` | — | Inicios de sesión fallidos |
| `mangateca_auth_lockouts_total` | — | Cuentas bloqueadas por intentos fallidos |
| `mangateca_rate_limit_rejections_total` | `quota` = `auth`/`general` | Peticiones rechazadas con 429 por el límite de peticiones ([`security.md`](security.md)) |
| `mangateca_events_published_total` | `type` (nombre simple) | Eventos de dominio publicados |
| `mangateca_events_completed_total` | `type` | Publicaciones completadas desde el arranque |
| `mangateca_events_pending` | — | Publicaciones sin completar |
| `mangateca_events_pending_oldest_age_seconds` | — | Antigüedad de la más vieja pendiente |
| `mangateca_identity_refresh_tokens_cleaned_total` | — | Tokens de renovación expirados eliminados por limpieza programada |
| `mangateca_cart_abandoned_carts_cleaned_total` | — | Carritos inactivos eliminados por limpieza programada |
| `mangateca_shared_store_available` | — | `1` si la instancia ve Redis disponible; `0` si está degradada a memoria/BD |
| `mangateca_shared_store_transitions_total` | `state` = `down`/`up` | Transiciones de disponibilidad del almacén compartido |
| `mangateca_shared_store_failures_total` | `operation` = `cache_generation`/`cache_invalidation`/`rate_limit` | Fallos de acceso a Redis por operación |
| `mangateca_scheduler_skipped_total` | `task` | Ejecuciones programadas omitidas porque otra instancia obtuvo el bloqueo ShedLock |

> **Agregación multi-instancia**: las métricas siguen siendo por instancia (etiqueta `instance` en Prometheus). Para `mangateca_events_pending` y `mangateca_events_pending_oldest_age_seconds` (que leen de la tabla compartida `event_publication`) **use `max()` y nunca `sum()`** en consultas o alertas: `sum()` multiplicaría el total real por el número de instancias.
>
> **Nota sobre `http_server_requests_seconds_*`**: la exclusión de trazas en `/actuator/**`, `/v3/api-docs/**` y `/swagger-ui/**` aplica a nivel de `ObservationPredicate`, por lo que tampoco se registran métricas `http_server_requests_seconds_*` para esas rutas operativas.
>
> **De un pico de métrica a la traza**: Prometheus recolecta exemplars OpenMetrics (`trace_id`, `--enable-feature=exemplar-storage`) en histogramas con traza muestreada; en los paneles de latencia de Grafana, haga clic en el exemplar para saltar directamente a la traza en Tempo.

Los tags salen solo de enumeraciones y plantillas de ruta: nunca correos, ids ni datos personales.

Los contadores de órdenes, pagos y eventos publicados suben solo cuando su transacción se confirma: una
operación revertida no cuenta. `mangateca_events_completed_total` y `mangateca_events_published_total`
empiezan en 0 en cada arranque y no suman el histórico de la tabla.

> El contador de órdenes se llama `placed` y no `created`: el cliente Prometheus elimina el sufijo
> reservado `_created` y la serie se exportaría como `mangateca_orders_total`.

El límite de peticiones también escribe un log `INFO` en el logger `com.mangateca.api.ratelimit` («Cuota de
peticiones agotada», con `rate_limit.quota` y `url.path`), una sola vez por transición de atendido a rechazado y
sin dirección, cuenta ni token. Detalle en [`security.md`](security.md).

### Caché del catálogo

Spring Boot publica las estadísticas de cada caché (feature 025). Las etiquetas salen solo del nombre de la
caché y del gestor, y de `result`: nunca ids de producto, textos de búsqueda ni datos de usuarios.

| Serie (Prometheus) | Tags | Significado |
|---|---|---|
| `cache_gets_total` | `cache`, `cache_manager`, `name`, `result` = `hit`/`miss` | Lecturas servidas desde la caché / desde la base |
| `cache_puts_total` | `cache`, `cache_manager`, `name` | Entradas guardadas |
| `cache_evictions_total` | `cache`, `cache_manager`, `name` | Descartes por tamaño o caducidad |
| `cache_size` | `cache`, `cache_manager`, `name` | Entradas actuales (aproximado) |

Valores de `cache`: `catalog.product-pages`, `catalog.product-details`, `catalog.series-volumes`,
`catalog.series-details`, `catalog.classification-pages` y `review.product-ratings`.

**Tasa de acierto** = `sum(cache_gets_total{result="hit"}) / sum(cache_gets_total)`, por caché o agregada. Una
lectura de detalle o de listado consulta las cachés del catálogo y la de calificaciones. Nota: tras un cambio del
administrador la caché del catálogo se invalida completa (frescura inmediata), así que la tasa baja y se recupera.

Con `spring.cache.type=none` estas series no existen. Detalle de la caché, de la prueba de carga y de la tasa de
acierto medida: [`performance.md`](performance.md).

## 5. Eventos entre módulos

- **Pendientes**: `mangateca_events_pending` y `…_oldest_age_seconds` se refrescan cada 30 s (los
  *scrapes* no consultan la BD). Una publicación pendiente indica que un oyente falló.
- **Fallo de un oyente**: una única línea ERROR con `eventType`, `module`, `exceptionClass` y el
  `requestId` de origen, sin contenido del evento ni mensaje de la excepción (con `DEBUG` se añade la traza).
  Cualquier otro método `@Async` que falle deja una línea ERROR «Fallo en la tarea asíncrona» con `task`
  (clase y método) en lugar de `eventType`, con la misma política.
- **Reenvío periódico entre instancias (antes: al reiniciar)**: `spring.modulith.events.republish-outstanding-events-on-restart` está en `false`. En su lugar, `EventPublicationResubmissionJob` (bloqueado con ShedLock `event-publication-resubmission`) revisa periódicamente las publicaciones pendientes/vencidas e intenta reenviarlas hasta `mangateca.observability.events.resubmission.max-attempts` (`MANGATECA_EVENTS_RESUBMISSION_MAX_ATTEMPTS`, `5` por defecto), evitando que dos instancias reenvíen la misma publicación a la vez. Una publicación reprocesada recibe un `requestId` nuevo y hereda un contexto válido.
  **Antes del primer despliegue** o tras una caída prolongada, las pendientes viejas se revisan en
  `event_publication`; cada oyente sigue siendo idempotente para no duplicar efectos ante reintentos.
- **Limpieza**: cada día a las 03:15 se borran las publicaciones **completadas** con más de 7 días
  (`mangateca.observability.events.retention`, `P7D` por defecto). Las pendientes nunca se borran.
- **Limpieza de tokens y carritos**: `RefreshTokenCleanupJob` (`0 30 3 * * *`) y `AbandonedCartCleanupJob`
  (`0 45 3 * * *`) emiten una línea `INFO` estructurada con `requestId`, conteo de registros
  eliminados y retención aplicada, sin `userId`, `customerId`, correos ni tokens.

### Regla para oyentes futuros

Todo método `@ApplicationModuleListener` **MUST** ser idempotente (la misma publicación puede procesarse
dos veces, p. ej. al reiniciar) y **MUST NOT** registrar el contenido del evento ni el mensaje de las
excepciones.

## 6. Configuración

| Propiedad | Por defecto | Uso |
|---|---|---|
| `mangateca.observability.metrics.username` | `metrics` | Usuario del recolector |
| `mangateca.observability.metrics.password` | (sin valor; `mangateca-local` en `dev`) | Contraseña del recolector (`MANGATECA_OBSERVABILITY_METRICS_PASSWORD`) |
| `mangateca.observability.events.retention` | `P7D` | Retención de publicaciones completadas |
| `mangateca.observability.events.scheduling.enabled` | `true` | Activa las tareas programadas de observabilidad (los tests la desactivan) |
| `mangateca.identity.refresh-tokens.cleanup-enabled` | `true` (`false` en `test`) | Activa la limpieza diaria de `refresh_tokens` |
| `mangateca.identity.refresh-tokens.retention` | `P7D` | Retención tras `expires_at` de `refresh_tokens` (estrictamente positiva) |
| `mangateca.identity.refresh-tokens.cleanup-cron` | `0 30 3 * * *` | Expresión cron de limpieza de `refresh_tokens` |
| `mangateca.cart.cleanup.enabled` | `true` (`false` en `test`) | Activa la limpieza diaria de carritos inactivos |
| `mangateca.cart.cleanup.retention` | `P30D` | Retención tras `updated_at` de `carts` (estrictamente positiva) |
| `mangateca.cart.cleanup.cron` | `0 45 3 * * *` | Expresión cron de limpieza de `carts` |

## 7. Trazas distribuidas (OpenTelemetry)

Exportación OTLP/HTTP únicamente de **trazas** (`OTEL_EXPORTER_OTLP_ENDPOINT`, al que Boot añade `/v1/traces`; sin endpoint configurado no se crea exportador y las métricas/logs por OTLP permanecen desactivados). Atributos de recurso: `service.name=mangateca-api` y `service.instance.id=${HOSTNAME:local}`.

| Propiedad / Variable | Defecto | Efecto |
|---|---|---|
| `management.tracing.sampling.probability` / `MANGATECA_TRACING_SAMPLING_PROBABILITY` | `0.1` (`1.0` en `dev`; `0.0` en `test` salvo las ITs de trazas) | Probabilidad de muestreo en raíz (los hijos y `@Async` heredan la decisión) |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | (vacío) | Endpoint base OTLP/HTTP (p. ej. `http://tempo:4318`) |
| `management.observations.enable.spring.security` | `false` | Desactiva pasos de filtros de Spring Security |

- **Pasos emitidos**: raíz HTTP (`<METHOD> <plantilla>` sin `http.url`), consultas JDBC (`datasource-micrometer` con `jdbc.includes: QUERY`, sin `jdbc.params[*]`), comandos Redis/Lettuce sin argumentos, pasarela de pago (`mangateca.payment.gateway{operation=charge|find|refund}`), correo (`mangateca.mail.send{type}`) y tareas programadas (`<clase>.<método>` / `tasks.scheduled.execution`). Los oyentes `@ApplicationModuleListener` y tareas `@Async` continúan el mismo `traceId` mediante `CompositeTaskDecorator` (`ContextPropagatingTaskDecorator` + `CorrelationTaskDecorator`).
- **Propagación y resiliencia**: respeta cabecera W3C `traceparent` entrante. Si el recolector no responde o la cola se llena, los lotes se descartan en segundo plano sin devolver error al cliente.
- **Higiene y errores**: excluidos `/actuator/**`, `/v3/api-docs/**` y `/swagger-ui/**`. Nunca se exportan `http.url`, query strings, `jdbc.params[*]`, argumentos Redis, cuerpos, tokens, contraseñas, correos, mensajes de excepción ni pilas (`stacktrace`). En un error `500` gestionado por `GlobalExceptionHandler` (`RedactingTracingAutoConfiguration`), el paso pasa a `ERROR` con solo `exception.type`.

## 8. Paneles y trazas locales (Prometheus, Tempo y Grafana, solo desarrollo)

`compose.yaml` incluye Prometheus, Tempo (`grafana/tempo:2.7.2`, OTLP HTTP `4318`) y Grafana en el perfil `observability`. Spring Boot no los arranca con la aplicación; se levantan aparte y no hace falta instalar nada salvo Docker.

```bash
# Una sola vez, en ~/.zshrc o en cada terminal: aplicación y Prometheus deben ver el mismo valor
export MANGATECA_OBSERVABILITY_METRICS_PASSWORD='mangateca-local'
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev     # terminal 1
docker compose --profile observability up -d              # terminal 2
```

En local basta cualquier valor no vacío. No generes uno aleatorio por terminal (`openssl rand` en cada una):
serían dos contraseñas distintas y Prometheus recibiría 401. Fuera de tu máquina usa un secreto largo y
aleatorio (§4).

| Herramienta | URL | Qué hace |
|---|---|---|
| Prometheus | <http://localhost:9090> | Lee `/actuator/prometheus` en OpenMetrics cada 15 s con `--enable-feature=exemplar-storage` |
| Tempo | <http://localhost:3200> (OTLP HTTP `4318`) | Recibe y almacena las trazas OTLP locales |
| Grafana | <http://localhost:3000> | Panel **Mangateca API** y **Explore → Tempo**, con salto desde exemplars a trazas |

- La contraseña llega a Prometheus como *secret* de Compose desde la variable de entorno y nunca se escribe
  en el repositorio. Si cambia, reinicia Prometheus: `docker compose --profile observability restart prometheus`.
- El estado del *scrape* se ve en <http://localhost:9090/targets>: `DOWN` con 401 indica una contraseña
  distinta a la de la aplicación; `DOWN` con *connection refused*, que la aplicación no está arrancada.
- Los paneles de eventos publicados y completados aparecen vacíos hasta el primer evento de dominio:
  esas series se crean con el primer evento de cada tipo.
- Configuración: `observability/prometheus/prometheus.yml`, `observability/tempo/tempo.yaml`, `observability/grafana/provisioning/` y el
  panel `observability/grafana/dashboards/mangateca.json`. Los cambios hechos en la interfaz de Grafana se
  pierden al borrar el volumen; para conservarlos, exporta el JSON y reemplaza ese archivo.
- Parar: `docker compose --profile observability stop prometheus tempo grafana`. Borrar también los datos:
  `docker compose --profile observability down -v`. Ojo: `down` elimina también el contenedor de Postgres,
  que no tiene volumen, así que la base local se recrea desde las migraciones y la semilla.
