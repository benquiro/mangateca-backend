---
description: "Task list for 006-shopping-cart"
---

# Tasks: Shopping Cart

**Input**: Design documents from `/specs/006-shopping-cart/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/openapi.yaml](contracts/openapi.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que la spec pide explícitamente («cada
  escenario de aceptación de esta sección MUST tener un test automatizado»):
  - Invariantes de dominio de `Cart`, `CartLineStatus` y `CartSummary` como tests unitarios sin
    Spring ni BD (VI.2).
  - Seguridad: las 5 operaciones con anónimo → 401; ADMIN → 403 al consultar y al agregar con
    cuerpo válido e inválido; aislamiento entre clientes (VI.3).
  - Flujo feliz de cada endpoint (VI.4; el carrito es endpoint crítico).
  - Un test por cada escenario Given-When-Then de `spec.md` (tabla «Trazabilidad escenarios →
    tests»).
  - Los comportamientos de los que depende el diseño y que research R12 fija como test: migración
    V6 y concurrencia (`CartConcurrencyIT`).
  - Los casos borde de `spec.md` que no son escenarios ni están en la lista anterior se implementan
    en sus tareas; solo tienen test propio los que la tabla de trazabilidad nombra.
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests` (`ApplicationModules.verify()`), `ApiApplicationTests` y `SchemaDriftIT`
  **ya existen** y cubren `cart` sin cambios: no se genera tarea; corren en cada checkpoint.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **Mocks**: solo la capa de aplicación de `cart` (`CartQueryService`, `CartService`) en
  `@WebMvcTest`. Los tests de dominio usan `Clock.fixed` reales. Los IT no usan mocks.
- **Precios en CLP enteros** (research R0): 1050, 300, 2100, 900, 3000, 1000, 1200, 2400, 500.
- **Datos de prueba** solo en `src/test`: productos con `CatalogTestData` (sin cambios,
  `product(...).status(...).price(...)`), stock con `InventoryTestData.stock(productId, quantity,
  version)` (sin cambios) y carritos con `CartTestData` (T022). Cada IT llama a
  `CartTestData.clear()` y a `CatalogTestData.clear()` al empezar. **Ningún `INSERT` de datos en
  V6.**
- **`@WebMvcTest`**: mismo `@Import` que
  `src/test/java/com/mangateca/api/inventory/web/AdminStockControllerTests.java` (cadena de
  seguridad de `platform` e `identity`, `ProblemDetails*`), más `CartMapperImpl`; `MockMvcTester`
  y peticiones con `SecurityMockMvcRequestPostProcessors.jwt().jwt(j -> j.subject(<uuid>)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))`.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` +
  `RestTestClient`, como `src/test/java/com/mangateca/api/inventory/InventorySecurityIT.java`.
  Tokens con `TestTokens.token(subject, List.of("CUSTOMER"))` y
  `token(subject, List.of("ADMIN"))` de `src/test/java/com/mangateca/api/TestSecurityConfiguration.java`.
  Excepción: `CartPersistenceIT` usa el flujo real de `/api/v1/auth` (como `AuthFlowIT`).
- **Nombres de la API**: los estados de la spec (DISPONIBLE, STOCK_INSUFICIENTE, AGOTADO,
  NO_DISPONIBLE) se llaman en la API y el código `AVAILABLE`, `INSUFFICIENT_STOCK`,
  `OUT_OF_STOCK` y `UNAVAILABLE` (data-model §2).
- **Firmas del dominio**: manda data-model §2 (`changeQuantity(productId, quantity, stock, now)`;
  la publicación la comprueba el servicio), no la variante con `published` de research R7.
- **Archivos que no se modifican**: V1–V5, `GlobalExceptionHandler`, `CatalogSecurityConfiguration`,
  `InventorySecurityConfiguration`, `CatalogTestData`, `InventoryTestData`, `pom.xml`, los
  servicios, controladores y DTO de 003/004/005 y ningún test de 001–005 en sus aserciones.
  Excepción inevitable (igual que en la 005): `FlywayMigrationIT` (001) fija la lista exacta de
  tablas y añade `carts` y `cart_items` (T004).
- **Fuera de alcance** (spec): reservas, checkout, carrito de invitado, fusión de carritos,
  expiración, impuestos, descuentos, avisos, vista administrativa.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias** («depende de …»). **Nunca** en tareas que tocan
  `V6__create_cart.sql`, `Cart`, `CartRepository`, `CartService`, `CartQueryService`,
  `CartController`, `CartControllerTests`, `ProductRepository` o `SecurityConfiguration`.
- **[USn]**: historia de `spec.md` (US1–US4).
- **Tipo**: `[TEST]`, `[CODE]`, `[CONFIG]`, `[MIGRATION]` o `[DOC]`.
- «**Modifica (00x)**» marca un archivo existente de las features 001–005.
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/cart/`,
  `test/` = `src/test/java/com/mangateca/api/cart/`,
  `catalog/` = `src/main/java/com/mangateca/api/catalog/`,
  `inventory/` = `src/main/java/com/mangateca/api/inventory/`. Las demás rutas son completas desde
  la raíz del repositorio.

---

## Phase 1: Setup

**Purpose**: esqueleto del módulo nuevo `cart`.

- [X] T001 [CODE] Crear el módulo: `package-info.java` raíz con `@NullMarked @ApplicationModule(displayName = "Cart", allowedDependencies = {"catalog", "inventory"})` y `package-info.java` con `@NullMarked` en `domain`, `application` y `web` (mismo formato que `inventory/package-info.java`). Sin paquete `config`, sin dependencias Maven nuevas ni ADR. — `main/package-info.java`, `main/domain/package-info.java`, `main/application/package-info.java`, `main/web/package-info.java` — plan «Structure Decision»; research R1; Constitución I

**Checkpoint**: `./mvnw verify` en verde; `ModularityTests` detecta el módulo `Cart` sin
violaciones.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: esquema V6, APIs públicas de `catalog` e `inventory`, agregado `Cart`, estado de línea
y resumen, errores, regla de seguridad, lectura del carrito y mapeo a DTO.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V6 (test-first)

