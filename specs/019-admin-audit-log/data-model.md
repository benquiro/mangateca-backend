# Data Model: Admin Audit Log

**Feature**: `019-admin-audit-log` | **Fecha**: 2026-11-12

## Tabla `admin_audit_entries` (migración `V11__admin_audit_log.sql`)

| Columna | Tipo | Nulo | Regla |
|---------|------|------|-------|
| `id` | `uuid` | no | PK |
| `change_type` | `varchar(20)` | no | `CHECK IN ('PRODUCT_PRICE','STOCK_ADJUSTMENT','ORDER_STATUS','ACCOUNT_ROLE','ACCOUNT_STATUS')` |
| `actor_id` | `uuid` | no | id del administrador (sin FK: la entrada sobrevive a la cuenta) |
| `actor_email` | `varchar(254)` | no | correo congelado en el momento del cambio |
| `resource_type` | `varchar(10)` | no | `CHECK IN ('PRODUCT','ORDER','ACCOUNT')` |
| `resource_id` | `uuid` | no | sin FK (producto borrado sigue consultable) |
| `previous_value` | `varchar(64)` | sí | nulo solo en `PRODUCT_PRICE` (creación) |
| `new_value` | `varchar(64)` | no | distinto de `previous_value` |
| `reason` | `varchar(10)` | sí | solo `STOCK_ADJUSTMENT` |
| `note` | `varchar(500)` | sí | solo `STOCK_ADJUSTMENT` y `ORDER_STATUS` |
| `refund_reference` | `varchar(64)` | sí | solo `ORDER_STATUS` |
| `occurred_at` | `timestamptz` | no | instante del cambio (del evento) |

Restricciones de tabla:

- `CHECK (previous_value IS DISTINCT FROM new_value)`.
- `CHECK (previous_value IS NOT NULL OR change_type = 'PRODUCT_PRICE')`.
- Coherencia tipo de cambio ↔ recurso (FR-003a): `PRODUCT_PRICE`/`STOCK_ADJUSTMENT` → `PRODUCT`;
  `ORDER_STATUS` → `ORDER`; `ACCOUNT_ROLE`/`ACCOUNT_STATUS` → `ACCOUNT`.

Índices: `(occurred_at DESC, id DESC)`, `(resource_type, resource_id, occurred_at DESC)`,
`(actor_id, occurred_at DESC)`, `(change_type, occurred_at DESC)`.

## Dominio (`audit.domain`)

- **`AuditChangeType`** (enum): `PRODUCT_PRICE`, `STOCK_ADJUSTMENT`, `ORDER_STATUS`, `ACCOUNT_ROLE`,
  `ACCOUNT_STATUS`; cada valor conoce su `AuditResourceType`.
- **`AuditResourceType`** (enum): `PRODUCT`, `ORDER`, `ACCOUNT`.
- **`AdminAuditEntry`** (entidad JPA `@Immutable`, `Persistable<UUID>`, sin setters): fábrica estática
  `record(type, actor, resourceId, previous, current, context, occurredAt)` que valida las reglas de
  la tabla (tipo ↔ recurso, anterior ≠ nuevo, anterior nulo solo en precio, contexto permitido por
  tipo). Un objeto inválido no puede existir (Principio II).
- **`AuditActor`** (`record(UUID id, String email)`), **`AuditContext`**
  (`record(@Nullable String reason, @Nullable String note, @Nullable String refundReference)`).
- **`AdminAuditEntryRepository`** (`Repository<AdminAuditEntry, UUID>`): `save`,
  `findAll(Specification, Pageable)`; sin borrado (R7).

Ciclo de vida: solo inserción. No hay estados ni transiciones.

## Eventos de entrada (API pública de otros módulos)

Ver [research.md R3](research.md#r3-eventos-nuevos-y-cambiados). Mapeo en `audit.application.AdminAuditRecorder`:

| Evento | `change_type` | `resource_id` | anterior → nuevo | Contexto |
|--------|---------------|---------------|------------------|----------|
| `catalog.ProductPriceChanged` | `PRODUCT_PRICE` | `productId` | `"{previousPrice} {currency}"` (o nulo) → `"{newPrice} {currency}"` | — |
| `inventory.StockAdjusted` | `STOCK_ADJUSTMENT` | `productId` | `previousQuantity` → `newQuantity` | `reason`, `note` |
| `order.OrderStatusChangedByAdmin` | `ORDER_STATUS` | `orderId` | `previousStatus` → `newStatus` | `note`, `refundReference` |
| `identity.UserRoleChanged` | `ACCOUNT_ROLE` | `userId` | `previous.name()` → `current.name()` | — |
| `identity.UserStatusChanged` | `ACCOUNT_STATUS` | `userId` | `previous.name()` → `current.name()` | — |

Autor: `changedBy` + `changedByEmail`; instante: `occurredAt`.

## Consulta (`audit.application` / `audit.web`)

- **`AuditEntryFilter`** (`record`): `@Nullable AuditChangeType changeType`, `@Nullable UUID actorId`,
  `@Nullable AuditResourceType resourceType`, `@Nullable UUID resourceId`, `@Nullable Instant from`,
  `@Nullable Instant to`. Constructor compacto: `resourceType` y `resourceId` presentes los dos o ninguno; `from < to` cuando
  ambos existen.
- **`AdminAuditEntryResponse`** (`record`): `id`, `changeType`, `actor {id, email}`,
  `resource {type, id}`, `previousValue`, `newValue`, `reason`, `note`, `refundReference`,
  `occurredAt`.
- Página: `PageResponse<AdminAuditEntryResponse>(content, page{size, number, totalElements, totalPages})`.

## Cambios en modelos existentes

| Módulo | Cambio |
|--------|--------|
| catalog | `ProductPriceChanged` nuevo; `ProductAdmin(id, email)` nuevo en `catalog.application`; `create`/`replace` reciben el autor |
| inventory | `StockAdjusted` nuevo; `adjust` lo publica |
| order | `OrderStatusChangedByAdmin` nuevo; `advance`/`cancel` lo publican con la referencia del reembolso |
| identity | `UserRoleChanged` y `UserStatusChanged` + `changedByEmail`; `CurrentUser` lee el claim `email` |
