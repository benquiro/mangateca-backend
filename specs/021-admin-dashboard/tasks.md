---
description: "Task list for 021-admin-dashboard"
---

# Tasks: Admin Dashboard

**Input**: Design documents from `/specs/021-admin-dashboard/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/admin-reports.yaml](contracts/admin-reports.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan (research R14):
  - Unitarios sin Spring ni BD de `ReportPeriod` y `SalesSeries` (dinero, totales, fechas) (VI.2).
  - Seguridad: 401 sin token o con token inválido y 403 para `CUSTOMER` en las 4 rutas (VI.3, FR-001).
  - Flujo feliz con PostgreSQL de cada informe y un test por cada escenario Given-When-Then de
    `spec.md` (tabla «Trazabilidad escenarios → tests»), más solo lectura (SC-005), migración `V12` y
    rendimiento (SC-003).
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT` y `FlywayMigrationIT` **ya existen**: no
  se genera tarea; corren en cada checkpoint y MUST seguir en verde. Ninguna dependencia entre
  módulos cambia (`order → catalog` e `inventory → catalog` ya existen).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient`
  + `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` + `RestTestClient`,
  como `AdminOrderSearchIT` y `StockLevelListIT`. Tokens con `TestTokens.token(subject, List.of("ADMIN"), email)`
  y `List.of("CUSTOMER")`. Errores con `ProblemDetailsAssertions`.
- **«Hoy» en los IT de `order`**: `@Import(OrderTestClockConfiguration.class)` y `MutableClock` fijado
  en `2026-11-12T15:00:00Z` (hoy en Santiago = 2026-11-12; últimos 30 días = 2026-10-14..2026-11-12).
- **Aislamiento (la BD se comparte entre IT)**: los IT de `order` llaman a `OrderTestData.clear()` en
  `@BeforeEach` y `@AfterEach` (las cifras de ventas y pendientes son globales); `LowStockReportIT`
  limpia el catálogo con `CatalogTestData.clear()` como `StockLevelListIT`.
- **Venta (research R3)**: `orders.status IN ('PAID','SHIPPED','DELIVERED')`, fechada por
  `order_status_changes.changed_at` de la fila `status = 'PAID'`. **Nunca** consultar `refunds` ni
  `payment_attempts` para decidir si cuenta.
- **Zona horaria (research R4)**: las reglas de zona viven **solo en Java**
  (`OrderSearchCriteria.STORE_ZONE`, `LocalDate.atStartOfDay(zone)`); SQL agrega con `width_bucket`
  sobre un literal `timestamptz[]`. **Nunca** `AT TIME ZONE` ni `date_trunc` en las consultas de producción.
- **Transacciones y seguridad (research R9)**: `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)`
  y `@PreAuthorize("hasRole('ADMIN')")` en `OrderReportService` y `StockQueryService`, a nivel de clase
  (convención de `AdminOrderService` y `StockQueryService`). Sin caché, sin eventos, sin escrituras.
- **Sin tests de validaciones simples** (Constitución VI, MAY / SHOULD NOT): no se prueban fecha mal
  formada, `groupBy` desconocido ni `limit` no numérico; solo los 400 que pide la spec (`from > to`,
  máximo de días, `limit` fuera de 1..50). `SalesReportIndexMigrationIT` se mantiene por la convención
  de un `*MigrationIT` por migración (`persistence/`).
- **Nombres de la API** (contrato): parámetros → `from`, `to`, `groupBy` (`DAY`|`WEEK`|`MONTH`), `limit`;
  respuestas → `SalesReportResponse {from, to, groupBy, intervals[{start, end, amount, orders, units}],
  totals {amount, orders, units, averageTicket}}`, `BestSellersReportResponse {from, to, items[{productId,
  title, units, amount}]}`, `PendingOrdersReportResponse {paidCount, pendingPaymentCount, totalCount,
  orders[{id, status, total, totalQuantity, waitingSince}]}`, `LowStockReportResponse {threshold,
  lowStockCount, outOfStockCount, products[{productId, title, quantity}]}`. `operationId`:
  `adminGetSalesReport`, `adminGetBestSellersReport`, `adminGetPendingOrdersReport`,
  `adminGetLowStockReport`; tag `Admin Dashboard`.
- **Tipo de problema** (`urn:mangateca:problem:`): `invalid-report-period` (400, detalle constante
  «El período del informe no es válido.», `errors: [{field: "from", message}]`). Fecha mal formada,
  `groupBy` desconocido y `limit` fuera de 1..50 siguen el manejo existente de `GlobalExceptionHandler`
  (400 con su campo).
- **Dinero**: `BigDecimal` en dominio y aplicación; `long` CLP solo en los DTO HTTP, con la misma
  conversión que usa `OrderMapper` para `AdminOrderSummaryResponse.total`.
- **Archivos que no se modifican** (plan): `SecurityConfiguration`, `GlobalExceptionHandler`,
  `OrderRepository`, `AdminOrderService`, `StockQueryService.list`, V1–V11, semilla V1–V6, `pom.xml`
  ni los contratos HTTP de 005, 007 y 008.
- **Sin PII en logs**: no se registra el contenido de los informes; sin métricas nuevas.
- **Fuera de alcance** (spec): exportación, comparación de períodos, filtros por género/editorial/serie,
  métricas de clientes, alertas, endpoint combinado, caché, interfaz visual.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias**. **Nunca** en tareas que tocan `OrderReportRepository`,
  `OrderReportService`, `OrderReportMapper` o `AdminReportController` (compartidos por US1–US3).
- **[USn]**: historia de `spec.md` (US1 ventas, US2 pendientes, US3 más vendidos, US4 stock bajo).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (005)**» marca un archivo existente de la feature 005 (análogo para otras).
- Abreviaturas de ruta: `order/` = `src/main/java/com/mangateca/api/order/`,
  `inventory/` = `src/main/java/com/mangateca/api/inventory/`,
  `torder/` = `src/test/java/com/mangateca/api/order/`,
  `tinventory/` = `src/test/java/com/mangateca/api/inventory/`,
  `tapi/` = `src/test/java/com/mangateca/api/`. Las demás rutas son completas desde la raíz.

---

## Phase 1: Setup (migración V12)

**Purpose**: índice parcial sobre el instante de pago (research R10). Sin datos.

- [X] T001 [TEST] Crear `SalesReportIndexMigrationIT` (JDBC directo, mismo estilo que `AdminAuditMigrationIT`): V12 aplicada (`flyway_schema_history` contiene la versión `12` con éxito); existe el índice `order_status_changes_paid_at_idx` en la tabla `order_status_changes`; su `pg_indexes.indexdef` contiene la columna `changed_at` y el predicado `WHERE` sobre `status` con `'PAID'`. Debe fallar hasta T002. — `tapi/persistence/SalesReportIndexMigrationIT.java` — data-model «Cambio de esquema»; research R10
- [X] T002 [MIGRATION] Crear `V12__sales_report_index.sql` con exactamente: comentario `-- Feature 021: instante de pago por rango para los informes de ventas y más vendidos (research R10).` y `CREATE INDEX order_status_changes_paid_at_idx ON order_status_changes (changed_at) WHERE status = 'PAID';`. Si `FlywayMigrationIT` fija la última versión (V11), actualizarla a V12. T001, `SchemaDriftIT` y `FlywayMigrationIT` en verde. — `src/main/resources/db/migration/V12__sales_report_index.sql` — research R10; Constitución IV

**Checkpoint**: `./mvnw verify -Dit.test='SalesReportIndexMigrationIT,FlywayMigrationIT,SchemaDriftIT'` en verde.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: período del informe con valores por defecto y validación, su error 400, el esqueleto
de servicio/repositorio/controlador/mapper de `order` y el soporte de tests compartido. Al cerrar la
fase no hay rutas nuevas todavía; 001–020 siguen en verde.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase (US4 solo necesita T007).

### Período del informe (tests obligatorios VI.2, test-first)

- [X] T003 [P] [TEST] Crear `ReportPeriodTests` (unitario, sin Spring), con `today = 2026-11-12`: (1) `resolve(null, null, today, 366, …)` → `2026-10-14..2026-11-12`; (2) solo `to = 2026-11-05` → `from = 2026-10-07`; (3) solo `from = 2026-11-01` → `to = today`; (4) `from = 2026-11-07, to = 2026-11-01` → `InvalidReportPeriodException` con `errors[0].field == "from"`; (5) solo `from = 2026-12-01` (posterior a hoy) → misma excepción en `from`; (6) máximo 366 con ambos extremos incluidos: `2025-11-12..2026-11-12` (366 días) se acepta y `2025-11-11..2026-11-12` (367) se rechaza en `from`, con un mensaje que contiene `366` y el contexto recibido (p. ej. `groupBy=DAY`); (7) máximo 1.096: `2023-11-13..2026-11-12` se acepta y `2023-11-12..2026-11-12` se rechaza; (8) fechas futuras `2026-11-10..2026-11-20` se aceptan; (9) `startInclusive()` de `2026-11-01..2026-11-01` = `2026-11-01T03:00:00Z` y `endExclusive()` = `2026-11-02T03:00:00Z`; (10) un rango que incluye `2026-09-06` (el día empieza a la 01:00 en Santiago) tiene `startInclusive()` = `2026-09-06T04:00:00Z`; (11) el constructor canónico rechaza `from > to` con `IllegalArgumentException`. Debe fallar hasta T005. — `torder/application/ReportPeriodTests.java` — FR-007, FR-009, FR-010; research R5
- [X] T004 [P] [CODE] Crear `InvalidReportPeriodException extends ErrorResponseException`: estado 400, tipo `urn:mangateca:problem:invalid-report-period`, detalle «El período del informe no es válido.», propiedad `errors` con un único elemento `{field: "from", message}` en el mismo formato que `GlobalExceptionHandler.FieldErrorItem` (reutilizar ese record si `order` puede usarlo; si no, un `Map` con las claves `field` y `message`). Mismo estilo que `OrderStatusConflictException`. — `order/application/InvalidReportPeriodException.java` — FR-009; research R5
- [X] T005 [CODE] Crear el record `ReportPeriod(LocalDate from, LocalDate to)`: constructor compacto con `Objects.requireNonNull` y `from ≤ to` (`IllegalArgumentException`); fábrica `static ReportPeriod resolve(@Nullable LocalDate from, @Nullable LocalDate to, LocalDate today, int maxDays, String context)`: `to` por defecto `today`; `from` por defecto `to − 29 días`; `from > to` → `InvalidReportPeriodException` con «"from" no puede ser posterior a "to"»; `to − from + 1 > maxDays` → `InvalidReportPeriodException` con `"el rango no puede superar " + maxDays + " días" + context` (el servicio pasa `" con groupBy=DAY"` o `""`; amplía la firma de data-model para nombrar la agrupación como pide research R5); fechas futuras aceptadas. `Instant startInclusive()` = `from.atStartOfDay(OrderSearchCriteria.STORE_ZONE).toInstant()`; `Instant endExclusive()` = `to.plusDays(1).atStartOfDay(STORE_ZONE).toInstant()`. T003 en verde. — `order/application/ReportPeriod.java` — FR-007, FR-009, FR-010; Constitución II

### Esqueleto de `order` y soporte de tests

- [X] T006 [CODE] Crear los esqueletos compartidos por US1–US3, sin métodos de negocio todavía: (a) `OrderReportRepository extends Repository<Order, UUID>` (Spring Data, sin escrituras, Javadoc «consultas nativas de solo lectura para los informes; research R4, R6, R7, R11»); (b) `OrderReportService` `@Service` con `@PreAuthorize("hasRole('ADMIN')")` y `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)` a nivel de clase, inyectando `OrderReportRepository`, `CatalogProducts` y `Clock`, con `private LocalDate today()` = `LocalDate.now(clock.withZone(OrderSearchCriteria.STORE_ZONE))`; (c) `AdminReportController` `@RestController @RequestMapping("/api/v1/admin/reports")` con `@Tag(name = "Admin Dashboard")` y `@SecurityRequirement` como `AdminOrderController`; (d) `OrderReportMapper` MapStruct con la misma configuración que `OrderMapper`. Compila; `ModularityTests` en verde. — `order/domain/OrderReportRepository.java`, `order/application/OrderReportService.java`, `order/web/AdminReportController.java`, `order/web/OrderReportMapper.java` — plan «Project Structure»; research R1, R9, R11
- [X] T007 [P] [TEST] Ampliar el soporte de tests (sin cambiar el comportamiento de los métodos existentes): **Modifica (007)** `OrderTestData`: (a) sobrecarga `order(customerId, email, status, createdAt, paidAt, quantities, unitPrices, titles)` donde `titles` es `Map<UUID, String>` (título congelado de cada línea) y la fila `PAID` del historial y el intento `APPROVED` usan `paidAt`; `SHIPPED` en `paidAt + 1 día` y `DELIVERED` en `paidAt + 2 días`; el método existente delega con `paidAt = createdAt` y títulos `"Producto " + posición`; (b) `refundedOrder(customerId, email, createdAt, paidAt, quantities, unitPrices)`: orden `CANCELLED` con `cancellation_reason = 'ADMIN'`, historial `PENDING_PAYMENT → PAID (paidAt) → CANCELLED (paidAt + 1 día, ADMIN)`, intento `APPROVED` y fila en `refunds` (columnas de V8: `payment_attempt_id`, `amount = total`, `gateway_reference`, `refunded_at`), coherente con `Order.cancelByAdmin`; (c) `String snapshotHash()` = `md5` de `orders`, `order_lines`, `order_status_changes`, `payment_attempts` y `refunds` ordenados por `id` (quickstart §4). **Modifica (005)** `InventoryTestData`: `String snapshotHash()` de `stock_levels` y `stock_movements`. **Modifica (007)** `OrderClient`: `report(String name, String query, @Nullable String token)` = `GET /api/v1/admin/reports/{name}?{query}`. Los IT de `order` e `inventory` existentes siguen en verde. — `torder/support/OrderTestData.java`, `torder/support/OrderClient.java`, `tinventory/support/InventoryTestData.java` — SC-002, SC-005; research R14

**Checkpoint**: `./mvnw verify` en verde (sin rutas nuevas).

---

## Phase 3: User Story 1 - Ver las ventas de un período (Priority: P1) 🎯 MVP

**Goal**: `GET /api/v1/admin/reports/sales` devuelve la serie completa del rango por día, semana o mes,
con totales y ticket promedio.

**Independent Test**: con órdenes pagadas en distintos días, pedir las ventas de un rango agrupadas por
día y comprobar los totales de cada día y del rango contra el cálculo manual (`SalesReportIT`).

### Tests for User Story 1 ⚠️

- [X] T008 [P] [US1] [TEST] Crear `SalesSeriesTests` (unitario, sin Spring), con `zone = America/Santiago`: (1) `boundaries(2026-11-01, 2026-11-07, DAY)` → 8 instantes, el primero `2026-11-01T03:00:00Z`, el último `2026-11-08T03:00:00Z`; (2) `WEEK` del miércoles `2026-11-04` al viernes `2026-11-20` → intervalos `[11-04..11-08]`, `[11-09..11-15]`, `[11-16..11-20]` (lunes a domingo, extremos recortados); (3) `MONTH` de `2026-09-15` a `2026-11-10` → `[09-15..09-30]`, `[10-01..10-31]`, `[11-01..11-10]`; (4) rango de un día → 1 intervalo; (5) el intervalo diario de `2026-04-04` dura 25 h y el de `2026-09-06` 23 h (diferencia entre límites consecutivos; el de `2026-09-06` empieza en `2026-09-06T04:00:00Z`); (6) `of(…, DAY, rows)` con filas para los buckets 3 (`10000`, 1, 2) y 5 (`5000`, 1, 1) en `2026-11-01..07` → 7 intervalos, los demás con `0/0/0`, totales `15000/2/3`, ticket `7500` (escenario US1-1); (7) ticket `HALF_UP` a escala 0: `10001/2 = 5001`, `10000/3 = 3333`; sin órdenes → totales 0 y ticket `0`; (8) `SalesInterval` rechaza `start > end` y montos o conteos negativos con `IllegalArgumentException`; `of` rechaza un `bucket` fuera de `1..n`; (9) topes: `WEEK` en 1.096 días → ≤ 158 intervalos; `MONTH` en 1.096 días → ≤ 37. Debe fallar hasta T010–T011. — `torder/domain/SalesSeriesTests.java` — FR-007, FR-008; Edge Cases (un día, semanas, meses, huecos, sin ventas, medianoche); research R4
- [X] T009 [P] [US1] [TEST] Crear `SalesReportIT` (HTTP, `MutableClock` en `2026-11-12T15:00:00Z`, `OrderTestData.clear()` antes y después), con `@DisplayName` por escenario: (1) **US1-1** orden pagada `2026-11-03` total `10000` y 2 unidades, otra `2026-11-05` total `5000` y 1 unidad; `?from=2026-11-01&to=2026-11-07&groupBy=DAY` → 7 intervalos con las cifras del escenario y `totals {amount: 15000, orders: 2, units: 3, averageTicket: 7500}` (comparar con el ejemplo del contrato); (2) **US1-2** creada `2026-10-31T23:00-03:00`, pagada `2026-11-01T00:30` hora de Santiago (`2026-11-01T03:30:00Z`) → cuenta en `?from=2026-11-01&to=2026-11-30&groupBy=MONTH` y no en `?from=2026-10-01&to=2026-10-31`; (3) **US1-3** una `PENDING_PAYMENT` y una `CANCELLED` sin pago en el rango → totales 0; (4) **US1-4** una `DELIVERED` (pago `2026-11-03`, envío y entrega en días siguientes) → 1 orden solo en el intervalo del `2026-11-03`; (5) **US1-5** `refundedOrder` pagada en el rango → no suma en ningún período (rango amplio) ni por día; (6) **US1-6** sin parámetros → `from = 2026-10-14`, `to = 2026-11-12`, `groupBy = DAY`, 30 intervalos; (7) **US1-7** `?from=2026-11-07&to=2026-11-01` y `?from=2025-11-11&to=2026-11-12` (367 días, DAY) → 400 `invalid-report-period` con `errors[0].field = "from"`; (8) **US1-8** `?from=2024-11-13&to=2026-11-12` → `MONTH` 200 con 25 intervalos (`2024-11-13..2024-11-30` primero, `2026-11-01..2026-11-12` último), `WEEK` 200 y `DAY` 400 en `from`; (9) bordes: pago exactamente a `2026-11-03T03:00:00Z` (medianoche de Santiago) → intervalo `2026-11-03`; `?from=2026-11-10&to=2026-11-20` → 200 con días futuros en 0; (10) **SC-005** `OrderTestData.snapshotHash()` idéntico antes y después de todas las consultas. Debe fallar hasta T015. — `torder/SalesReportIT.java` — US1-1…US1-8; FR-004–FR-009, FR-017; SC-002, SC-005

### Implementation for User Story 1

- [X] T010 [P] [US1] [CODE] Crear en `order.domain`: enum `SalesGrouping` (`DAY(366)`, `WEEK(1096)`, `MONTH(1096)`, con `int maxDays()`); record `SalesInterval(LocalDate start, LocalDate end, BigDecimal amount, long orders, long units)` con constructor compacto (`start ≤ end`; `amount`, `orders`, `units` ≥ 0; `IllegalArgumentException`); record de proyección `SalesBucketRow(int bucket, BigDecimal amount, long orders, long units)`. — `order/domain/SalesGrouping.java`, `order/domain/SalesInterval.java`, `order/domain/SalesBucketRow.java` — data-model `order.domain`; research R11
- [X] T011 [US1] [CODE] Crear el record `SalesSeries(LocalDate from, LocalDate to, SalesGrouping groupBy, List<SalesInterval> intervals, BigDecimal totalAmount, long totalOrders, long totalUnits, BigDecimal averageTicket)` (lista inmutable): `static List<Instant> boundaries(from, to, groupBy, ZoneId zone)` → inicios de cada intervalo (`DAY`: cada fecha; `WEEK`: `from` y luego cada lunes `with(TemporalAdjusters.next(MONDAY))`; `MONTH`: `from` y luego cada día 1) más el inicio del día siguiente a `to`, todos con `atStartOfDay(zone)`; `static SalesSeries of(from, to, groupBy, List<SalesBucketRow> rows)` → un intervalo por inicio con `end = min(siguienteInicio − 1, to)`, cifras de la fila con ese `bucket` (1-based) o 0, totales sumados y `averageTicket = totalAmount.divide(totalOrders, 0, RoundingMode.HALF_UP)` (`BigDecimal.ZERO` sin órdenes); `bucket` fuera de `1..n` → `IllegalArgumentException`. T008 en verde. — `order/domain/SalesSeries.java` — FR-007, FR-008; research R4
- [X] T012 [US1] [CODE] Añadir a `OrderReportRepository` la consulta de ventas por intervalo, con el patrón de `StockLevelRepository.findPage`/`findPageNative` (método `default` que construye el literal y nativo con `@Query(nativeQuery = true)`): `default List<SalesBucketRow> salesByBucket(List<Instant> bounds)` arma `{2026-11-01T03:00:00Z,…}` con `Instant.toString()` y llama a `salesByBucketNative(String bounds)`: `SELECT CAST(width_bucket(c.changed_at, b.bounds) AS integer) AS bucket, CAST(sum(o.total) AS numeric) AS amount, count(*) AS orders, CAST(sum(o.total_quantity) AS bigint) AS units FROM orders o JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID' CROSS JOIN (SELECT CAST(:bounds AS timestamptz[]) AS bounds) b WHERE o.status IN ('PAID','SHIPPED','DELIVERED') AND c.changed_at >= b.bounds[1] AND c.changed_at < b.bounds[array_length(b.bounds, 1)] GROUP BY 1 ORDER BY 1`. Columnas en el orden y tipo de `SalesBucketRow`. — `order/domain/OrderReportRepository.java` — FR-004, FR-005, FR-006; research R3, R4, R10, R11
- [X] T013 [US1] [CODE] Añadir `SalesSeries sales(@Nullable LocalDate from, @Nullable LocalDate to, @Nullable SalesGrouping groupBy)` a `OrderReportService`: agrupación por defecto `DAY`; `ReportPeriod.resolve(from, to, today(), grouping.maxDays(), " con groupBy=" + grouping)`; `SalesSeries.boundaries(…, STORE_ZONE)`; `salesByBucket`; `SalesSeries.of`. — `order/application/OrderReportService.java` — FR-004–FR-009; research R5, R9
- [X] T014 [US1] [CODE] Crear `SalesReportParams` (record, mismo estilo de enlace que `AdminOrderSearchParams`: `@Nullable @DateTimeFormat(iso = DATE) LocalDate from`, `to`, `@Nullable SalesGrouping groupBy`, `@ParameterObject`) y `SalesReportResponse(LocalDate from, LocalDate to, SalesGrouping groupBy, List<Interval> intervals, Totals totals)` con records anidados `Interval(LocalDate start, LocalDate end, long amount, long orders, long units)` y `Totals(long amount, long orders, long units, long averageTicket)`; `OrderReportMapper.toResponse(SalesSeries)` con la conversión `BigDecimal → long` de `OrderMapper`. — `order/web/SalesReportParams.java`, `order/web/SalesReportResponse.java`, `order/web/OrderReportMapper.java` — contrato `SalesReportResponse`
- [X] T015 [US1] [CODE] Añadir `GET /sales` a `AdminReportController` (`@Valid SalesReportParams`), con `@Operation(operationId = "adminGetSalesReport", summary = "Ventas por período (US1)")` y respuestas 200/400/401/403 como en el contrato. T009 en verde. — `order/web/AdminReportController.java` — FR-003, FR-007; contrato `/admin/reports/sales`

