# Research: Admin Dashboard

**Feature**: `021-admin-dashboard` | **Fecha**: 2026-11-12 | **Constitución**: v6.0.0

Estado del código verificado el 2026-11-12 (rutas relativas a `src/main/java/com/mangateca/api/`):

- `order` depende de `catalog`, `inventory` y `cart`; `inventory` depende de `catalog`
  (`package-info.java` de cada módulo). `CatalogProducts` (API pública de `catalog`) ya ofrece
  `findAllById` (título y estado) y `findIdsByStatus`.
- `order/domain/OrderStatus.canTransitionTo`: `PENDING_PAYMENT → PAID | CANCELLED`, `PAID → SHIPPED`,
  `SHIPPED → DELIVERED`. La única salida de `PAID` hacia `CANCELLED` es `Order.cancelByAdmin`
  (`:208`), que exige la referencia del reembolso cuando la orden estaba pagada.
- El instante de pago no es una columna de `orders`: es la fila `status = 'PAID'` de
  `order_status_changes` (`V7__create_orders.sql`), sin índice sobre `changed_at`.
- `order/application/OrderSearchCriteria` fija `STORE_ZONE = America/Santiago` y convierte días de
  calendario a instantes con `atStartOfDay(STORE_ZONE)` (resuelve los huecos de cambio de horario).
- `inventory/application/StockQueryService.list` (`:75`) ya lista stocks con filtros `lowStock` y
  `status`, ordenados por `(quantity, product_id)`, apoyado en `StockLevelRepository.findPage`, que
  pasa los IDs como un literal `uuid[]`. El umbral sale de `InventoryProperties.lowStockThreshold`.
- `/api/v1/admin/**` ya exige `ADMIN` en `platform/security/SecurityConfiguration` (`:118`).
- Los errores de validación salen del `GlobalExceptionHandler` como `ProblemDetail` con la propiedad
  `errors: [{field, message}]`.
- Migraciones `V1`–`V11`; semilla `db/seed/V1`–`V6`, con fechas relativas a `now()` repartidas en
  los 120 días previos.

## R1. Ubicación: sin módulo nuevo; cada bloque en el módulo dueño de sus datos

- **Decision**: ventas, más vendidos y órdenes pendientes viven en `order`; stock bajo vive en
  `inventory`. No se crea un módulo `dashboard`.
- **Rationale**: FR-003 pide bloques independientes; ninguno combina datos de dos módulos salvo el
  título actual del producto, que `order` e `inventory` ya leen de `catalog` por su API pública. Así
  no hacen falta fachadas nuevas ni dependencias nuevas entre módulos.
- **Alternatives considered**: módulo `dashboard` que dependa de `order`, `inventory` y `catalog`
  (exigiría exponer fachadas públicas de agregados en `order` e `inventory` solo para reenviarlas, sin
  ninguna composición entre bloques que lo justifique); consultas SQL cruzadas desde un módulo nuevo
  (violaría el Principio I a nivel de datos).

## R2. Rutas

- **Decision**: colección transversal `reports` bajo el espacio de administración, un recurso por
  bloque, todos con `GET`:
  - `GET /api/v1/admin/reports/sales` (`order`)
  - `GET /api/v1/admin/reports/best-sellers` (`order`)
  - `GET /api/v1/admin/reports/pending-orders` (`order`)
  - `GET /api/v1/admin/reports/low-stock-products` (`inventory`)
- **Rationale**: Principio IV exige segmentos de colección en plural y sin verbos; `reports` es la
  colección y cada informe se identifica por un nombre en plural. `/api/v1/admin/**` ya exige `ADMIN`.
- **Alternatives considered**: `/api/v1/admin/dashboard/...` (`dashboard` es singular y no es una
  propiedad única de un recurso, así que la Constitución no lo admite); `/api/v1/admin/metrics/...`
  (se confunde con las métricas de Actuator/Prometheus); un único endpoint con los cuatro bloques
  (FR-003 pide consultarlos por separado y nadie pidió el combinado).

## R3. Definición de venta e instante de pago (FR-004, FR-005, FR-006)

