# Data Model: Descubrimiento, comercio y fidelización de la tienda

**Feature**: `034-store-discovery-commerce` | **Research**: [research.md](research.md)

Dinero en CLP como `BigDecimal` / `Money` (columnas `NUMERIC(12,0)`, como `products.price`). Instantes en
`TIMESTAMPTZ`. Ids `UUID`. Todas las tablas nuevas tienen PK, FK indexadas y `CHECK` para cada invariante
que la base puede expresar; el dominio valida las mismas reglas en constructores o fábricas (principio II).

## Migraciones

| Versión | Módulo | Contenido |
|---------|--------|-----------|
| `V28__catalog_discovery.sql` | catalog | `product_metrics` (+ backfill), perfiles de autor y editorial, `product_images`, `collections`, `collection_products`, índices GIN de sugerencias |
| `V29__product_offers.sql` | catalog | `CREATE EXTENSION IF NOT EXISTS btree_gist`, `product_offers` con exclusión |
| `V30__guest_carts.sql` | cart | `carts`: `customer_id` admite nulos, `guest_token_hash`, `last_activity_at`, `CHECK` de dueño único |
| `V31__newsletter_contact.sql` | newsletter, contact | `newsletter_subscriptions`, `contact_messages` |
| `V32__return_requests.sql` | order, inventory | `return_requests`, `return_request_lines`, `stock_movements_reason_ck` con `RETURN` |

Ninguna migración aplicada (V1–V27) se modifica. `DROP NOT NULL` y `ADD COLUMN` con valor por defecto
constante no reescriben la tabla en PostgreSQL 18.

## catalog

### ProductMetric (`product_metrics`) — proyección (R1)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `product_id` | UUID PK, FK `products` `ON DELETE CASCADE` | una fila por producto |
| `in_stock` | BOOLEAN NOT NULL DEFAULT false | = `quantity > 0` del inventario |
| `units_sold_30d` | INTEGER NOT NULL DEFAULT 0 | `>= 0`; ventana fija de 30 días |
| `sales_refreshed_at` | TIMESTAMPTZ NULL | último cálculo del trabajo horario |
| `rating_count` | INTEGER NOT NULL DEFAULT 0 | `>= 0`; solo reseñas `VISIBLE` |
| `rating_sum` | INTEGER NOT NULL DEFAULT 0 | `>= 0`, `<= 5 * rating_count` |

Escritura por columna con `INSERT … ON CONFLICT DO UPDATE` desde la fachada `catalog.ProductMetrics`
(`inventory`, `review`) y desde `ProductSalesRefreshJob`. Lectura: joins del listado (orden y filtro) y
consulta por ids de la página (marca `available`). Backfill en `V28` desde `stock_levels`, `reviews` y
pedidos pagados de los últimos 30 días (SQL de migración; el código Java no cruza módulos).

### Author / Publisher (ampliados)

| Tabla | Columna nueva | Reglas |
|-------|---------------|--------|
| `authors` | `biography TEXT NULL` | ≤ 2.000 caracteres |
| `authors` | `image_url VARCHAR(…) NULL` | https, misma longitud y regex que `Product.COVER_URL_*` |
| `publishers` | `description TEXT NULL` | ≤ 2.000 caracteres |
| `publishers` | `image_url VARCHAR(…) NULL` | https |

`publishedTitleCount` se calcula al leer (productos `PUBLISHED` del autor o editorial); no se guarda.

### ProductOffer (`product_offers`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | UUID PK | |
| `product_id` | UUID FK `products` `ON DELETE CASCADE`, indexada | |
| `sale_price` | NUMERIC(12,0) NOT NULL | `> 0` |
| `previous_price` | NUMERIC(12,0) NOT NULL | `> sale_price` |
| `starts_at` / `ends_at` | TIMESTAMPTZ NOT NULL | `ends_at > starts_at`; periodo `[starts_at, ends_at)` |
| `created_at`, `updated_at`, `version` | | bloqueo optimista |

Restricción `EXCLUDE USING gist (product_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)`.
Vigente ⇔ `starts_at <= now < ends_at`. Precio efectivo del producto = `sale_price` de la oferta vigente,
si existe; si no, `products.price`.