- [X] T002 [P] [TEST] Crear `CartMigrationIT` con el patrón de `src/test/java/com/mangateca/api/persistence/InventoryMigrationIT.java` (`@JdbcTest` + `@AutoConfigureTestDatabase(replace = NONE)` + `@Import(TestcontainersConfiguration.class)`; `CREATE DATABASE` nueva, `DataSource` propio, `Flyway.configure().dataSource(…).target("6").migrate()`). Inserta por JDBC una editorial y dos productos. Afirma: (1) en `pg_constraint` existen `carts_customer_id_uk`, `cart_items_cart_id_fkey`, `cart_items_product_id_fkey`, `cart_items_quantity_ck`, `cart_items_position_ck`, `cart_items_cart_product_uk` y `cart_items_cart_position_uk`; (2) en `pg_indexes` existe `cart_items_product_id_idx`; (3) un segundo carrito con el mismo `customer_id` falla por `carts_customer_id_uk`; (4) una línea con `quantity = 0` y otra con `quantity = 11` fallan por `cart_items_quantity_ck`; `position = 0` falla por `cart_items_position_ck`; (5) dos líneas con el mismo `(cart_id, product_id)` fallan por `cart_items_cart_product_uk` y dos con la misma `(cart_id, position)` por `cart_items_cart_position_uk`; (6) `DELETE FROM carts` borra sus líneas y `DELETE FROM products WHERE id = …` borra las líneas de ese producto (cascadas). Debe fallar hasta T003. — `src/test/java/com/mangateca/api/persistence/CartMigrationIT.java` — FR-001, FR-003, FR-007; data-model §1; research R11
- [X] T003 [MIGRATION] Crear `V6__create_cart.sql` (V1–V5 intactas), restricciones **literales** de data-model §1:
  1. `CREATE TABLE carts (id UUID PRIMARY KEY, customer_id UUID NOT NULL CONSTRAINT carts_customer_id_uk UNIQUE, created_at TIMESTAMPTZ NOT NULL, updated_at TIMESTAMPTZ NOT NULL);` — `customer_id` **sin FK** a `users` (R4).
  2. `CREATE TABLE cart_items (id UUID PRIMARY KEY, cart_id UUID NOT NULL CONSTRAINT cart_items_cart_id_fkey REFERENCES carts (id) ON DELETE CASCADE, product_id UUID NOT NULL CONSTRAINT cart_items_product_id_fkey REFERENCES products (id) ON DELETE CASCADE, quantity INTEGER NOT NULL CONSTRAINT cart_items_quantity_ck CHECK (quantity BETWEEN 1 AND 10), position INTEGER NOT NULL CONSTRAINT cart_items_position_ck CHECK (position > 0), added_at TIMESTAMPTZ NOT NULL, CONSTRAINT cart_items_cart_product_uk UNIQUE (cart_id, product_id), CONSTRAINT cart_items_cart_position_uk UNIQUE (cart_id, position));`
  3. `CREATE INDEX cart_items_product_id_idx ON cart_items (product_id);`
  Sin precio, título, total ni estado. Sin datos. — `src/main/resources/db/migration/V6__create_cart.sql` — FR-001, FR-003, FR-007; data-model §1; research R8, R11; depende de T002
- [X] T004 [TEST] **Modifica (001)** `FlywayMigrationIT`: añadir `carts` y `cart_items` a la lista exacta de tablas de `shouldNotCreateBusinessTables` (única aserción tocada, igual que en la 005) y actualizar su `@DisplayName` a «…, inventario (V5) y carrito (V6) …». — `src/test/java/com/mangateca/api/persistence/FlywayMigrationIT.java` — SC-007 (excepción documentada en spec y plan); depende de T003

### API pública de `catalog` (consumidor: `cart`)

- [X] T005 [P] [CODE] Record público `ProductSaleInfo(UUID id, String title, String coverUrl, BigDecimal price, ProductStatus status)` en el paquete raíz de `catalog`, con `Objects.requireNonNull` en el constructor compacto y Javadoc «API pública del módulo, consumida por `cart`». — `catalog/ProductSaleInfo.java` — FR-008, FR-010; data-model §3; research R1, R9
- [X] T006 [CODE] **Modifica (004)** `ProductRepository` + record interno nuevo `catalog.domain.ProductSaleHeader(UUID id, String title, String coverUrl, Money price, PublicationStatus status)`: `@Query("select new com.mangateca.api.catalog.domain.ProductSaleHeader(p.id, p.title, p.coverUrl, p.price, p.status) from Product p where p.id in :ids") List<ProductSaleHeader> findSaleInfoByIdIn(@Param("ids") Collection<UUID> ids)` (proyección, sin grafo). Ninguna consulta existente cambia. — `catalog/domain/ProductSaleHeader.java`, `catalog/domain/ProductRepository.java` — FR-008; data-model §3; research R1, R6
- [X] T007 [CODE] **Modifica (005)** `CatalogProducts`: `List<ProductSaleInfo> findSaleInfoById(Collection<UUID> ids)` — colección vacía → `List.of()` sin consulta; si no, `findSaleInfoByIdIn` → `ProductSaleInfo` con `price.amount()` (`BigDecimal`, escala 0) y el `switch` exhaustivo existente `PublicationStatus → ProductStatus`. «existentes, cualquier estado, sin orden». Actualizar el Javadoc de la clase: consumida por `inventory` y `cart`. `findAllById` y `findIdsByStatus` no cambian. — `catalog/CatalogProducts.java` — FR-008, FR-009, FR-010; data-model §3; research R1, R9; depende de T005, T006

### API pública de `inventory` (primera)

