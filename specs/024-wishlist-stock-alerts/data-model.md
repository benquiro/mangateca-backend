# Data Model: Wishlist & Back-in-Stock Alerts

**Feature**: 024-wishlist-stock-alerts | Decisiones: [research.md](research.md)

## Entidad `WishlistItem` (módulo `wishlist`, tabla `wishlist_items`)

| Campo | Columna | Tipo | Reglas |
|-------|---------|------|--------|
| `id.customerId` | `customer_id` | `UUID` | NOT NULL; `sub` del token |
| `id.productId` | `product_id` | `UUID` | NOT NULL; producto `PUBLISHED` al añadirse |
| `addedAt` | `added_at` | `TIMESTAMPTZ` | NOT NULL; `Clock` al añadirse; no cambia |

- Clave: `@EmbeddedId WishlistItemId(UUID customerId, UUID productId)`, record `@Embeddable`.
- `PRIMARY KEY (customer_id, product_id)` (FR-003).
- Índices: `wishlist_items_customer_added_idx (customer_id, added_at DESC, product_id DESC)` y
  `wishlist_items_product_idx (product_id)`.
- Sin claves foráneas a `products` ni `users` (R10).

### Invariantes (Principio II)

- `WishlistItem.create(customerId, productId, at)`: ningún argumento nulo.
- `WishlistItem.MAX_ITEMS = 100`; `WishlistItem.checkCapacity(long currentCount)` lanza la
  excepción de dominio `WishlistFullException` si `currentCount >= MAX_ITEMS` (FR-004). La
  aplicación la llama bajo el bloqueo del cliente (R8) y la traduce a 409 `wishlist-full`.
- Un producto en la lista puede cambiar de estado después; la lista no se modifica por ello.

## Entidad `RestockAlert` (módulo `wishlist`, tabla `restock_alerts`)

| Campo | Columna | Tipo | Reglas |
|-------|---------|------|--------|
| `id` | `id` | `UUID` | PK |
| `customerId` | `customer_id` | `UUID` | NOT NULL; dueño de un `WishlistItem` del producto al generarse |
| `productId` | `product_id` | `UUID` | NOT NULL |
| `stockVersion` | `stock_version` | `BIGINT` | NOT NULL; `>= 1`; versión del stock tras el paso de 0 a ≥ 1 |
| `createdAt` | `created_at` | `TIMESTAMPTZ` | NOT NULL; `StockReplenished.occurredAt` |
| `read` | `read` | `BOOLEAN` | NOT NULL; `false` al nacer (FR-014) |

- `CONSTRAINT restock_alerts_customer_product_version_uk UNIQUE (customer_id, product_id,
  stock_version)` (FR-011).
- `CONSTRAINT restock_alerts_stock_version_ck CHECK (stock_version >= 1)`.
- Índices: `restock_alerts_customer_created_idx (customer_id, created_at DESC, id DESC)` y
  `restock_alerts_customer_unread_idx (customer_id) WHERE NOT read`.
- Se crea solo por la sentencia por lotes del generador (R4); la entidad se usa para leer.

### Transiciones

```text
(generado) ──► NO LEÍDO ──marcar──► LEÍDO ──marcar──► LEÍDO (sin cambios)
```

No hay vuelta a no leído ni borrado (Clarifications, FR-016).

## Evento público nuevo `inventory.StockReplenished`

```java
public record StockReplenished(UUID productId, long stockVersion, Instant occurredAt)
```

- Constructor compacto: `productId` y `occurredAt` no nulos; `stockVersion >= 1`.
- Se publica dentro de la transacción del cambio de stock cuando el movimiento cumple
  `StockMovement.replenished()` (`delta > 0 && quantityAfter - delta == 0`), en
  `StockAdjustmentService.adjust` y en `InventoryReservations.release`. Nunca en `reserve`.
- Consumidor: `wishlist.application.RestockAlertGenerator` (`@ApplicationModuleListener`).

## Vistas de lectura (records de aplicación, `wishlist.application`)

| Record | Campos | Origen |
|--------|--------|--------|
| `WishlistEntry` | `productId`, `title`, `coverUrl`, `@Nullable price`, `available`, `addedAt` | Página de `wishlist_items` + `findSaleInfoById` + `quantitiesOf` |
| `RestockAlertView` | `id`, `productId`, `title`, `coverUrl`, `available`, `createdAt`, `read` | Página de `restock_alerts` + mismas lecturas por lote |

- `available` = estado `PUBLISHED` y unidades ≥ 1 (FR-006, FR-015).
- `price` solo si el producto está `PUBLISHED`; nunca las unidades (FR-006, FR-007).

## Proyecciones de repositorio

| Repositorio | Método | Uso |
|-------------|--------|-----|
| `WishlistItemRepository` | `lockCustomer(long key)` (nativa, `pg_advisory_xact_lock`) | Serializa altas del cliente (R8) |
| | `existsById`, `countByIdCustomerId`, `insertIfAbsent(...)` (nativa, `ON CONFLICT DO NOTHING`) | Alta |
| | `deleteByCustomerAndProduct(...)` (`@Modifying`) | Baja |
| | `findPageByCustomer(customerId, Pageable)` | Lista |
| | `findProductIdsIn(customerId, Collection<UUID>)` | Pertenencia (FR-008) |
| `RestockAlertRepository` | `insertForWishers(productId, stockVersion, occurredAt)` (nativa por lotes) → filas insertadas | Generación (R4) |
| | `findPageByCustomer(customerId, Pageable)`, `countByCustomerIdAndReadFalse` | Lectura |
| | `markRead(id, customerId)` → filas, `markAllRead(customerId)` (`@Modifying`) | Marcar leído |

## Fuera del modelo

Sin cambios en `products`, `stock_levels`, `stock_movements` ni en el contrato de
`StockAdjusted`. Sin tablas de configuración de avisos por producto (Clarifications).
