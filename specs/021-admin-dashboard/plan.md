# Implementation Plan: Admin Dashboard

**Branch**: `021-admin-dashboard` | **Date**: 2026-11-12 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/021-admin-dashboard/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

Entrega al administrador cuatro informes de solo lectura, cada uno en su propia ruta bajo
`/api/v1/admin/reports/`: ventas por período (día, semana o mes), productos más vendidos, órdenes
pendientes y productos con stock bajo. No crea datos ni entidades: resume órdenes, historial de
estados, líneas y stocks existentes.

Decisiones clave (detalle en [research.md](research.md)):

1. **Ubicación**: sin módulo nuevo; ventas, más vendidos y pendientes en `order`; stock bajo en
   `inventory`. Ninguna dependencia nueva entre módulos (R1).
2. **Rutas**: `GET /api/v1/admin/reports/{sales, best-sellers, pending-orders, low-stock-products}` (R2).
3. **Venta**: orden en `PAID`, `SHIPPED` o `DELIVERED`, fechada por su fila `PAID` del historial; la
   cancelación de una pagada siempre reembolsa, así que el filtro por estado excluye las
   reembolsadas (R3).
4. **Zona horaria**: Java calcula los límites de cada intervalo en America/Santiago y SQL agrega con
   `width_bucket`; las reglas de zona viven solo en Java (R4).
5. **Período**: `ReportPeriod` resuelve los valores por defecto con el `Clock` y valida orden y
   duración máxima (366 por día; 1.096 por semana, mes y más vendidos); 400 en `from` (R5).
6. **Consistencia**: cada informe en una transacción `readOnly` `REPEATABLE_READ`, sin caché (R9).
7. **Rendimiento**: índice parcial `V12` sobre el instante de pago; IT con 100.000 órdenes (R10).
8. **Semilla**: sin versión nueva; `V4` ya cubre los cuatro bloques. Se documenta y se verifica en
   `SeedDataIT` (R13).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7 con