**Checkpoint**: `SalesReportIT` y `SalesSeriesTests` en verde; MVP entregable.

---

## Phase 4: User Story 2 - Ver las órdenes pendientes (Priority: P1)

**Goal**: `GET /api/v1/admin/reports/pending-orders` devuelve los conteos de `PAID` y `PENDING_PAYMENT`
y las 10 órdenes que más esperan.

**Independent Test**: con órdenes en cada estado, consultar el informe y comprobar los conteos y que las
más antiguas aparecen primero (`PendingOrdersReportIT`).

### Tests for User Story 2 ⚠️

- [X] T016 [P] [US2] [TEST] Crear `PendingOrdersReportIT` (HTTP, `MutableClock`, `OrderTestData.clear()`): (1) **US2-1** una orden en cada estado (`PENDING_PAYMENT`, `PAID`, `SHIPPED`, `DELIVERED`, `CANCELLED` y una `refundedOrder`) → `paidCount 1`, `pendingPaymentCount 1`, `totalCount 2`; (2) **US2-2** 15 pendientes (8 `PAID` y 7 `PENDING_PAYMENT`, instantes intercalados) → 10 elementos de la espera más antigua a la más reciente, cada uno con `id`, `status`, `total`, `totalQuantity` y `waitingSince` (ISO-8601 UTC); una `PAID` creada antes que todas pero pagada después aparece según su **pago**; una `PENDING_PAYMENT` según su **creación**; dos con el mismo `waitingSince` se ordenan por `id` ascendente; (3) **US2-3** sin pendientes → `0/0/0` y `orders: []`; (4) **SC-005** `snapshotHash()` idéntico antes y después. Debe fallar hasta T020. — `torder/PendingOrdersReportIT.java` — US2-1…US2-3; FR-015, FR-016, FR-017; SC-005