- **Decision**: una orden cuenta como venta si `orders.status IN ('PAID', 'SHIPPED', 'DELIVERED')`.
  Su instante de venta es `order_status_changes.changed_at` de la fila `status = 'PAID'`. Monto =
  `orders.total`; unidades = `orders.total_quantity`; en los más vendidos, `order_lines.quantity` y
  `order_lines.subtotal`.
- **Rationale**: como `PAID → CANCELLED` solo ocurre con reembolso (`Order.cancelByAdmin`), filtrar por
  estado excluye a la vez las órdenes impagas, las expiradas, las canceladas por el cliente y las
  reembolsadas (FR-005), sin consultar `refunds`. Usar el historial (y no `payment_attempts`) respeta
  «el instante en que pasó a PAGADA» y cuenta cada orden una sola vez aunque luego se envíe y entregue
  (US1-4).
- **Alternatives considered**: columna `paid_at` en `orders` (cambio de formato persistido con
  relleno de datos existentes, sin necesidad); instante del pago aprobado en `payment_attempts`
  (coincide hoy, pero no es la definición de la spec).

## R4. Intervalos y zona horaria (FR-007, FR-008, casos borde)

- **Decision**: Java calcula los intervalos del rango y sus límites como instantes; SQL agrega por
  intervalo con `width_bucket(changed_at, CAST(:bounds AS timestamptz[]))`.
  - Día: cada fecha del rango. Semana: lunes a domingo, con la primera y la última recortadas al
    rango. Mes: con el primero y el último recortados.
  - Límite de cada intervalo = `fecha.atStartOfDay(America/Santiago)`; el último límite es el inicio
    del día siguiente a `to`. Un día de 23 o 25 horas queda completo, y una orden pagada justo a la
    medianoche pertenece al día que empieza a esa hora.
  - La consulta devuelve solo los intervalos con ventas (número de intervalo, monto, órdenes,
    unidades); Java completa con 0 los demás, suma los totales y calcula el ticket promedio.
  - Ticket promedio = monto total / órdenes, redondeado `HALF_UP` a 0 decimales (el peso más
    cercano; 0,5 sube); 0 sin órdenes.
- **Rationale**: las reglas de zona horaria quedan solo en Java, igual que en el filtro de fechas de
  la 008 (`OrderSearchCriteria`), sin depender de que la tabla de zonas de PostgreSQL coincida con la
  de la JVM. La agregación sigue en la base: como máximo 367 límites y 366 filas de vuelta.
- **Alternatives considered**: `date_trunc(..., changed_at AT TIME ZONE 'America/Santiago')` (dos
  fuentes de reglas de zona); traer una fila por orden y agrupar en Java (hasta 100.000 filas por
  consulta, peor para SC-003).

## R5. Período del informe: valores por defecto y validación (FR-007, FR-009, FR-010)

- **Decision**: record `ReportPeriod(LocalDate from, LocalDate to)` en `order.application`, con
  fábrica `ReportPeriod.resolve(@Nullable from, @Nullable to, int maxDays, LocalDate today)`:
  - sin `to`, `to = today` (hoy en America/Santiago, desde el `Clock`); sin `from`,
    `from = to - 29 días`. Sin ninguno: los últimos 30 días incluido hoy.
  - `from` posterior a `to` → 400 en `from`; duración (`to - from + 1`, ambos extremos incluidos)
    mayor que `maxDays` → 400 en `from`, con un mensaje que nombra el máximo y la agrupación.
  - `maxDays`: `DAY` 366; `WEEK` y `MONTH` 1.096; más vendidos (sin agrupación) 1.096.
  - Las fechas futuras se aceptan.
- Los errores salen como `InvalidReportPeriodException` (`ErrorResponseException` 400, tipo
  `urn:mangateca:problem:invalid-report-period`, propiedad `errors: [{field: "from", message}]`,
  mismo formato que los errores de Bean Validation). El formato de fecha, `groupBy` desconocido y
  `limit` fuera de 1..50 se validan antes con Bean Validation / enlace de datos (400 con su campo).
- **Rationale**: los valores por defecto dependen de «hoy», que solo conoce la aplicación por el
  `Clock`; validar en el constructor del record, como `OrderSearchCriteria`, impide que exista un
  período inválido (Principio II). El error en `from` sigue la convención de `@ValidPeriod` de la 008.
