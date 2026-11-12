# Research: Admin Audit Log

**Feature**: `019-admin-audit-log` | **Fecha**: 2026-11-12 | **Constitución**: v6.0.0

Estado del código verificado el 2026-11-12 (rutas relativas a `src/main/java/com/mangateca/api/`):

- `catalog/application/ProductAdminService` crea (`create`, `:84`) y reemplaza (`replace`, `:99`)
  productos sin recibir el actor; solo publica `ProductCreated(productId, occurredAt)`.
- `inventory/application/StockAdjustmentService.adjust` (`:61`) ya recibe `AdminRef(id, email)` y
  guarda el movimiento con `quantityAfter`; no publica eventos.
- `order/application/AdminOrderService.changeStatus` (`:91`) ya recibe `AdminActor(id, email)`; el
  reembolso se crea en `Order.cancelByAdmin` con la referencia de la pasarela; el módulo no publica
  eventos y su `OrderStatus` no es público.
- `identity` publica `UserStatusChanged` y `UserRoleChanged` (con `changedBy` y sin correo) solo
  cuando el cambio es efectivo.
- Los únicos oyentes de producción son `StockLevelInitializer` (`@ApplicationModuleListener`, tras el
  commit) y `DomainEventCounter` (`@EventListener` síncrono sobre `Object`).
- Migraciones `V1`–`V10`; semilla en `db/seed/V1`–`V5` con historial propio.

## R1. Módulo nuevo `audit`

- **Decision**: crear el módulo vertical `com.mangateca.api.audit` con
  `@ApplicationModule(allowedDependencies = {"catalog", "inventory", "order", "identity"})`. Ningún
  otro módulo depende de `audit`.
- **Rationale**: la auditoría es transversal y tiene su propia razón de cambio (consulta, retención,
  formato). Ponerla dentro de un módulo existente obligaría a ese módulo a conocer los eventos de los
  otros tres (dependencias cíclicas con `order → catalog/inventory`).
- **Alternatives considered**: tabla de auditoría por módulo (contradice la vista transversal de
  US3); auditoría en `platform` (`platform` es infraestructura y no debe depender de módulos de
  dominio).

## R2. Captura: eventos de dominio con oyente síncrono en la misma transacción (FR-007)

- **Decision**: cada módulo publica un evento público con el valor anterior y el nuevo por
  `ApplicationEventPublisher` dentro de su transacción, después de aplicar el cambio. `audit` los
  consume con `@EventListener` **síncrono** (no `@ApplicationModuleListener` ni
  `@TransactionalEventListener`) y el método del oyente usa
  `@Transactional(propagation = MANDATORY)`: inserta la entrada en la transacción del cambio y, si no
  hay transacción, falla.
- **Rationale**: un oyente síncrono se ejecuta dentro de `publishEvent`, en la transacción del
  publicador. Si la inserción falla, la excepción se propaga al servicio y la transacción completa
  hace rollback (US4-2). Si el commit del cambio falla (p. ej. `@Version` en el flush), la entrada se
  revierte con él (FR-006, caso de concurrencia). El registro de publicaciones de Spring Modulith
  solo intercepta oyentes transaccionales, así que no interviene; `EventListenerFailureLogger` solo
  aplica a métodos `@Async`. Las dependencias van de `audit` a los productores, como exige el
  Principio I.
- **Alternatives considered**:
  - `@ApplicationModuleListener` (tras el commit, asíncrono): un fallo deja el cambio aplicado sin
    entrada; viola FR-007.
  - Fachada `AdminAuditLog.record(...)` llamada por cada servicio: invierte la dependencia (4 módulos
    dependen de `audit`) y cada servicio formatea valores de auditoría.
  - Disparadores de base de datos: no conocen al administrador autor ni el motivo; lógica fuera del
    dominio.
  - Hibernate Envers: dependencia nueva, auditoría por entidad (no transversal) y no distingue cambio
    administrativo de cambio del sistema (FR-008).

## R3. Eventos nuevos y cambiados

Todos son `record` públicos en el paquete raíz de su módulo, con constructor compacto que rechaza
nulos obligatorios y cambios sin efecto (`previous` igual a `current`):