### Implementation for User Story 2

- [X] T017 [P] [US2] [CODE] Crear las proyecciones `PendingCountRow(String status, long count)` y `PendingOrderRow(UUID id, String status, BigDecimal total, int totalQuantity, Instant waitingSince)` en `order.domain`, y los records `PendingOrder(UUID id, OrderStatus status, BigDecimal total, int totalQuantity, Instant waitingSince)` y `PendingOrdersSummary(long paidCount, long pendingPaymentCount, long totalCount, List<PendingOrder> orders)` en `order.application` (constructor compacto: conteos ≥ 0, `totalCount == paidCount + pendingPaymentCount`, `orders.size() ≤ 10`, lista inmutable). — `order/domain/PendingCountRow.java`, `order/domain/PendingOrderRow.java`, `order/application/PendingOrder.java`, `order/application/PendingOrdersSummary.java` — data-model; FR-015, FR-016
- [X] T018 [US2] [CODE] Añadir a `OrderReportRepository`: `List<PendingCountRow> countPendingByStatus()` = `SELECT status, count(*) FROM orders WHERE status IN ('PENDING_PAYMENT','PAID') GROUP BY status`; `List<PendingOrderRow> findLongestWaiting(int limit)` = `SELECT o.id, o.status, CAST(o.total AS numeric), o.total_quantity, CASE WHEN o.status = 'PAID' THEN c.changed_at ELSE o.created_at END AS waiting_since FROM orders o LEFT JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID' WHERE o.status IN ('PENDING_PAYMENT','PAID') ORDER BY waiting_since ASC, o.id ASC LIMIT :limit`. — `order/domain/OrderReportRepository.java` — FR-015, FR-016; research R7
- [X] T019 [US2] [CODE] Añadir `PendingOrdersSummary pendingOrders()` a `OrderReportService`: conteos por estado (0 si falta la fila), `findLongestWaiting(10)` (constante `PENDING_LIMIT = 10`), `OrderStatus.valueOf` del estado. — `order/application/OrderReportService.java` — FR-015, FR-016; research R7, R9
- [X] T020 [US2] [CODE] Crear `PendingOrdersReportResponse(long paidCount, long pendingPaymentCount, long totalCount, List<Item> orders)` con `Item(UUID id, OrderStatus status, long total, int totalQuantity, Instant waitingSince)`; `OrderReportMapper.toResponse(PendingOrdersSummary)`; `GET /pending-orders` en `AdminReportController` con `operationId = "adminGetPendingOrdersReport"`. T016 en verde. — `order/web/PendingOrdersReportResponse.java`, `order/web/OrderReportMapper.java`, `order/web/AdminReportController.java` — FR-003; contrato `/admin/reports/pending-orders`