- **Alternatives considered**: restricción de clase de Bean Validation con el `Clock` inyectado en el
  validador (duplica la resolución de valores por defecto en la capa web y en la de aplicación).

## R6. Más vendidos (FR-010, FR-011, FR-012)

- **Decision**: una consulta nativa agrega `order_lines` de las órdenes que cuentan como venta con
  pago en el rango, agrupa por `product_id`, ordena por `SUM(quantity) DESC, SUM(subtotal) DESC,
  product_id ASC` y aplica `LIMIT :limit`. También devuelve el último título congelado en el rango:
  `(array_agg(title ORDER BY changed_at DESC, order_id DESC))[1]`. El título mostrado es el actual
  de `CatalogProducts.findAllById` y, si el producto ya no existe, ese último título congelado.
- **Rationale**: 1 consulta + 1 lectura del catálogo por IDs (máximo 50), sin N+1. En `catalog`
  solo se borran productos que `isDeletable` permite (borradores), así que un producto vendido y luego
  borrado no debería darse; la regla del título congelado lo cubre de todos modos porque
  `order_lines.product_id` no tiene FK.
- **Alternatives considered**: último título de toda la historia, no solo del rango (subconsulta más
  sin escenario real que lo distinga).

## R7. Órdenes pendientes (FR-015, FR-016)

- **Decision**: dos consultas en la misma transacción:
  - conteo por estado: `SELECT status, count(*) FROM orders WHERE status IN ('PENDING_PAYMENT',
    'PAID') GROUP BY status`;
  - las 10 que más esperan: `waiting_since = created_at` para `PENDING_PAYMENT` y `changed_at` de la
    fila `PAID` para `PAID` (`LEFT JOIN`), ordenadas por `waiting_since ASC, id ASC`, `LIMIT 10`.
- Una orden `PENDING_PAYMENT` con el plazo vencido sigue contando hasta que el job o una escritura la
  expire, como en el resto de lecturas de órdenes (research R7 de la 007; caso borde de la spec).
- **Alternatives considered**: reutilizar `AdminOrderService.list` (ordena por creación descendente,
  no por tiempo de espera, y no trae el instante de pago).

## R8. Stock bajo (FR-013, FR-014)

- **Decision**: nuevo método `StockQueryService.lowStockSummary()`:
  `catalogProducts.findIdsByStatus(PUBLISHED)`; `stockLevels.findPage(threshold, ids,
  PageRequest.of(0, 10))` da los 10 más críticos ya ordenados por `(quantity, product_id)` y, en
  `totalElements`, el conteo de stock bajo; un `count` nuevo con cantidad máxima 0 da los agotados.
  Los títulos salen de `CatalogProducts`, igual que en `list`.
- **Rationale**: reutiliza la consulta, el orden y la regla de umbral de la 005 (stock 0 siempre es
  bajo porque `0 <= umbral`, con umbral ≥ 0). Un solo método nuevo en el repositorio.
- **Alternatives considered**: que el frontend use `GET /api/v1/admin/stock-levels?lowStock=true&
  status=PUBLISHED&size=10` (no informa agotados ni el umbral que pide FR-013).

## R9. Consistencia y solo lectura (FR-002, FR-017, SC-005)

- **Decision**: cada bloque se calcula en una transacción `@Transactional(readOnly = true, isolation
  = REPEATABLE_READ)` y `@PreAuthorize("hasRole('ADMIN')")` en la capa de aplicación (como
  `StockQueryService`). Solo operaciones `GET`; ninguna escritura, evento ni caché.
- **Rationale**: los bloques con varias consultas (pendientes, más vendidos con títulos, stock bajo)
  ven una sola instantánea; sin caché, cada consulta refleja el estado vigente (FR-017).

## R10. Rendimiento (SC-003)

- **Decision**: migración `V12__sales_report_index.sql` con un índice parcial
  `order_status_changes (changed_at) WHERE status = 'PAID'`. Los joins por orden usan los índices
  existentes (`order_lines (order_id, position)`, `order_status_changes (order_id, sequence)`); los
  conteos de pendientes, `orders_status_created_idx`; stock bajo, `stock_levels_quantity_idx`.
- Verificación: `AdminReportPerformanceIT` con 100.000 órdenes y 10.000 productos; cada bloque bajo
  2 s.
