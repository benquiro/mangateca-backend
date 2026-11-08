# Data Model: Inventory

**Feature**: `005-inventory` | **Fecha**: 2026-11-07

Decisiones en [research.md](research.md). Tablas `products` y siguientes: ver
`specs/004-catalog-admin/data-model.md` (sin cambios en esta feature).

## 1. Tablas nuevas (`V5__create_inventory.sql`)

### `stock_levels`

| Columna | Tipo | Restricción | Notas |
|---------|------|-------------|-------|
| `product_id` | `UUID` | `PRIMARY KEY`, `REFERENCES products (id) ON DELETE CASCADE` (`stock_levels_product_id_fkey`) | Uno por producto (FR-001) |
| `quantity` | `INTEGER` | `NOT NULL`, `CONSTRAINT stock_levels_quantity_ck CHECK (quantity >= 0)` | FR-001 |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | `@Version`; independiente de `products.version` (Clarify 1) |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | Al nacer: `products.created_at` (FR-002, R0-3) |

### `stock_movements`

| Columna | Tipo | Restricción | Notas |
|---------|------|-------------|-------|
| `id` | `UUID` | `PRIMARY KEY` | Asignado por la fábrica |
| `product_id` | `UUID` | `NOT NULL`, `REFERENCES products (id) ON DELETE CASCADE` (`stock_movements_product_id_fkey`) | FR-012 |
| `delta` | `INTEGER` | `NOT NULL`, `CONSTRAINT stock_movements_delta_ck CHECK (delta <> 0 AND delta BETWEEN -100000 AND 100000)` | FR-004, Clarify 4 |
| `quantity_after` | `INTEGER` | `NOT NULL`, `CONSTRAINT stock_movements_quantity_after_ck CHECK (quantity_after >= 0)` | Stock resultante |
| `reason` | `VARCHAR(10)` | `NOT NULL`, `CONSTRAINT stock_movements_reason_ck CHECK (reason IN ('RESTOCK', 'CORRECTION', 'LOSS'))` | FR-005 |
| `note` | `VARCHAR(500)` | nulo | Recortada; vacía → `NULL` |
| `admin_id` | `UUID` | `NOT NULL` | `sub` del token; **sin FK** a `users` (no acopla con `identity`) |
| `admin_email` | `VARCHAR(254)` | `NOT NULL` | Claim `email` del token al momento del ajuste (Clarify 2, R10); mismo largo que `users.email` |
| `stock_version` | `BIGINT` | `NOT NULL`, `CONSTRAINT stock_movements_stock_version_ck CHECK (stock_version > 0)` | Versión del stock tras el ajuste (R7) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | Del `Clock` |
| — | — | `CONSTRAINT stock_movements_product_version_uk UNIQUE (product_id, stock_version)` | Orden del historial y prueba de no pérdida (R7) |

Los movimientos no tienen `UPDATE` ni `DELETE` en la aplicación (FR-010); solo los borra la
cascada al eliminar un borrador (FR-012).

## 2. Orden de `V5__create_inventory.sql`

1. `CREATE TABLE stock_levels (…)`.
2. `CREATE INDEX stock_levels_quantity_idx ON stock_levels (quantity, product_id);`
3. `CREATE TABLE stock_movements (…)` con la restricción única.
4. Backfill: `INSERT INTO stock_levels (product_id, quantity, version, updated_at) SELECT id, 0, 0,
   created_at FROM products;`

Sin movimientos para los productos existentes (Assumptions de la spec). V1–V4 intactas.

## 3. Índices

| Índice | Consulta que sirve |
|--------|--------------------|
| `stock_levels_pkey (product_id)` | Stock de un producto; disponibilidad por lote; ajustes |
| `stock_levels_quantity_idx (quantity, product_id)` | Listado ordenado por cantidad asc, con o sin `quantity <= :threshold` (FR-014) |
| `stock_movements_product_version_uk (product_id, stock_version)` | Historial paginado `WHERE product_id = ? ORDER BY stock_version DESC` (recorrido hacia atrás) |
| `stock_movements_pkey (id)` | — |