- [X] T008 [P] [CODE] Fachada `InventoryStock` (clase concreta `@Service`, `@Transactional(readOnly = true)`, sin interfaz) en el paquete raíz de `inventory`: `Map<UUID, Integer> quantitiesOf(Collection<UUID> ids)` — colección vacía → `Map.of()` sin consulta; si no, una sola lectura en lote con `StockLevelRepository.findAllById` (heredado de `JpaRepository`; el repositorio no cambia) y «falta de fila → 0» para cada ID pedido. Nunca escribe stock, versión ni movimientos (FR-018). — `inventory/InventoryStock.java` — FR-006, FR-009, FR-018; data-model §3; research R1

### Agregado `Cart` (tests obligatorios VI.2, test-first)

- [X] T009 [P] [TEST] Crear `CartTests` (JUnit 5 + AssertJ, sin Spring), con `Cart.open(customerId, now)` y `Clock.fixed`:
  - `add`: línea nueva al final con `position` = máximo + 1 y `addedAt = now`; producto ya presente suma sobre la cantidad actual sin crear línea; resultante 11 (p. ej. 8 + 3) → `LineQuantityExceeded` aunque haya stock; stock 0 → `OutOfStock`; resultante > stock → `InsufficientStock`; línea nueva con 50 líneas ya presentes → `CartFull`; agregar a una línea existente con 50 líneas se acepta; orden de comprobación de research R7 (cantidad > 10 antes que stock; stock antes que `CartFull`); todo rechazo deja líneas y cantidades intactas; `updatedAt = now` solo si hay cambio.
  - `changeQuantity`: línea inexistente → `LineNotFound`; aumentar con stock 0 → `OutOfStock`; `nueva > stock` y `nueva ≥ actual` → `InsufficientStock` (o `OutOfStock` si stock 0, también con `nueva = actual`); reducir con stock menor que la nueva cantidad se acepta (4 → 2 con stock 2; 4 → 3 con stock 2); fuera de 1..10 → `LineQuantityExceeded`.
  - `remove`: quita la línea y no reutiliza su `position`; inexistente → `LineNotFound`.
  - `clear`: deja la colección vacía, también si ya lo estaba.
  Debe no compilar hasta T013. — `test/domain/CartTests.java` — FR-003, FR-004, FR-006, FR-007, FR-012, FR-013, FR-014; Edge Cases (8 + 3, carrito lleno); data-model §2; research R7, R8
- [X] T010 [P] [TEST] Crear `CartLineStatusTests` (sin Spring), tabla parametrizada de `CartLineStatus.of(@Nullable ProductStatus status, int stock, int quantity)`: `PUBLISHED` + stock ≥ cantidad → `AVAILABLE`; `PUBLISHED` + 0 < stock < cantidad → `INSUFFICIENT_STOCK`; `PUBLISHED` + stock 0 → `OUT_OF_STOCK`; `UNPUBLISHED`, `DRAFT` o `null` (inexistente) → `UNAVAILABLE` con cualquier stock. Debe no compilar hasta T012. — `test/domain/CartLineStatusTests.java` — FR-009; data-model §2
- [X] T011 [P] [CODE] Errores de dominio sin dependencias de HTTP: `sealed` `CartRuleViolation extends RuntimeException permits LineQuantityExceeded, OutOfStock, InsufficientStock, CartFull, LineNotFound` (subclases `final`, mensajes constantes sin valores del usuario ni stock). — `main/domain/CartRuleViolation.java` — FR-006, FR-007, FR-012, FR-013; plan «trade-offs»; research R10
- [X] T012 [P] [CODE] `enum CartLineStatus { AVAILABLE, INSUFFICIENT_STOCK, OUT_OF_STOCK, UNAVAILABLE }` con fábrica estática `of(@Nullable ProductStatus status, int stock, int quantity)` y `boolean countsTowardsTotal()` (solo `AVAILABLE`) y `boolean showsPrice()` (todo salvo `UNAVAILABLE`). Usa `catalog.ProductStatus` (API pública). — `main/domain/CartLineStatus.java` — FR-009, FR-010; data-model §2; depende de T010
- [X] T013 [CODE] Entidades JPA: `CartItem` (`cart_items`; campos `id`, `cart` `@ManyToOne(fetch = LAZY)`, `productId`, `quantity`, `position`, `addedAt`; Lombok `@Getter`, sin `@Data` ni setters públicos; `increase(n)` y `changeTo(n)` package-private que validan 1..10) y `Cart` (`carts`; `id`, `customerId`, `createdAt`, `updatedAt`, `items` `@OneToMany(mappedBy = "cart", cascade = ALL, orphanRemoval = true) @OrderBy("position")`; `@Getter`; fábrica `Cart.open(customerId, now)`; constantes `MAX_LINE_QUANTITY = 10`, `MAX_LINES = 50`; métodos `add(productId, quantity, stock, now)`, `changeQuantity(productId, quantity, stock, now)`, `remove(productId, now)`, `clear(now)` con las reglas y el orden de data-model §2 y research R7; `items` expuesto como lista no modificable). — `main/domain/CartItem.java`, `main/domain/Cart.java` — FR-003, FR-004, FR-006, FR-007, FR-011, FR-012, FR-013, FR-014; data-model §2; research R7, R8; depende de T009, T011
- [X] T014 [CODE] `CartRepository extends JpaRepository<Cart, UUID>`:
  - `@Modifying @Query(nativeQuery = true, value = "INSERT INTO carts (id, customer_id, created_at, updated_at) VALUES (:id, :customerId, :now, :now) ON CONFLICT (customer_id) DO NOTHING") int insertIfAbsent(UUID id, UUID customerId, Instant now)`;
  - `@Lock(PESSIMISTIC_WRITE) Optional<Cart> findByCustomerId(UUID customerId)` (`SELECT … FOR UPDATE`, **sin** `fetch join`: PostgreSQL lo rechaza en el lado nulo);
  - `@EntityGraph(attributePaths = "items") @Query("select c from Cart c where c.customerId = :customerId") Optional<Cart> findWithItemsByCustomerId(UUID customerId)`.
  — `main/domain/CartRepository.java` — FR-001, FR-015; research R5, R6; depende de T003, T013