- **Rationale**: sin el índice, ventas y más vendidos recorren todo el historial de estados en cada
  consulta y el costo crece con la historia, no con el rango pedido.
- **Alternatives considered**: tabla agregada por día o vista materializada (adelanta un problema que
  no existe y rompe FR-017 si no se refresca en cada escritura).

## R11. Proyecciones de consultas nativas a records

- **Decision**: repositorio Spring Data `OrderReportRepository extends Repository<Order, UUID>` en
  `order.domain` con `@NativeQuery`/`@Query(nativeQuery = true)` que devuelven records de proyección.
  Las columnas se seleccionan en el orden y con el tipo de los componentes del record (`CAST` en SQL
  cuando haga falta: `bigint` → `long`, `numeric` → `BigDecimal`, `timestamptz` → `Instant`).
- **Rationale**: Spring Data JPA mapea una consulta nativa a una proyección de clase cuando las
  columnas coinciden en orden y tipo con el constructor
  (docs de Spring Data JPA, *Projections › Native Queries*). Los records son la convención del
  proyecto (`ProductHeader`, `ProductSaleHeader`). Los IT con PostgreSQL real comprueban el mapeo.
- **Alternatives considered**: proyecciones de interfaz (no son records); `JdbcClient` (otra forma de
  acceso a datos para un solo módulo).

## R12. Listas acotadas y la regla de paginación (Principio IV)

- **Decision**: las listas del panel no se paginan: son resúmenes acotados dentro de un informe, no
  listados de una colección. Topes: intervalos ≤ 366 (día), ≤ 158 (semana), ≤ 37 (mes); más vendidos
  ≤ 50; stock bajo y pendientes ≤ 10. Los listados completos y paginados siguen siendo
  `/admin/orders` y `/admin/stock-levels` (supuesto de la spec).
- **Rationale**: la regla busca que ninguna respuesta crezca sin límite; aquí el tope lo fija la
  validación de entrada. Es el mismo caso que las líneas dentro del detalle de una orden. Se registra
  en el Constitution Check para que la revisión lo vea.

## R13. Datos semilla (CLAUDE.md, supuesto de la spec)

- **Decision**: no se añade una versión semilla. La semilla `V4` ya cubre todos los bloques:
  - órdenes que cuentan como venta repartidas en unos 100 días (varios días, semanas y meses);
  - órdenes `PAID` (4, 1018, 1020, 1024, 1028) y `PENDING_PAYMENT` (6, 1021; vencen 30 minutos
    después de la carga);
  - órdenes pagadas y reembolsadas (1017, 1027) y canceladas sin pago, que deben quedar fuera;
  - productos publicados agotados (*The Walking Dead, Vol. 1*, *Saga, Vol. 2*) y con stock bajo
    (*Tokyo Ghoul, Vol. 1*); *Berserk, Vol. 1* aparece en la mayoría de las órdenes.
- Se añade la sección «Panel de administración» a `docs/seed-data.md` y aserciones a `SeedDataIT`
  que cruzan los totales de cada bloque con un cálculo SQL independiente sobre la semilla (SC-002).
- **Alternatives considered**: `V7` con más órdenes (no hace falta para ver datos en cada bloque).

## R14. Tests (Principio VI)

- **Unitarios (sin Spring ni BD)**: `ReportPeriod` (valores por defecto, `from > to`, máximos por
  agrupación con ambos extremos incluidos, fechas futuras); `SalesSeries` (intervalos de día, semana
  y mes con recortes, días de 23 y 25 horas, relleno con 0, totales y ticket promedio con
  redondeo).
- **Seguridad**: 401 sin token y 403 con `CUSTOMER` en las 4 rutas.
- **Flujo feliz con PostgreSQL (Testcontainers)**: escenarios de aceptación de US1–US4, incluidos el
  pago a las 00:30 de Santiago, la exclusión de reembolsadas, los 400 por rango y `limit`, y que el
  estado de órdenes y stocks no cambia tras consultar (SC-005).
- **Rendimiento**: `AdminReportPerformanceIT` (SC-003), como `AdminAuditPerformanceIT` de la 019.
- **Arquitectura**: `ModularityTests` existente; no cambia ninguna dependencia entre módulos.
