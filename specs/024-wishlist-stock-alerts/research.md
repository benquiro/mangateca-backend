# Research: Wishlist & Back-in-Stock Alerts

**Feature**: 024-wishlist-stock-alerts | **Fecha**: 2026-11-13 | **Constitución**: v6.0.0

Cada decisión resuelve una incógnita del Technical Context de [plan.md](plan.md). Las rutas de
código son relativas a `src/main/java/com/mangateca/api/`.

## R1. Módulo nuevo `wishlist` y dirección de dependencias

- **Decision**: módulo vertical nuevo `wishlist` con `allowedDependencies = {"catalog",
  "inventory"}`. Contiene la lista de deseos y los avisos de reposición. Ningún módulo depende de
  `wishlist`.
- **Rationale**: lista y aviso cambian por la misma razón de negocio (el interés del cliente en un
  producto) y el aviso se genera a partir de la lista. Necesita leer estado, título, portada y
  precio del producto (`catalog.CatalogProducts.findSaleInfoById`), unidades disponibles
  (`inventory.InventoryStock.quantitiesOf`) y escuchar la reposición (evento público de
  `inventory`, R3). Hoy `inventory → catalog` y `catalog` no depende de nadie: sin ciclos.
- **Alternatives considered**:
  - Dentro de `cart`: el carrito tiene otras reglas (cantidades, stock reservado, 50 líneas) y la
    spec declara ambas cosas independientes.
  - Dos módulos (`wishlist` y `notification`): un segundo módulo para una sola tabla cuyo único
    productor es la lista; nada más genera avisos (VII).

## R2. Fachadas existentes reutilizadas

- **Decision**: sin fachadas nuevas en otros módulos. `CatalogProducts.findSaleInfoById(ids)`
  (id, título, portada, precio, estado; cualquier estado) y `InventoryStock.quantitiesOf(ids)` (0
  si no hay fila) cubren altas, lista y avisos. Disponible = `PUBLISHED` y unidades ≥ 1.
- **Rationale**: ambas ya leen por lote, en `readOnly` y sin exponer entidades.
- **Alternatives considered**: una fachada `catalog` que devuelva disponibilidad ya calculada:
  `catalog` no conoce el stock (`inventory → catalog`).

## R3. Disparador del aviso: evento `inventory.StockReplenished`

- **Decision**: `inventory` publica un evento público nuevo
  `StockReplenished(UUID productId, long stockVersion, Instant occurredAt)` cada vez que el stock
  de un producto pasa de 0 a ≥ 1, dentro de la transacción del cambio. Lo publican los dos únicos
  caminos que suben stock: `StockAdjustmentService.adjust` (ajuste del administrador) e
  `InventoryReservations.release` (cancelación o expiración de órdenes, también las del
  administrador). La reserva nunca lo publica. La condición vive en el dominio:
  `StockMovement.replenished()` = `delta > 0 && quantityAfter - delta == 0`. `stockVersion` es la
  versión del stock tras el cambio (la del movimiento).
- **Rationale**: FR-009 exige "por cualquier causa"; `StockAdjusted` solo cubre los ajustes
  manuales y lo consume `audit` con otro significado. El evento es un hecho de `inventory` sin
  conocimiento de listas ni de publicación: `inventory` sigue sin depender de nadie más.
  Ambos caminos ya serializan la fila de stock (versión optimista en `adjust`, `FOR UPDATE` en
  `release`), así que dos reposiciones simultáneas de un producto agotado producen un único paso
  de 0 a ≥ 1 (FR-011, edge case 2).
- **Alternatives considered**:
  - Ampliar `StockAdjusted` a las liberaciones: cambia un contrato que `audit` usa para registrar
    ajustes del administrador (exige `changedBy`).
  - Que `wishlist` consulte movimientos periódicamente: más carga, latencia y estado propio.
  - Un trigger de PostgreSQL: lógica de dominio fuera de Java y sin pruebas de dominio.

## R4. Generación asíncrona e idempotente (FR-011, FR-012, SC-002, SC-004)