**Checkpoint**: `PendingOrdersReportIT` en verde; US1 sigue en verde.

---

## Phase 5: User Story 3 - Ver los productos más vendidos (Priority: P2)

**Goal**: `GET /api/v1/admin/reports/best-sellers` devuelve el ranking del rango con las mismas reglas de
venta de US1.

**Independent Test**: con ventas de varios productos en un rango, pedir el ranking y comprobar el orden y
las cifras de cada producto (`BestSellersReportIT`).

### Tests for User Story 3 ⚠️

- [X] T021 [P] [US3] [TEST] Crear `BestSellersReportIT` (HTTP, `MutableClock`, `OrderTestData.clear()` y `CatalogTestData` para los productos de catálogo, limpiando lo que crea): (1) **US3-1** en el rango, A 5 unidades / `50000`, B 8 / `40000`, C 5 / `60000` → orden `B, C, A`; dos productos con unidades y monto idénticos → por `productId` ascendente; (2) **US3-2** producto de catálogo con título actual «Nuevo» vendido con título congelado «Viejo» → `title = "Nuevo"`; un `productId` sin fila en catálogo vendido como «T1» y luego como «T2» dentro del rango, y como «T3» después de `to` → `title = "T2"` (último título del rango, FR-011); (3) **US3-3** 12 productos vendidos → 10 sin `limit`; `limit=50` → 12; `limit=0` y `limit=51` → 400 con campo `limit`; (4) **US3-4** las líneas de una `PENDING_PAYMENT`, una `CANCELLED` sin pago, una `refundedOrder` y una venta fuera del rango no cuentan; una `DELIVERED` cuenta una vez; (5) bordes: sin parámetros → `from = 2026-10-14`, `to = 2026-11-12`; período sin ventas → `items: []`; `from > to` y rango de 1.097 días → 400 `invalid-report-period` en `from`; 1.096 días → 200; (6) **SC-005** `snapshotHash()` idéntico. Debe fallar hasta T025. — `torder/BestSellersReportIT.java` — US3-1…US3-4; FR-005, FR-010, FR-011, FR-012; SC-002, SC-005

