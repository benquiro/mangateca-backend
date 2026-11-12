# Data Model: Observability

**Feature**: `016-observability` | **Fecha**: 2026-11-11

Esta feature **no añade tablas, migraciones, entidades, estados ni motivos de dominio**. Los elementos
de abajo son valores en memoria, la configuración y las series de métricas. La única tabla que se lee
es `event_publication` (V1), propiedad de Spring Modulith.

---

## 1. Identificador de correlación (`requestId`)

| Campo | Tipo | Regla |
|---|---|---|
| valor | `String` | Recibido: `^[A-Za-z0-9._-]{1,64}$` (FR-002). Generado: UUID v4 en texto (36 caracteres) |

- **Origen**: cabecera `X-Request-Id` válida; si falta o es inválida, uno generado. Cada ejecución
  `@Scheduled` y cada tarea asíncrona sin id heredado reciben uno generado.
- **Transporte**: MDC `requestId`, atributo de petición `com.mangateca.api.requestId`, cabecera de
  respuesta `X-Request-Id` y propiedad `requestId` del *Problem Details*.
- **Ciclo de vida**: nace al entrar la petición o la ejecución y muere al terminar. Se copia a las
  tareas asíncronas que dispara. **No se persiste**.
- **Validación**: un valor recibido con cualquier carácter fuera del conjunto (espacios, `\r`, `\n`,
  controles, no ASCII) o con más de 64 caracteres se descarta sin error (FR-001, Edge Cases).

## 2. Campos de log añadidos (ECS)

| Campo JSON | Origen | Cuándo |
|---|---|---|
| `requestId` | MDC | Toda línea emitida durante una petición, una ejecución programada o una tarea asíncrona |
| `userId` | MDC | Peticiones con `JwtAuthenticationToken`; valor = `sub` (UUID). Nunca el correo |
| `http.method`, `http.route`, `http.status`, `duration_ms` | pares clave-valor SLF4J | Solo en la línea de acceso (logger `com.mangateca.api.access`), una por petición fuera de `/actuator/**` |
| `eventType`, `module`, `exceptionClass` | pares clave-valor SLF4J | Solo en la línea de error de un oyente fallido (logger del componente de R6) |

**Prohibido en cualquier línea** (FR-008, FR-009, FR-025, SC-006): query string, cuerpos, cabeceras
`Authorization` y `Cookie`, correos, contraseñas, tokens, contenido serializado de eventos y mensajes
de excepciones de oyentes.

## 3. Comprobaciones de salud

| Grupo | Ruta | Indicadores | Positivo | Negativo |
|---|---|---|---|---|
| (raíz) | `/actuator/health` | todos | 200 `UP` | 503 |
| liveness | `/actuator/health/liveness` | `livenessState` | 200 `UP` | 503 `DOWN` |
| readiness | `/actuator/health/readiness` | `readinessState`, `db` | 200 `UP` | 503 `OUT_OF_SERVICE` / `DOWN` |

Transiciones de readiness: `OUT_OF_SERVICE` (arrancando) → `UP` (tras `ApplicationReadyEvent` con la BD
disponible) ⇄ `DOWN` (BD sin respuesta / recuperada). Liveness no depende de la BD. Ningún grupo
incluye eventos pendientes (FR-015).

## 4. Información de build

| Clave | Fuente |
|---|---|
| `build.version`, `build.artifact`, `build.name`, `build.time`, `build.group` | `META-INF/build-info.properties` (goal `build-info`) |
| `git.branch`, `git.commit.id`, `git.commit.time` | `git.properties` (`git-commit-id-maven-plugin`, `mode: simple`) |

Desactivados: `env`, `java`, `os`, `process` (FR-016a).

## 5. Métricas

Todas las dimensiones tienen valores finitos y conocidos (FR-020). Nombres en notación Micrometer. En
Prometheus, `.` se convierte en `_` y los contadores llevan el sufijo `_total`.

### 5.1 Nuevas (código propio)

| Métrica | Tipo | Tags (valores) | Se incrementa / mide | Módulo |
|---|---|---|---|---|
| `mangateca.orders.placed` | counter | — | orden creada en el checkout (no se llama `created`: el cliente Prometheus elimina ese sufijo reservado y exportaría `mangateca_orders_total`) | order |
| `mangateca.payments` | counter | `outcome` (`approved`, `declined`) | resultado de la pasarela en `OrderPaymentService` | order |
| `mangateca.orders.cancelled` | counter | `reason` (`customer`, `expired`, `admin`) | cada llamada a `order.cancel(...)`, con el motivo que recibe; `expired` se asigna en cuatro servicios (research R12) | order |
| `mangateca.auth.login.failures` | counter | — | cada `InvalidCredentialsException` de `login` | identity |
| `mangateca.auth.lockouts` | counter | — | cuando un fallo deja la cuenta bloqueada temporalmente | identity |
| `mangateca.events.published` | counter | `type` (nombres simples de los 6 eventos actuales) | cada evento de dominio publicado | platform |
| `mangateca.events.completed` | counter | `type` | publicaciones completadas, refresco cada 30 s | platform |
| `mangateca.events.pending` | gauge | — | publicaciones con `completion_date IS NULL` | platform |
| `mangateca.events.pending.oldest.age` | gauge (s) | — | `now − min(publication_date)` de las pendientes; 0 si no hay | platform |

`reason` se deriva de `CancellationReason` (`CUSTOMER`, `EXPIRED`, `ADMIN`) en minúsculas. `type` se
deriva de la clase del evento, no de sus datos.

### 5.2 Nativas (sin código, solo exposición)

`http.server.requests` (tags `method`, `uri`, `status`, `outcome`, `exception`), `jvm.*`, `process.*`,
`system.cpu.*`, `hikaricp.connections.*`, `tasks.scheduled.execution`, `executor.*`.

## 6. Publicación de evento (existente, solo lectura y limpieza)

Tabla `event_publication` (V1). Columnas usadas: `event_type` (FQCN), `publication_date`,
`completion_date`.

| Estado derivado | Condición | Retención |
|---|---|---|
| pendiente | `completion_date IS NULL` | indefinida (FR-026a) |
| completada | `completion_date IS NOT NULL` | se borra cuando `completion_date < now − 7 d` |

Reprocesamiento: las pendientes se republican al arrancar (FR-026). Todo oyente MUST ser idempotente
(FR-026b).

## 7. Configuración nueva

| Propiedad | Por defecto | Variable de entorno | Notas |
|---|---|---|---|
| `mangateca.observability.metrics.username` | `metrics` | `MANGATECA_OBSERVABILITY_METRICS_USERNAME` | |
| `mangateca.observability.metrics.password` | *(vacío → métricas inaccesibles)* | `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` | Nunca versionada ni registrada; `toString()` la oculta |
| `mangateca.observability.events.retention` | `P7D` | | Antigüedad mínima de completadas a borrar |
| `mangateca.observability.events.scheduling.enabled` | `true` | | `false` en tests: métricas y limpieza se invocan a mano |
