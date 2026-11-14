# Implementation Plan: Wishlist & Back-in-Stock Alerts

**Branch**: `024-wishlist-stock-alerts` | **Date**: 2026-11-13 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/024-wishlist-stock-alerts/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

Un cliente guarda productos publicados en su lista de deseos (máximo 100), la consulta con precio
y disponibilidad actuales, y pregunta qué productos de un conjunto ya están en ella. Cuando el stock
de un producto publicado pasa de 0 a 1 o más, por ajuste del administrador o por liberación de una
orden, cada cliente que lo tiene en su lista recibe un aviso dentro de la tienda, que consulta,
cuenta y marca como leído.

Decisiones clave (detalle en [research.md](research.md)):

1. **Módulo nuevo `wishlist`** con dependencias `catalog` e `inventory`; ningún módulo depende de él
   (R1). Reutiliza `CatalogProducts.findSaleInfoById` e `InventoryStock.quantitiesOf` (R2).
2. **Evento público nuevo `inventory.StockReplenished(productId, stockVersion, occurredAt)`**,
   publicado en los dos caminos que suben stock (`adjust` y `release`) cuando el movimiento pasa de
   0 a ≥ 1 (R3).
3. **Generación asíncrona e idempotente**: `@ApplicationModuleListener` + una sola
   `INSERT … SELECT … ON CONFLICT DO NOTHING` sobre la única `(customer_id, product_id,
   stock_version)`; el ajuste no espera ni se revierte (R4).
4. **Rutas** bajo `/users/me`: `wishlist-items[/{productId}]` (`GET`, `PUT` y `DELETE`
   idempotentes), `wishlist-product-ids`, `restock-alerts`, `restock-alerts/unread-count` y
   `read-status` (uno y todos) (R5).
5. **Seguridad** sin cadenas nuevas: `@PreAuthorize` CUSTOMER de clase; identidad del token (R6).
6. **Límite de 100** serializado por cliente con `pg_advisory_xact_lock` (R8).
7. **Semilla**: versión nueva `V8__wishlists.sql` y sección «Lista de deseos y avisos» en
   `docs/seed-data.md` (R13).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7 con