### ProductImage (`product_images`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `product_id` | UUID FK `ON DELETE CASCADE` | PK compuesta |
| `position` | SMALLINT | PK compuesta; `0..9` |
| `url` | VARCHAR | https |
| `alt_text` | VARCHAR(300) NOT NULL | no vacío |

Máximo 10 por producto (`position <= 9` + validación de la lista). Se reemplaza completa.

### Collection (`collections`) y CollectionProduct (`collection_products`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | UUID PK | |
| `slug` | VARCHAR(80) UNIQUE NOT NULL | `^[a-z0-9]+(-[a-z0-9]+)*$` |
| `title` | VARCHAR(150) NOT NULL | no vacío |
| `description` | TEXT NULL | ≤ 2.000 |
| `image_url` | VARCHAR NULL | https |
| `position` | INTEGER NOT NULL | `>= 0`; orden público `position, slug` |
| `status` | VARCHAR(16) NOT NULL | `DRAFT` \| `PUBLISHED` |
| `created_at`, `updated_at`, `version` | | |

`collection_products (collection_id FK ON DELETE CASCADE, product_id FK ON DELETE CASCADE, position
SMALLINT)`: PK `(collection_id, product_id)`, `UNIQUE (collection_id, position)`, índice en `product_id`,
máximo 50 por colección. Estados: `DRAFT ⇄ PUBLISHED` (publicar / retirar); se crea en `DRAFT`.

## cart

### Cart (`carts`, ampliado)

| Campo | Cambio | Reglas |
|-------|--------|--------|
| `customer_id` | pasa a NULL | |
| `guest_token_hash` | nuevo, `CHAR(64)` NULL, `UNIQUE` | SHA-256 hex de la credencial |
| `last_activity_at` | nuevo, TIMESTAMPTZ NOT NULL DEFAULT `now()` | creación y cada escritura |
| — | `CHECK (num_nonnulls(customer_id, guest_token_hash) = 1)` | dueño único |

El índice único existente de `customer_id` se mantiene (PostgreSQL ignora nulos). Índice parcial
`(last_activity_at) WHERE guest_token_hash IS NOT NULL` para la limpieza. Reglas del agregado sin cambios
(`MAX_LINE_QUANTITY = 10`, `MAX_LINES = 50`, stock actual). Un carrito de invitado con
`last_activity_at <= now − 30 días` se trata como inexistente.

**Fusión** (`Cart.absorb(Cart guest, Map<UUID, Integer> stock)` → `MergeResult(adjustedLines)`): suma por
producto, recorta a `min(10, stock)`, omite líneas que superan 50; el invitado se borra en la misma
transacción.

## newsletter

### NewsletterSubscription (`newsletter_subscriptions`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | UUID PK | |
| `email` | VARCHAR(254) NULL | minúsculas; `UNIQUE` entre no nulos; nulo solo en `UNSUBSCRIBED` |
| `status` | VARCHAR(16) | `PENDING` \| `CONFIRMED` \| `UNSUBSCRIBED` |
| `confirmation_token_hash` | CHAR(64) NULL UNIQUE | solo en `PENDING` |
| `confirmation_expires_at` | TIMESTAMPTZ NULL | `created_at` del último envío + 7 días |
| `unsubscribe_token_hash` | CHAR(64) NULL UNIQUE | nulo solo en `UNSUBSCRIBED` |
| `created_at`, `confirmed_at`, `unsubscribed_at` | TIMESTAMPTZ | según estado |

```text
(nuevo) ──subscribe──▶ PENDING ──confirm (≤ 7 días)──▶ CONFIRMED
PENDING ──caduca (> 7 días)──▶ (fila borrada)
PENDING | CONFIRMED ──unsubscribe──▶ UNSUBSCRIBED (email y hashes = NULL)
```

`CHECK` por estado: `PENDING` exige email, ambos hashes y expiración; `CONFIRMED` exige email,
`confirmed_at` y hash de baja; `UNSUBSCRIBED` exige `email IS NULL` y `unsubscribed_at`.

## contact