`stock_movements.product_id` queda cubierto por el índice único (columna inicial), también para
la cascada.

## 4. Restricciones que traduce la aplicación

| Restricción | Contexto | Respuesta |
|-------------|----------|-----------|
| `stock_levels_product_id_fkey` | listener: el borrador se eliminó antes de que corriera | fin normal; publicación completada |
| `stock_levels_product_id_fkey` | ajuste: el borrador se eliminó entre la comprobación y el `INSERT` | 404 |
| `stock_movements_product_id_fkey` | ajuste: ídem al insertar el movimiento | 404 |
| `stock_movements_product_version_uk` | dos ajustes con la misma versión que pasan la comparación | 409 `stale-stock-version` |
| `stock_levels_quantity_ck`, `stock_movements_*_ck` | — | se relanza (500): el dominio debía impedirlo |

`ObjectOptimisticLockingFailureException` → 404 si la fachada ya no encuentra el producto
(la cascada borró la fila); si no, 409 `stale-stock-version`. Esa consulta a la fachada corre en
una transacción nueva (`REQUIRES_NEW`, solo lectura), nunca en la sesión que lanzó la excepción
(research R6).

## 5. Entidades y tipos (`inventory.domain`)

### `StockLevel` (entidad `stock_levels`)

| Campo | Tipo | Notas |
|-------|------|-------|
| `productId` | `UUID` | `@Id` (sin generador) |
| `quantity` | `int` | ≥ 0 siempre |
| `version` | `Long` | `@Version`; nunca nulo en filas cargadas |
| `updatedAt` | `Instant` | |

- `static StockLevel initial(UUID productId, Instant at)`: cantidad 0, versión 0 (tests de dominio).
- `StockMovement adjust(AdjustmentReason reason, int delta, @Nullable String note, AdminRef by, Clock clock)`:
  valida (R5), aplica y devuelve el movimiento con `stockVersion = version + 1`. Lanza
  `IllegalArgumentException` (delta 0, fuera de ±100 000, signo incompatible) o
  `InsufficientStockException` de dominio (resultado < 0) sin modificar el estado.
- `boolean isLow(int threshold)`: `quantity <= threshold`.
- Constante `MAX_ADJUSTMENT = 100_000`.
- Sin setters; `@Getter` de Lombok; constructor `protected` para JPA.

### `StockMovement` (entidad `stock_movements`, inmutable)

Campos: `id`, `productId`, `delta`, `quantityAfter`, `reason` (`@Enumerated(STRING)`), `note`
(`@Nullable`), `adminId`, `adminEmail`, `stockVersion`, `createdAt`. Sin setters; se crea solo
desde `StockLevel.adjust`. Constante `MAX_NOTE_LENGTH = 500`.

### `AdjustmentReason` (`enum`)

| Valor | Contrato | `accepts(delta)` |
|-------|----------|------------------|
| `RESTOCK` | REPOSICION | `delta > 0` |
| `CORRECTION` | CORRECCION | `delta != 0` |
| `LOSS` | PERDIDA | `delta < 0` |

### `AdminRef` (record)

`(UUID id, String email)`, con `requireNonNull` y email no vacío.

### `InsufficientStockException` (dominio)

`RuntimeException` sin estado HTTP; la aplicación la traduce a la de `inventory.application`.

### Repositorios

| Repositorio | Métodos |
|-------------|---------|
| `StockLevelRepository extends JpaRepository<StockLevel, UUID>` | `@Modifying @Query(nativeQuery = true) int insertIfAbsent(UUID productId, Instant at)` (`INSERT … ON CONFLICT (product_id) DO NOTHING`); `@Query(nativeQuery = true, countQuery = …) Page<StockLevel> findPageNative(int maxQuantity, boolean allProducts, String productIds, Pageable)`; `default Page<StockLevel> findPage(@Nullable Integer maxQuantity, @Nullable Set<UUID> productIds, Pageable)` que traduce `null` a valores neutros (`Integer.MAX_VALUE`, `true`, `{}`), arma el literal `{uuid,…}` y delega; `findById`, `findAllById` heredados |
| `StockMovementRepository extends JpaRepository<StockMovement, UUID>` | `Page<StockMovement> findByProductIdOrderByStockVersionDesc(UUID productId, Pageable pageable)` |

