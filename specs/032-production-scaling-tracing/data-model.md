# Data Model: Production Packaging, Horizontal Scaling and Distributed Tracing

**Feature**: `032-production-scaling-tracing` | **Date**: 2026-11-14

La feature no añade entidades, estados ni motivos de negocio. Añade estado de infraestructura en tres
sitios: una tabla de PostgreSQL, claves de Redis y datos de las trazas.

## 1. Bloqueo de tarea programada (PostgreSQL)

Migración `V21__scheduler_lock.sql`. La tabla es la que exige ShedLock y no guarda datos de negocio.

| Columna | Tipo | Restricción | Significado |
|---|---|---|---|
| `name` | `VARCHAR(64)` | `PRIMARY KEY` | Nombre del bloqueo (conjunto cerrado, ver abajo) |
| `lock_until` | `TIMESTAMP` | `NOT NULL` | Hasta cuándo está bloqueado como máximo (hora de la base de datos) |
| `locked_at` | `TIMESTAMP` | `NOT NULL` | Cuándo se tomó |
| `locked_by` | `VARCHAR(255)` | `NOT NULL` | Instancia que lo tomó (nombre de máquina; sin datos personales) |

- **Nombres válidos**: `order-expiration`, `payment-idempotency-cleanup`, `refresh-token-cleanup`,
  `abandoned-cart-cleanup`, `event-publication-cleanup` y `event-publication-resubmission`. Los plazos
  están en [research.md §R7](research.md).
- **Ciclo de vida**:
  1. **Libre** (no hay fila, o `lock_until` ya pasó).
  2. **Tomado**: `INSERT` o `UPDATE … WHERE lock_until <= now()`; solo gana una instancia.
  3. Al terminar, `lock_until` pasa a `max(now(), locked_at + lockAtLeastFor)`.
  4. Si la instancia muere, el bloqueo vence solo en `locked_at + lockAtMostFor`.
- **Invariantes**:
  - toda comparación de tiempo usa `now()` de la base de datos, nunca el reloj de la instancia;
  - `lockAtMostFor` de cada tarea es mayor que su duración normal (FR-016).
- **Compatibilidad**: tabla nueva, sin tocar tablas existentes. La versión anterior la ignora durante el
  despliegue escalonado.

## 2. Generación de caché (Redis)

| Clave | Tipo | Valor | Caducidad |
|---|---|---|---|
| `mangateca:cache:generation:catalog` | string (entero) | Generación vigente del catálogo | Ninguna |
| `mangateca:cache:generation:ratings` | string (entero) | Generación vigente de las calificaciones | Ninguna |

- **Creación**: perezosa y atómica (Lua). Si la clave falta, se crea con un valor sacado de
  `redis.call('TIME')` en microsegundos. Así nunca se reutiliza un valor anterior aunque Redis se reinicie
  sin persistencia.
- **Transición**: `INCR` tras el commit de un cambio que afecta a lecturas cacheadas. Los disparadores son
  los de hoy:
  - `ClassificationAdminService` y `ProductAdminService` → `catalog`;
  - `ReviewAuthorService` y `ReviewModerationService` → `ratings`.
- **Invariante**: el valor solo crece, y una lectura que empezó con la generación G guarda su resultado bajo
  G (FR-010, FR-011).

### Entrada de caché (local, Caffeine; sin cambios de forma)

Las entradas siguen siendo los records de vista actuales (`CatalogPage<ProductCard>`, `ProductDetails`,
`SeriesView`, `CatalogPage<NamedView>`, `ProductRating`), con clave `CacheKey(generation, request)`, TTL
`mangateca.cache.time-to-live` y los límites de tamaño actuales.

La entidad "Entrada de caché compartida" de la spec queda así:
- **Compartido**: la generación vigente.
- **Por instancia**: la vista inmutable asociada a esa generación.

Una entrada con una generación anterior es invisible para cualquier lectura posterior a la invalidación, en
cualquier instancia (FR-010). Al recuperar Redis tras una caída, cada instancia vacía sus entradas locales
antes de volver a usarlas (FR-014).

## 3. Contador de límite de peticiones (Redis)

| Clave | Tipo | Miembros | Caducidad |
|---|---|---|---|
| `mangateca:ratelimit:{quota}:{sha256Hex(clientKey)}` | sorted set | Una por petición atendida: miembro único (µs + sufijo aleatorio), puntuación = µs de `TIME` | `PEXPIRE` = ventana de la cuota, renovada en cada petición atendida |

- **`quota`**: `auth`, `general` o `password_recovery` (los valores de `Quota`, en minúsculas).
- **`clientKey`**: la clave actual de 020 (dirección remota, o `name` del JWT para `general`). Se hashea para
  no guardar direcciones ni nombres.
- **Invariantes** (FR-012):
  - `ZCARD` después de limpiar la ventana es ≤ límite de la cuota;
  - solo se añaden peticiones atendidas;
  - la limpieza y el alta son atómicas (un solo script).
- **`Retry-After`**: `ceil((score(miembro más viejo) + ventana − ahora) / 1 s)`, como mínimo 1.

## 4. Disponibilidad del almacén compartido (memoria de cada instancia)

| Campo | Tipo | Significado |
|---|---|---|
| `state` | `UP` \| `DOWN` | Estado observado por esta instancia |
| `retryAt` | `Instant` | Hasta cuándo, en `DOWN`, no se vuelve a probar Redis (último fallo + 5 s) |
| `pendingInvalidations` | conjunto de `catalog`/`ratings` | `INCR` que fallaron y se repiten al recuperar |

**Transiciones**:

| De | A | Cuándo | Qué hace |
|---|---|---|---|
| `UP` | `DOWN` | Falla un comando | WARN + `transitions{state=down}` + gauge 0 |
| `DOWN` | `UP` | Una prueba tras `retryAt` funciona | Vacía las cachés locales, ejecuta los `INCR` pendientes y deja WARN + `transitions{state=up}` + gauge 1 |

## 5. Traza y paso (exportados por OTLP; sin persistencia en la aplicación)

| Atributo | Origen | Prohibido |
|---|---|---|
| `traceId`, `spanId`, `parentSpanId` | SDK | — |
| nombre | `http.server.requests` → `GET /api/v1/products/{id}`; `query`; `mangateca.mail.send`; `mangateca.payment.gateway`; `tasks.scheduled.execution`; comandos Redis | Rutas concretas con identificadores |
| estado | `OK` / `ERROR` | Mensaje de la excepción |
| atributos | método, plantilla de ruta, estado HTTP, resultado, `exception.type`, `db.statement` sin valores (con `?`), `type` de correo, `operation` de pasarela | Parámetros de consulta, cuerpos, cadena de consulta, `Authorization`, cookies, tokens, contraseñas, correos, `http.url` |
| recurso | `service.name=mangateca-api`, `service.instance.id` | — |

Las reglas completas están en [contracts/observability.md](contracts/observability.md).

## Datos semilla

No hay escenarios nuevos: la feature no añade entidades, estados ni motivos (Assumptions de la spec). La
verificación que carga la semilla completa (`SeedDataIT`) MUST seguir pasando con Redis y ShedLock
presentes. La imagen no incluye `db/seed/`.