| Evento | Módulo | Campos | Se publica en |
|--------|--------|--------|---------------|
| `ProductPriceChanged` (nuevo) | catalog | `productId`, `@Nullable BigDecimal previousPrice`, `BigDecimal newPrice`, `String currency`, `UUID changedBy`, `String changedByEmail`, `Instant occurredAt` | `create` (anterior nulo) y `replace` si el precio cambia |
| `StockAdjusted` (nuevo) | inventory | `productId`, `int previousQuantity`, `int newQuantity`, `String reason`, `@Nullable String note`, `changedBy`, `changedByEmail`, `occurredAt` | `adjust` tras guardar el movimiento |
| `OrderStatusChangedByAdmin` (nuevo) | order | `orderId`, `String previousStatus`, `String newStatus`, `@Nullable String note`, `@Nullable String refundReference`, `changedBy`, `changedByEmail`, `occurredAt` | `advance` y `cancel` tras la transición |
| `UserRoleChanged` (cambia) | identity | + `String changedByEmail` | sin cambios |
| `UserStatusChanged` (cambia) | identity | + `String changedByEmail` | sin cambios |

- **Decision**: el estado de orden y el motivo de stock viajan como `String` (nombre del enum).
  `OrderStatus` y `AdjustmentReason` son internos de sus módulos y la auditoría solo los guarda como
  texto (supuesto «valores como texto legible»).
- **Rationale**: exponer los enums internos solo para un oyente amplía la API pública sin necesidad.
  `ProductCreated` no cambia: su único oyente (`StockLevelInitializer`) no necesita el precio.
- **Alternatives considered**: hacer públicos `OrderStatus`/`AdjustmentReason` (más superficie
  pública); un único evento genérico `AdminChange` en `platform` (`platform` pasaría a definir el
  vocabulario de dominio y el tipado por hecho se pierde).

## R4. Identidad del autor (FR-003, Principio V)

- **Decision**: el autor sale siempre del JWT: `sub` y el claim `email`, ya emitido por
  `AccessTokenIssuer`. `inventory` (`AdminRef`) y `order` (`AdminActor`) ya lo hacen. `catalog`
  añade un `record ProductAdmin(UUID id, String email)` construido en `AdminProductController` y lo
  pasa a `create`/`replace`; `identity` amplía su `CurrentUser` para leer también el correo.
- **Rationale**: identidad del token, nunca de la petición; el correo queda congelado en la entrada
  (supuesto de la spec). Sin claim `email` la petición se rechaza como en inventario.
- **Alternatives considered**: que `audit` busque el correo del autor por id en `identity` (necesita
  una fachada nueva y una consulta más por cambio).

## R5. Cambios sin efecto e intentos rechazados (FR-005, FR-006)

- **Decision**: cada servicio publica el evento solo tras aplicar un cambio efectivo:
  - `replace` compara el precio anterior con el nuevo (`Money.equals`) antes de publicar.
  - `identity` ya publica solo con cambio efectivo.
  - `AdminOrderService` publica tras la transición; con `OrderStatusConflictException`
    (`noRollbackFor`) no se publica nada porque la excepción se lanza antes.
  - El constructor compacto de cada evento rechaza `previous == current` como red de seguridad.
- **Rationale**: un rechazo por validación, versión o transición lanza antes de publicar; un rechazo
  en el flush revierte también la entrada (R2).

## R6. Cambios del sistema no auditados (FR-008)

- **Decision**: no se publican eventos de auditoría desde `InventoryReservations` (reserva y
  liberación), `OrderCancellationService` (cliente y expiración) ni desde el pago. La liberación de
  stock de una cancelación administrativa no publica `StockAdjusted`: ese evento sale solo de
  `StockAdjustmentService.adjust`.

## R7. Persistencia e inmutabilidad (FR-009)

- **Decision**: tabla `admin_audit_entries` (V11). Entidad `AdminAuditEntry` con
  `@org.hibernate.annotations.Immutable`, sin setters, que implementa `Persistable<UUID>` como
  `StockMovement` (el id lo asigna la aplicación; sin `isNew()` Spring Data haría `merge`); repositorio `extends Repository<…>` que
  declara solo `save`, `findAll(Specification, Pageable)` y nada de `delete*`. No hay endpoint de
  escritura.
- **Rationale**: la aplicación no ofrece ninguna operación de modificación ni borrado. Un trigger de
  base de datos que bloquee `UPDATE`/`DELETE` iría más allá de lo que pide FR-009 («desde la
  aplicación»).