`findPageNative` filtra con `product_id = ANY (CAST(:productIds AS uuid[]))`: los IDs viajan como
un único parámetro de texto, sin el límite de 65 535 parámetros de un `IN` y sin APIs de Hibernate
en incubación (research R8). El `Pageable` no lleva `Sort`: el orden `quantity, product_id` está
fijo en el SQL.

`insertIfAbsent` no lleva `@Transactional`: lo invoca `inventory.application.StockLevelCreator`
en su propia transacción (`REQUIRES_NEW`, research R3).

## 6. Ciclo de vida del stock

```text
ProductCreated ──listener──▶ fila (0, v0, updated_at = created_at)
        │                            │
        └── ajuste antes del listener: insertIfAbsent ──┘
                                     │
          ajuste aceptado ──▶ quantity += delta, v(n) → v(n+1), movimiento con stock_version n+1
          ajuste rechazado ─▶ sin cambios, sin movimiento
                                     │
          DELETE products (borrador) ──cascade──▶ fila y movimientos eliminados
```

Publicar, despublicar y editar el producto no tocan el stock (Edge Cases).

## 7. API pública nueva de `catalog` (paquete raíz)

| Tipo | Forma |
|------|-------|
| `ProductCreated` | `record (UUID productId, Instant occurredAt)` |
| `ProductStatus` | `enum { DRAFT, PUBLISHED, UNPUBLISHED }` |
| `ProductSnapshot` | `record (UUID id, String title, ProductStatus status, Instant createdAt)` |
| `CatalogProducts` | `List<ProductSnapshot> findAllById(Collection<UUID> ids)`; `Set<UUID> findIdsByStatus(ProductStatus status)` |

Internos nuevos de `catalog`: `domain.ProductHeader` (record de proyección) y dos consultas en
`ProductRepository` (`findHeadersByIdIn`, `findIdsByStatus`).

## 8. Comandos y vistas de aplicación (`inventory.application`)

| Record | Campos |
|--------|--------|
| `StockAdjustmentCommand` | `productId`, `delta`, `reason`, `@Nullable note`, `version`, `AdminRef by` |
| `StockView` | `productId`, `quantity`, `lowStock`, `version`, `updatedAt` |
| `StockAdjustmentResult` | `StockView stock`, `StockMovement movement` |
| `StockLevelItem` | `productId`, `title`, `ProductStatus status`, `quantity`, `lowStock`, `version` |
| `StockAvailability` | `productId`, `available` |

## 9. Reglas que valida cada capa

| Regla | Web (400) | Dominio | BD |
|-------|-----------|---------|----|
| `delta` ≠ 0 y \|delta\| ≤ 100 000 | `@ValidStockAdjustment` | `IllegalArgumentException` | `stock_movements_delta_ck` |
| Signo según motivo | `@ValidStockAdjustment` | `IllegalArgumentException` | — |
| Motivo conocido | `@Pattern` | `enum` | `stock_movements_reason_ck` |
| Nota ≤ 500 tras recortar | `@ValidStockAdjustment` | `IllegalArgumentException` | `VARCHAR(500)` |
| Stock resultante ≥ 0 | — | `InsufficientStockException` → 409 | `stock_levels_quantity_ck` |
| Versión vigente | `@NotNull @PositiveOrZero` | — (servicio: 409) | `@Version` + `stock_movements_product_version_uk` |
| `productIds` 1..100, sin huecos | `@NotEmpty @Size(max = 100) List<@NotNull UUID>` | — | — |