### Implementation for User Story 3

- [X] T022 [P] [US3] [CODE] Crear la proyección `BestSellerRow(UUID productId, long units, BigDecimal amount, String lastTitle)` en `order.domain` y el record `BestSeller(UUID productId, String title, long units, BigDecimal amount)` en `order.application` (`units ≥ 1`, `amount ≥ 1` como `minimum: 1` del contrato, título no vacío). — `order/domain/BestSellerRow.java`, `order/application/BestSeller.java` — data-model; FR-011
- [X] T023 [US3] [CODE] Añadir a `OrderReportRepository` `List<BestSellerRow> bestSellers(Instant from, Instant to, int limit)`: `SELECT l.product_id, CAST(sum(l.quantity) AS bigint) AS units, CAST(sum(l.subtotal) AS numeric) AS amount, (array_agg(l.title ORDER BY c.changed_at DESC, o.id DESC))[1] AS last_title FROM orders o JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID' JOIN order_lines l ON l.order_id = o.id WHERE o.status IN ('PAID','SHIPPED','DELIVERED') AND c.changed_at >= :from AND c.changed_at < :to GROUP BY l.product_id ORDER BY units DESC, amount DESC, l.product_id ASC LIMIT :limit`. — `order/domain/OrderReportRepository.java` — FR-005, FR-010, FR-011; research R6
- [X] T024 [US3] [CODE] Crear el record `BestSellersReport(ReportPeriod period, List<BestSeller> items)` (la respuesta debe informar `from`/`to` resueltos; `SalesSeries` ya los lleva, así que `sales` no cambia) y añadir `BestSellersReport bestSellers(@Nullable LocalDate from, @Nullable LocalDate to, int limit)` a `OrderReportService`: `ReportPeriod.resolve(from, to, today(), BEST_SELLERS_MAX_DAYS = 1096, "")`; `bestSellers(period.startInclusive(), period.endExclusive(), limit)`; títulos actuales con **una** llamada a `CatalogProducts.findAllById(ids)` (título de `ProductSnapshot`); si un id no está, `lastTitle`. — `order/application/OrderReportService.java`, `order/application/BestSellersReport.java` — FR-010, FR-011; research R6
- [X] T025 [US3] [CODE] Crear `BestSellersReportParams` (`from`, `to` como en `SalesReportParams`; `@Nullable @Min(1) @Max(50) Integer limit`, por defecto 10 en el controlador) y `BestSellersReportResponse(LocalDate from, LocalDate to, List<Item> items)` con `Item(UUID productId, String title, long units, long amount)`; `OrderReportMapper.toResponse(BestSellersReport)`; `GET /best-sellers` en `AdminReportController` con `operationId = "adminGetBestSellersReport"`. T021 en verde. — `order/web/BestSellersReportParams.java`, `order/web/BestSellersReportResponse.java`, `order/web/OrderReportMapper.java`, `order/web/AdminReportController.java` — FR-003, FR-012; contrato `/admin/reports/best-sellers`

