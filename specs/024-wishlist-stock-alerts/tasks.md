---
description: "Task list for 024-wishlist-stock-alerts"
---

# Tasks: Wishlist & Back-in-Stock Alerts

**Input**: Design documents from `/specs/024-wishlist-stock-alerts/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/wishlist.yaml](contracts/wishlist.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan:
  - Unitarios sin Spring ni BD de `WishlistItem` (argumentos y capacidad), `StockMovement.replenished()`
    y `StockReplenished` (constructor compacto) (VI.2).
  - Seguridad: 401/403 por ruta, 404 para el aviso ajeno, ninguna fuga entre clientes (VI.3).
  - Un IT con PostgreSQL por historia que cubre cada escenario Given-When-Then de `spec.md` (tabla
    «Trazabilidad escenarios → tests»), más el evento de `inventory`, concurrencia (R8, FR-011), migración
    `V14`, semilla y rendimiento (SC-004, SC-005).
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura. Las únicas validaciones probadas son
    las que pide la spec o el contrato: `productId` vacío o > 100 (US2-6) y `read` ausente o `false`.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT` y `OpenApiContractIT` **ya existen**: corren en
  cada checkpoint y MUST seguir en verde. `ModularityTests` valida `wishlist → catalog, inventory` sin ciclos
  (R1). `FlywayMigrationIT` y `OpenApiContractIT` se modifican solo donde se indica.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y
  deben fallar (o no compilar) hasta que esa implementación exista.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class})`
  + `RestTestClient`, como los IT de `review`. Tokens con `TestTokens.token(customerId, List.of("CUSTOMER"), email)`
  y `List.of("ADMIN")`. Errores con `ProblemDetailsAssertions`. Reloj: `MutableClock` fijado en
  `2026-11-13T15:00:00Z`.
- **Aislamiento (la BD se comparte entre IT)**: los IT de `wishlist` llaman en `@BeforeEach` y `@AfterEach` a
  `WishlistTestData.clear()` y `CatalogTestData.clear()`; los que usan stock u órdenes, además a la limpieza de
  `InventoryTestData`/`OrderTestData` que ya usan los IT de `inventory` y `order`.
- **Asincronía del aviso (R4)**: el generador corre tras el commit en otro hilo. Los IT de US3 esperan con
  `Scenario` (`@EnableScenarios`, como `StockLevelInitializerIT`) o con Awaitility si ya está en el classpath;
  **nunca** `Thread.sleep`. Para afirmar «no hay aviso» se espera primero a que la publicación del evento quede
  completada con `WishlistTestData.awaitReplenishmentsCompleted(since)` (T017) y después se cuenta. La espera
  **solo** mira publicaciones de `StockReplenished` posteriores a `since` (instante tomado al inicio del test): la
  tabla `event_publication` se comparte entre IT y otros tests (p. ej. `EventRepublicationIT` o el de FR-012 de
  T025) pueden dejar publicaciones sin completar a propósito.
- **Fronteras de módulo (Principio I, R2, R10)**: ninguna consulta de `wishlist` toca `products`,
  `stock_levels`, `stock_movements` ni `users`. `wishlist` solo usa `catalog.CatalogProducts.findSaleInfoById`
  (devuelve `ProductSaleInfo(UUID id, String title, String coverUrl, BigDecimal price, ProductStatus status)`,
  cualquier estado), `inventory.InventoryStock.quantitiesOf` (`Map<UUID, Integer>`, 0 si no hay fila) y el
  evento `inventory.StockReplenished`. Sin claves foráneas de `wishlist_items` ni `restock_alerts` a otras tablas.
- **Sin N+1 (Principio IV)**: título, portada, precio, estado y unidades se leen **por lote** con los IDs de la
  página (1 `findSaleInfoById` + 1 `quantitiesOf` por página); la generación es una sola sentencia.
- **Disponibilidad**: `available` = `status == PUBLISHED && unidades >= 1`. `price` solo si `status ==
  PUBLISHED` (también agotado), como entero CLP igual que el catálogo; nunca se exponen las unidades (FR-006,
  FR-007). Un producto ausente de `findSaleInfoById` se omite de la página con un `log.warn` con su ID (R9).
- **Seguridad (R6)**: `@PreAuthorize("hasRole('CUSTOMER')")` de clase en `WishlistService` y
  `RestockAlertService`; `RestockAlertGenerator` sin `@PreAuthorize` (corre sin usuario). Identidad del cliente
  **solo** del `sub` del JWT (`wishlist.web.CurrentUser`). Sin cadenas de seguridad nuevas:
  `/api/v1/users/**` ya exige token.
- **Transacciones e instantes (R12)**: `@Transactional` en `WishlistService` y `RestockAlertService` con
  `readOnly = true` en sus consultas; el generador en la transacción propia del listener. `added_at` con el
  `Clock` inyectado; `created_at` del aviso = `StockReplenished.occurredAt`.
- **Nombres de la API** (contrato): rutas `GET /api/v1/users/me/wishlist-items`,
  `PUT|DELETE /api/v1/users/me/wishlist-items/{productId}`, `GET /api/v1/users/me/wishlist-product-ids?productId=…`,
  `GET /api/v1/users/me/restock-alerts`, `GET /api/v1/users/me/restock-alerts/unread-count`,
  `PUT /api/v1/users/me/restock-alerts/read-status`, `PUT /api/v1/users/me/restock-alerts/{alertId}/read-status`.
  `operationId`: `listWishlistItems`, `addWishlistItem`, `removeWishlistItem`, `findWishlistedProductIds`,
  `listRestockAlerts`, `countUnreadRestockAlerts`, `markAllRestockAlertsRead`, `markRestockAlertRead`. Tags:
  `Wishlist`, `Restock Alerts`. Respuestas:
  `WishlistItemResponse {productId, title, coverUrl, price?, available, addedAt}`,
  `RestockAlertResponse {id, productId, title, coverUrl, available, createdAt, read}`,
  `WishlistProductIdsResponse {productIds}`, `UnreadCountResponse {unreadCount}`. `?` = ausente en el JSON
  (`@JsonInclude(NON_NULL)`). Páginas `{content, page{size, number, totalElements, totalPages}}`. `PUT`/`DELETE`
  responden 204 sin cuerpo.
- **Errores (R7)**: producto inexistente o no `PUBLISHED` al añadir → 404 `about:blank`; lista llena → 409
  `urn:mangateca:problem:wishlist-full` con detalle «Tu lista de deseos está llena (máximo 100 productos).»;
  aviso ajeno o inexistente → 404 `about:blank`; validación → 400 con `errors[{field, message}]` del
  `GlobalExceptionHandler` existente (sin advice nuevo).
- **Orden al añadir (R7, R8)**: 401/403 → producto existe y `PUBLISHED` (404) → bloqueo del cliente → ya está
  (204, sin comprobar capacidad, FR-003) → `count >= 100` (409) → `INSERT … ON CONFLICT DO NOTHING` (204).
- **Archivos que no se modifican**: `GlobalExceptionHandler`, `SecurityConfiguration`,
  `CatalogSecurityConfiguration`, `StockAdjusted` (ni su contrato ni su publicación), V1–V13, semilla V1–V7,
  `pom.xml`, contratos públicos del catálogo (FR-008).
- **Sin PII en logs (R14)**: los logs del generador llevan ID de producto y número de avisos, nunca IDs de
  clientes; sin métricas nuevas (`StockReplenished` entra en el contador existente); sin registros en `audit`.
- **Fuera de alcance** (spec): correo o push, listas múltiples o compartidas, avisos de precio o de stock bajo,
  informes de productos deseados, mover al carrito, desmarcar leídos, borrar avisos, límite de tasa propio.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas **una vez
  cumplidas sus dependencias**. **Nunca** en tareas que tocan `WishlistItemsIT`, `WishlistService`,
  `WishlistController`, `WishlistMapper` o `RestockAlertService` (compartidos entre historias).
- **[USn]**: historia de `spec.md` (US1 añadir/quitar, US2 consultar y pertenencia, US3 generar avisos,
  US4 leer avisos).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (005)**» marca un archivo existente de la feature 005 (análogo para otras).
- Abreviaturas de ruta: `wishlist/` = `src/main/java/com/mangateca/api/wishlist/`,
  `inventory/` = `src/main/java/com/mangateca/api/inventory/`, `twishlist/` =
  `src/test/java/com/mangateca/api/wishlist/`, `tinventory/` = `src/test/java/com/mangateca/api/inventory/`,
  `tpersistence/` = `src/test/java/com/mangateca/api/persistence/`.

---

## Phase 1: Setup (migración V14 y esqueleto del módulo)

**Purpose**: esquema y módulo vacío que compilan; nada observable cambia todavía.

- [X] T001 [TEST] Crear `WishlistMigrationIT` con el mismo estilo que `ReviewMigrationIT` (`@JdbcTest` o el que
  use ese test, PostgreSQL de Testcontainers): (a) V14 aplicada con éxito en `flyway_schema_history`;
  (b) `wishlist_items` con columnas `customer_id UUID NOT NULL`, `product_id UUID NOT NULL`,
  `added_at TIMESTAMPTZ NOT NULL` y `PRIMARY KEY (customer_id, product_id)`: un segundo `INSERT` del mismo par
  falla; (c) `restock_alerts` con `id UUID` PK, `customer_id UUID NOT NULL`, `product_id UUID NOT NULL`,
  `stock_version BIGINT NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `read BOOLEAN NOT NULL`: un duplicado de
  `(customer_id, product_id, stock_version)` falla con `restock_alerts_customer_product_version_uk` y
  `stock_version = 0` falla con `restock_alerts_stock_version_ck`; (d) existen los índices
  `wishlist_items_customer_added_idx`, `wishlist_items_product_idx`, `restock_alerts_customer_created_idx` y
  el parcial `restock_alerts_customer_unread_idx` (`pg_indexes`, con su definición); (e) ninguna FK sale de
  ambas tablas. Limpia sus filas al terminar. — `tpersistence/WishlistMigrationIT.java` — FR-003, FR-011; R10
- [X] T002 [MIGRATION] Crear `V14__create_wishlists.sql` según data-model.md, sin FK a otras tablas:
  `wishlist_items (customer_id UUID NOT NULL, product_id UUID NOT NULL, added_at TIMESTAMPTZ NOT NULL,
  PRIMARY KEY (customer_id, product_id))`; `CREATE INDEX wishlist_items_customer_added_idx ON wishlist_items
  (customer_id, added_at DESC, product_id DESC)`; `CREATE INDEX wishlist_items_product_idx ON wishlist_items
  (product_id)`; `restock_alerts (id UUID PRIMARY KEY, customer_id UUID NOT NULL, product_id UUID NOT NULL,
  stock_version BIGINT NOT NULL, created_at TIMESTAMPTZ NOT NULL, read BOOLEAN NOT NULL,
  CONSTRAINT restock_alerts_customer_product_version_uk UNIQUE (customer_id, product_id, stock_version),
  CONSTRAINT restock_alerts_stock_version_ck CHECK (stock_version >= 1))`;
  `CREATE INDEX restock_alerts_customer_created_idx ON restock_alerts (customer_id, created_at DESC, id DESC)`;
  `CREATE INDEX restock_alerts_customer_unread_idx ON restock_alerts (customer_id) WHERE NOT read`. Comentario
  de cabecera con la feature y las decisiones R4/R8/R10, como `V13`. — `src/main/resources/db/migration/V14__create_wishlists.sql` — FR-003, FR-004, FR-011; R10
- [X] T003 [P] [TEST] **Modifica (001)** `FlywayMigrationIT`: añade `wishlist_items` y `restock_alerts` (V14) a la
  lista de tablas de negocio permitidas del test «sin tablas de negocio ajenas…» y a su `@DisplayName`
  («… resenas (V13) y lista de deseos (V14) …»). No cambia ninguna otra aserción. — `tpersistence/FlywayMigrationIT.java` — Constitución IV
- [X] T004 [P] [CODE] Crear el esqueleto del módulo: `wishlist/package-info.java` con
  `@ApplicationModule(allowedDependencies = {"catalog", "inventory"})` y `@NullMarked`, y `package-info.java`
  `@NullMarked` en `wishlist/domain`, `wishlist/application` y `wishlist/web` (mismo estilo que `review`). —
  `wishlist/package-info.java`, `wishlist/domain/package-info.java`, `wishlist/application/package-info.java`,
  `wishlist/web/package-info.java` — Constitución I, IV; R1

**Checkpoint**: `./mvnw verify` en verde (`WishlistMigrationIT`, `FlywayMigrationIT`, `SchemaDriftIT`,
`ModularityTests`).

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: dominio, evento público de `inventory`, repositorios, infraestructura web y soporte de tests.

**⚠️ CRITICAL**: ninguna historia empieza antes de terminar esta fase.

### Dominio (tests obligatorios VI.2, test-first)

- [X] T005 [P] [TEST] Crear `WishlistItemTests` (JUnit + AssertJ, sin Spring): `create(customerId, productId, at)`
  con cada argumento nulo → `NullPointerException`; `create` válido conserva los tres valores y su
  `WishlistItemId`; `checkCapacity(99)` no lanza; `checkCapacity(100)` y `checkCapacity(150)` lanzan
  `WishlistFullException`; `MAX_ITEMS == 100`. — `twishlist/domain/WishlistItemTests.java` — FR-004; data-model «Invariantes»
- [X] T006 [P] [TEST] **Modifica (005)** `StockMovementTests` (usa `StockMovementFixtures`/`StockLevelFixtures`):
  `replenished()` es `true` para un ajuste `+5` desde 0 y para una liberación de orden `+2` desde 0; `false` para
  `+5` desde 3, para un ajuste negativo que deja 0, para una reserva desde 5 y para `delta = 0` si el dominio lo
  permite. — `tinventory/domain/StockMovementTests.java` — FR-009, FR-010; R3
- [X] T007 [P] [TEST] Crear `StockReplenishedTests` (como `StockAdjustedTests`): `productId` u `occurredAt` nulos →
  `NullPointerException`; `stockVersion` 0 o negativa → `IllegalArgumentException`; valores válidos se conservan.
  — `tinventory/StockReplenishedTests.java` — FR-011; data-model «Evento público nuevo»
- [X] T008 [P] [CODE] **Modifica (005)** `StockMovement`: añade `public boolean replenished()` =
  `delta > 0 && quantityAfter - delta == 0`, con Javadoc que cite FR-009. Sin otros cambios. —
  `inventory/domain/StockMovement.java` — FR-009; R3
- [X] T009 [P] [CODE] Crear en la raíz de `inventory` el record público
  `StockReplenished(UUID productId, long stockVersion, Instant occurredAt)` con constructor compacto
  (`Objects.requireNonNull` en `productId` y `occurredAt`; `stockVersion >= 1` o `IllegalArgumentException`) y
  Javadoc: «se publica cuando el stock de un producto pasa de 0 a ≥ 1; `stockVersion` es la versión del stock
  tras el cambio». — `inventory/StockReplenished.java` — FR-009, FR-011; R3
- [X] T010 [P] [CODE] Crear `WishlistItemId` (record `@Embeddable` `(UUID customerId, UUID productId)` con columnas
  `customer_id`, `product_id`), `WishlistItem` (entidad `@Table(name = "wishlist_items")`, `@EmbeddedId`,
  `addedAt` → `added_at`, Lombok `@Getter` y constructor protegido, sin setters; `public static final int
  MAX_ITEMS = 100`; `static WishlistItem create(UUID customerId, UUID productId, Instant at)` con
  `Objects.requireNonNull`; `static void checkCapacity(long currentCount)` que lanza `WishlistFullException` si
  `currentCount >= MAX_ITEMS`) y `WishlistFullException` (`RuntimeException` de dominio sin Spring). —
  `wishlist/domain/WishlistItemId.java`, `wishlist/domain/WishlistItem.java`,
  `wishlist/domain/WishlistFullException.java` — FR-003, FR-004; data-model «Entidad WishlistItem»
- [X] T011 [P] [CODE] Crear `RestockAlert` (entidad de lectura `@Table(name = "restock_alerts")`: `@Id UUID id`,
  `customerId`, `productId`, `long stockVersion`, `Instant createdAt`, `boolean read` con columna `read`
  entrecomillada si Hibernate lo exige; `@Getter`, constructor protegido, sin setters ni fábrica: solo la crea la
  sentencia por lotes). — `wishlist/domain/RestockAlert.java` — FR-014; data-model «Entidad RestockAlert»

### Repositorios, vistas y excepciones

- [X] T012 [P] [CODE] Crear `WishlistItemRepository extends JpaRepository<WishlistItem, WishlistItemId>` con:
  `@Query(value = "SELECT pg_advisory_xact_lock(:key)", nativeQuery = true) void lockCustomer(long key)` (si
  Spring Data no admite `void` en una `SELECT` nativa, devolver `Object` o usar `JdbcClient` en un método
  `default`; anotar la decisión); `long countByIdCustomerId(UUID customerId)`; `@Modifying` nativa
  `insertIfAbsent(UUID customerId, UUID productId, Instant addedAt)` con
  `INSERT … ON CONFLICT (customer_id, product_id) DO NOTHING`; `@Modifying` JPQL
  `int deleteByCustomerAndProduct(UUID customerId, UUID productId)`;
  `Page<WishlistItem> findPageByCustomer(UUID customerId, Pageable)` con
  `ORDER BY added_at DESC, product_id DESC` explícito en la consulta (no desde el `Pageable`) y su `countQuery`;
  `@Query` `List<UUID> findProductIdsIn(UUID customerId, Collection<UUID> productIds)`. —
  `wishlist/domain/WishlistItemRepository.java` — FR-003, FR-005, FR-006, FR-008; R8, R9
- [X] T013 [P] [CODE] Crear `RestockAlertRepository extends JpaRepository<RestockAlert, UUID>` con: `@Modifying`
  nativa `int insertForWishers(UUID productId, long stockVersion, Instant occurredAt)` =
  `INSERT INTO restock_alerts (id, customer_id, product_id, stock_version, created_at, read) SELECT
  gen_random_uuid(), w.customer_id, w.product_id, :stockVersion, :occurredAt, false FROM wishlist_items w WHERE
  w.product_id = :productId ON CONFLICT (customer_id, product_id, stock_version) DO NOTHING`;
  `Page<RestockAlert> findPageByCustomer(UUID customerId, Pageable)` con `ORDER BY created_at DESC, id DESC`
  explícito y `countQuery`; `long countByCustomerIdAndReadFalse(UUID customerId)`; `@Modifying`
  `int markRead(UUID id, UUID customerId)` = `UPDATE … SET read = true WHERE id = :id AND customer_id =
  :customerId` (un aviso ya leído también cuenta 1 fila); `@Modifying` `int markAllRead(UUID customerId)` =
  `UPDATE … SET read = true WHERE customer_id = :customerId AND read = false`. —
  `wishlist/domain/RestockAlertRepository.java` — FR-011, FR-015, FR-016; R4, R8, R9
- [X] T014 [P] [CODE] Crear `ProductAvailability` (record **paquete-privado** en `wishlist.application`:
  `(String title, String coverUrl, @Nullable BigDecimal price, boolean available)`) con
  `static Map<UUID, ProductAvailability> load(CatalogProducts catalog, InventoryStock stock, Collection<UUID> ids)`:
  colección vacía → mapa vacío sin consultar; 1 `findSaleInfoById` + 1 `quantitiesOf`; `price` solo si
  `PUBLISHED`; `available` = `PUBLISHED` y unidades ≥ 1. Esta clase fija la ubicación que plan.md dejaba abierta.
  — `wishlist/application/ProductAvailability.java` — FR-006, FR-007, FR-015; R2, R9
- [X] T015 [P] [CODE] Crear las excepciones de aplicación, con el estilo de `review` (`ErrorResponseException`
  subclases con `ProblemDetail`): `WishlistProductNotFoundException` (404 `about:blank`, detalle «Recurso no
  encontrado.»), `RestockAlertNotFoundException` (404 igual) y `WishlistFullProblem` (409, `type`
  `urn:mangateca:problem:wishlist-full`, `title` «Conflict», detalle «Tu lista de deseos está llena (máximo 100
  productos).»). — `wishlist/application/WishlistProductNotFoundException.java`,
  `wishlist/application/RestockAlertNotFoundException.java`, `wishlist/application/WishlistFullProblem.java` —
  FR-002, FR-004, FR-016; R7
- [X] T016 [P] [CODE] Crear la infraestructura web copiando la convención de `review/web` (R9): `PageParams`
  (`page` ≥ 0 por defecto 0, `size` 1..100 por defecto 20, fuera de rango → 400 en su campo), `PageResponse<T>`
  con `static from(Page<T>)`, `CurrentUser` paquete-privado (`UUID` del `sub` del `Jwt`) y `WishlistMapper`
  MapStruct (`componentModel = "spring"`, misma configuración que `ReviewMapper`), vacío por ahora. —
  `wishlist/web/PageParams.java`, `wishlist/web/PageResponse.java`, `wishlist/web/CurrentUser.java`,
  `wishlist/web/WishlistMapper.java` — Constitución IV; R9

### Soporte de tests

- [X] T017 [P] [TEST] Crear el soporte de tests: `WishlistTestData` (con `JdbcClient`, como `ReviewTestData`):
  `clear()` (`DELETE FROM restock_alerts`, `DELETE FROM wishlist_items` y los usuarios que haya creado),
  `UUID customer(String email)` y `UUID admin(String email)` (fila en `users` con las columnas obligatorias, como
  `ReviewTestData`), `void item(UUID customerId, UUID productId, Instant addedAt)`,
  `void fill(UUID customerId, int count)` (inserta `count` productos aleatorios), `UUID alert(UUID customerId,
  UUID productId, long stockVersion, Instant createdAt, boolean read)`, `long countItems(UUID customerId)`,
  `List<Map<String, Object>> alerts(UUID customerId)`, `void block(UUID userId)` (marca la cuenta como bloqueada
  con las mismas columnas que usa la feature 010) y `void awaitReplenishmentsCompleted(Instant since)` (espera, con
  límite de 30 s y sondeo sin `Thread.sleep` fijo, a que no quede ninguna fila de `event_publication` con
  `event_type` que termine en `StockReplenished`, `publication_date >= since` y `completion_date IS NULL`; ignora
  cualquier otra publicación) y `void deleteReplenishmentPublications(Instant since)` (borra esas mismas filas, para
  el test de FR-012).
  `WishlistClient` (con `RestTestClient`, como `ReviewClient`): `list(String query, @Nullable String token)`,
  `add(UUID productId, @Nullable String token)`, `remove(UUID productId, @Nullable String token)`,
  `productIds(String query, @Nullable String token)`, `alerts(String query, @Nullable String token)`,
  `unreadCount(@Nullable String token)`, `markRead(UUID alertId, Object body, @Nullable String token)`,
  `markAllRead(Object body, @Nullable String token)`. Productos con `CatalogTestData.product(…).status(…)` y stock
  con `InventoryTestData.stock(productId, quantity, version)`. — `twishlist/support/WishlistTestData.java`,
  `twishlist/support/WishlistClient.java` — Constitución VI

**Checkpoint**: `./mvnw verify` en verde (sin rutas nuevas; `WishlistItemTests`, `StockMovementTests`,
`StockReplenishedTests` y `ModularityTests` incluidos).

---

## Phase 3: User Story 1 - Guardar productos en mi lista de deseos (Priority: P1) 🎯 MVP

**Goal**: un cliente añade y quita productos publicados de su lista, de forma idempotente y con un máximo de 100.

**Independent Test**: añadir dos productos publicados (verificado en BD con `WishlistTestData`), quitar uno y
comprobar que solo queda el otro.

### Tests for User Story 1 ⚠️

- [X] T018 [US1] [TEST] Crear `WishlistItemsIT` con los escenarios de US1 (no toca US1-6, que va en
  `WishlistSecurityIT`): US1-1 `PUT` de un `PUBLISHED` → 204 y fila con `added_at` = reloj; US1-2 segundo `PUT` →
  204, 1 fila y `added_at` original (avanzar el `MutableClock` entre ambos); US1-3 `DRAFT`, `UNPUBLISHED` y UUID
  aleatorio → 404 `about:blank` sin fila; US1-4 `DELETE` → 204 y sin fila, segundo `DELETE` → 204; US1-5 con
  100 elementos (`fill`) un producto nuevo → 409 `urn:mangateca:problem:wishlist-full` y siguen 100; con 100 uno
  que ya está → 204 (FR-003); con 100, `DELETE` → 204 (edge case «lista llena no impide quitar»); un `DELETE` de un
  producto de la lista que ahora es `UNPUBLISHED` → 204 (FR-005). — `twishlist/WishlistItemsIT.java` — US1-1..5; FR-002..005

### Implementation for User Story 1

- [X] T019 [US1] [CODE] Crear `WishlistService` (`@Service`, `@Transactional`, `@PreAuthorize("hasRole('CUSTOMER')")`
  de clase; inyecta `WishlistItemRepository`, `CatalogProducts`, `InventoryStock`, `Clock`) con
  `void add(UUID customerId, UUID productId)` en el orden de R7/R8: `findSaleInfoById(List.of(productId))` vacío o
  no `PUBLISHED` → `WishlistProductNotFoundException`; `lockCustomer(customerId.getMostSignificantBits())`;
  `existsById` → retorno; `WishlistItem.checkCapacity(countByIdCustomerId)` traduciendo `WishlistFullException` a
  `WishlistFullProblem`; `insertIfAbsent` con `Instant.now(clock)`. Y `void remove(UUID customerId, UUID productId)`
  = `deleteByCustomerAndProduct` sin bloqueo ni comprobación de producto. — `wishlist/application/WishlistService.java` — FR-002..005; R7, R8
- [X] T020 [US1] [CODE] Crear `WishlistController` (`@RestController`, `@RequestMapping("/api/v1/users/me")`,
  `@Tag(name = "Wishlist")`): `PUT /wishlist-items/{productId}` (`operationId` `addWishlistItem`) y
  `DELETE /wishlist-items/{productId}` (`removeWishlistItem`), ambos `@ResponseStatus(NO_CONTENT)`, `productId`
  como `UUID`, cliente desde `CurrentUser`; anotaciones OpenAPI de respuestas 204/401/403/404/409 como el contrato.
  — `wishlist/web/WishlistController.java` — FR-002..005; contrato `addWishlistItem`, `removeWishlistItem`

**Checkpoint**: `WishlistItemsIT` (US1) y `ModularityTests` en verde.

---

## Phase 4: User Story 2 - Consultar mi lista de deseos (Priority: P1)

**Goal**: el cliente ve su lista paginada con precio y disponibilidad actuales, y pregunta qué productos de un
conjunto ya están en ella.

**Independent Test**: con una lista de un producto con stock, uno agotado y uno despublicado, consultarla y comprobar
los campos de cada elemento.

### Tests for User Story 2 ⚠️

- [X] T021 [US2] [TEST] Ampliar `WishlistItemsIT` con US2: US2-1 P1 con stock y P2 agotado (`added_at` distintos)
  → página del más reciente al más antiguo con `productId`, `title`, `coverUrl`, `price` (entero CLP),
  `available` (`true`/`false`) y `addedAt`; ninguna propiedad de unidades en el JSON (FR-007); US2-2 P3
  `UNPUBLISHED` → presente, `available: false`, **sin** propiedad `price`; US2-3 P3 vuelto a `PUBLISHED` (con otro
  título) → aparece con `price` y el título nuevo; US2-4 `wishlist-product-ids?productId={P1}&productId={P4}&productId={aleatorio}`
  → `{productIds: [P1]}`, y un producto `UNPUBLISHED` de la lista también se devuelve (FR-008 «sea cual sea el
  estado»); US2-5 lista vacía → `content: []`, `totalElements: 0`; US2-6 sin `productId` y con 101 → 400 con
  `errors[productId]`; `productId=abc` → 400; paginación `size=1&page=1` → segundo elemento y `totalPages`
  correcto; `size=101` → 400 en `size`. — `twishlist/WishlistItemsIT.java` — US2-1..6; FR-006..008, FR-017

### Implementation for User Story 2

- [X] T022 [US2] [CODE] Crear `WishlistEntry` (record público de aplicación: `UUID productId, String title,
  String coverUrl, @Nullable BigDecimal price, boolean available, Instant addedAt`) y añadir a `WishlistService`:
  `@Transactional(readOnly = true) Page<WishlistEntry> page(UUID customerId, Pageable pageable)` (página +
  `ProductAvailability.load` con los IDs de la página; los ausentes se omiten con `log.warn` del ID) y
  `@Transactional(readOnly = true) Set<UUID> productIdsIn(UUID customerId, Collection<UUID> productIds)`
  (deduplica y llama a `findProductIdsIn`). — `wishlist/application/WishlistEntry.java`,
  `wishlist/application/WishlistService.java` — FR-006..008; R9
- [X] T023 [US2] [CODE] Crear `WishlistProductIdsRequest(@NotNull @Size(min = 1, max = 100, message = "debe tener entre 1 y 100 elementos") List<UUID> productId)`
  (sin `productId` → `errors[productId]` por `@NotNull`; vacío o más de 100 → el mensaje del contrato),
  `WishlistItemResponse` (`@JsonInclude(NON_NULL)`, `price` como `Long` CLP con la misma conversión que el
  catálogo), `WishlistProductIdsResponse(List<UUID> productIds)`; mapeos en `WishlistMapper`; en
  `WishlistController`: `GET /wishlist-items` (`listWishlistItems`, `@Valid PageParams`) y
  `GET /wishlist-product-ids` (`findWishlistedProductIds`, `@Valid @ModelAttribute WishlistProductIdsRequest`). —
  `wishlist/web/WishlistProductIdsRequest.java`, `wishlist/web/WishlistItemResponse.java`,
  `wishlist/web/WishlistProductIdsResponse.java`, `wishlist/web/WishlistMapper.java`,
  `wishlist/web/WishlistController.java` — FR-006..008; R5, R11

**Checkpoint**: `WishlistItemsIT` completo en verde. MVP de la lista (US1 + US2) funcional.

---

## Phase 5: User Story 3 - Recibir un aviso cuando vuelve el stock (Priority: P1)

**Goal**: cada paso de 0 a ≥ 1 del stock de un producto `PUBLISHED`, por ajuste o por liberación de orden, genera
un único aviso para cada cliente que lo tiene en su lista.

**Independent Test**: dos clientes con el producto agotado P en su lista; reponer P; ambos tienen 1 aviso y un
tercer cliente sin P no tiene ninguno.

### Tests for User Story 3 ⚠️

- [X] T024 [P] [US3] [TEST] Crear `StockReplenishedIT` (`@SpringBootTest` + Testcontainers +
  `@RecordApplicationEvents`, o `Scenario` como `StockLevelInitializerIT`): ajuste `RESTOCK +5` desde 0 publica un
  `StockReplenished` con `productId`, `stockVersion` = versión del stock tras el ajuste y `occurredAt` = instante
  del movimiento, además del `StockAdjusted` de siempre (intacto); `RESTOCK` desde 3 → ningún `StockReplenished`;
  cancelar una orden reservada que dejó el producto en 0 (`OrderCancellationService`, vía la ruta de cancelación
  existente o el servicio) → un `StockReplenished` por producto que estaba en 0 y ninguno para los que tenían
  stock (orden creada con `OrderTestData` y cancelada llamando a `OrderCancellationService`, no por HTTP); expirar
  una orden (`OrderExpirationService.expireDue`) → igual; reservar (`InventoryReservations.reserve`) → ninguno. — `tinventory/StockReplenishedIT.java` — FR-009, FR-010; R3; US3-2
- [X] T025 [P] [US3] [TEST] Crear `RestockAlertGenerationIT`: US3-1 A y B con P (`PUBLISHED`, 0 unidades) → ajuste
  `+5` por la ruta de administración → tras `awaitReplenishmentsCompleted`, 1 aviso por cliente con `stock_version` del
  ajuste, `created_at` = instante del ajuste y `read = false`; US3-2 la reposición por cancelación y por expiración
  genera el aviso igual; US3-3 P con 3 unidades → ajuste → 0 avisos; US3-4 tras un aviso, `LOSS` hasta 0 y nuevo
  `RESTOCK` → 2 avisos de P para A; US3-5 tras un aviso, otro `RESTOCK` → sigue 1; US3-6 P `UNPUBLISHED` agotado →
  reposición → 0 avisos; US3-7 C sin P → 0 avisos; US3-8 A quita P y se repone → A 0 avisos, B 1; edge case «lista
  llena no impide recibir avisos»: un cliente con 100 elementos (`fill(…, 99)` + P) recibe el aviso de P;
  reintento: el mismo `StockReplenished` procesado dos veces (llamada directa al listener o republicación) → sigue 1
  aviso por cliente (FR-011); FR-012: con el generador fallando (p. ej. `@MockitoSpyBean` de
  `RestockAlertRepository` que lanza), el ajuste responde 201 y el stock queda cambiado; al terminar ese test,
  `deleteReplenishmentPublications(since)` borra la publicación que quedó sin completar. — `twishlist/RestockAlertGenerationIT.java` —
  US3-1..8; FR-009..012, FR-014

### Implementation for User Story 3

- [X] T026 [US3] [CODE] **Modifica (005)** `StockAdjustmentService.adjust`: después de publicar `StockAdjusted` (sin
  tocarlo), si `movement.replenished()` publica `new StockReplenished(productId, movement.getStockVersion(),
  movement.getCreatedAt())` con el mismo `events`. — `inventory/application/StockAdjustmentService.java` — FR-009; R3
- [X] T027 [US3] [CODE] **Modifica (007)** `InventoryReservations`: inyecta `ApplicationEventPublisher`; en
  `release`, tras `saveAll` (y el `flush` necesario para que `getStockVersion()` refleje la versión persistida),
  publica un `StockReplenished(movement.getProductId(), movement.getStockVersion(), movement.getCreatedAt())` por
  cada movimiento con `replenished()`. `reserve` no cambia. Ningún test construye `InventoryReservations` a mano
  (verificado), así que no hay tests que adaptar. — `inventory/InventoryReservations.java` — FR-009; R3; US3-2
- [X] T028 [US3] [CODE] Crear `RestockAlertGenerator` (`@Component`, sin `@PreAuthorize`) con
  `@ApplicationModuleListener void on(StockReplenished event)`: `catalog.findSaleInfoById(List.of(productId))`; si
  vacío o no `PUBLISHED` → `log.debug` y fin; si no, `restockAlerts.insertForWishers(productId, stockVersion,
  occurredAt)` y `log.info` con ID de producto, versión y número de avisos (sin IDs de clientes). Excepciones sin
  capturar: la publicación queda incompleta y se reintenta al reiniciar (FR-012). —
  `wishlist/application/RestockAlertGenerator.java` — FR-009..012; R4, R14

**Checkpoint**: `StockReplenishedIT`, `RestockAlertGenerationIT` y todos los IT de `inventory` y `order` en verde
(`StockAdjustmentIT`, `StockConcurrencyIT`, cancelación y expiración sin cambios observables).

---

## Phase 6: User Story 4 - Leer mis avisos (Priority: P2)

**Goal**: el cliente consulta sus avisos, cuenta los no leídos y los marca como leídos, uno o todos.

**Independent Test**: con avisos leídos y sin leer (creados con `WishlistTestData.alert`), consultarlos, contar,
marcar uno y comprobar el recuento.

### Tests for User Story 4 ⚠️

- [X] T029 [P] [US4] [TEST] Crear `RestockAlertsIT`: US4-1 página del más reciente al más antiguo con `id`,
  `productId`, `title`, `coverUrl`, `available`, `createdAt`, `read` (empate de `created_at` ordenado por `id`
  descendente); US4-2 3 sin leer y 1 leído → `unreadCount: 3`; US4-3 marcar uno `{read: true}` → 204 y recuento 2;
  repetir → 204 y sigue 2; `{read: false}` y `{}` → 400 con `errors[read]`; US4-4 marcar todos → 204 y recuento 0;
  US4-5 aviso de otro cliente y UUID aleatorio → 404 `about:blank` y el aviso ajeno sigue sin leer; US4-6 aviso de
  un producto ahora `UNPUBLISHED` → presente con `available: false`; FR-017: tras marcar, la lista refleja `read:
  true` en la siguiente petición; paginación y `size=101` → 400. — `twishlist/RestockAlertsIT.java` — US4-1..6; FR-014..017

### Implementation for User Story 4

- [X] T030 [US4] [CODE] Crear `RestockAlertView` (record: `UUID id, UUID productId, String title, String coverUrl,
  boolean available, Instant createdAt, boolean read`) y `RestockAlertService` (`@Service`, `@Transactional`,
  `@PreAuthorize("hasRole('CUSTOMER')")` de clase) con `@Transactional(readOnly = true) Page<RestockAlertView>
  page(UUID customerId, Pageable)` (página + `ProductAvailability.load`; ausentes omitidos con `log.warn`),
  `@Transactional(readOnly = true) long unreadCount(UUID customerId)`, `void markRead(UUID customerId, UUID
  alertId)` (0 filas → `RestockAlertNotFoundException`) y `void markAllRead(UUID customerId)`. —
  `wishlist/application/RestockAlertView.java`, `wishlist/application/RestockAlertService.java` — FR-015, FR-016; R8, R9
- [X] T031 [US4] [CODE] Crear `ReadStatusRequest(@NotNull @AssertTrue Boolean read)`, `RestockAlertResponse`,
  `UnreadCountResponse(long unreadCount)`; mapeos en `WishlistMapper`; `RestockAlertController`
  (`@RequestMapping("/api/v1/users/me/restock-alerts")`, `@Tag(name = "Restock Alerts")`): `GET` (`listRestockAlerts`),
  `GET /unread-count` (`countUnreadRestockAlerts`), `PUT /read-status` (`markAllRestockAlertsRead`, 204) y
  `PUT /{alertId}/read-status` (`markRestockAlertRead`, 204), cuerpos con `@Valid @RequestBody`. —
  `wishlist/web/ReadStatusRequest.java`, `wishlist/web/RestockAlertResponse.java`,
  `wishlist/web/UnreadCountResponse.java`, `wishlist/web/WishlistMapper.java`,
  `wishlist/web/RestockAlertController.java` — FR-015, FR-016; R5, R11

**Checkpoint**: `RestockAlertsIT` en verde; las 8 rutas del contrato existen.

---

## Phase 7: Seguridad, concurrencia y rendimiento (transversal)

**Purpose**: tests obligatorios VI.3 y criterios de concurrencia y rendimiento que cruzan historias.

- [X] T032 [P] [TEST] Crear `WishlistSecurityIT`: para cada una de las 8 rutas, sin token → 401 y con token
  `ADMIN` → 403 (US1-6, FR-001); con token `CUSTOMER` de B, la lista, la pertenencia, los avisos y el recuento solo
  muestran lo de B aunque A tenga elementos y avisos del mismo producto (FR-018, SC-006); marcar el aviso de A con
  token de B → 404 y no cambia; ninguna respuesta de `wishlist` contiene cuántos clientes desean un producto;
  `GET /api/v1/products/{id}` y `GET /api/v1/products` anónimos no tienen propiedades nuevas para un producto que
  está en listas (FR-008, quickstart 17); edge case «cuenta bloqueada»: un cliente con elementos y avisos, bloqueado
  con `WishlistTestData.block`, recibe con su token anterior la misma respuesta que la feature 010 da a una cuenta
  bloqueada en `GET /wishlist-items` y `GET /restock-alerts`, y sus filas siguen en BD. —
  `twishlist/WishlistSecurityIT.java` — US1-6, US4-5; FR-001, FR-008, FR-018; SC-006
- [X] T033 [P] [TEST] Crear `WishlistConcurrencyIT` (con `ExecutorService` y `CountDownLatch`, como
  `ReviewConcurrencyIT`): 8 `PUT` simultáneos del mismo producto → todos 204 y 1 fila (FR-003); con 99 elementos, 8
  `PUT` simultáneos de productos distintos → exactamente uno 204 y siete 409, 100 filas (FR-004, R8); dos ajustes
  `RESTOCK` casi simultáneos de un producto agotado deseado por 3 clientes (cada uno con la `version` leída; el
  perdedor recibe el conflicto de versión existente o se reintenta) → tras `awaitReplenishmentsCompleted`, 1 aviso por
  cliente (FR-011, edge case 2). — `twishlist/WishlistConcurrencyIT.java` — FR-003, FR-004, FR-011
- [X] T034 [P] [TEST] Crear `WishlistPerformanceIT` (como `ReviewPerformanceIT`, con `generate_series`):
  SC-005 con 1.000.000 de filas en `wishlist_items` y 1.000.000 en `restock_alerts` repartidas entre clientes, la
  primera y una página intermedia de la lista y de los avisos y el recuento de un cliente responden en < 1 s
  (medido por HTTP tras una petición de calentamiento); SC-004: tras un ajuste de calentamiento, se mide la mediana
  de 5 `RESTOCK` desde 0 (con un `LOSS` hasta 0 entre cada uno, no medido) de un producto **sin** interesados y de
  otro deseado por 10.000 clientes; la mediana del segundo MUST ser ≤ la del primero + 200 ms; SC-002: tras el
  primer `RESTOCK` medido del producto deseado, `awaitReplenishmentsCompleted` termina en < 60 s y hay 10.000 avisos
  de esa `stock_version`. Limpia sus filas al terminar. — `twishlist/WishlistPerformanceIT.java` — SC-002, SC-004, SC-005

**Checkpoint**: `./mvnw verify` en verde.

---

## Phase 8: Datos semilla (CLAUDE.md, desde 011)

**Purpose**: semilla alineada con las nuevas entidades (FR-019) y verificación de la carga completa.

- [X] T035 [TEST] **Modifica (011)** `SeedDataIT`: añade aserciones de la sección «Lista de deseos y avisos», con
  `D` = *Berserk, Vol. 1* (`…0005-…000000000003`) y `Q` = *Harry Potter y la piedra filosofal*
  (`…0005-…000000000010`), ambos `PUBLISHED` con stock ≥ 1 (lo afirma el propio test):
  `lectora@example.com` (`5eed0000-0006-4000-8000-000000000003`) tiene en su lista `D`, *The Walking Dead, Vol. 1*
  (`…0005-…000000000031`, agotado) y *El alquimista* (`…0005-…000000000012`, despublicado) con `added_at` distintos;
  `X` = *Saga, Vol. 2* (`…0005-…000000000043`, agotado) está en las listas de `cliente01@example.com` y
  `cliente02@example.com`; `cliente01@example.com` tiene ≥ 2 avisos sin leer y ≥ 1 leído, IDs
  `5eed0000-0012-4000-8000-…`; `otaku@example.com` no tiene elementos ni avisos; `Q` (publicado con stock) no está
  en ninguna lista; vía HTTP, la lista de `lectora@example.com` devuelve los tres con la disponibilidad esperada. —
  `src/test/java/com/mangateca/api/platform/seed/SeedDataIT.java` — FR-019
- [X] T036 [SEED] Crear `V8__wishlists.sql` con los escenarios de plan.md «Escenarios semilla» y los IDs de `D` y
  `Q` fijados en T035 (si al cargar la semilla alguno no tiene stock ≥ 1, elegir otro producto `PUBLISHED` con stock
  y actualizar T035, T037 y quickstart.md en el mismo cambio): elementos de
  `lectora@example.com`, `cliente01@example.com` y `cliente02@example.com`; avisos de `cliente01@example.com` (≥ 2
  sin leer y 1 leído) de productos que hoy tienen stock, cada uno con la `stock_version` y el `created_at` de un
  movimiento real de 0 a ≥ 1 de ese producto en la semilla V4 (consultarlos con `SELECT` en la propia migración
  semilla, no a mano); `otaku@example.com` sin filas. Termina con `CREATE OR REPLACE FUNCTION seed.assert_invariants()`
  que conserva **todas** las comprobaciones de la versión V7 y añade: dueño de cada elemento y aviso con rol
  `CUSTOMER`; producto de cada elemento no `DRAFT`; ≤ 100 elementos por cliente; cada aviso corresponde a un
  movimiento con misma versión, `delta > 0`, `quantity_after - delta = 0` y mismo instante (R13); y
  `SELECT seed.assert_invariants();`. — `src/main/resources/db/seed/V8__wishlists.sql` — FR-019; R13
- [X] T037 [P] [DOC] **Modifica (011)** `docs/seed-data.md`: sección «Lista de deseos y avisos» con código de entidad
  `0012` (`restock_alert`), cada escenario con sus IDs, clientes y las letras de quickstart.md (`D`, `X`, `U`, `C`,
  `E`, `Q`), y la versión V8 en la lista de versiones. — `docs/seed-data.md` — FR-019

**Checkpoint**: `./mvnw -Dit.test=SeedDataIT verify` y el arranque local con semilla (V1–V8 sobre V1–V14) en verde.
**MUST** pasar antes del commit.

---

## Phase 9: Polish & Cross-Cutting Concerns

- [X] T038 [DOC] Regenerar `docs/api/openapi.json` desde `/v3/api-docs` con el procedimiento de las features
  anteriores, contrastar las 8 operaciones con `contracts/wishlist.yaml` (`operationId`, tags `Wishlist` y
  `Restock Alerts`, respuestas 204/400/401/403/404/409, esquemas y `price` opcional) y corregir las diferencias en
  las anotaciones de los controladores, no en el contrato. Si `OpenApiContractIT` enumera operaciones autenticadas
  o sus errores, añadir las 8 nuevas. — `docs/api/openapi.json`,
  `src/test/java/com/mangateca/api/platform/web/OpenApiContractIT.java` — DoD OpenAPI
- [X] T039 Ejecutar `./mvnw verify` completo (cero advertencias del compilador) y los escenarios 1–17 de
  quickstart.md contra la aplicación local con semilla; registrar desviaciones en «Notas de implementación». —
  `specs/024-wishlist-stock-alerts/quickstart.md` — SC-001..006

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 (Setup: T001→T002, T003, T004)
   │
Phase 2 (Foundational: T005–T017)
   │
   ├── Phase 3 (US1: T018→T019→T020)
   │      │
   │      └── Phase 4 (US2: T021→T022→T023)   ← comparte WishlistItemsIT, WishlistService, WishlistController
   │
   ├── Phase 5 (US3: T024, T025 → T026, T027 → T028)   ← independiente de US1/US2 (datos con WishlistTestData)
   │
   └── Phase 6 (US4: T029→T030→T031)   ← independiente de US1–US3 (avisos con WishlistTestData.alert)
          │
Phase 7 (T032–T034)  ← necesita las 8 rutas (US1–US4)
   │
Phase 8 (T035→T036, T037)
   │
Phase 9 (T038, T039)
```

### Dentro de cada fase

- `[TEST]` antes que su implementación (deben fallar primero).
- Phase 2: T005–T007 antes que T008–T011; T012 después de T010 y T013 después de T011; T014–T017 en paralelo
  tras T009–T011.
- Phase 5: T024 antes de T026/T027; T025 antes de T028; T028 necesita T009 y T013.
- Phase 8: T035 antes que T036; T037 en paralelo con T036.

## Parallel Opportunities (por fase)

- Phase 1: T003 y T004 en paralelo (T002 depende de T001).
- Phase 2: {T005, T006, T007}, luego {T008, T009, T010, T011}, luego {T014, T015, T016, T017}; T012 y T013 en
  paralelo entre sí.
- Tras Phase 2: US3 (Phase 5) y US4 (Phase 6) pueden avanzar en paralelo con US1/US2; solo comparten
  `WishlistMapper` (T023 y T031: hacerlos en serie).
- Phase 5: T024 y T025 en paralelo.
- Phase 7: T032, T033 y T034 en paralelo.

### Parallel Example: Foundational

```text
Tarea: "T005 WishlistItemTests en twishlist/domain/WishlistItemTests.java"
Tarea: "T006 replenished() en tinventory/domain/StockMovementTests.java"
Tarea: "T007 StockReplenishedTests en tinventory/StockReplenishedTests.java"
```

### Parallel Example: User Story 3

```text
Tarea: "T024 StockReplenishedIT en tinventory/StockReplenishedIT.java"
Tarea: "T025 RestockAlertGenerationIT en twishlist/RestockAlertGenerationIT.java"
```

## Trazabilidad FR → tareas

| FR | Tareas |
|----|--------|
| FR-001 | T019, T030, T032 |
| FR-002 | T015, T018, T019, T020 |
| FR-003 | T001, T002, T012, T018, T019, T033 |
| FR-004 | T005, T010, T015, T018, T019, T033 |
| FR-005 | T012, T018, T019, T020 |
| FR-006 | T014, T021, T022, T023 |
| FR-007 | T014, T021 |
| FR-008 | T012, T021, T022, T023, T032 |
| FR-009 | T006, T008, T009, T024, T025, T026, T027, T028 |
| FR-010 | T006, T024, T025, T028 |
| FR-011 | T001, T002, T007, T013, T025, T033 |
| FR-012 | T025, T028 |
| FR-013 | T028 (sin canal externo), T031 |
| FR-014 | T011, T025, T029 |
| FR-015 | T013, T014, T029, T030, T031 |
| FR-016 | T013, T015, T029, T030, T031 |
| FR-017 | T021, T029 |
| FR-018 | T032 |
| FR-019 | T035, T036, T037 |

## Trazabilidad escenarios → tests

| Escenario | Test |
|-----------|------|
| US1-1..5 | `WishlistItemsIT` (T018) |
| US1-6 | `WishlistSecurityIT` (T032) |
| US2-1..6 | `WishlistItemsIT` (T021) |
| US3-1..8 | `RestockAlertGenerationIT` (T025); US3-2 también `StockReplenishedIT` (T024) |
| US4-1..4, US4-6 | `RestockAlertsIT` (T029) |
| US4-5 | `RestockAlertsIT` (T029), `WishlistSecurityIT` (T032) |
| Edge: altas simultáneas del mismo producto | `WishlistConcurrencyIT` (T033) |
| Edge: reposiciones simultáneas | `WishlistConcurrencyIT` (T033) |
| Edge: lista llena no impide quitar | `WishlistItemsIT` (T018) |
| Edge: lista llena no impide recibir avisos | `RestockAlertGenerationIT` (T025, un cliente con 100 elementos recibe el aviso) |
| Edge: cuenta bloqueada conserva lista y avisos | `WishlistSecurityIT` (T032) |
| Edge: comprar no quita de la lista; carrito independiente | Sin test: ningún código de `wishlist` ni de `cart`/`order` toca la lista (comprobado en revisión, T039) |
| SC-002, SC-004, SC-005 | `WishlistPerformanceIT` (T034) |
| SC-006 | `WishlistSecurityIT` (T032) |

## Implementation Strategy

### MVP (Setup + Foundational + US1 + US2)

Lista de deseos completa (añadir, quitar, consultar, pertenencia) sin avisos. Se puede desplegar y demostrar sola.

### Entrega incremental

1. Setup + Foundational → esquema, dominio, evento y repositorios.
2. US1 + US2 → MVP de la lista.
3. US3 → avisos generados (visibles en BD; el cliente ya ve la disponibilidad en su lista).
4. US4 → lectura y marcado de avisos.
5. Seguridad, concurrencia y rendimiento → semilla → OpenAPI y quickstart.

Commits sugeridos (memoria del proyecto: 2–4 commits agrupados por fase, con IDs de tarea):
`feat(wishlist): add wishlist items and membership (T001-T023)`,
`feat(wishlist): add back-in-stock alerts (T024-T031)`,
`test(wishlist): cover security, concurrency, performance and seed data (T032-T039)`.

## Notes

- `[P]` = archivos distintos y sin dependencias pendientes.
- Verificar que cada `[TEST]` falla antes de implementar.
- Detenerse en cada checkpoint y ejecutar `./mvnw verify`.
- La carga completa de la semilla MUST pasar antes de cada commit que toque V14 o V8.

## Notas de implementación

- `./mvnw verify` completo: 2153 tests; el único fallo (`RestockAlertGenerationIT.shouldGenerateAgainOnlyAfterSellingOut`) era
  un desempate por `id` aleatorio en `WishlistTestData.alerts()` con el reloj fijo; corregido a `created_at, stock_version, id` y
  los IT de avisos y concurrencia repetidos en verde.
- Desviación (T039): los escenarios 1–17 de `quickstart.md` **no se ejecutaron a mano** contra `spring-boot:run`; sus
  equivalentes están cubiertos por `WishlistItemsIT`, `RestockAlertGenerationIT`, `RestockAlertsIT`, `WishlistSecurityIT` y
  `SeedDataIT`.
- `ITs` con 1.000.000 de filas (`WishlistPerformanceIT`, `SeedDataIT`, `OpenApiContractIT`) mostraron pausas de decenas de
  minutos; el SQL medido aparte en un Postgres de prueba responde en < 1 s, por lo que se atribuyen al entorno local.
- `ProductAvailability` quedó como record paquete-privado en `wishlist.application`; `lockCustomer` envuelve
  `pg_advisory_xact_lock` en un `SELECT 1 FROM (…)` porque la función devuelve `void`.
- T040: los escenarios 1–17 de `quickstart.md` se ejecutaron a mano con `./mvnw spring-boot:run` sobre una base nueva
  (semilla V1–V8 sobre V1–V14 cargada en 148 ms) y todos dieron lo esperado; los avisos aparecieron en menos de 3 s.
  Desviaciones: (a) la base local reutilizada (`proyecto-mangateca-backend-postgres-1`) falló en `V7__reviews.sql`
  con `seed invariant order-stock violated by orders …0006` ; causa probable (no verificada): datos de ejecuciones anteriores en esa base, el caso
  documentado en `docs/seed-data.md` («Restablecer») y no se tocó: se usó otro proyecto compose
  (`COMPOSE_PROJECT_NAME`), eliminado al terminar. (b) Escenario 10: `cliente01@example.com` (C) también desea `X`, así que
  tras los pasos 6 y 9 el recuento fue 4 (2 de la semilla + 2 generados), no el de la semilla. (c) Escenario 14: tras borrar
  `X` de la lista de `cliente01`, agotar y reponer dejó su recuento en 2 y subió el del otro cliente de 2 a 3.
  (d) El inicio de sesión tiene límite de intentos (429 con `Retry-After`) y obliga a espaciar los `login` del guion.

## Phase 10: Convergence

- [X] T040 Ejecutar los escenarios 1–17 de `quickstart.md` contra la aplicación local con semilla (`./mvnw spring-boot:run`, V1–V8 sobre V1–V14) y registrar las desviaciones en «Notas de implementación» per T039 / SC-001..SC-006