- **Decision**: `wishlist.application.RestockAlertGenerator` escucha con
  `@ApplicationModuleListener` (asíncrono, tras el commit, transacción propia, registrado en la
  tabla de publicaciones de Spring Modulith ya configurada con `spring-modulith-starter-jdbc` y
  `republish-outstanding-events-on-restart: true`). Pasos:
  1. Lee el producto con `CatalogProducts.findSaleInfoById`; si no existe o no está `PUBLISHED`,
     termina sin avisos (FR-010).
  2. Una sola sentencia nativa por lotes:
     `INSERT INTO restock_alerts (id, customer_id, product_id, stock_version, created_at, read)
      SELECT gen_random_uuid(), w.customer_id, w.product_id, :version, :occurredAt, false
      FROM wishlist_items w WHERE w.product_id = :productId
      ON CONFLICT (customer_id, product_id, stock_version) DO NOTHING`.
- **Rationale**: el administrador no espera la generación: la transacción del ajuste solo añade la
  fila de publicación del evento (SC-004). Si el listener falla, el stock ya está confirmado y la
  publicación queda pendiente para reintentarse al reiniciar (FR-012). La clave única
  `(customer_id, product_id, stock_version)` hace idempotente la redelivery y garantiza un aviso
  por cliente y paso (FR-011); un paso nuevo tiene otra versión y genera un aviso nuevo (US3-4).
  Una sola sentencia con el índice `wishlist_items (product_id)` genera 10.000 avisos sin cargar
  entidades (SC-004). `created_at` = instante del cambio, no del procesamiento.
  `gen_random_uuid()` es nativa de PostgreSQL ≥ 13.
- **Estado de publicación "en el momento del cambio"**: se evalúa al procesar el evento, que
  ocurre milisegundos después del commit. Ni siquiera dentro de la transacción del stock la
  lectura del estado sería atómica con un cambio concurrente de publicación (filas distintas, sin
  bloqueo común). Riesgo aceptado: un evento reintentado tras un reinicio evalúa el estado de ese
  momento.
- **Alternatives considered**:
  - Listener síncrono en la transacción del stock: un fallo revertiría el ajuste (viola FR-012) y
    10.000 inserciones retrasarían la respuesta (SC-004).
  - `@TransactionalEventListener(AFTER_COMMIT)` síncrono: no revierte, pero sigue retrasando la
    respuesta y pierde el aviso si falla, sin reintento.
  - Incluir el estado de publicación en el evento: `release` tendría que leer `catalog` y el
    evento llevaría una regla de `wishlist`.

## R5. Rutas HTTP

- **Decision**:

  | Operación | Ruta | Respuesta |
  |-----------|------|-----------|
  | Mi lista (paginada) | `GET /api/v1/users/me/wishlist-items` | 200 página |
  | Añadir | `PUT /api/v1/users/me/wishlist-items/{productId}` | 204 (nuevo o existente) |
  | Quitar | `DELETE /api/v1/users/me/wishlist-items/{productId}` | 204 (estuviera o no) |
  | ¿Cuáles están en mi lista? | `GET /api/v1/users/me/wishlist-product-ids?productId=…&productId=…` | 200 `{productIds}` |
  | Mis avisos (paginados) | `GET /api/v1/users/me/restock-alerts` | 200 página |
  | Recuento de no leídos | `GET /api/v1/users/me/restock-alerts/unread-count` | 200 `{unreadCount}` |
  | Marcar uno como leído | `PUT /api/v1/users/me/restock-alerts/{alertId}/read-status` `{read: true}` | 204 |
  | Marcar todos como leídos | `PUT /api/v1/users/me/restock-alerts/read-status` `{read: true}` | 204 |

- **Rationale**: todo bajo `users/me` (convención de `users/me/addresses` y `users/me/reviews`):
  la identidad sale del token y lo ajeno responde 404. `PUT` sobre el elemento identificado por el
  producto es idempotente por definición (FR-003, FR-005), sin cuerpo y sin verbo. La pertenencia
  es una colección propia de identificadores (sustantivo plural), más ligera que la lista
  completa y sin paginación (como máximo 100 valores, FR-008). `unread-count` y `read-status`
  son sub-recursos singulares que representan una propiedad única, manipulada con `GET`/`PUT`
  como `PUT /admin/products/{id}/status` (Principio IV). `read` solo admite `true`: la spec no
  pide desmarcar (VII). Las rutas literales (`unread-count`, `read-status`) no chocan con
  `{alertId}`, que es UUID y no tiene `GET`.