**Checkpoint**: `BestSellersReportIT` en verde; US1 y US2 siguen en verde.

---

## Phase 6: User Story 4 - Ver los productos con stock bajo (Priority: P2)

**Goal**: `GET /api/v1/admin/reports/low-stock-products` informa umbral, conteo de stock bajo y de agotados
entre los productos publicados, y los 10 más críticos.

**Independent Test**: con productos publicados por encima, en y por debajo del umbral, consultar el
informe y comprobar el conteo y el orden (`LowStockReportIT`).

### Tests for User Story 4 ⚠️

- [X] T026 [P] [US4] [TEST] Crear `LowStockReportIT` (HTTP, `@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")`, limpieza con `CatalogTestData.clear()` como `StockLevelListIT`): (1) **US4-1** publicados con stock 0, 3, 5 y 6 → `threshold 5`, `lowStockCount 3`, `outOfStockCount 1`; (2) **US4-2** 12 publicados con stock bajo, con cantidades repetidas → 10 elementos por `quantity` ascendente y, a igual cantidad, `productId` ascendente, cada uno con `productId`, `title` y `quantity`; (3) **US4-3** un `DRAFT` y un `UNPUBLISHED` con stock 0 → ni se cuentan ni aparecen; (4) sin productos publicados → `0/0` y `products: []`; (5) **SC-005** `InventoryTestData.snapshotHash()` idéntico. Debe fallar hasta T030. — `tinventory/LowStockReportIT.java` — US4-1…US4-3; FR-013, FR-014, FR-017; SC-005

### Implementation for User Story 4

- [X] T027 [P] [US4] [CODE] **Modifica (005)** `StockLevelRepository`: `long countNative(int maxQuantity, boolean allProducts, String productIds)` nativo con el mismo `WHERE` que el `countQuery` de `findPageNative`, y `default long count(@Nullable Integer maxQuantity, @Nullable Set<UUID> productIds)` que arma el literal `uuid[]` igual que `findPage` (extraer el armado del literal a un método privado compartido si no lo está ya). `findPage` y `findPageNative` no cambian. — `inventory/domain/StockLevelRepository.java` — FR-013; research R8
- [X] T028 [P] [US4] [CODE] Crear el record `LowStockSummary(int threshold, long lowStockCount, long outOfStockCount, List<StockLevelItem> products)` (constructor compacto: `threshold ≥ 0`, `0 ≤ outOfStockCount ≤ lowStockCount`, `products.size() ≤ 10`, lista inmutable). — `inventory/application/LowStockSummary.java` — data-model `inventory`; FR-013, FR-014
- [X] T029 [US4] [CODE] **Modifica (005)** `StockQueryService`: `LowStockSummary lowStockSummary()`, sin anotaciones propias: hereda `@PreAuthorize("hasRole('ADMIN')")` y `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)` de la clase (líneas 28–29); `ids = catalogProducts.findIdsByStatus(PUBLISHED)`; vacío → `new LowStockSummary(threshold, 0, 0, List.of())` sin consultar stocks; si no, `findPage(threshold, ids, PageRequest.of(0, 10))` (orden `quantity, product_id`; `totalElements` = `lowStockCount`), `count(0, ids)` = `outOfStockCount`, y títulos con la misma lectura de `CatalogProducts` que usa `list` para armar `StockLevelItem`. `list` no cambia. — `inventory/application/StockQueryService.java` — FR-013, FR-014; research R8, R9
- [X] T030 [US4] [CODE] Crear `LowStockReportResponse(int threshold, long lowStockCount, long outOfStockCount, List<Item> products)` con `Item(UUID productId, String title, int quantity)`; **Modifica (005)** `InventoryMapper.toResponse(LowStockSummary)`; crear `AdminLowStockReportController` (`GET /api/v1/admin/reports/low-stock-products`, `@Tag(name = "Admin Dashboard")`, `operationId = "adminGetLowStockReport"`, respuestas 200/401/403). T026, `StockLevelListIT` y `StockQueryIT` en verde. — `inventory/web/LowStockReportResponse.java`, `inventory/web/InventoryMapper.java`, `inventory/web/AdminLowStockReportController.java` — FR-003, FR-013, FR-014; contrato `/admin/reports/low-stock-products`

**Checkpoint**: `LowStockReportIT` en verde; las cuatro rutas responden.

---

## Phase 7: Seguridad y rendimiento (transversal)

**Purpose**: FR-001/SC-004 en las 4 rutas y SC-003 con volumen real.

- [X] T031 [P] [TEST] Crear `AdminReportSecurityIT` (ubicado en `order`, junto a `AdminOrderSecurityIT`, porque tres de las cuatro rutas son de `order`; ajusta la ruta `reports/` del plan a la convención por módulo): para cada una de `/api/v1/admin/reports/{sales, best-sellers, pending-orders, low-stock-products}` → 401 sin token, 401 con token inválido, 403 con `CUSTOMER`, 200 con `ADMIN`. — `torder/AdminReportSecurityIT.java` — FR-001; SC-004; Constitución V, VI.3
- [X] T032 [P] [TEST] Crear `AdminReportPerformanceIT` (mismo patrón que `AdminAuditPerformanceIT`: inserción masiva por SQL, calentamiento y `Duration` por consulta con mensaje en el `as`): 10.000 productos publicados con `stock_levels` (columnas de catálogo según `CatalogTestData`/V2), 100.000 órdenes con `generate_series` repartidas en 1.096 días (mezcla de `PAID`, `SHIPPED`, `DELIVERED`, `PENDING_PAYMENT` y `CANCELLED`, con su fila `PAID` en `order_status_changes` cuando aplica y 1–3 líneas); vía HTTP con `ADMIN`, cada una bajo 2 s: ventas `DAY` 366 días, ventas `MONTH` 1.096 días, ventas `WEEK` 1.096 días, más vendidos 1.096 días con `limit=50`, pendientes, stock bajo. Limpia lo que inserta. — `torder/AdminReportPerformanceIT.java` — SC-003; research R10

**Checkpoint**: `./mvnw verify -Dit.test='AdminReportSecurityIT,AdminReportPerformanceIT'` en verde.

---

## Phase 8: Datos semilla (CLAUDE.md, desde 011)

**Purpose**: la semilla `V4` existente muestra datos en los cuatro informes (research R13; sin versión
semilla nueva) y sus cifras se cruzan con un cálculo SQL independiente (SC-002).

