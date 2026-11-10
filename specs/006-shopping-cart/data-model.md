# Data Model: Shopping Cart

**Feature**: `006-shopping-cart` | **Fecha**: 2026-11-10

Decisiones en [research.md](research.md). Tablas `products` y `stock_levels`: ver
`specs/004-catalog-admin/data-model.md` y `specs/005-inventory/data-model.md` (sin cambios).

## 1. Tablas nuevas (`V6__create_cart.sql`)

### `carts`

| Columna | Tipo | Restricción | Notas |
|---------|------|-------------|-------|
| `id` | `UUID` | `PRIMARY KEY` | Asignado por la fábrica |
| `customer_id` | `UUID` | `NOT NULL`, `CONSTRAINT carts_customer_id_uk UNIQUE` | `sub` del token; **sin FK** a `users` (R4). Un carrito por cliente (FR-001) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | Primer agregado |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | Última modificación |

### `cart_items`

| Columna | Tipo | Restricción | Notas |
|---------|------|-------------|-------|
| `id` | `UUID` | `PRIMARY KEY` | |
| `cart_id` | `UUID` | `NOT NULL`, `REFERENCES carts (id) ON DELETE CASCADE` (`cart_items_cart_id_fkey`) | |
| `product_id` | `UUID` | `NOT NULL`, `REFERENCES products (id) ON DELETE CASCADE` (`cart_items_product_id_fkey`) | R11 |
| `quantity` | `INTEGER` | `NOT NULL`, `CONSTRAINT cart_items_quantity_ck CHECK (quantity BETWEEN 1 AND 10)` | FR-003, FR-007 |
| `position` | `INTEGER` | `NOT NULL`, `CONSTRAINT cart_items_position_ck CHECK (position > 0)` | Orden del primer agregado (R8) |
| `added_at` | `TIMESTAMPTZ` | `NOT NULL` | Momento del primer agregado |

Restricciones adicionales: `CONSTRAINT cart_items_cart_product_uk UNIQUE (cart_id, product_id)`
(FR-003, respaldo de R5) y `CONSTRAINT cart_items_cart_position_uk UNIQUE (cart_id, position)`.

Índices: los de las PK y los únicos bastan (`carts_customer_id_uk` sirve a la búsqueda por cliente;
`cart_items_cart_product_uk` a la carga de líneas). `cart_items_product_id_fkey` lleva un índice
`cart_items_product_id_idx` para que la cascada desde `products` no recorra la tabla.

No se almacenan precio, título, total ni estado (Key Entities).

## 2. Dominio (`cart.domain`)

### `Cart` (entidad, agregado)

- Campos: `id`, `customerId`, `createdAt`, `updatedAt`, `items` (`@OneToMany(mappedBy, cascade =
  ALL, orphanRemoval = true)`, `@OrderBy("position")`). Lombok `@Getter`, sin `@Data`.
- Fábrica `Cart.open(customerId, now)` (en el servicio se usa el `INSERT … ON CONFLICT`; la
  fábrica la usan los tests de dominio).
- Constantes: `MAX_LINE_QUANTITY = 10`, `MAX_LINES = 50`.

| Método | Reglas | Error de dominio |
|--------|--------|------------------|
| `add(productId, quantity, stock, now)` | `quantity` ≥ 1; resultante ≤ 10; stock > 0; resultante ≤ stock; línea nueva solo si hay < 50 | `LineQuantityExceeded`, `OutOfStock`, `InsufficientStock`, `CartFull` |
| `changeQuantity(productId, quantity, stock, now)` | línea existe; 1 ≤ `quantity` ≤ 10; si `quantity ≥ actual` y `quantity > stock` → rechazo (agotado si stock = 0) | `LineNotFound`, `OutOfStock`, `InsufficientStock` |
| `remove(productId, now)` | línea existe | `LineNotFound` |
| `clear(now)` | siempre | — |

El orden de comprobación de `add` está en research R7. La publicación del producto se comprueba en
el servicio antes de llamar al dominio (404 sin tocar el carrito). Los errores de dominio son
excepciones sin dependencias de HTTP; el servicio las traduce a las de R10.

### `CartItem` (entidad)

- Campos: `id`, `cart`, `productId`, `quantity`, `position`, `addedAt`. Sin setters públicos;
  `increase(n)` y `changeTo(n)` package-private validan 1..10.

### `CartLineStatus` (`enum`)

| Valor API | Spec | Condición (FR-009) | Suma al total | Precio y subtotal |
|-----------|------|--------------------|---------------|-------------------|
| `AVAILABLE` | DISPONIBLE | publicado y stock ≥ cantidad | Sí | Sí |
| `INSUFFICIENT_STOCK` | STOCK_INSUFICIENTE | publicado y 0 < stock < cantidad | No | Sí |
| `OUT_OF_STOCK` | AGOTADO | publicado y stock = 0 | No | Sí |
| `UNAVAILABLE` | NO_DISPONIBLE | no publicado o inexistente | No | **No** (FR-010) |

`CartLineStatus.of(@Nullable ProductStatus status, int stock, int quantity)`.

### `CartSummary` / `CartLine` (records, `cart.application`)

- `CartLine(productId, title, coverUrl, @Nullable BigDecimal unitPrice, quantity,
  @Nullable BigDecimal subtotal, CartLineStatus status)`; `unitPrice` y `subtotal` son `null` solo
  con `UNAVAILABLE`.
- `CartSummary(List<CartLine> lines, BigDecimal total, int totalQuantity)`; `CartSummary.EMPTY`
  con total 0 y 0 unidades. `total` y `totalQuantity` suman solo `AVAILABLE` (FR-010).

## 3. API pública nueva de otros módulos

| Módulo | Tipo | Firma |
|--------|------|-------|
| `catalog` | record `ProductSaleInfo` | `(UUID id, String title, String coverUrl, BigDecimal price, ProductStatus status)` |
| `catalog` | método en `CatalogProducts` | `List<ProductSaleInfo> findSaleInfoById(Collection<UUID> ids)` — existentes, cualquier estado, sin orden |
| `catalog` | consulta en `ProductRepository` | `findSaleInfoByIdIn(ids)` → proyección interna `ProductSaleHeader` (JPQL constructor) |
| `inventory` | clase `InventoryStock` (`@Service`, `readOnly`) | `Map<UUID, Integer> quantitiesOf(Collection<UUID> ids)` — falta de fila → 0 |

## 4. Transiciones

El carrito no tiene estados propios. El estado de cada línea es derivado (tabla de §2) y cambia
solo por acciones externas (publicación en la 004, stock en la 005) o por el cliente.

```text
(sin fila) --agregar--> carrito con líneas --quitar/vaciar--> carrito sin líneas (la fila persiste)
```