- **Alternatives considered**:
  - `POST /wishlist-items` con `productId` en el cuerpo: no es idempotente por semántica HTTP y
    obliga a distinguir 201/200.
  - Filtro `productId` en la lista paginada: mezcla paginación con un conjunto de 100 IDs.
  - `unreadCount` dentro de la página de avisos: el frontend lo necesita en la cabecera de la
    tienda sin cargar la página.
  - Cabecera o query de 100 UUID: unos 3,8 KB de URL, dentro del límite de Tomcat (8 KB).

## R6. Seguridad

- **Decision**: sin cadenas nuevas. `/api/v1/users/**` ya exige `CUSTOMER` o `ADMIN`, y un
  anónimo recibe 401. `@PreAuthorize("hasRole('CUSTOMER')")` de clase en `WishlistService` y
  `RestockAlertService` → 403 al administrador (FR-001). El `customerId` sale del `sub` del JWT
  (`CurrentUser`); toda consulta y escritura filtra por él (FR-018, SC-006). Marcar un aviso
  ajeno o inexistente → 404 sin distinguirlos (FR-016). Ninguna respuesta incluye cuántos
  clientes desean un producto.
- **Alternatives considered**: una regla `hasRole('CUSTOMER')` específica en
  `SecurityConfiguration`: duplicaría el `@PreAuthorize` y tocaría la cadena compartida.

## R7. Errores

- **Decision**:
  - Producto inexistente o no `PUBLISHED` al añadir → 404 genérico (`about:blank`), como el
    carrito y las direcciones (FR-002).
  - Lista llena → 409 `urn:mangateca:problem:wishlist-full`, como `cart-full` (FR-004).
  - Aviso ajeno o inexistente → 404 genérico (FR-016).
  - `productId` vacío, más de 100 o UUID mal formado → 400 con `errors[productId]` (FR-008).
  - `read` ausente o `false` → 400 con `errors[read]`.
  Todo con `ErrorResponseException` y el `@RestControllerAdvice` existente, sin cambios.
- **Orden al añadir**: autenticación (401/403) → producto existe y publicado (404) → ya está en la
  lista (204, sin más comprobaciones; con la lista llena también, FR-003) → lista llena (409).

## R8. Concurrencia de la lista (FR-003, FR-004)

- **Decision**: `WishlistService.add` en una transacción: (1) `pg_advisory_xact_lock(key)` con
  `key` = los 64 bits altos del UUID del cliente, que serializa las altas del mismo cliente;
  (2) si ya está → éxito; (3) `count` del cliente ≥ 100 → 409; (4)
  `INSERT … ON CONFLICT (customer_id, product_id) DO NOTHING`. El bloqueo se libera con la
  transacción.
- **Rationale**: dos altas simultáneas de productos distintos con 99 elementos verían 99 cada una
  y dejarían 101 sin el bloqueo; el `count` no bloquea filas que aún no existen. La clave
  primaria cubre el duplicado. Una colisión de claves solo serializa a dos clientes, sin efecto
  sobre la corrección.
- **Alternatives considered**:
  - Tabla `wishlists` con una fila por cliente y `SELECT … FOR UPDATE`: una tabla y una entidad
    más solo para bloquear, y creación perezosa con su propia carrera.
  - `SERIALIZABLE`: reintentos ante fallos de serialización en toda la operación.
  - Ignorar la carrera: FR-004 dice "como máximo 100".
- Quitar: `DELETE … WHERE customer_id = ? AND product_id = ?` sin bloqueo; 0 filas = éxito.
- Marcar leído: `UPDATE … SET read = true WHERE id = ? AND customer_id = ?`; 0 filas → 404 (un
  aviso ya leído también actualiza 1 fila, así que repetir tiene éxito). Todos:
  `UPDATE … WHERE customer_id = ? AND NOT read`.

## R9. Lectura: orden, paginación y datos actuales (FR-006, FR-015, SC-005)