### Resumen del carrito (test obligatorio VI.2, test-first)

- [X] T015 [P] [TEST] Crear `CartSummaryTests` (sin Spring): `CartSummary.EMPTY` con `lines` vacía, `total = 0` y `totalQuantity = 0`; con P1 1050 × 2 y P2 300 × 3 `AVAILABLE` → subtotales 2100 y 900, total 3000, 5 unidades; líneas `INSUFFICIENT_STOCK` y `OUT_OF_STOCK` traen `unitPrice` y `subtotal` pero no suman al total ni a las unidades; `UNAVAILABLE` trae `unitPrice` y `subtotal` `null` y no suma; 50 líneas de 9 999 999 × 10 suman sin pérdida de precisión (`BigDecimal`). Debe no compilar hasta T016. — `test/application/CartSummaryTests.java` — FR-008, FR-010; SC-002; Edge Cases (precisión); data-model §2; research R9
- [X] T016 [CODE] Records `CartLine(UUID productId, String title, String coverUrl, @Nullable BigDecimal unitPrice, int quantity, @Nullable BigDecimal subtotal, CartLineStatus status)` («`unitPrice` y `subtotal` son `null` solo con `UNAVAILABLE`», validado en el constructor compacto) y `CartSummary(List<CartLine> lines, BigDecimal total, int totalQuantity)` con `List.copyOf`, `CartSummary.EMPTY` y fábrica `CartSummary.of(List<CartLine>)` que suma solo `AVAILABLE`. — `main/application/CartLine.java`, `main/application/CartSummary.java` — FR-008, FR-010; data-model §2; research R9; depende de T012, T015

### Errores HTTP (patrón de `inventory/application/InventoryNotFoundException.java`)

- [X] T017 [P] [CODE] `ErrorResponseException` del carrito, `detail` constantes sin stock ni valores del usuario (contrato `CartConflict`/`NotFound`/`ValidationError`):
  - `CartNotFoundException` — 404, `type = about:blank`, `title = Not Found`, `detail = "Recurso no encontrado."` (idéntico al de `CatalogNotFoundException`);
  - `ProductOutOfStockException` — 409, `type = urn:mangateca:problem:product-out-of-stock`, `detail = "El producto está agotado."`;
  - `CartInsufficientStockException` — 409, `type = urn:mangateca:problem:cart-insufficient-stock`, `detail = "No hay stock suficiente para la cantidad pedida."`;
  - `CartFullException` — 409, `type = urn:mangateca:problem:cart-full`, `detail = "El carrito alcanzó el máximo de productos distintos."`;
  - `CartLineQuantityException` — 400, `type = about:blank`, `detail = "La petición contiene campos inválidos."`, `errors = [{field: "quantity", message: "la cantidad de la línea debe estar entre 1 y 10"}]` con el mismo formato que produce Bean Validation en `GlobalExceptionHandler`.
  — `main/application/CartNotFoundException.java`, `main/application/ProductOutOfStockException.java`, `main/application/CartInsufficientStockException.java`, `main/application/CartFullException.java`, `main/application/CartLineQuantityException.java` — FR-017; research R10
- [X] T018 [P] [CODE] `CartTokenException` — copia de `inventory/web/AdminTokenException.java` (401, `about:blank`, `detail = "Token de acceso inválido."`) para un `sub` ausente o que no es UUID, sin importar internos de `inventory`. — `main/web/CartTokenException.java` — FR-016; research R4

### Autorización antes que validación

- [X] T019 [CONFIG] **Modifica (001)** `SecurityConfiguration`: `.requestMatchers("/api/v1/carts/**").hasRole("CUSTOMER")` después de `/api/v1/admin/**` y antes de `anyRequest()`. Ninguna otra regla cambia. — `src/main/java/com/mangateca/api/platform/security/SecurityConfiguration.java` — FR-016; research R3

### Lectura del carrito (compartida por todas las historias)

- [X] T020 [CODE] `CartQueryService` (`@Service`, `@PreAuthorize("hasRole('CUSTOMER')")` en la clase):
  - `@Transactional(readOnly = true, isolation = REPEATABLE_READ) CartSummary get(UUID customerId)`: `findWithItemsByCustomerId`; sin carrito o sin líneas → `CartSummary.EMPTY` **sin crear la fila** (FR-001).
  - `CartSummary summarize(Cart cart)` (público, lo usa `CartService` dentro de su transacción): IDs de las líneas → **una** llamada a `CatalogProducts.findSaleInfoById` y **una** a `InventoryStock.quantitiesOf`; por línea, `CartLineStatus.of(info?.status, stock, quantity)`; producto ausente del catálogo → se omite la línea de la respuesta, sin inventar título ni portada (inalcanzable: la FK `cart_items_product_id_fkey` con cascada borra la línea junto con el producto; Edge Cases); `unitPrice`/`subtotal` `null` si `UNAVAILABLE`; orden de las líneas por `position`.
  3 sentencias fijas para cualquier número de líneas; sin N+1. — `main/application/CartQueryService.java` — FR-001, FR-008, FR-009, FR-010, FR-011; Edge Cases (precio y disponibilidad en cada consulta); research R6; depende de T007, T008, T014, T016

### Web compartida

- [X] T021 [P] [CODE] DTO y mapper: `CartItemResponse(UUID productId, String title, String coverUrl, @Nullable Long unitPrice, int quantity, @Nullable Long subtotal, CartLineStatus status)` con `@JsonInclude(NON_NULL)` en `unitPrice`/`subtotal` («Ausente si `status` = UNAVAILABLE»); `CartResponse(List<CartItemResponse> items, long total, int totalQuantity)`; `CartMapper` (MapStruct) `CartSummary → CartResponse` con `longValueExact()` para dinero. `@Schema` según `contracts/openapi.yaml`. — `main/web/CartItemResponse.java`, `main/web/CartResponse.java`, `main/web/CartMapper.java` — FR-008, FR-010; research R9; depende de T016