`oauth2-resource-server`, MVC, Bean Validation), Spring Modulith 2.1.2 (eventos JDBC ya
configurados), MapStruct, springdoc-openapi, Lombok (solo entidades). **Sin dependencias nuevas,
sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V14__create_wishlists.sql` (tablas `wishlist_items` y
`restock_alerts`, 2 PK, 1 única, 1 `CHECK`, 4 índices). Versión semilla nueva
`db/seed/V8__wishlists.sql`. V1–V13 y semilla V1–V7 intactas.

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring (`WishlistItem`,
`StockMovement.replenished()`, `StockReplenished`); `@SpringBootTest` + Testcontainers
`@ServiceConnection` para escenarios, seguridad, semilla y rendimiento; `Scenario` de Spring
Modulith para el evento y el listener asíncrono (como `StockLevelInitializerIT`);
`TestSecurityConfiguration.TestTokens`; `@JdbcTest` para `WishlistMigrationIT`.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-005, lista y avisos de un cliente en menos de 1 s con 1.000.000 de
elementos de lista y 1.000.000 de avisos: 4 consultas acotadas por página (R9). SC-004, la
transacción del ajuste solo añade la fila de publicación del evento; 10.000 avisos en una sola
sentencia fuera de ella. SC-002, aviso en menos de 1 minuto (el listener corre tras el commit).

**Constraints**: consistencia inmediata en lista y lectura de avisos (FR-017); ninguna respuesta
revela listas, avisos ni número de interesados (FR-018); catálogo público sin cambios (FR-008);
contrato de `StockAdjusted` intacto; ninguna consulta de `wishlist` toca tablas de otro módulo.

**Scale/Scope**: 8 operaciones HTTP nuevas, 1 módulo con 2 entidades y 3 servicios de aplicación,
1 evento público nuevo en `inventory`, 2 servicios de `inventory` modificados, 1 migración, 1
versión semilla.

No quedan «NEEDS CLARIFICATION»: la spec tiene 5 clarificaciones y research.md (R1–R14) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Módulo vertical `wishlist/{domain,application,web}` | ✅ |
| I | Límites verificados con Modulith | `wishlist` → `catalog`, `inventory`; sin ciclos (R1); `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | `CatalogProducts`, `ProductSaleInfo`, `ProductStatus` (raíz de `catalog`); `InventoryStock`, `StockReplenished` (raíz de `inventory`). Sin SQL sobre tablas ajenas ni FK entre módulos (R10) | ✅ |
| I | Terceros como puerto | Sin canal externo: el aviso es interno (FR-013) | N/A |
| II | Invariantes en el dominio | `WishlistItem.create` y `checkCapacity` (100); `StockMovement.replenished()`; constructor compacto de `StockReplenished`; PK, única y `CHECK` en BD como respaldo | ✅ |
| II | Dinero / VO de negocio | Precio leído de `ProductSaleInfo` (`BigDecimal`), expuesto como entero CLP como el catálogo | ✅ |
| III | APIs estables; sin dependencias nuevas | Spring Data (`@Modifying`, nativas), Modulith `@ApplicationModuleListener`, Bean Validation, `@Embeddable` record (Hibernate 7) | ✅ |
| III | DTO, VO, eventos y proyecciones como `record` | `StockReplenished`, `WishlistItemId`, vistas, peticiones y respuestas | ✅ |
| III | Lombok solo en entidades, sin `@Data` | `WishlistItem`, `RestockAlert` con `@Getter` y constructor protegido | ✅ |
| IV | Flyway versionado | `V14__create_wishlists.sql` nueva; ninguna aplicada se modifica | ✅ |
| IV | `ddl-auto=validate`, `open-in-view=false` | Sin cambios; entidades coinciden con `V14` (`WishlistMigrationIT`) | ✅ |
| IV | Sin N+1 | Productos y stock por lote de IDs de la página; generación en una sentencia | ✅ |
| IV | `@Transactional` en aplicación, `readOnly` en consultas | `WishlistService` y `RestockAlertService` (escritura, consultas `readOnly`); `RestockAlertGenerator` en la transacción del listener | ✅ |
| IV | DTO + MapStruct | `WishlistMapper` en `wishlist.web` | ✅ |
| IV | Rutas plurales, sin verbos | `wishlist-items`, `wishlist-product-ids`, `restock-alerts`; sub-recursos singulares `unread-count` (`GET`) y `read-status` (`PUT`) (R5) | ✅ |
| IV | Un único advice; `ProblemDetail` | `WishlistFullProblem` (`urn:mangateca:problem:wishlist-full`) y 404 genérico; advice sin cambios (R7) | ✅ |
| IV | Listados paginados con máximo | Lista y avisos con `page`/`size` (20, máx. 100); pertenencia acotada a 100 IDs de entrada (R9, R11) | ✅ |
| IV | JSpecify | `package-info.java` `@NullMarked` en cada paquete de `wishlist`; `price` `@Nullable` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/users/**` ya exige token; `@PreAuthorize("hasRole('CUSTOMER')")` de clase en los servicios → ADMIN 403 (R6) | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva | ✅ |
| V | Anti IDOR / identidad del token | `customerId` del `sub`; toda consulta filtra por él; aviso ajeno → 404 | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests` + arranque; (2) unitarios de `WishlistItem`, `replenished()` y `StockReplenished`; (3) 401/403 por ruta y 404 ajeno; (4) flujo feliz de añadir, consultar, quitar, generar y leer avisos | ✅ |
| VI | Testcontainers; mocks solo en I/O | IT con PostgreSQL real; `Clock` fijo; `Scenario` para el listener | ✅ |
| VI | Cero advertencias | Sin cambios en la configuración del compilador | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz nueva salvo los `Repository` de Spring Data | ✅ |
| VII | Sin requisitos no pedidos | Sin correo, push, listas múltiples, compartir, avisos de precio o stock bajo, informes, mover al carrito, desmarcar leídos ni borrar avisos | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO de entrada con `@Valid` | `WishlistProductIdsRequest` (`@NotNull @Size(min = 1, max = 100)`), `ReadStatusRequest` (`@NotNull @AssertTrue`) (R11) | ✅ |
| Hig. | Sin PII en logs; métricas finitas | Logs con ID de producto y número de avisos, sin clientes; `StockReplenished` en el contador existente (R14) | ✅ |
| DoD | OpenAPI | [contracts/wishlist.yaml](contracts/wishlist.yaml) a contrastar con `/v3/api-docs` | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade 1 módulo, 2 tablas,
8 rutas y 1 evento público; ninguna dependencia, interfaz, cadena de seguridad ni advice nuevo, y
ningún contrato existente cambia.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Módulo `wishlist` | Agregado propio que lee `catalog` e `inventory` y reacciona al stock (R1) | Meterlo en `cart` (reglas distintas, la spec los declara independientes) | 1 módulo más en Modulith |
| Evento `StockReplenished` | FR-009 "por cualquier causa": ajustes y liberaciones; `inventory` no puede conocer listas (R3) | Ampliar `StockAdjusted` (cambia el contrato que usa `audit`) o que `inventory` llame a `wishlist` (ciclo) | 1 record público y 2 publicaciones |
| Listener asíncrono con registro de publicaciones | FR-012 y SC-004: el ajuste no espera ni se revierte; reintento si falla (R4) | Listener síncrono en la transacción del stock | El aviso llega tras el commit; estado de publicación evaluado al procesar |
| `INSERT … SELECT … ON CONFLICT` nativo | 10.000 avisos idempotentes sin cargar entidades (SC-004, FR-011) | Cargar los elementos y `saveAll` | 1 consulta nativa |
| `pg_advisory_xact_lock` por cliente | Altas simultáneas superarían 100 (R8) | Tabla `wishlists` para bloquear una fila (1 tabla y 1 entidad más) | 1 consulta nativa por alta |
| Ruta `wishlist-product-ids` | FR-008: pertenencia de hasta 100 productos sin paginar ni cargar productos (R5) | Filtro en la lista paginada | 1 ruta más |
| Tres servicios en `wishlist.application` | Lista (cliente), avisos (cliente) y generador (evento, sin usuario) cambian por razones distintas; el generador no lleva `@PreAuthorize` | Un servicio con el listener y `@PreAuthorize` por método | 3 clases |
| Copias de `PageParams`/`PageResponse` | Convención vigente por módulo | Tipo compartido en `platform` (cambia 6 módulos) | 2 records duplicados |

## Project Structure

### Documentation (this feature)

```text
specs/024-wishlist-stock-alerts/
├── plan.md               # Este archivo
├── research.md           # Phase 0 (R1–R14)
├── data-model.md         # Phase 1
├── quickstart.md         # Phase 1
├── contracts/
│   └── wishlist.yaml     # Phase 1: 8 operaciones nuevas
├── checklists/
│   └── requirements.md   # /speckit-specify
└── tasks.md              # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V14__create_wishlists.sql   # nuevo
src/main/resources/db/seed/V8__wishlists.sql                # nuevo
docs/seed-data.md                                           # modificado: sección «Lista de deseos y avisos», código 0012

src/main/java/com/mangateca/api/
├── wishlist/                                 # módulo nuevo
│   ├── package-info.java                     # @ApplicationModule(allowedDependencies = {"catalog","inventory"})
│   ├── domain/
│   │   ├── WishlistItem.java                 # entidad: create, MAX_ITEMS, checkCapacity
│   │   ├── WishlistItemId.java               # @Embeddable record (customerId, productId)
│   │   ├── WishlistFullException.java        # dominio; la aplicación la traduce a 409
│   │   ├── WishlistItemRepository.java       # bloqueo, alta idempotente, baja, página, pertenencia
│   │   ├── RestockAlert.java                 # entidad de lectura
│   │   └── RestockAlertRepository.java       # inserción por lotes, página, recuento, marcar leído
│   ├── application/
│   │   ├── WishlistService.java              # CUSTOMER: add, remove, page, productIdsIn
│   │   ├── RestockAlertService.java          # CUSTOMER: page, unreadCount, markRead, markAllRead
│   │   ├── RestockAlertGenerator.java        # @ApplicationModuleListener(StockReplenished)
│   │   ├── ProductAvailability.java          # combina ProductSaleInfo + unidades → vista (paquete)
│   │   ├── WishlistEntry.java, RestockAlertView.java
│   │   ├── WishlistFullProblem.java          # ErrorResponseException 409 wishlist-full
│   │   └── RestockAlertNotFoundException.java, WishlistProductNotFoundException.java   # 404
│   └── web/
│       ├── WishlistController.java           # /api/v1/users/me/wishlist-items[/{productId}], /wishlist-product-ids
│       ├── RestockAlertController.java       # /api/v1/users/me/restock-alerts[/unread-count, /read-status, /{id}/read-status]
│       ├── WishlistProductIdsRequest.java, ReadStatusRequest.java
│       ├── WishlistItemResponse.java, RestockAlertResponse.java,
│       │   WishlistProductIdsResponse.java, UnreadCountResponse.java
│       ├── PageParams.java, PageResponse.java
│       ├── CurrentUser.java                  # sub del JWT → UUID
│       └── WishlistMapper.java               # MapStruct
└── inventory/
    ├── StockReplenished.java                 # nuevo: evento público
    ├── InventoryReservations.java            # modificado: release publica StockReplenished
    ├── application/StockAdjustmentService.java   # modificado: adjust publica StockReplenished
    └── domain/StockMovement.java             # modificado: + replenished()

src/test/java/com/mangateca/api/
├── wishlist/
│   ├── domain/WishlistItemTests.java         # unitario: capacidad, argumentos
│   ├── WishlistItemsIT.java                  # US1 + US2: alta, idempotencia, 404, lleno, baja, lista, pertenencia
│   ├── RestockAlertGenerationIT.java         # US3: ajuste, cancelación, expiración, no agotado, despublicado, quitado, segunda reposición, reintento
│   ├── RestockAlertsIT.java                  # US4: página, recuento, marcar uno y todos, despublicado
│   ├── WishlistConcurrencyIT.java            # alta simultánea del mismo producto; 101.º simultáneo; reposiciones simultáneas
│   ├── WishlistSecurityIT.java               # 401/403 por ruta; 404 ajeno; sin fugas entre clientes
│   └── WishlistPerformanceIT.java            # SC-004, SC-005
├── inventory/
│   ├── domain/StockMovementTests.java        # modificado o nuevo: replenished()
│   └── StockReplenishedIT.java               # evento en adjust y release; nunca en reserve ni sin paso de 0
├── persistence/WishlistMigrationIT.java      # V14: PK, única, CHECK, índices
└── platform/seed/SeedDataIT.java             # modificado: escenarios de lista y avisos
```

**Structure Decision**: módulo vertical nuevo `wishlist` con `domain`, `application` y `web`, sin
`config` (no hay cadena de seguridad propia: `/api/v1/users/**` ya exige token). En `inventory`
solo se añade el evento y su publicación. La ubicación exacta de `ProductAvailability` (clase de
paquete o método estático en las vistas) se fija en `/speckit-tasks`.

### Archivos existentes que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `inventory/domain/StockMovement.java` | 005 | + `replenished()` | No |
| `inventory/application/StockAdjustmentService.java` | 005 | Publica `StockReplenished` tras `StockAdjusted` si `replenished()` | No (evento nuevo aditivo) |
| `inventory/InventoryReservations.java` | 007 | + `ApplicationEventPublisher`; `release` publica `StockReplenished` por cada movimiento con `replenished()` | No |
| `docs/seed-data.md` | 011 | + sección «Lista de deseos y avisos», código de entidad `0012` | No |
| `SeedDataIT.java` | 011 | + aserciones de lista y avisos | No (test) |

`FlywayMigrationIT`/`SchemaDriftIT` se ajustan en `/speckit-tasks` si comprueban la última versión.

## Escenarios semilla (CLAUDE.md, desde la feature 011)

Versión nueva `src/main/resources/db/seed/V8__wishlists.sql` (R13); avisos con IDs
`5eed0000-0012-4000-8000-NNNNNNNNNNNN`. Añade:

| Escenario (FR-019) | Contenido |
|--------------------|-----------|
| Lista con producto con stock, agotado y despublicado | `lectora@example.com`: `D` (publicado con stock), *The Walking Dead, Vol. 1* (`…0005-…000000000031`, agotado) y *El alquimista* (`…0005-…000000000012`, despublicado), con `added_at` distintos |
| Producto agotado deseado por al menos dos clientes | `X` = *Saga, Vol. 2* (`…0005-…000000000043`, agotado) en las listas de `cliente01@example.com` y `cliente02@example.com`, listo para reponer |
| Cliente con avisos leídos y sin leer | `cliente01@example.com`: al menos 2 avisos sin leer y 1 leído, de productos que hoy tienen stock, cada uno con la `stock_version` y el instante de un movimiento real de 0 a ≥ 1 de ese producto (la reposición inicial) |
| Cliente con la lista vacía | `otaku@example.com`: sin elementos ni avisos |

`seed.assert_invariants()` se reemplaza para comprobar además: dueño `CUSTOMER`, producto no
`DRAFT`, como máximo 100 elementos por cliente y avisos coherentes con un movimiento real de 0 a
≥ 1 (R13). `docs/seed-data.md` documenta cada escenario con sus IDs, clientes y las letras de
[quickstart.md](quickstart.md) (`D`, `X`, `U`, `C`, `E`, `Q`). `SeedDataIT` comprueba los
escenarios.

La carga completa de la semilla (V1–V8, con la migración `V14`) MUST pasar antes del commit.

## Complexity Tracking

Sin violaciones de la Constitución. Ninguna abstracción nueva; las dos consultas nativas (inserción
por lotes y bloqueo consultivo) se justifican en la tabla de trade-offs.