`oauth2-resource-server`, MVC, Bean Validation), Spring Modulith 2.1.2, MapStruct, springdoc-openapi,
Lombok (solo entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V12__sales_report_index.sql` (1 índice parcial, sin
datos). V1–V11 y semilla V1–V6 intactas.

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring (`ReportPeriod`, `SalesSeries`);
`@SpringBootTest` + Testcontainers `@ServiceConnection` para escenarios, seguridad, semilla y
rendimiento; `TestTokens` existente.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-003, cada informe en menos de 2 s con 100.000 órdenes y 10.000 productos:
ventas = 1 consulta agregada; más vendidos = 1 consulta + 1 lectura de títulos; pendientes = 2
consultas; stock bajo = IDs publicados + 1 página + 1 `count` (R10).

**Constraints**: solo lectura (FR-002); sin retraso respecto de los datos vigentes (FR-017); fechas
de calendario en America/Santiago con días de 23 y 25 horas; montos `BigDecimal` en el dominio y
enteros CLP en HTTP; contratos HTTP de 005, 007 y 008 sin cambios.

**Scale/Scope**: 4 endpoints `GET`, 1 servicio de aplicación en `order` y 1 método nuevo en
`inventory`, 1 repositorio de lectura, 1 índice. Sin tablas, entidades, eventos ni estados nuevos.

No quedan «NEEDS CLARIFICATION»: la spec tiene 3 clarificaciones y research.md (R1–R14) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Código nuevo en `order/{domain,application,web}` e `inventory/{domain,application,web}` | ✅ |
| I | Límites verificados con Modulith | Sin dependencias nuevas: `order → catalog` e `inventory → catalog` ya existen; `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | Títulos y estado de publicación vía `CatalogProducts`; ninguna consulta SQL toca tablas de otro módulo (R1) | ✅ |
| I | Terceros como puerto | No hay integraciones nuevas | N/A |
| II | Invariantes en el dominio | `ReportPeriod` (orden y duración), `SalesInterval`/`SalesSeries` (no negativos, intervalos sin huecos, ticket) en constructores compactos y fábricas | ✅ |
| II | Dinero | `BigDecimal` en dominio y aplicación; `long` CLP solo en DTO HTTP, como `AdminOrderSummaryResponse` | ✅ |
| III | APIs estables; sin dependencias nuevas | Spring Data (`Repository`, consultas nativas con proyección a record), `java.time`, `width_bucket` de PostgreSQL | ✅ |
| III | DTO, VO y proyecciones como `record` | `ReportPeriod`, `SalesSeries`, `SalesInterval`, filas de proyección, `LowStockSummary`, respuestas HTTP | ✅ |
| IV | Flyway versionado | `V12__sales_report_index.sql` nueva; ninguna aplicada se modifica | ✅ |
| IV | `ddl-auto=validate`, `open-in-view=false` | Sin cambios | ✅ |
| IV | Sin N+1 | Agregados en SQL; títulos en una sola lectura por IDs | ✅ |
| IV | `@Transactional` en aplicación, `readOnly` en consultas | `OrderReportService` y `StockQueryService`: `readOnly = true`, `REPEATABLE_READ` | ✅ |
| IV | DTO + MapStruct | `OrderReportMapper` (nuevo) en `order.web`; `InventoryMapper` (método nuevo) | ✅ |
| IV | Rutas `/admin/` + plural, sin verbos | `/api/v1/admin/reports/{sales,best-sellers,pending-orders,low-stock-products}` (R2) | ✅ |
| IV | Un único advice; `ProblemDetail` | `InvalidReportPeriodException` (`ErrorResponseException` 400 con `errors`); advice sin cambios | ✅ |
| IV | Listados paginados con máximo | No son listados de colección sino arrays acotados por validación dentro de un informe (≤ 366 intervalos, ≤ 50, ≤ 10); los listados paginados siguen siendo `/admin/orders` y `/admin/stock-levels` (R12) | ✅ (interpretación anotada) |
| IV | JSpecify | Paquetes ya `@NullMarked`; `from`, `to`, `groupBy` `@Nullable` en la entrada | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/admin/**` ya exige `ADMIN`; `@PreAuthorize("hasRole('ADMIN')")` en `OrderReportService` y `StockQueryService` | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva | ✅ |
| V | Anti IDOR / identidad del token | Informes globales de administrador; no reciben identidad del cliente | N/A |
| VI | Tests obligatorios | (1) `ModularityTests` + arranque; (2) unitarios de `ReportPeriod` y `SalesSeries` (dinero, totales, fechas); (3) 401/403 en las 4 rutas; (4) flujo feliz de cada informe con PostgreSQL | ✅ |
| VI | Testcontainers; mocks solo en I/O | IT con PostgreSQL real; `Clock` fijo como única sustitución | ✅ |
| VI | Cero advertencias | Sin cambios en la configuración del compilador | ✅ |
| VII | Sin interfaces especulativas | Solo `Repository` de Spring Data y el mapper MapStruct | ✅ |
| VII | Sin requisitos no pedidos | Sin exportación, comparación de períodos, filtros por género/editorial, caché ni endpoint combinado | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO de entrada con `@Valid` | `SalesReportParams` y `BestSellersReportParams` (formato, `groupBy`, `limit` 1..50) | ✅ |
| Hig. | Sin PII en logs; métricas finitas | No se registra contenido de los informes; sin métricas nuevas | ✅ |
| DoD | OpenAPI | [contracts/admin-reports.yaml](contracts/admin-reports.yaml) a contrastar con `/v3/api-docs` | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones. Una interpretación anotada (paginación, R12).

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade 4 rutas `GET`,
1 servicio, 1 repositorio de lectura, 1 método de servicio y 1 de repositorio en `inventory`,
records de valor y respuesta, y 1 índice; ninguna dependencia, entidad, evento ni advice nuevo.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Bloques en `order` e `inventory`, sin módulo `dashboard` | FR-003: bloques independientes, cada uno sobre datos de un solo módulo (R1) | Módulo `dashboard` (fachadas públicas nuevas solo para reenviar datos) | La ruta `/admin/reports/` la sirven dos módulos |
| `OrderReportRepository` separado de `OrderRepository` | Consultas de agregación nativas que cambian por otra razón (informes) que las de escritura | Añadirlas a `OrderRepository` (mezcla bloqueos de escritura con agregados de lectura) | 1 interfaz Spring Data más (exenta, VII) |
| `OrderReportService` único para los 3 informes de `order` | Mismas reglas de venta, misma transacción y misma autorización | Un servicio por informe (3 clases para 3 métodos cohesivos) | Una clase con 3 métodos |
| `SalesSeries` en el dominio | Intervalos, recortes, relleno con 0 y ticket son la lógica con riesgo; testeable sin BD | Hacerlo en SQL con `generate_series` y zona de PostgreSQL (dos fuentes de reglas de zona, sin test unitario) | 1 record con fábricas |
| Límites en Java + `width_bucket` | DST y zona en un solo lugar (R4) | `date_trunc` con `AT TIME ZONE` | Literal `timestamptz[]` de ≤ 367 elementos |
| `InvalidReportPeriodException` propia | FR-009 pide indicar el campo; los valores por defecto dependen del `Clock` (R5) | Validador de Bean Validation con `Clock` inyectado (duplica la resolución por defecto) | 1 clase de excepción |
| Proyecciones nativas a records | Agregados y `array_agg` no se expresan en JPQL portable (R11) | Interfaces de proyección (no son records) | `CAST` explícitos en SQL |
| Índice parcial `V12` | SC-003: búsquedas por rango de pago sin recorrer todo el historial (R10) | Sin índice (costo crece con la historia completa) | 1 migración, 1 índice pequeño |
| `OrderReportMapper` nuevo | Separar respuestas de informes de las de órdenes | Añadir métodos a `OrderMapper` | 1 interfaz MapStruct más (exenta) |

## Project Structure

### Documentation (this feature)

```text
specs/021-admin-dashboard/
├── plan.md                  # Este archivo
├── research.md              # Phase 0 (R1–R14)
├── data-model.md            # Phase 1
├── quickstart.md            # Phase 1
├── contracts/
│   └── admin-reports.yaml   # Phase 1: 4 operaciones nuevas
├── checklists/
│   └── requirements.md      # /speckit-specify
└── tasks.md                 # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V12__sales_report_index.sql   # nuevo
docs/seed-data.md                                             # modificado: sección «Panel de administración»

src/main/java/com/mangateca/api/
├── order/
│   ├── domain/
│   │   ├── SalesGrouping.java                 # nuevo: DAY/WEEK/MONTH con máximo de días
│   │   ├── SalesInterval.java                 # nuevo record
│   │   ├── SalesSeries.java                   # nuevo: límites, intervalos, totales, ticket
│   │   ├── SalesBucketRow.java, BestSellerRow.java,
│   │   │   PendingCountRow.java, PendingOrderRow.java   # nuevos: proyecciones
│   │   └── OrderReportRepository.java         # nuevo: Repository<Order, UUID>, consultas nativas
│   ├── application/
│   │   ├── ReportPeriod.java                  # nuevo record (valores por defecto + invariantes)
│   │   ├── InvalidReportPeriodException.java  # nuevo: 400 con errors[from]
│   │   ├── OrderReportService.java            # nuevo: sales, bestSellers, pendingOrders
│   │   ├── BestSeller.java, PendingOrdersSummary.java, PendingOrder.java  # nuevos records
│   └── web/
│       ├── AdminReportController.java         # nuevo: /api/v1/admin/reports/{sales,best-sellers,pending-orders}
│       ├── SalesReportParams.java, BestSellersReportParams.java          # nuevos
│       ├── SalesReportResponse.java, BestSellersReportResponse.java,
│       │   PendingOrdersReportResponse.java   # nuevos (con records anidados)
│       └── OrderReportMapper.java             # nuevo: MapStruct
└── inventory/
    ├── domain/StockLevelRepository.java       # modificado: + count(maxQuantity, productIds)
    ├── application/
    │   ├── LowStockSummary.java               # nuevo record
    │   └── StockQueryService.java             # modificado: + lowStockSummary()
    └── web/
        ├── AdminLowStockReportController.java # nuevo: /api/v1/admin/reports/low-stock-products
        ├── LowStockReportResponse.java        # nuevo
        └── InventoryMapper.java               # modificado: + toResponse(LowStockSummary)

src/test/java/com/mangateca/api/
├── order/
│   ├── domain/SalesSeriesTests.java           # nuevo (unitario)
│   ├── application/ReportPeriodTests.java     # nuevo (unitario)
│   ├── SalesReportIT.java                     # nuevo: US1 + 400 + solo lectura
│   ├── BestSellersReportIT.java               # nuevo: US3
│   └── PendingOrdersReportIT.java             # nuevo: US2
├── inventory/LowStockReportIT.java            # nuevo: US4
├── reports/AdminReportSecurityIT.java         # nuevo: 401/403 en las 4 rutas
├── reports/AdminReportPerformanceIT.java      # nuevo: SC-003
├── persistence/SalesReportIndexMigrationIT.java  # nuevo: índice de V12 (patrón *MigrationIT)
└── platform/seed/SeedDataIT.java              # modificado: cifras de los 4 informes vs SQL
```

**Structure Decision**: los módulos verticales existentes `order` e `inventory` con sus paquetes
`domain`, `application` y `web`. `SecurityConfiguration` no cambia: `/api/v1/admin/**` ya exige
`ADMIN`. La ubicación exacta de los tests transversales (`reports/`, `persistence/`) se ajusta en
`/speckit-tasks` a la convención vigente del árbol de tests.

### Archivos existentes que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `inventory/domain/StockLevelRepository.java` | 005 | + `count` con los filtros de `findPage`; `findPageNative` y su `countQuery` pasan a un CTE `MATERIALIZED` (mismo resultado, otro plan; corrige un defecto de rendimiento que bloqueaba SC-003, ver «Notas de implementación» de tasks.md) | No |
| `inventory/application/StockQueryService.java` | 005 | + `lowStockSummary()`; `list` extrae el armado de ítems a `toItems` (mismo comportamiento) | No |
| `inventory/web/InventoryMapper.java` | 005 | + mapeo de `LowStockSummary` | No |
| `docs/seed-data.md` | 011 | + sección «Panel de administración» | No |
| `SeedDataIT.java` | 011 | + aserciones de los 4 informes | No (test) |

## Escenarios semilla (CLAUDE.md, desde la feature 011)

No se añade versión semilla (R13): la feature no crea entidades, estados ni motivos, y `V4` ya
contiene ventas repartidas en ~100 días, órdenes `PAID` y `PENDING_PAYMENT`, órdenes reembolsadas y
canceladas que deben quedar fuera, y productos publicados agotados y con stock bajo. Se modifica:

- `docs/seed-data.md`: sección «Panel de administración» con qué muestra cada informe sobre la
  semilla (órdenes que suman, las que se excluyen y por qué, pendientes, productos con stock bajo) y
  la nota de que las `PENDING_PAYMENT` vencen 30 minutos después de la carga.
- `SeedDataIT`: los totales de ventas (rango de 120 días, por día, semana y mes), el ranking de más
  vendidos, los conteos de pendientes y de stock bajo coinciden con un cálculo SQL independiente
  sobre las tablas semilla (SC-002).

La carga completa de la semilla (incluida la migración `V12`) MUST pasar antes del commit.

## Complexity Tracking

Sin violaciones de la Constitución. Única interpretación anotada: las listas acotadas de los
informes no se paginan (Principio IV, R12). Decisión confirmada por el usuario el 2026-11-12: se
mantienen como arrays acotados por validación; paginarlas (`page` fijo en 0) no aporta nada al
cliente y los listados completos ya están paginados en `/admin/orders` y `/admin/stock-levels`.