### Soporte de datos de prueba

- [X] T022 [P] [TEST] `CartTestData` (`@Component` de test con `JdbcClient`, como `inventory/support/InventoryTestData.java`): `clear()` (`DELETE FROM carts`); `UUID cart(UUID customerId)`; `void line(UUID cartId, UUID productId, int quantity, int position)`; `List<Map<String, Object>> lines(UUID customerId)` (ordenadas por `position`); `boolean hasCart(UUID customerId)`. Más un helper `publishedProduct(CatalogTestData, InventoryTestData, String title, long price, int stock)` que crea el producto `PUBLISHED` y su fila de stock. Durante la implementación se añadió `CartClient` (mismo paquete `support`), helper HTTP compartido por los IT del carrito. — `src/test/java/com/mangateca/api/cart/support/CartTestData.java` — research R12; depende de T003

**Checkpoint**: `./mvnw verify` en verde: `CartMigrationIT`, `CartTests`, `CartLineStatusTests`,
`CartSummaryTests`, `ModularityTests` (`cart → catalog, inventory` solo por API pública) y
`SchemaDriftIT` (tablas nuevas) pasan; ningún test de 001–005 cambia salvo T004.

---

## Phase 3: User Story 1 - Agregar un producto al carrito (Priority: P1) 🎯 MVP

**Goal**: el cliente agrega productos publicados con stock; agotados, sin stock suficiente, no
vendibles y cantidades inválidas se rechazan sin cambiar el carrito.

**Independent Test**: como cliente, `POST /api/v1/carts/me/items` con productos publicados con
stock, agotados, no publicados e inexistentes; la respuesta trae el carrito completo.

### Tests for User Story 1

- [X] T023 [P] [US1] [TEST] Crear `CartControllerTests` (`@WebMvcTest(CartController.class)`, servicios mockeados, ver «Reglas»): `POST /api/v1/carts/me/items` (1) con `quantity` 0, -1 y 11 → 400 con `errors[].field = "quantity"` y el servicio no se invoca (escenario «Cantidad inválida»); (2) sin `productId` → 400 con `errors[].field = "productId"`; `productId: "abc"` (UUID mal formado en el cuerpo) → 400 `ProblemDetail` sin exigir `errors` (lo produce `HttpMessageNotReadableException`, que `GlobalExceptionHandler` no sobrescribe) y el servicio no se invoca (Edge Cases); (3) flujo feliz → 200 con el JSON de `CartResponse` y el servicio recibe `customerId = sub` y el comando; (4) una línea `UNAVAILABLE` se serializa sin `unitPrice` ni `subtotal`; (5) `sub` que no es UUID → 401 `CartTokenException`; (6) el servicio lanza `CartFullException`, `ProductOutOfStockException`, `CartInsufficientStockException` → 409 con su `type`; `CartLineQuantityException` → 400 con `errors[].field = "quantity"`; `CartNotFoundException` → 404. Debe no compilar hasta T026. — `test/web/CartControllerTests.java` — FR-004, FR-007, FR-016, FR-017; US1 «Cantidad inválida»
- [X] T024 [P] [US1] [TEST] Crear `CartAddIT` (IT con HTTP, token CUSTOMER), un test por escenario: «Agregar un producto disponible a un carrito vacío» (stock 5, agrega 2 → una línea de 2, `total` presente, `stock_levels` y `stock_movements` sin cambios — FR-018); «…suma la cantidad» (2 + 1 → una línea de 3); «Agregar un producto agotado» (409 `product-out-of-stock`, carrito sin cambios en BD); «Agregar más unidades de las disponibles» (stock 3, 2 + 2 → 409 `cart-insufficient-stock`, línea sigue en 2); outline «no se puede vender» × 3 (`DRAFT`, `UNPUBLISHED`, UUID inexistente → 404 con cuerpo idéntico al del catálogo, sin crear el carrito). Casos borde con test: 8 + 3 con stock 20 → 400 `errors[].field = "quantity"`; carrito con 50 líneas (`CartTestData`) + producto nuevo → 409 `cart-full`, + otra unidad de una línea existente → 200; las respuestas 409 no contienen el stock (assert sobre `detail`). Debe fallar hasta T027. — `test/CartAddIT.java` — FR-001, FR-004, FR-005, FR-006, FR-007, FR-017, FR-018; US1 (todos los escenarios); SC-005

### Implementation for User Story 1

- [X] T025 [P] [US1] [CODE] `AddCartItemCommand(UUID productId, int quantity)` y `AddCartItemRequest(@NotNull UUID productId, @NotNull @Min(1) @Max(10) Integer quantity)` (mensaje de `quantity`: «la cantidad de la línea debe estar entre 1 y 10»). — `main/application/AddCartItemCommand.java`, `main/web/AddCartItemRequest.java` — FR-004, FR-007; contrato `AddCartItemRequest`
- [X] T026 [US1] [CODE] `CartController` (`@RestController @RequestMapping("/api/v1/carts/me")`): helper privado `customerId(Jwt)` → `UUID.fromString(jwt.getSubject())`, `CartTokenException` si falta o no es UUID; `@PostMapping("/items") CartResponse add(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddCartItemRequest request)` → 200. `@Operation`/`@ApiResponse` con `operationId = addCartItem`. — `main/web/CartController.java` — FR-004, FR-015, FR-016; research R2, R4; depende de T018, T021, T025
- [X] T027 [US1] [CODE] `CartService` (`@Service`, `@PreAuthorize("hasRole('CUSTOMER')")` en la clase, `@Transactional` por método, `Clock` inyectado) con `CartSummary add(UUID customerId, AddCartItemCommand command)` en este orden (research R5, R7): (1) `findSaleInfoById(List.of(productId))`; ausente o no `PUBLISHED` → `CartNotFoundException` **sin crear el carrito**; (2) `insertIfAbsent(UUID.randomUUID(), customerId, now)`; (3) `findByCustomerId` (bloqueo); (4) `quantitiesOf` del producto; (5) `cart.add(...)`; (6) traducir `CartRuleViolation` con `switch` exhaustivo: `LineQuantityExceeded → CartLineQuantityException`, `OutOfStock → ProductOutOfStockException`, `InsufficientStock → CartInsufficientStockException`, `CartFull → CartFullException`, `LineNotFound → CartNotFoundException`; (7) `cartQueryService.summarize(cart)`. Todo rechazo revierte la transacción, incluido el `insertIfAbsent` de (2) (las `ErrorResponseException` son `RuntimeException`): el carrito no cambia y no queda una fila vacía. Nunca escribe stock. — `main/application/CartService.java` — FR-001, FR-004, FR-005, FR-006, FR-007, FR-015, FR-018; research R5, R7, R10; depende de T020, T025

