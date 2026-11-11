# Data Model: Seed Data & Frontend Integration

Esta feature **no añade ni cambia tablas del esquema** (`db/migration` V1–V10 intactas). Define la
estructura del conjunto semilla, las tablas de soporte que solo existen en local y las reglas que
deben cumplir los datos. Decisiones: [research.md](research.md).

## Objetos de soporte (solo en local)

| Objeto | Creado por | Propósito |
|--------|------------|-----------|
| `public.flyway_seed_history` | Flyway (instancia semilla, R1) | Versiones semilla aplicadas; línea base `0` |
| esquema `seed` | `db/seed/V1__seed_support.sql` | Aloja la función de invariantes; Hibernate no lo valida |
| `seed.assert_invariants()` | V1 (y `CREATE OR REPLACE` en versiones futuras) | Lanza `RAISE EXCEPTION 'seed invariant <regla> violated by <tabla> <id>'` (R6) |

En producción no existe ninguno de los tres (SC-011).

## Versiones semilla de esta feature

Cada versión es un script de `src/main/resources/db/seed/` y termina con
`SELECT seed.assert_invariants();`. Las versiones se ordenan de modo que las invariantes se cumplan
al final de cada una.

| Versión | Contenido | Tablas |
|---------|-----------|--------|
| `V1__seed_support.sql` | Esquema `seed` y `seed.assert_invariants()` | — |
| `V2__catalog.sql` | Editoriales, autores, géneros, series, productos y sus relaciones; `stock_levels` a 0 | `publishers`, `authors`, `genres`, `series`, `products`, `product_authors`, `product_genres`, `stock_levels` |
| `V3__accounts.sql` | Cuentas, teléfonos y direcciones | `users`, `shipping_addresses` |
| `V4__orders_and_inventory.sql` | Órdenes completas, movimientos derivados y niveles de stock finales (R7) | `orders`, `order_lines`, `order_status_changes`, `payment_attempts`, `refunds`, `stock_movements`, `stock_levels` |
| `V5__carts.sql` | Carritos e ítems | `carts`, `cart_items` |

Nunca se siembran `refresh_tokens` (sesiones), `event_publication` (Modulith) ni el bloqueo temporal
(`locked_until`, `failed_login_attempts`; Assumption de la spec).

## Códigos de entidad (UUID `5eed0000-EEEE-4000-8000-NNNNNNNNNNNN`, R4)

| EEEE | Entidad | NNNN… |
|------|---------|-------|
| `0001` | publisher | `id` del JSON |
| `0002` | author | `id` del JSON |
| `0003` | genre (categoría del JSON) | `id` del JSON |
| `0004` | series | `id` del JSON |
| `0005` | product | `id` del JSON; los nuevos desde 1001 |
| `0006` | user | `id` del JSON; los nuevos desde 1001 |
| `0007` | shipping_address | `id` del JSON; las nuevas desde 1001 |
| `0008` | order | `id` del JSON; las nuevas desde 1001 |
| `0009` | order_line | secuencial |
| `000a` | order_status_change | secuencial |
| `000b` | payment_attempt | secuencial |
| `000c` | refund | secuencial |
| `000d` | stock_movement | secuencial |
| `000e` | cart | `id` del JSON; los nuevos desde 1001 |
| `000f` | cart_item | `id` del JSON; los nuevos desde 1001 |

## Correspondencia con el JSON del frontend (R13)

| JSON (`Proyecto-Mangateca/db`) | Backend | Regla |
|--------------------------------|---------|-------|
| `publishers` (12) | `publishers` | nombre tal cual |
| `authors` (41) | `authors` | nombre tal cual |
| `categories` (17) | `genres` | `name`; `slug` se descarta |
| `series` (17) | `series` | `title` → `name`; `description`; `type`, `status`, `totalVolumes`, `imageUrl`, `slug` se descartan |
| `products` (45) | `products` + `product_authors` + `product_genres` | `BOOK` → `LIBRO`; `active: true` → `PUBLISHED`, `false` → `UNPUBLISHED`; `description` → `synopsis`; `imageUrl` → `cover_url`; todos los `contributors` → autores; `categoryIds` → géneros; se descartan `slug`, `compareAtPrice` y el rol del colaborador; se completan `language` y `page_count`; los ISBN con dígito verificador inválido se corrigen; `stock` → stock objetivo (R7) |
| `users` (5) | `users` | `email`; `firstName lastName` → `display_name`; `admin` → `ADMIN`, `client` → `CUSTOMER`; el hash se reemplaza por el de la contraseña común (R8) |
| `addresses` (5) | `shipping_addresses` | `street number` → `street`; `apartment` → `complement`; nombre de región → código (`Región Metropolitana de Santiago` → `RM`); `label` se descarta; la dirección 5 (de `comiquero@example.com`, usuario 5) se asigna a `bloqueado@example.com` para que `comiquero` quede sin direcciones (FR-011) |
| `orders` (6) + `orderItems` (9) | `orders` + `order_lines` | se conserva el estado; la orden 5 (`CANCELLED`, sin motivo en el JSON) recibe `cancellation_reason = CUSTOMER` y cubre «Cancelada por el cliente»; `total` = Σ líneas (sin `shippingCost`); dirección congelada desde `shippingAddress`; se completan historial y pagos |
| `carts` (2) + `cartItems` (3) | `carts` + `cart_items` | `position` por orden de `addedAt` |
| `reviews`, `favorites` | — | no se cargan (FR-017) |