### ContactMessage (`contact_messages`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | UUID PK | |
| `name` | VARCHAR(100) NOT NULL | no vacío |
| `email` | VARCHAR(254) NOT NULL | formato válido: `@Email` en el DTO y comprobación en el constructor de `ContactMessage` (no usa `identity.domain.Email`, tipo interno de otro módulo; principio I) |
| `subject` | VARCHAR(150) NOT NULL | no vacío |
| `message` | VARCHAR(5000) NOT NULL | no vacío |
| `status` | VARCHAR(16) | `PENDING` \| `HANDLED` |
| `created_at` | TIMESTAMPTZ NOT NULL | índice `(status, created_at DESC)` |
| `handled_at` | TIMESTAMPTZ NULL | obligatorio en `HANDLED` |

`PENDING → HANDLED` (idempotente si ya está atendido). Se borra a los 24 meses de `created_at`.

## order

### ReturnRequest (`return_requests`) y ReturnRequestLine (`return_request_lines`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | UUID PK | |
| `order_id` | UUID FK `orders`, indexada | pedido del cliente, `DELIVERED` |
| `customer_id` | UUID NOT NULL | dueño del pedido (anti IDOR) |
| `reason` | VARCHAR(24) | `DAMAGED` \| `WRONG_ITEM` \| `NOT_AS_DESCRIBED` \| `CHANGED_MIND` |
| `customer_comment` | VARCHAR(1000) NULL | |
| `status` | VARCHAR(16) | ver diagrama |
| `admin_comment` | VARCHAR(1000) NULL | obligatorio en `REJECTED` |
| `refund_amount` | NUMERIC(12,0) NOT NULL | `Σ unit_price × quantity` de sus líneas, `> 0` |
| `refund_gateway_reference` | VARCHAR NULL | obligatorio en `REFUNDED` |
| `refund_failure_count` | SMALLINT NOT NULL DEFAULT 0 | |
| `created_at`, `decided_at`, `received_at`, `refunded_at`, `updated_at`, `version` | | |

`return_request_lines (return_request_id FK ON DELETE CASCADE, order_line_id FK order_lines, quantity
SMALLINT > 0)`, PK `(return_request_id, order_line_id)`.

```text
PENDING ──accept──▶ ACCEPTED ──receipt + refund OK──▶ REFUNDED ──receipt──▶ REFUNDED (sin efecto)
PENDING ──reject──▶ REJECTED
ACCEPTED | REFUND_FAILED ──receipt + refund falla──▶ REFUND_FAILED
REFUND_FAILED ──receipt + refund OK──▶ REFUNDED
```

Invariantes (agregado `Order` + `ReturnRequest`):
- Solo pedidos `DELIVERED` con entrega (fila `DELIVERED` de `order_status_changes`) hace ≤ 10 días.
- Por línea: `Σ quantity` en solicitudes no `REJECTED` ≤ cantidad comprada.
- Por pedido: `Σ refund_amount` de las `REFUNDED` ≤ total pagado (FR-026c).
- Stock repuesto solo en la transición a `REFUNDED`, una vez.

## inventory

- `MovementReason` añade `RETURN` («DEVOLUCION» de la spec), con `order_id`. `AdjustmentReason` no cambia
  (no es un ajuste manual).
- Fachada nueva `inventory.InventoryReturns.restock(UUID orderId, Map<UUID, Integer> quantities)`.
- Toda variación de `quantity` actualiza `product_metrics.in_stock` en la misma transacción (R1).

## Fachadas y puertos entre módulos

| Tipo | Declarado en | Implementado en | Uso |
|------|--------------|-----------------|-----|
| `catalog.ProductMetrics` (fachada) | catalog | catalog | `inventory` y `review` escriben su columna |
| `catalog.RecentProductSales` (puerto) | catalog | order | trabajo horario de ventas |
| `catalog.CatalogProducts.findSaleInfoById` (cambio) | catalog | catalog | devuelve el precio efectivo |
| `inventory.InventoryReturns` (fachada) | inventory | inventory | `order` repone stock de devoluciones |

Dependencias Modulith nuevas: `newsletter → {mail, platform}`, `contact → {platform}`, `review → catalog`
(ya existe), `inventory → catalog` (ya existe). No aparecen ciclos.