**Checkpoint**: `CartControllerTests` y `CartAddIT` en verde; quickstart §3 hasta el `POST` con 11.

---

## Phase 4: User Story 2 - Ver el carrito (Priority: P1)

**Goal**: el cliente consulta su carrito con precio vigente, subtotales, total y estado de cada
línea, sin ver cantidades de stock.

**Independent Test**: armar con `CartTestData` un carrito con productos disponibles, agotados,
despublicados y con precio cambiado, y `GET /api/v1/carts/me`.

### Tests for User Story 2

- [X] T028 [US2] [TEST] Ampliar `CartControllerTests`: `GET /api/v1/carts/me` flujo feliz → 200 con `items`, `total`, `totalQuantity` y el servicio recibe `customerId = sub`. Debe fallar hasta T030. — `test/web/CartControllerTests.java` — FR-008; VI.4
- [X] T029 [P] [US2] [TEST] Crear `CartViewIT` (IT con HTTP), un test por escenario: «sin carrito ve un carrito vacío» (`items []`, `total 0`, `totalQuantity 0`, **sin fila** en `carts`); «Contenido de un carrito» (P1 1050 × 2, P2 300 × 3 → cada línea con `productId`, `title`, `coverUrl`, `unitPrice`, `quantity`, `subtotal`, `status`; subtotales 2100 y 900; total 3000; 5 unidades); «orden en que se agregaron» (P2, P1, P2 vía `POST` → orden P2, P1); «precio vigente» (agregado a 1000, cambio de precio a 1200 con `CatalogTestData`/`UPDATE` → `unitPrice` 1200, subtotal 2400); outline «Líneas que no se pueden comprar» × 3 (despublicado → `UNAVAILABLE`, stock 0 → `OUT_OF_STOCK`, stock 1 → `INSUFFICIENT_STOCK`; cantidad 2 conservada; total 500); «Datos de una línea no disponible» (sin claves `unitPrice` ni `subtotal` en el JSON); «Una línea vuelve a ser comprable» (stock 0 → reponer con `InventoryTestData.stock` → `AVAILABLE` y suma). Ninguna respuesta contiene el stock. Debe fallar hasta T030. — `test/CartViewIT.java` — FR-001, FR-008, FR-009, FR-010, FR-011; US2 (todos los escenarios); SC-002, SC-006

### Implementation for User Story 2

- [X] T030 [US2] [CODE] `CartController`: `@GetMapping CartResponse get(@AuthenticationPrincipal Jwt jwt)` → `cartQueryService.get(customerId)` → `CartMapper`; `operationId = getMyCart`. — `main/web/CartController.java` — FR-008, FR-016; research R2, R6; depende de T020, T026

**Checkpoint**: `CartViewIT` y `CartControllerTests` en verde; US1 sigue en verde.

---

## Phase 5: User Story 3 - Modificar y vaciar el carrito (Priority: P1)

**Goal**: fijar cantidad, quitar líneas en cualquier estado y vaciar el carrito.

**Independent Test**: sobre un carrito con varias líneas, `PUT`/`DELETE` de `items/{productId}` y
`DELETE` de `items`.

### Tests for User Story 3

- [X] T031 [US3] [TEST] Ampliar `CartControllerTests`: `PUT /api/v1/carts/me/items/{productId}` con `quantity` 0 y 11 → 400 `errors[].field = "quantity"`; `productId` mal formado en `PUT` y `DELETE` → 400 con `errors` (Edge Cases); flujo feliz de `PUT`, `DELETE …/items/{productId}` y `DELETE …/items` → 200 con `CartResponse`. Debe fallar hasta T034. — `test/web/CartControllerTests.java` — FR-012, FR-013, FR-014, FR-017; VI.4
- [X] T032 [P] [US3] [TEST] Crear `CartModifyIT` (IT con HTTP), un test por escenario: «Fijar la cantidad» (2 → 4 con stock 5); «mayor que el stock» (stock 3, 2 → 5 → 409 `cart-insufficient-stock`, sigue en 2); «Reducir … con stock insuficiente» (4 con stock 2 → fijar 2 → cantidad 2 y `AVAILABLE`); «Aumentar … agotada» (1 con stock 0 → fijar 2 → 409 `product-out-of-stock`, sigue en 1); «Fijar … que no está» → 404; «Quitar una línea» (P y Q → quitar P → solo Q); «Quitar una línea no comprable» (P despublicado → quitar → sin P); «Quitar … que no está» → 404; «Vaciar el carrito» (P y Q → `items []`, total 0; la fila de `carts` persiste); «Vaciar un carrito vacío» → 200 vacío (también sin fila: no la crea). Caso borde con test: fijar la cantidad de una línea `UNAVAILABLE` → 404. Debe fallar hasta T035. — `test/CartModifyIT.java` — FR-011, FR-012, FR-013, FR-014, FR-015; US3 (todos los escenarios); Edge Cases (NO_DISPONIBLE)

### Implementation for User Story 3