- [X] T033 [TEST] **Modifica (011)** `SeedDataIT` (leer antes `docs/seed-data.md` y `db/seed/V4__orders_and_inventory.sql`; invocar los informes con el mismo mecanismo que ya use el archivo: HTTP con token `ADMIN` o servicio con `SecurityContext` de `ADMIN`): para el rango `hoy − 119 .. hoy`, los `totals` de ventas por `DAY`, `WEEK` y `MONTH` coinciden entre sí y con un SQL independiente sobre la semilla (órdenes `PAID/SHIPPED/DELIVERED` con fila `PAID` en el rango; en el test sí se permite `AT TIME ZONE 'America/Santiago'` para calcular la fecha); al menos 3 intervalos diarios con ventas; las órdenes reembolsadas 1017 y 1027 no suman; el ranking de más vendidos (`limit=50`) coincide en orden, unidades y montos con el SQL independiente (sin fijar el nombre del primero en el test); `paidCount` = 5 (órdenes 4, 1018, 1020, 1024, 1028) y `pendingPaymentCount` coincide con el conteo SQL en el momento de la consulta; el informe de stock bajo informa `threshold 5`, `outOfStockCount ≥ 2` con *The Walking Dead, Vol. 1* y *Saga, Vol. 2*, y *Tokyo Ghoul, Vol. 1* en la lista, sin borradores ni despublicados. La carga completa de la semilla (con V12) MUST pasar. — `tapi/platform/seed/SeedDataIT.java` — SC-002; spec «Assumptions» (semilla); CLAUDE.md
- [X] T034 [P] [DOC] **Modifica (011)** `docs/seed-data.md`: sección «Panel de administración» con qué muestra cada informe sobre la semilla (órdenes que suman y rango aproximado de fechas; las que se excluyen y por qué: 1017 y 1027 reembolsadas, canceladas sin pago, `PENDING_PAYMENT`; las 5 `PAID` pendientes de despacho; las `PENDING_PAYMENT` 6 y 1021 que vencen 30 minutos después de la carga; productos agotados y con stock bajo publicados), los `curl` de ejemplo de quickstart §3 y la nota de que la feature no añade versión semilla. — `docs/seed-data.md` — CLAUDE.md; research R13

---

## Phase 9: Polish & Cross-Cutting Concerns

- [X] T035 [DOC] Contrastar `/v3/api-docs` con [contracts/admin-reports.yaml](contracts/admin-reports.yaml): 4 operaciones, `operationId`, tag, parámetros (`from`, `to`, `groupBy`, `limit` con `minimum 1`/`maximum 50`/`default 10`), códigos de estado y `required` de los 4 esquemas de respuesta; corregir anotaciones springdoc (no el contrato) ante discrepancias, salvo error real del contrato, que se anota en «Notas de implementación». — `order/web/AdminReportController.java`, `order/web/*ReportResponse.java`, `inventory/web/AdminLowStockReportController.java`, `inventory/web/LowStockReportResponse.java` — Constitución DoD (OpenAPI)
- [X] T036 [DOC] Ejecutar [quickstart.md](quickstart.md) §1 (`./mvnw verify` sin advertencias, carga completa de la semilla incluida), §3 escenarios 1–9 y §4 (hash de `orders` y `stock_levels` idéntico); marcar tareas completadas y anotar desviaciones en «Notas de implementación». — `specs/021-admin-dashboard/tasks.md` — SC-001–SC-005; CLAUDE.md (semilla antes del commit)

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 Setup V12 (T001–T002)
   └─▶ Phase 2 Foundational (T003–T007)
          ├─▶ Phase 3 US1 ventas (T008–T015)           🎯 MVP
          ├─▶ Phase 4 US2 pendientes (T016–T020)
          ├─▶ Phase 5 US3 más vendidos (T021–T025)
          └─▶ Phase 6 US4 stock bajo (T026–T030)       (solo necesita T007)
                 (US1–US4 independientes entre sí en comportamiento)
                        └─▶ Phase 7 Seguridad y rendimiento (T031–T032)   (necesita las 4 rutas)
                               └─▶ Phase 8 Semilla (T033–T034)
                                      └─▶ Phase 9 Polish (T035–T036)
```

Archivos compartidos por US1–US3 (aplicar en serie si se trabaja en paralelo):
`OrderReportRepository` (T012, T018, T023), `OrderReportService` (T013, T019, T024),
`OrderReportMapper` (T014, T020, T025) y `AdminReportController` (T015, T020, T025).

### Dentro de cada fase

- Setup: T001 → T002.
- Foundational: (T003, T004) → T005; T006 tras T005; T007 en paralelo con T003–T006.
- US1: (T008, T009) → T010 → T011 → T012 → T013 → T014 → T015.
- US2: (T016, T017) → T018 → T019 → T020.
- US3: (T021, T022) → T023 → T024 → T025.
- US4: (T026, T027, T028) → T029 → T030.
- Transversal: T031 y T032 en paralelo, tras T015, T020, T025 y T030.
- Semilla: T033 y T034 en paralelo.
- Polish: T035 → T036.

## Parallel Opportunities (por fase)

- Foundational: T003, T004 y T007.
- US1: T008 y T009 (tests) junto con T010.
- US2: T016 y T017.
- US3: T021 y T022.
- US4: T026, T027 y T028; toda la fase en paralelo con US1–US3 (módulo `inventory`, sin archivos compartidos).
- Transversal: T031 y T032. Semilla: T033 y T034.

### Parallel Example: User Story 4 junto a User Story 1

```text
Tras T007:
  T026 LowStockReportIT                     (tinventory/LowStockReportIT.java)
  T027 StockLevelRepository.count           (inventory/domain/StockLevelRepository.java)
  T028 LowStockSummary                      (inventory/application/LowStockSummary.java)
mientras, tras T005–T006:
  T008 SalesSeriesTests                     (torder/domain/SalesSeriesTests.java)
  T009 SalesReportIT                        (torder/SalesReportIT.java)
  T010 SalesGrouping, SalesInterval, SalesBucketRow (order/domain/…)
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T006 (`@PreAuthorize`), T029; `SecurityConfiguration` sin cambios | T031 |
| FR-002 | T006, T029 (`readOnly`, solo `GET`) | T009 (10), T016 (4), T021 (6), T026 (5) |
| FR-003 | T015, T020, T025, T030 (una ruta por bloque) | T031 |
| FR-004 | T012, T023 | T009 (2)(3)(4) |
| FR-005 | T012, T023 (filtro por estado) | T009 (5), T016 (1), T021 (4) |
| FR-006 | T012, T014, T023 | T009 (1), T021 (1) |
| FR-007 | T005, T011, T013 | T003, T008, T009 (2)(6)(8) |
| FR-008 | T011, T014 | T008 (6)(7), T009 (1) |
| FR-009 | T004, T005, T013 | T003 (4)–(7), T009 (7)(8) |
| FR-010 | T005, T024 | T003, T021 (5) |
| FR-011 | T023, T024 | T021 (1)(2) |
| FR-012 | T025 | T021 (3) |
| FR-013 | T027, T029 | T026 (1)(3)(4) |
| FR-014 | T029, T030 | T026 (2) |
| FR-015 | T018, T019 | T016 (1)(3) |
| FR-016 | T018, T019, T020 | T016 (2) |
| FR-017 | T006, T029 (sin caché, `REPEATABLE_READ`) | IT de cada informe (datos insertados justo antes de consultar) |

