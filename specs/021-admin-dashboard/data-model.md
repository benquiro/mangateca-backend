# Data Model: Admin Dashboard

**Feature**: `021-admin-dashboard` | **Fecha**: 2026-11-12

La feature no crea tablas, columnas, entidades, estados ni motivos. Lee tablas existentes y produce
vistas calculadas que no se persisten.

## Cambio de esquema: `V12__sales_report_index.sql`

```sql
-- Feature 021: instante de pago por rango para los informes de ventas y más vendidos (research R10).
CREATE INDEX order_status_changes_paid_at_idx ON order_status_changes (changed_at) WHERE status = 'PAID';
```

Sin datos; V1–V11 y la semilla V1–V6 intactas.

## Tablas leídas

| Tabla | Columnas usadas | Para |
|-------|-----------------|------|
| `orders` | `id`, `status`, `total`, `total_quantity`, `created_at` | Ventas, pendientes |
| `order_status_changes` | `order_id`, `status = 'PAID'`, `changed_at` | Instante de venta; espera de las `PAID` |
| `order_lines` | `order_id`, `product_id`, `title`, `quantity`, `subtotal` | Más vendidos |
| `stock_levels` | `product_id`, `quantity` | Stock bajo |
| `products` (vía `CatalogProducts`) | `id`, `title`, `status` | Títulos actuales; filtro `PUBLISHED` |

## Reglas derivadas

- **Cuenta como venta**: `orders.status ∈ {PAID, SHIPPED, DELIVERED}` (research R3).
- **Instante de venta**: `changed_at` de la única fila `PAID` de su historial.
- **Pendiente**: `orders.status ∈ {PENDING_PAYMENT, PAID}`; espera desde `created_at`
  (`PENDING_PAYMENT`) o desde el instante de pago (`PAID`).
- **Stock bajo**: producto `PUBLISHED` con `quantity <= mangateca.inventory.low-stock-threshold`;
  agotado si `quantity = 0`.

## Módulo `order`

### `order.application`

| Tipo | Clase | Campos / reglas |
|------|-------|-----------------|
| `ReportPeriod` | record | `LocalDate from`, `LocalDate to`. `resolve(from?, to?, today, maxDays, context)`: `to` por defecto `today`; `from` por defecto `to − 29`. Invariantes: `from ≤ to`; `to − from + 1 ≤ maxDays`. Violación → `InvalidReportPeriodException` en `from`; `context` (p. ej. `" con groupBy=DAY"`) completa el mensaje del máximo (research R5). `startInclusive()`/`endExclusive()` en `America/Santiago`. |
| `InvalidReportPeriodException` | `ErrorResponseException` | 400, tipo `urn:mangateca:problem:invalid-report-period`, `errors: [{field: "from", message}]`. |
| `OrderReportService` | `@Service` | `@PreAuthorize("hasRole('ADMIN')")`, `@Transactional(readOnly = true, isolation = REPEATABLE_READ)`. `sales(from?, to?, SalesGrouping?)` → `SalesSeries`, `bestSellers(from?, to?, limit)` → `BestSellersReport`, `pendingOrders()` → `PendingOrdersSummary`. «Hoy» desde el `Clock`. |
| `BestSellersReport` | record | `ReportPeriod period`, `List<BestSeller> items` (≤ 50). Lleva el rango resuelto a la respuesta. |
| `BestSeller` | record | `UUID productId`, `String title`, `long units` (≥ 1), `BigDecimal amount` (≥ 1). |
| `PendingOrdersSummary` | record | `long paidCount`, `long pendingPaymentCount`, `long totalCount` (= suma), `List<PendingOrder> orders` (≤ 10). |
| `PendingOrder` | record | `UUID id`, `OrderStatus status`, `BigDecimal total`, `int totalQuantity`, `Instant waitingSince`. |

### `order.domain`

| Tipo | Clase | Campos / reglas |
|------|-------|-----------------|
| `SalesGrouping` | enum | `DAY` (máx. 366 días), `WEEK` (1.096), `MONTH` (1.096). |
| `SalesInterval` | record | `LocalDate start`, `LocalDate end` (inclusivos), `BigDecimal amount`, `long orders`, `long units`. Invariantes: `start ≤ end`; montos y conteos ≥ 0. |
| `SalesSeries` | record | `LocalDate from`, `LocalDate to`, `SalesGrouping groupBy`, `List<SalesInterval> intervals`, `BigDecimal totalAmount`, `long totalOrders`, `long totalUnits`, `BigDecimal averageTicket`. Fábricas: `boundaries(from, to, groupBy, zone)` → lista de instantes (n + 1); `of(from, to, groupBy, List<SalesBucketRow>)` → intervalos sin huecos (0 donde no hay fila), totales y ticket = `totalAmount / totalOrders` `HALF_UP` a escala 0 (0 sin órdenes). Semanas lunes–domingo y meses recortados al rango. |
| `SalesBucketRow` | record (proyección) | `int bucket` (1..n), `BigDecimal amount`, `long orders`, `long units`. |
| `BestSellerRow` | record (proyección) | `UUID productId`, `long units`, `BigDecimal amount`, `String lastTitle`. |
| `PendingCountRow` | record (proyección) | `String status`, `long count`. |
| `PendingOrderRow` | record (proyección) | `UUID id`, `String status`, `BigDecimal total`, `int totalQuantity`, `Instant waitingSince`. |
| `OrderReportRepository` | `Repository<Order, UUID>` | Consultas nativas (research R4, R6, R7, R11): `salesByBucket(List<Instant> bounds)` (método `default` que arma el literal `timestamptz[]` y delega en la consulta nativa, como `StockLevelRepository.findPage`), `bestSellers(Instant from, Instant to, int limit)`, `countPendingByStatus()`, `findLongestWaiting(int limit)`. Sin escrituras. |

## Módulo `inventory`

| Tipo | Clase | Campos / reglas |
|------|-------|-----------------|
| `LowStockSummary` (`application`) | record | `int threshold`, `long lowStockCount`, `long outOfStockCount`, `List<StockLevelItem> products` (≤ 10, orden `quantity`, `productId`). |
| `StockQueryService.lowStockSummary()` | método nuevo | Ver research R8. Sin productos publicados → conteos 0 y lista vacía. |
| `StockLevelRepository.count(maxQuantity, productIds)` | método nuevo | `count(*)` con los mismos filtros que `findPage` (literal `uuid[]`). |

## Vistas HTTP (detalle en [contracts/admin-reports.yaml](contracts/admin-reports.yaml))

| Ruta | Respuesta | Módulo |
|------|-----------|--------|
| `GET /api/v1/admin/reports/sales` | `SalesReportResponse` | `order` |
| `GET /api/v1/admin/reports/best-sellers` | `BestSellersReportResponse` | `order` |
| `GET /api/v1/admin/reports/pending-orders` | `PendingOrdersReportResponse` | `order` |
| `GET /api/v1/admin/reports/low-stock-products` | `LowStockReportResponse` | `inventory` |

Montos en CLP como enteros (`long`), igual que `AdminOrderSummaryResponse.total`. Fechas de
calendario `yyyy-MM-dd`; instantes ISO-8601 UTC.