- [X] T033 [P] [US3] [CODE] `SetCartItemQuantityRequest(@NotNull @Min(1) @Max(10) Integer quantity)` (mismo mensaje que T025). — `main/web/SetCartItemQuantityRequest.java` — FR-012; contrato `SetCartItemQuantityRequest`
- [X] T034 [US3] [CODE] `CartController`: `@PutMapping("/items/{productId}") setQuantity(jwt, @PathVariable UUID productId, @Valid @RequestBody SetCartItemQuantityRequest)` (`operationId = setCartItemQuantity`); `@DeleteMapping("/items/{productId}") remove(jwt, productId)` (`removeCartItem`); `@DeleteMapping("/items") clear(jwt)` (`clearCart`). Todos → 200 `CartResponse`. — `main/web/CartController.java` — FR-012, FR-013, FR-014, FR-015; research R2; depende de T030, T033
- [X] T035 [US3] [CODE] `CartService`:
  - `changeQuantity(customerId, productId, quantity)`: `findByCustomerId` (bloqueo); sin carrito o sin la línea → `CartNotFoundException`; `findSaleInfoById` del producto ausente o no `PUBLISHED` → `CartNotFoundException`; `quantitiesOf`; `cart.changeQuantity(...)`; traducción de `CartRuleViolation` (mismo `switch` que T027, extraído a un método privado); `summarize`.
  - `remove(customerId, productId)`: bloqueo; sin carrito → `CartNotFoundException`; `cart.remove(...)` en cualquier estado de la línea; `summarize`.
  - `clear(customerId)`: bloqueo; sin carrito → `CartSummary.EMPTY` **sin crear la fila**; si no, `cart.clear(now)` y `summarize`.
  — `main/application/CartService.java` — FR-011, FR-012, FR-013, FR-014, FR-015; research R5, R7; depende de T027

**Checkpoint**: `CartModifyIT` y `CartControllerTests` en verde; US1 y US2 siguen en verde.

---

## Phase 6: User Story 4 - Carrito persistente y privado (Priority: P1)

**Goal**: el carrito sobrevive al cierre de sesión y nadie más puede verlo ni cambiarlo; invitados
→ 401 y administradores → 403.

**Independent Test**: armar un carrito, cerrar e iniciar sesión, consultarlo; invocar las 5
operaciones sin token, como ADMIN y como otro cliente.

Esta historia no tiene código propio: verifica T019, T026, T027 y T035 (regla de URL, `sub` del
token y ausencia de identificadores en rutas y cuerpos).

### Tests for User Story 4

- [X] T036 [P] [US4] [TEST] Crear `CartSecurityIT` (IT con HTTP): outline «Invitado» × 5 (`GET /carts/me`, `POST /items`, `PUT /items/{id}`, `DELETE /items/{id}`, `DELETE /items` sin token → 401 `ProblemDetail`); outline «Administrador» × 3 (`GET` sin cuerpo, `POST` con cuerpo válido, `POST` con `{}` → 403, nunca 400) más los 3 casos que exige SC-004 para el resto de operaciones (`PUT /items/{id}` con `{"quantity": 0}`, `DELETE /items/{id}` y `DELETE /items` → 403); «Cada cliente ve solo su carrito» (A con P, B con Q → B ve solo Q); «Un cliente no puede modificar el carrito de otro» (B quita P → 404; el carrito de A sigue con P en BD). — `test/CartSecurityIT.java` — FR-016; US4 (escenarios 2–5); SC-003, SC-004; Constitución V
- [X] T037 [P] [US4] [TEST] Crear `CartPersistenceIT` con el flujo real de `/api/v1/auth` (registro, login, `POST` de 2 unidades de P, logout, login de nuevo con otro refresh token) → `GET /carts/me` devuelve 2 unidades de P. — `test/CartPersistenceIT.java` — FR-002; US4 «El carrito sobrevive al cierre de sesión»; SC-001