- **Verificación pendiente en implementación**: que Spring Data enlaza
  `findAll(Specification, Pageable)` declarado selectivamente en un `Repository` a la implementación
  de `SimpleJpaRepository`. Si no lo hace, se extiende `JpaSpecificationExecutor` y se documenta que
  su `delete(Specification)` no se usa.
- **Alternatives considered**: `JpaRepository` (expone `delete*` y `save` sobre entradas
  existentes).

## R8. Formato de valores (supuesto «texto legible»)

| Tipo | `previous_value` / `new_value` | Contexto |
|------|--------------------------------|----------|
| `PRODUCT_PRICE` | `12990 CLP`; anterior nulo al crear | — |
| `STOCK_ADJUSTMENT` | cantidad antes y después (`10`, `8`) | `reason` (`RESTOCK`/`CORRECTION`/`LOSS`), `note` |
| `ORDER_STATUS` | `PAID`, `SHIPPED`… | `note`, `refund_reference` |
| `ACCOUNT_ROLE` | `CUSTOMER`, `ADMIN` | — |
| `ACCOUNT_STATUS` | `ENABLED`, `BLOCKED` | — |

El formateo vive en `audit` (un `switch` por evento en el oyente), no en los productores.

## R9. API de consulta (FR-010–FR-015)

- **Decision**: `GET /api/v1/admin/audit-entries` con filtros opcionales y combinables `changeType`,
  `actorId`, `resourceType`, `resourceId`, `from`, `to` (ISO-8601 con zona; `from` inclusivo, `to`
  exclusivo) y `page`/`size` (por defecto 20, máximo 100, `size > 100` → 400, igual que los
  `PageParams` de los módulos). Orden fijo `occurredAt desc, id desc`.
  - `resourceType` y `resourceId` van juntos (FR-013: «recurso afectado (tipo e identificador)»); solo
    uno de los dos → 400 `invalid-audit-filter`. Filtrar por tipo de recurso solo no se pidió
    (Principio VII) y `changeType` ya acota por tipo.
  - `from >= to` → 400 `invalid-audit-filter` (FR-014; un rango vacío no tiene sentido).
  - Filtros sin coincidencias → página vacía (FR-015).
- **Rationale**: colección en plural bajo `/admin/`; sin verbos; la paginación sigue la convención
  existente (`PageResponse<T>(content, page)`), copiada en el módulo como hacen los demás.
- **Alternatives considered**: `/api/v1/admin/audit` (no es un sustantivo plural); recortar `size`
  como en 010 (allí lo exigía la spec; aquí no).

## R10. Rendimiento (SC-003)

- **Decision**: índices `(occurred_at desc, id desc)`, `(resource_type, resource_id, occurred_at desc)`,
  `(actor_id, occurred_at desc)` y `(change_type, occurred_at desc)`. Consulta = 1 `select` + 1
  `count` con `Specification`.
- **Rationale**: con 100.000 filas, cada filtro usa un índice que ya entrega el orden pedido; el
  `count` sobre 100.000 filas es del orden de milisegundos en PostgreSQL. Se verifica con un IT que
  inserta 100.000 filas por `generate_series` y mide la página filtrada.

## R11. Seguridad (FR-010, FR-011)

- **Decision**: `/api/v1/admin/**` ya exige `ADMIN` en la cadena; el servicio de consulta añade
  `@PreAuthorize("hasRole('ADMIN')")`. Las entradas solo guardan identificadores de recursos y el id y
  correo del administrador autor; las notas son las que el administrador ya escribe en stock y
  órdenes. Los logs no registran contenido de entradas.

## R12. Datos semilla (FR-016)

- **Decision**: nueva versión `db/seed/V6__admin_audit.sql` que inserta entradas coherentes con la
  semilla existente: los ajustes de stock y las transiciones administrativas de órdenes de `V4`
  (autor `operaciones@mangateca.com`), el precio inicial de algunos productos de `V2`, y al menos un
  cambio de rol y un bloqueo/desbloqueo de cuentas de `V3`, de más de un administrador y repartidas en
  varios días. Se amplía `seed.assert_invariants()` solo si la nueva tabla tiene invariantes
  verificables (autor `ADMIN` existente, recurso existente salvo producto borrado); se actualizan
  `docs/seed-data.md` (sección «Auditoría») y `SeedDataIT`.