## Contenido mínimo por entidad

### Catálogo (FR-007, FR-008, FR-006a)

- 47 productos: los 45 del JSON y 2 nuevos en `DRAFT` (sin `first_published_at` ni stock).
  - Estados: 44 `PUBLISHED`, 1 `UNPUBLISHED` (el inactivo del JSON) y 2 `DRAFT`.
  - Tipos (47): 17 `LIBRO`, 16 `MANGA` y 14 `COMIC`. Los 45 del JSON aportan 17/15/13; los 2
    `DRAFT` son un `MANGA` (`…000000001001`) y un `COMIC` (`…000000001002`).
  - Series: 26 productos con serie y 21 sin serie (los 2 `DRAFT` no tienen serie); «Berserk» con 3
    volúmenes consecutivos.
- `first_published_at` y `created_at` son relativos a la carga (R5); `publication_date` es absoluta.
- Entre los publicados hay agotados (stock 0), con stock bajo (1–5, umbral
  `mangateca.inventory.low-stock-threshold: 5`) y con stock holgado (> 5).

### Cuentas y perfil (FR-010, FR-011, FR-006a)

22 cuentas, todas con la contraseña `Mangateca2026!`:

| Cuenta | Rol | Estado | Perfil |
|--------|-----|--------|--------|
| `admin@mangateca.com` | ADMIN | habilitada | sin teléfono |
| `operaciones@mangateca.com` (nueva, `…000000001001`) | ADMIN | habilitada | autora de ajustes manuales y transiciones administrativas |
| `cliente@mangateca.com` | CUSTOMER | habilitada | con teléfono; 3 direcciones, una predeterminada; cliente principal |
| `lectora@example.com` | CUSTOMER | habilitada | con teléfono; 1 dirección predeterminada |
| `otaku@example.com` | CUSTOMER | habilitada | sin teléfono; 1 dirección |
| `comiquero@example.com` | CUSTOMER | habilitada | sin direcciones (su dirección del JSON se reasigna a `bloqueado@example.com`) |
| `bloqueado@example.com` (nueva, `…000000001002`) | CUSTOMER | `enabled = false` | 1 dirección: la 5 del JSON, reasignada; rechazada al iniciar sesión |
| `cliente01…15@example.com` (nuevas, `…000000001003`–`…000000001017`) | CUSTOMER | habilitadas | sin direcciones; volumen para el listado de usuarios |

### Órdenes (FR-013–FR-016, FR-006a)

- `cliente@mangateca.com`: 22 órdenes, la mayoría `DELIVERED` y repartidas en 120 días, más las de
  los escenarios siguientes.
- Las demás cuentas tienen las órdenes que completan los escenarios; en total hay ≥ 30.

| Escenario | Estado final | Historial (secuencia) | Pagos | Reembolso | Inventario |
|-----------|--------------|-----------------------|-------|-----------|------------|
| Pendiente vigente | `PENDING_PAYMENT` | 1 `PENDING_PAYMENT` en `now()` | — | — | `ORDER` |
| Pendiente con pago rechazado | `PENDING_PAYMENT` | 1 | 1 `DECLINED` | — | `ORDER` |
| Pagada | `PAID` | `PENDING_PAYMENT` → `PAID` | 1 `APPROVED` | — | `ORDER` |
| Rechazado y luego aprobado | `PAID` o posterior | … → `PAID` | `DECLINED`, después `APPROVED` | — | `ORDER` |
| Enviada | `SHIPPED` | … → `SHIPPED` (admin, con nota) | 1 `APPROVED` | — | `ORDER` |
| Entregada | `DELIVERED` | … → `DELIVERED` (admin) | 1 `APPROVED` | — | `ORDER` |
| Cancelada por el cliente | `CANCELLED`/`CUSTOMER` | `PENDING_PAYMENT` → `CANCELLED` | — | — | `ORDER` + `RELEASE` |
| Expirada | `CANCELLED`/`EXPIRED` | `PENDING_PAYMENT` → `CANCELLED` en `payment_deadline` | — | — | `ORDER` + `RELEASE` |
| Cancelada por admin tras pago | `CANCELLED`/`ADMIN` | … `PAID` → `CANCELLED` (admin, con nota) | 1 `APPROVED` | `amount = total`, referencia al pago aprobado | `ORDER` + `RELEASE` |