- **Decision**:
  - Lista: `added_at DESC, product_id DESC`; avisos: `created_at DESC, id DESC`. Paginación con
    `page`/`size` (20 por defecto, máximo 100), `PageParams`/`PageResponse` propios del módulo
    (convención vigente). Sin parámetro `sort`.
  - Cada página = 1 consulta de la página + 1 `count` + 1 `findSaleInfoById` + 1 `quantitiesOf`
    por los IDs de la página. Título, portada, precio y estado son siempre los actuales.
  - `price` solo si el producto está `PUBLISHED` (FR-006); nunca se exponen las unidades (FR-007).
  - Un producto ausente de `findSaleInfoById` (inalcanzable: solo se borran borradores, y un
    borrador no entra en la lista) se omite de la página y se registra un `warn` con su ID.
- **Rationale**: 4 consultas acotadas por página con índices por cliente; SC-005 se mide en
  `WishlistPerformanceIT` con 1.000.000 de filas en cada tabla.

## R10. Esquema e índices

- **Decision**: migración `V14__create_wishlists.sql`, sin claves foráneas a tablas de otros
  módulos (convención de `V13`):
  - `wishlist_items (customer_id, product_id, added_at)`, PK `(customer_id, product_id)`,
    índices `(customer_id, added_at DESC, product_id DESC)` y `(product_id)`.
  - `restock_alerts (id, customer_id, product_id, stock_version, created_at, read)`, PK `id`,
    única `(customer_id, product_id, stock_version)`, `CHECK (stock_version >= 1)`, índices
    `(customer_id, created_at DESC, id DESC)` y parcial `(customer_id) WHERE NOT read`.
- **Rationale**: la PK cubre unicidad y pertenencia (FR-008); `(product_id)` sirve a la
  generación; el parcial hace barato el recuento de no leídos.
- Mapeo: `WishlistItem` con `@EmbeddedId WishlistItemId` (record `@Embeddable`, recomendado por
  la guía de Hibernate 7 para identificadores compuestos); `RestockAlert` con `@Id UUID`.

## R11. Validación de entrada

- **Decision**: `WishlistProductIdsRequest(@NotNull @Size(min = 1, max = 100) List<UUID> productId)` (mensaje «debe tener entre 1 y 100 elementos», el del contrato) con
  `@Valid @ModelAttribute`; duplicados se cuentan tal como llegan y se eliminan al consultar.
  `ReadStatusRequest(@NotNull @AssertTrue Boolean read)` con `@Valid @RequestBody`.
  `productId` y `alertId` de ruta como `UUID` (mal formado → 400 del advice existente).

## R12. Transacciones e instantes

- **Decision**: `@Transactional` en `WishlistService` y `RestockAlertService` (escritura) y
  `readOnly = true` en sus consultas; el generador en su propia transacción (la del listener).
  `added_at` con el `Clock` inyectado; `created_at` del aviso = `StockReplenished.occurredAt`.

## R13. Datos semilla (CLAUDE.md, FR-019)

- **Decision**: versión `db/seed/V8__wishlists.sql`. Código de entidad `0012` para
  `restock_alert` (`5eed0000-0012-4000-8000-<n>`); `wishlist_items` no tiene `id`. Escenarios en
  [plan.md](plan.md#escenarios-semilla-claudemd-desde-la-feature-011). `seed.assert_invariants()`
  se reemplaza para comprobar además: dueño `CUSTOMER`, producto no `DRAFT`, como máximo 100 por
  cliente, y que cada aviso corresponde a un movimiento de stock real de 0 a ≥ 1 (misma versión,
  `quantity_after - delta = 0`, `delta > 0`) con su mismo instante. Sección «Lista de deseos y
  avisos» en `docs/seed-data.md`.

## R14. Auditoría, métricas y eventos

- **Decision**: sin registros en `audit` (la lista es del cliente, no una acción administrativa).
  `StockReplenished` aparece en `mangateca.events.published` con `type=StockReplenished` vía
  `DomainEventCounter`, sin cambios (conjunto finito, sin PII). Logs de la generación: ID de
  producto y número de avisos creados; nunca IDs de clientes.