SC-001 (ventas del mes anterior en menos de 30 s) es de experiencia de usuario: lo cubre una sola
consulta `groupBy=MONTH` (T009 (2)); no requiere tarea propia. SC-002 → T009, T021, T033.
SC-003 → T001–T002, T032. SC-004 → T031. SC-005 → T009, T016, T021, T026.

## Trazabilidad escenarios → tests

| Escenario | Test |
|-----------|------|
| US1-1 … US1-8 | T009 (1)–(8); T008 (6) para US1-1 sin BD |
| US2-1 … US2-3 | T016 (1)–(3) |
| US3-1 … US3-4 | T021 (1)–(4) |
| US4-1 … US4-3 | T026 (1)–(3) |
| Edge Cases: un día, semanas recortadas, meses recortados, intervalos sin ventas, período sin ventas, fechas futuras, medianoche, reembolso posterior, expiración de pendientes, producto eliminado, cambios simultáneos | T008 (4), T008 (2), T008 (3), T008 (6), T008 (7) + T021 (5), T009 (9), T009 (9), T009 (5), T016 (1) (deja de contar al pasar a `CANCELLED`), T021 (2), T006/T029 (`REPEATABLE_READ`) |
| Días de 23 y 25 horas | T003 (10), T008 (5) |

## Implementation Strategy

### MVP (Setup + Foundational + US1)

Phase 1–3: el administrador ya puede responder «¿cuánto vendimos este mes?».

### Entrega incremental

1. Setup + Foundational → `./mvnw verify` (001–020 en verde, sin rutas nuevas).
2. US1 → ventas por período (MVP).
3. US2 → órdenes pendientes.
4. US3 → más vendidos.
5. US4 → stock bajo (puede ir en paralelo con 2–4).
6. Seguridad y rendimiento → semilla → Polish.

## Notes

- Commits sugeridos (agrupados por fase, Conventional Commits con IDs):
  1. `feat(order): add sales report with report period and paid-at index (T001–T015)`
  2. `feat(order): add pending orders and best sellers reports (T016–T025)`
  3. `feat(inventory): add low stock report (T026–T030)`
  4. `test(reports): cover admin reports security, performance and seed data (T031–T036)`
- El commit 1 incluye la migración `V12` (solo un índice, sin datos): revisarla como parte de esa unidad.
- La verificación que carga la semilla completa (`SeedDataIT`) MUST pasar antes de cada commit (CLAUDE.md).

## Notas de implementación (desviaciones)

- **T006 `today()`**: usa `LocalDate.ofInstant(clock.instant(), STORE_ZONE)` en vez de `clock.withZone(...)`, porque `MutableClock.withZone` de los IT lanza `UnsupportedOperationException`. Mismo resultado.
- **T007 `OrderTestData`**: la sobrecarga con `paidAt` pone `SHIPPED` en `paidAt + 1 día` y `DELIVERED` en `+ 2 días`; el método existente conserva su comportamiento (todos los cambios en `createdAt`) mediante un paso de duración cero interno.
- **T012 consulta de ventas**: el literal de límites va en `WITH b AS MATERIALIZED (SELECT CAST(:bounds AS timestamptz[]) AS bounds)` en vez de un `CROSS JOIN (SELECT …)`. Con parámetro enlazado PostgreSQL integra la subconsulta y convierte el literal en arreglo por cada fila: `groupBy=WEEK` a 1.096 días tardaba 2,3 s (SC-003); con el CTE, 67 ms.
- **T027/T029 stock bajo y defecto de la 005**: la consulta de `findPageNative` (feature 005) evaluaba `ANY (CAST(:productIds AS uuid[]))` por fila cuando el filtro de cantidad no era selectivo: 17 s con 10.000 productos y, según las estadísticas de la tabla, un cuelgue de minutos con los 70.000 de `StockLevelLargeStatusFilterIT` (se colgó 2 veces en `./mvnw verify`, con el proceso al 100 % de CPU en el conteo). Se corrigió **en la fuente**: `findPageNative` (consulta y `countQuery`) y el nuevo `countNative` usan `WITH ids AS MATERIALIZED (SELECT CAST(:productIds AS uuid[]) AS ids)`. El resultado es idéntico; solo cambia el plan. Esto toca el código de la 005 (`StockLevelRepository`), que el plan daba por intacto, porque el defecto bloqueaba SC-003 y la suite; `GET /admin/stock-levels?status=…` con muchos productos también queda corregido.
- **T032 rendimiento**: `AdminReportPerformanceIT` ejecuta `ANALYZE` tras insertar y de nuevo al limpiar para no dejar estadísticas de 100.000 filas en la BD compartida entre IT.
- **T033 `SeedDataIT`**: los cuatro tests nuevos van con `@Order(1..4)`, antes de los tests que pagan, despachan o crean órdenes (órdenes 30–39); si no, `paidCount` deja de ser 5 (la orden 6 se paga y la 4 se despacha).
- **T035 OpenAPI**: corregidos en anotaciones el tipo de `limit` (integer), los `required` de los 9 esquemas, el nombre `LowStockProductItem` y los valores de `status` de pendientes. Diferencias que se aceptan: `from`/`to`/`groupBy` salen `["string","null"]` (convención `@Nullable` del proyecto, igual que `/admin/orders`), `SalesGrouping` se publica en línea y no como componente, no se publican los `minimum: 0` ni `maxItems`, y springdoc añade la respuesta 429 de la feature 020.
- **T036 quickstart**: `./mvnw verify` completo en verde (1.967 tests, 0 fallos). Los escenarios 1–9 y la comprobación de solo lectura (§3, §4) los cubren `SalesReportIT`, `BestSellersReportIT`, `PendingOrdersReportIT`, `LowStockReportIT`, `AdminReportSecurityIT`, `SeedDataIT` (SQL independiente) y los hash `snapshotHash()` de SC-005; no se ejecutaron a mano con `curl` contra la aplicación. Se regeneró `docs/api/openapi.json` (4 rutas nuevas).
- **Contrato de tests**: no hay tests de mappers ni DTO (Constitución VI); la verificación de OpenAPI se hizo contra `/v3/api-docs` con un test temporal ya eliminado.