**Checkpoint**: `CartSecurityIT` y `CartPersistenceIT` en verde.

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T038 [TEST] Crear `CartConcurrencyIT` (IT con HTTP, dos hilos + `CountDownLatch`, mismo cliente): (1) dos `POST` simultáneos de 1 unidad de P con stock 5 → ambos 200 y **una** línea con cantidad 2; (2) dos primeros `POST` simultáneos sin carrito previo → ambos 200, una sola fila en `carts` (ningún 500); (3) `POST` de P ↔ `DELETE /items` → ambos 200 y el carrito final es vacío o contiene P, nunca 500; (4) dos `PUT` simultáneos (3 y 4) → ambos 200, ninguno 409, la cantidad final es uno de los dos valores. Repetir cada caso 20 veces. — `test/CartConcurrencyIT.java` — FR-015; Edge Cases (concurrencia); research R5, R12
- [X] T039 [DOC] Contrastar `GET /v3/api-docs` (perfil `dev`) con `contracts/openapi.yaml`: las 5 operaciones de `/api/v1/carts/me…` con sus `operationId`, esquemas y códigos; ajustar `@Schema`/`@ApiResponse` del controlador ante divergencias no aceptadas (cabecera del contrato) y verificar que las rutas de 003, 004 y 005 no cambian. — `main/web/*.java`, `specs/006-shopping-cart/contracts/openapi.yaml` — FR-017, FR-018; plan «DoD»
- [X] T040 [DOC] Ejecutar `./mvnw verify` completo (cero advertencias con `-Xlint:all`, 001–006 en verde, SC-007) y el escenario manual de `quickstart.md` §2–§4 (incluido `stock_levels`/`stock_movements` sin cambios tras usar el carrito); registrar el resultado en el mensaje del último commit. — `specs/006-shopping-cart/quickstart.md` — SC-001…SC-007; FR-018

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 (Setup) ──► Phase 2 (Foundational) ──► US1 (Phase 3) ──► US2 (Phase 4) ──► US3 (Phase 5) ──► US4 (Phase 6) ──► Polish (Phase 7)
```

- **US1 → US2 → US3** son secuenciales solo porque comparten `CartController`,
  `CartControllerTests` y `CartService`; funcionalmente US2 solo necesita Foundational (los
  datos se arman con `CartTestData`).
- **US4** necesita las 5 rutas (US1–US3).
- **Polish** necesita todas las historias.

### Dentro de cada fase

- `[TEST]` antes de su implementación (falla o no compila hasta entonces).
- Foundational: T002 → T003 → T004; T005 + T006 → T007; T010 → T012; T009 + T011 → T013 → T014;
  T012 + T015 → T016; T007 + T008 + T014 + T016 → T020; T016 → T021; T003 → T022.
- US1: T025 → T026 → T027. US2: T030 tras T026. US3: T033 → T034; T027 → T035.

## Parallel Opportunities (por fase)

| Fase | En paralelo |
|------|-------------|
| Foundational | T002, T005, T008, T009, T010, T011, T015, T017, T018 desde el inicio; T021 y T022 tras sus dependencias |
| US1 | T023, T024, T025 |
| US2 | T029 junto con T028 |
| US3 | T032, T033 junto con T031 |
| US4 | T036, T037 |

### Parallel Example: Foundational

```text
Task: "T002 CartMigrationIT en src/test/java/com/mangateca/api/persistence/CartMigrationIT.java"
Task: "T005 ProductSaleInfo en catalog/ProductSaleInfo.java"
Task: "T008 InventoryStock en inventory/InventoryStock.java"
Task: "T009 CartTests en test/domain/CartTests.java"
Task: "T010 CartLineStatusTests en test/domain/CartLineStatusTests.java"
Task: "T015 CartSummaryTests en test/application/CartSummaryTests.java"
Task: "T017 Excepciones HTTP en main/application/"
```

### Parallel Example: User Story 1

```text
Task: "T023 CartControllerTests en test/web/CartControllerTests.java"
Task: "T024 CartAddIT en test/CartAddIT.java"
Task: "T025 AddCartItemCommand y AddCartItemRequest"
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T003, T014, T020, T027 | T024, T029 |
| FR-002 | T003 | T037 |
| FR-003 | T003, T013 | T002, T009 |
| FR-004 | T013, T025–T027 | T009, T023, T024 |
| FR-005 | T027 | T024 |
| FR-006 | T008, T013, T027 | T009, T024 |
| FR-007 | T003, T013, T017, T027 | T002, T009, T023, T024 |
| FR-008 | T005–T007, T016, T020, T021, T030 | T015, T028, T029 |
| FR-009 | T008, T012, T020 | T010, T029 |
| FR-010 | T012, T016, T020, T021 | T015, T029 |
| FR-011 | T013, T020, T035 | T029, T032 |
| FR-012 | T013, T033–T035 | T009, T031, T032 |
| FR-013 | T013, T034, T035 | T009, T032 |
| FR-014 | T013, T034, T035 | T009, T032 |
| FR-015 | T014, T027, T035 | T038 |
| FR-016 | T018, T019, T026 | T023, T036 |
| FR-017 | T017, T018 | T023, T024, T031 |
| FR-018 | T008, T027 | T024, T039, T040 |

## Trazabilidad escenarios → tests

| Historia | Escenarios | Test |
|----------|-----------|------|
| US1 | 4 escenarios + outline «no se puede vender» × 3 | `CartAddIT` (T024) |
| US1 | outline «Cantidad inválida» × 3 | `CartControllerTests` (T023) |
| US2 | 6 escenarios + outline «no se pueden comprar» × 3 | `CartViewIT` (T029) |
| US3 | 10 escenarios | `CartModifyIT` (T032) |
| US4 | «sobrevive al cierre de sesión» | `CartPersistenceIT` (T037) |
| US4 | 2 de aislamiento + outline invitado × 5 + outline admin × 3 (+ 3 casos admin por SC-004) | `CartSecurityIT` (T036) |
| Edge Cases | concurrencia (4 casos) | `CartConcurrencyIT` (T038) |
| Edge Cases | 8 + 3, carrito lleno, sin revelar stock | `CartAddIT` (T024), `CartTests` (T009) |
| Edge Cases | fijar línea NO_DISPONIBLE, UUID mal formado | `CartModifyIT` (T032), `CartControllerTests` (T031) |

## Implementation Strategy

### MVP (Foundational + US1)

Setup → Foundational → US1: el cliente ya puede agregar productos y ve el carrito completo en la
respuesta del `POST`. Validar con `CartAddIT` y quickstart §3 (primeros `curl`).

### Entrega incremental

1. US2: consulta independiente del carrito (lo que el frontend muestra al entrar).
2. US3: corrección de líneas y vaciado (libera líneas no comprables).
3. US4: verificación de persistencia y privacidad (sin código nuevo).
4. Polish: concurrencia, contraste de OpenAPI y verificación final.

## Notes

- Commits agrupados por fase (Conventional Commits con IDs de tarea, sin trailers):
  1. `feat(cart): add cart schema, public catalog and inventory reads and cart aggregate (T001–T022)`
  2. `feat(cart): add, view cart endpoints (T023–T030)`
  3. `feat(cart): modify and clear cart, security and persistence coverage (T031–T037)`
  4. `test(cart): cover concurrency and close polish phase (T038–T040)`
- Al cerrar cada fase: `spec-reviewer` contra spec, plan y Constitución antes del commit.
- `[P]` = archivos distintos y sin dependencias pendientes; nunca dos `[P]` sobre el mismo archivo.

---

## Phase 8: Convergence

- [X] T041 Resolve the `position` reuse divergence: `Cart.nextPosition()` computes max + 1 over the present lines, so removing the last line (or clearing the cart) lets a later add reuse its number, while research R8 states «`position` no se reutiliza al quitar (sigue creciendo)»; either make positions keep growing (e.g. a per-cart high-water mark, which needs a new migration since V6 is immutable) or record the accepted deviation in research R8 and the `CartTests` remove case (add a test that removes the last line and pins the chosen behavior) — `main/domain/Cart.java`, `test/domain/CartTests.java`, `specs/006-shopping-cart/research.md` per plan: R8 position decision (contradicts)