Las referencias de pasarela usan el prefijo de la pasarela simulada (`sim_`) seguido de un UUID
semilla fijo.

### Inventario (FR-009, FR-016)

- Cada producto publicado tiene una reposición inicial de balance (R7).
- Hay al menos un `RESTOCK` posterior, una `CORRECTION` y una `LOSS`, con `admin_id`/`admin_email` de
  `operaciones@mangateca.com`.
- Las órdenes generan sus `ORDER` y `RELEASE`, con `order_id` y sin administrador
  (`stock_movements_origin_ck`).
- «Berserk, Vol. 1» acumula ≥ 21 movimientos (FR-006a).

### Carritos (FR-012)

| Cliente | Carrito |
|---------|---------|
| `cliente@mangateca.com` | 3 ítems publicados con stock suficiente: checkout feliz |
| `lectora@example.com` | incluye un producto cuya cantidad supera el stock actual: checkout rechazado |
| `otaku@example.com` | carrito existente sin ítems |
| resto | sin carrito |

## Invariantes verificadas por `seed.assert_invariants()` (R6)

Cada regla nombra la fila ofensora. Ya cubiertas por restricciones de la BD y no repetidas aquí:
precio > 0, formato de ISBN, `(series_id, volume_number)` único, `subtotal = unit_price × quantity`,
consistencia de `cancellation_reason`, un solo pago aprobado, una sola dirección predeterminada,
`quantity_after ≥ 0` y el origen del movimiento.

| Regla | Comprobación |
|-------|--------------|
| `isbn-checksum` | Dígito verificador ISBN-10/13 válido (mismo algoritmo que `Isbn`) |
| `email-format` | `users.email` en minúsculas y con forma `local@dominio` |
| `password-hash` | `users.password_hash` empieza por `{bcrypt}` |
| `default-address` | Todo usuario con direcciones tiene exactamente una predeterminada |
| `stock-sum` | `stock_levels.quantity = Σ delta` y `version = nº de movimientos` del producto |
| `stock-chain` | `quantity_after` = suma acumulada y `stock_version` = 1…n en orden `(created_at, id)` |
| `order-total` | `total = Σ subtotal` y `total_quantity = Σ quantity` |
| `order-deadline` | `payment_deadline = created_at + 30 min` |
| `order-history` | Secuencia 1…n contigua y cronológica; la primera es `PENDING_PAYMENT` en `created_at`; cada paso es una transición válida (`OrderStatus.canTransitionTo` o la cancelación administrativa de `PAID`); el último paso coincide con `status`/`cancellation_reason` |
| `order-payment` | Toda orden `PAID`/`SHIPPED`/`DELIVERED`, y toda `CANCELLED`/`ADMIN` con reembolso, tiene un pago `APPROVED` de importe `total` anterior a su paso a `PAID`; ningún pago es posterior a la salida de `PENDING_PAYMENT` |
| `order-refund` | Un reembolso solo existe en `CANCELLED`/`ADMIN` tras pago, con `amount = total`, referido al pago aprobado de esa orden |
| `order-customer` | `customer_email` = correo de `customer_id` |
| `order-stock` | Por orden y producto: un `ORDER` con `delta = −quantity` en `created_at`; las canceladas tienen además un `RELEASE` con `delta = +quantity` en la fecha de cancelación; las demás no tienen `RELEASE` |
| `admin-actor` | `admin_id`/`admin_email` de movimientos e historiales corresponden a una cuenta `ADMIN` existente |

## Transiciones de estado relevantes (referencia)

```text
PENDING_PAYMENT ──pago──► PAID ──admin──► SHIPPED ──admin──► DELIVERED
      │                    │
      ├─cliente─► CANCELLED/CUSTOMER
      ├─plazo──► CANCELLED/EXPIRED
      └─admin──► CANCELLED/ADMIN (sin reembolso)
                           └─admin──► CANCELLED/ADMIN (con reembolso)
```
