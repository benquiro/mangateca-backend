---
description: "Task list for 005-inventory"
---

# Tasks: Inventory

**Input**: Design documents from `/specs/005-inventory/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/openapi.yaml](contracts/openapi.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que la spec pide explícitamente («cada
  escenario de aceptación … MUST tener un test automatizado»):
  - Invariantes de dominio de `StockLevel`, `AdjustmentReason`, `StockMovement` e
    `InventoryProperties` como tests unitarios sin Spring ni BD (VI.2).
  - Seguridad: las 4 operaciones admin con anónimo 401 y CUSTOMER 403 (cuerpo válido e inválido
    en el `POST`); disponibilidad anónima permitida; escrituras anónimas a esa ruta → 401 (VI.3).
  - Flujo feliz de cada endpoint (VI.4).
  - Un test por cada escenario Given-When-Then de `spec.md` (tabla «Trazabilidad escenarios →
    tests»).
  - Los comportamientos de los que depende el diseño y que research R15 fija como test: migración
    V5, listener idempotente, cascada de borrado, filtro por estado con 70 000 IDs, 404 idéntico al
    de `catalog`, tabla de enlace de `productIds` (R9) y claim `email` del token (R10:
    `AccessTokenIssuerTests` es la única prueba de que el token **real** lleva el claim; los IT
    acuñan tokens con `TestTokens` y no pasan por `AccessTokenIssuer`).
  - **Comparación de instantes**: `Clock.systemUTC()` puede dar nanosegundos y `TIMESTAMPTZ` guarda
    microsegundos. Toda aserción que compare un instante guardado en la BD con otro debe usar
    valores **leídos de la BD** (`GET` admin o `JdbcClient`), nunca el de una respuesta construida
    con la entidad en memoria (p. ej. la respuesta de `POST /api/v1/admin/products`).
  - Los casos borde de `spec.md` que no son escenarios ni están en la lista anterior (p. ej. la
    carrera ajuste ↔ eliminación del borrador, movimientos con la misma fecha) se implementan en
    sus tareas pero **no** tienen test propio (tests opcionales de VI).
  - **Unitarios de servicio** (añadidos al revisar la fase 8, plan «Constitution Check» VI):
    `StockQueryServiceTests` fija con `CatalogProducts` real y repositorios mockeados el lote único a
    `catalog` del listado (sin N+1, R8), la fila huérfana omitida y la página vacía por estado sin
    productos; `StockLevelFixtures` y `StockMovementFixtures` dan entidades reales a tests fuera del
    paquete de dominio.
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests` (`ApplicationModules.verify()`), `ApiApplicationTests` y `SchemaDriftIT`
  **ya existen** y cubren `inventory` sin cambios: no se genera tarea; corren en cada checkpoint.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **Mocks**: solo la capa de aplicación de `inventory` en `@WebMvcTest`. Los tests de dominio usan
  `Clock.fixed`/`Clock.offset` reales. Los IT no usan mocks.
- **Datos de prueba** solo en `src/test`: productos con `CatalogTestData` (sin cambios) o con
  `POST /api/v1/admin/products`; stock y movimientos con `InventoryTestData` (T020). Cada IT llama
  a `CatalogTestData.clear()` al empezar (la cascada de V5 vacía `stock_levels` y
  `stock_movements`). **Ningún `INSERT` de datos en V5 salvo el backfill.**
- `CatalogTestData` inserta productos por SQL y **no** publica `ProductCreated`: esos productos no
  tienen fila de stock hasta que `InventoryTestData.stock(...)` la crea o el primer ajuste la crea
  (R3). Los IT del listado (US4) deben crear la fila explícitamente.
- **`@WebMvcTest`**: mismo `@Import` que
  `src/test/java/com/mangateca/api/catalog/web/AdminProductControllerTests.java` (cadena de
  seguridad de `platform` e `identity`, `ProblemDetails*`), más
  `InventorySecurityConfiguration` y `InventoryMapperImpl` cuando apliquen; `MockMvcTester` y
  peticiones con `SecurityMockMvcRequestPostProcessors.jwt().jwt(j -> j.subject(<uuid>).claim("email", "admin@example.com")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))`.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` +
  `RestTestClient`, como `src/test/java/com/mangateca/api/catalog/AdminSecurityIT.java`. Tokens
  admin con la sobrecarga nueva `TestTokens.token(subject, List.of("ADMIN"), email)` (T010);
  CUSTOMER con `token(subject, List.of("CUSTOMER"))`.
- **Nombres de la API**: los motivos de la spec (REPOSICION, CORRECCION, PERDIDA) se llaman en la
  API y el código `RESTOCK`, `CORRECTION` y `LOSS` (research R0).
- **Archivos que no se modifican**: V1–V4, `GlobalExceptionHandler`, `SecurityConfiguration`,
  `CatalogSecurityConfiguration`, `CatalogTestData`, `pom.xml`, controladores y DTO de 003/004 y
  ningún test de 001–004 en sus aserciones (solo el soporte `TestSecurityConfiguration`). Excepción
  inevitable, detectada en la implementación de la Fase 2: `FlywayMigrationIT` (001) fija la lista
  exacta de tablas y añade `stock_levels` y `stock_movements` de V5.
- **Fuera de alcance** (spec): reservas, caché, notificaciones, bodegas, umbral por producto o
  editable por API, fijar stock absoluto, importación masiva, disponibilidad dentro del catálogo.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias** («depende de …»). **Nunca** en tareas que tocan
  `application.yaml`, `V5__create_inventory.sql`, `StockLevel`, `StockLevelRepository`,
  `StockQueryService`, `InventoryMapper`, `AdminStockController`, `ProductRepository` o
  `ProductAdminService`.
- **[USn]**: historia de `spec.md` (US1–US6).
- **Tipo**: `[TEST]`, `[CODE]`, `[CONFIG]`, `[MIGRATION]` o `[DOC]`.
- «**Modifica (00x)**» marca un archivo existente de las features 001–004.
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/inventory/`,
  `test/` = `src/test/java/com/mangateca/api/inventory/`,
  `catalog/` = `src/main/java/com/mangateca/api/catalog/`,
  `identity/` = `src/main/java/com/mangateca/api/identity/`. Las demás rutas son completas desde
  la raíz del repositorio.
- Commit al cerrar cada fase: `feat(inventory): … (T0xx–T0yy)` (Conventional Commits, sin
  trailers).

---

## Phase 1: Setup

**Purpose**: esqueleto del módulo nuevo `inventory`.

- [X] T001 [CODE] Crear el módulo: `package-info.java` raíz con `@NullMarked @ApplicationModule(displayName = "Inventory", allowedDependencies = "catalog")` y `package-info.java` con `@NullMarked` en `domain`, `application`, `web` y `config` (mismo formato que `catalog/package-info.java`). Sin dependencias Maven nuevas ni ADR. — `main/package-info.java`, `main/domain/package-info.java`, `main/application/package-info.java`, `main/web/package-info.java`, `main/config/package-info.java` — plan «Structure Decision»; research R1; Constitución I

**Checkpoint**: `./mvnw verify` en verde; `ModularityTests` detecta el módulo `Inventory` sin
violaciones.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: esquema V5, API pública mínima de `catalog`, claim `email` del token, entidad
`StockLevel`, umbral configurable, errores, paginación y creación asíncrona de la fila de stock.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V5 (test-first)

- [X] T002 [P] [TEST] Crear `InventoryMigrationIT` con el patrón de `src/test/java/com/mangateca/api/persistence/CatalogAdminMigrationIT.java` (`@JdbcTest` + `@AutoConfigureTestDatabase(replace = NONE)` + `@Import(TestcontainersConfiguration.class)`; `CREATE DATABASE` nueva, `DataSource` propio derivado de `container.getJdbcUrl()`, `Flyway.configure().dataSource(…).target("4").migrate()`). Inserta por JDBC una editorial, un género, un autor y dos productos con sus filas en `product_authors`/`product_genres` —uno `DRAFT` con `created_at = T1` y otro `PUBLISHED` con `created_at = T2`— y migra a `target("5")`. Afirma: (1) una fila en `stock_levels` por producto con `quantity = 0`, `version = 0` y `updated_at = products.created_at`; (2) `stock_movements` vacía; (3) en `pg_constraint` existen `stock_levels_product_id_fkey`, `stock_levels_quantity_ck`, `stock_movements_product_id_fkey`, `stock_movements_delta_ck`, `stock_movements_quantity_after_ck`, `stock_movements_reason_ck`, `stock_movements_stock_version_ck` y `stock_movements_product_version_uk`; (4) en `pg_indexes` existe `stock_levels_quantity_idx`; (5) `UPDATE stock_levels SET quantity = -1` falla por `stock_levels_quantity_ck`; (6) insertar un movimiento con `delta = 0`, con `delta = 100001` y con `delta = -100001` falla por `stock_movements_delta_ck`; con `reason = 'FOO'` falla por `stock_movements_reason_ck`; con `stock_version = 0` por `stock_movements_stock_version_ck`; dos movimientos con el mismo `(product_id, stock_version)` fallan por `stock_movements_product_version_uk`; (7) `DELETE FROM products WHERE id = <draft>` borra su fila de `stock_levels` y sus movimientos (cascada). Debe fallar hasta T003. — `src/test/java/com/mangateca/api/persistence/InventoryMigrationIT.java` — FR-001, FR-002, FR-004, FR-005, FR-012; Edge Cases (productos existentes); data-model §1–§3; research R4
- [X] T003 [MIGRATION] Crear `V5__create_inventory.sql` (V1–V4 intactas) **en este orden** (data-model §2):
  1. `CREATE TABLE stock_levels (product_id UUID PRIMARY KEY CONSTRAINT stock_levels_product_id_fkey REFERENCES products (id) ON DELETE CASCADE, quantity INTEGER NOT NULL CONSTRAINT stock_levels_quantity_ck CHECK (quantity >= 0), version BIGINT NOT NULL DEFAULT 0, updated_at TIMESTAMPTZ NOT NULL);`
  2. `CREATE INDEX stock_levels_quantity_idx ON stock_levels (quantity, product_id);`
  3. `CREATE TABLE stock_movements (id UUID PRIMARY KEY, product_id UUID NOT NULL CONSTRAINT stock_movements_product_id_fkey REFERENCES products (id) ON DELETE CASCADE, delta INTEGER NOT NULL CONSTRAINT stock_movements_delta_ck CHECK (delta <> 0 AND delta BETWEEN -100000 AND 100000), quantity_after INTEGER NOT NULL CONSTRAINT stock_movements_quantity_after_ck CHECK (quantity_after >= 0), reason VARCHAR(10) NOT NULL CONSTRAINT stock_movements_reason_ck CHECK (reason IN ('RESTOCK', 'CORRECTION', 'LOSS')), note VARCHAR(500), admin_id UUID NOT NULL, admin_email VARCHAR(254) NOT NULL, stock_version BIGINT NOT NULL CONSTRAINT stock_movements_stock_version_ck CHECK (stock_version > 0), created_at TIMESTAMPTZ NOT NULL, CONSTRAINT stock_movements_product_version_uk UNIQUE (product_id, stock_version));` — `admin_id` **sin FK** a `users`.
  4. Backfill: `INSERT INTO stock_levels (product_id, quantity, version, updated_at) SELECT id, 0, 0, created_at FROM products;` (`created_at`, nunca `now()`). Sin movimientos.
  — `src/main/resources/db/migration/V5__create_inventory.sql` — FR-001, FR-004, FR-005, FR-010, FR-012; data-model §1–§3; research R4, R7; depende de T002

### API pública mínima de `catalog` (primer consumidor: `inventory`)

- [X] T004 [P] [CODE] Tipos públicos en el paquete raíz de `catalog`: `record ProductCreated(UUID productId, Instant occurredAt)` con `Objects.requireNonNull` en el constructor compacto; `enum ProductStatus { DRAFT, PUBLISHED, UNPUBLISHED }`; `record ProductSnapshot(UUID id, String title, ProductStatus status, Instant createdAt)`. Javadoc: API pública del módulo, consumida por `inventory`. — `catalog/ProductCreated.java`, `catalog/ProductStatus.java`, `catalog/ProductSnapshot.java` — FR-014, FR-016; data-model §7; research R2
- [X] T005 [CODE] **Modifica (004)** `ProductRepository` + record interno nuevo `catalog.domain.ProductHeader(UUID id, String title, PublicationStatus status, Instant createdAt)`: `@Query("select new com.mangateca.api.catalog.domain.ProductHeader(p.id, p.title, p.status, p.createdAt) from Product p where p.id in :ids") List<ProductHeader> findHeadersByIdIn(@Param("ids") Collection<UUID> ids)` (proyección, sin grafo) y `@Query("select p.id from Product p where p.status = :status") Set<UUID> findIdsByStatus(@Param("status") PublicationStatus status)`. Ninguna consulta existente cambia. — `catalog/domain/ProductHeader.java`, `catalog/domain/ProductRepository.java` — FR-014, FR-016; data-model §7; research R2, R8
- [X] T006 [CODE] Fachada `CatalogProducts` (clase concreta `@Service`, `@Transactional(readOnly = true)` en la clase, sin interfaz): `List<ProductSnapshot> findAllById(Collection<UUID> ids)` (colección vacía → `List.of()` sin consulta; si no, `findHeadersByIdIn` → `ProductSnapshot`) y `Set<UUID> findIdsByStatus(ProductStatus status)`. Conversión `PublicationStatus ↔ ProductStatus` con `switch` exhaustivo en métodos privados (el compilador detecta un estado nuevo). Nunca devuelve entidades. — `catalog/CatalogProducts.java` — FR-014, FR-016; data-model §7; research R2, R14; depende de T004, T005
- [X] T007 [CODE] **Modifica (004)** `ProductAdminService`: inyectar `ApplicationEventPublisher` por constructor y, en `create`, tras el `saveAndFlush` exitoso y dentro de la misma transacción, `events.publishEvent(new ProductCreated(saved.getId(), saved.getCreatedAt()))` usando la entidad devuelta por `saveAndFlush`. Si `create` lanza, no se publica nada. `replace`, `changeStatus` y `delete` no cambian; el contrato HTTP de la 004 tampoco. — `catalog/application/ProductAdminService.java` — FR-001; research R2, R3; depende de T004

### Claim `email` en el access token (research R10)

- [X] T008 [P] [TEST] Crear `AccessTokenIssuerTests` (JUnit 5 + AssertJ, sin Spring): con el mismo `jwtEncoder()` de prueba que construye `src/test/java/com/mangateca/api/identity/application/AuthenticationServiceTests.java` (par RSA efímero + `NimbusJwtEncoder`), `IdentityProperties` válidas y `Clock.fixed`, `issue(userId, Role.ADMIN, "admin@example.com")` produce un token cuyos claims (`com.nimbusds.jwt.SignedJWT.parse(token).getJWTClaimsSet()`) tienen `sub = userId`, `roles = ["ADMIN"]` y `email = "admin@example.com"`. Debe no compilar hasta T009. — `src/test/java/com/mangateca/api/identity/application/AccessTokenIssuerTests.java` — FR-010; Clarifications (2.ª); research R10
- [X] T009 [CODE] **Modifica (002)** `AccessTokenIssuer.issue(UUID userId, Role role, String email)` con `.claim("email", email)`; sus dos llamadas pasan `user.getEmail()`: `AuthenticationService` (login) y `RefreshTokenService` (rotación). **Modifica (002)** la descripción `@Schema` del token en `TokenResponse` y en `specs/002-identity-access/contracts/openapi.yaml`: «claims `sub`, `roles`, `email`, `iss`, `iat`, `exp`» (solo documentación). El cuerpo HTTP de `/auth` no cambia; `AuthFlowIT`, `AuthenticationServiceTests` y `RefreshTokenServiceTests` siguen pasando sin cambios. — `identity/application/AccessTokenIssuer.java`, `identity/application/AuthenticationService.java`, `identity/application/RefreshTokenService.java`, `identity/web/TokenResponse.java`, `specs/002-identity-access/contracts/openapi.yaml` — FR-010; Clarifications (2.ª); research R10; depende de T008
- [X] T010 [TEST] **Modifica (001)** `TestSecurityConfiguration.TestTokens`: sobrecarga `public String token(String subject, List<String> roles, String email)` (1 hora de vigencia, `iss = mangateca-test`, añade `.claim("email", email)`). Para no duplicar, extraer un `encode` privado con un `@Nullable String email` que solo añade el claim si no es `null`; las firmas y el comportamiento de los métodos existentes **no cambian**. — `src/test/java/com/mangateca/api/TestSecurityConfiguration.java` — research R10, R15

### Entidad `StockLevel` y umbral (tests obligatorios VI.2, test-first)

- [X] T011 [P] [TEST] Crear `StockLevelTests` (sin Spring, `Clock.fixed`) — base: `StockLevel.initial(productId, at)` deja `quantity = 0`, `version = 0`, `updatedAt = at` y `productId`; `isLow(threshold)` (`@ParameterizedTest`): con umbral 5, cantidad 0 → `true`, 5 → `true`, 6 → `false`; con umbral 0, cantidad 0 → `true` y 1 → `false`; `MAX_ADJUSTMENT == 100_000`. — `test/domain/StockLevelTests.java` — FR-001, FR-013; data-model §5; research R5; Constitución II, VI.2
- [X] T012 [CODE] Entidad `StockLevel` (`@Entity @Table(name = "stock_levels")`, `@Getter` de Lombok, sin setters, constructor `protected` sin argumentos para JPA): `@Id @Column(name = "product_id") UUID productId` (sin generador); `@Column(nullable = false) int quantity` («≥ 0 siempre»); `@Version @Column(nullable = false) Long version` («nunca nulo en filas cargadas»); `@Column(name = "updated_at", nullable = false) Instant updatedAt`; `public static final int MAX_ADJUSTMENT = 100_000`; `static StockLevel initial(UUID productId, Instant at)` (cantidad 0, versión `0L`); `boolean isLow(int threshold)` → `quantity <= threshold`. `adjust` se añade en US2 (T037). Repositorio `StockLevelRepository extends JpaRepository<StockLevel, UUID>` con `@Modifying @Query(nativeQuery = true, value = "INSERT INTO stock_levels (product_id, quantity, version, updated_at) VALUES (:productId, 0, 0, :at) ON CONFLICT (product_id) DO NOTHING") int insertIfAbsent(@Param("productId") UUID productId, @Param("at") Instant at)`, **sin** `@Transactional`. — `main/domain/StockLevel.java`, `main/domain/StockLevelRepository.java` — FR-001, FR-002, FR-013; data-model §1, §5; research R3, R5; depende de T003, T011
- [X] T013 [P] [TEST] Crear `InventoryPropertiesTests` (sin Spring): `new InventoryProperties(5).lowStockThreshold() == 5`; `0` aceptado; `-1` → `IllegalArgumentException` cuyo mensaje contiene `mangateca.inventory.low-stock-threshold`; el valor por defecto de la anotación `@DefaultValue` es `"5"` (leído por reflexión del componente del record). — `test/config/InventoryPropertiesTests.java` — FR-013; research R13; Constitución II, VI.2
- [X] T014 [CONFIG] `InventoryProperties` (`@ConfigurationProperties("mangateca.inventory") record InventoryProperties(@DefaultValue("5") int lowStockThreshold)`; constructor compacto: `< 0` → `IllegalArgumentException("mangateca.inventory.low-stock-threshold debe ser mayor o igual que 0")`; patrón de `identity/config/IdentityProperties.java`) y `InventoryConfiguration` (`@Configuration(proxyBeanMethods = false) @EnableConfigurationProperties(InventoryProperties.class)`). **Modifica (001)** `application.yaml`: `mangateca.inventory.low-stock-threshold: 5` bajo el bloque `mangateca:` existente. — `main/config/InventoryProperties.java`, `main/config/InventoryConfiguration.java`, `src/main/resources/application.yaml` — FR-013; research R13; depende de T013

### Errores (patrón de `catalog/application/StaleProductVersionException.java`)

Todas `extends ErrorResponseException`, `serialVersionUID`, `ProblemDetail` con `detail` constante
**sin** valores enviados, stock actual, versión ni nombres de restricciones. `GlobalExceptionHandler`
no se toca.

- [X] T015 [P] [CODE] En `inventory.application`: `InsufficientStockException` (409, `type` `urn:mangateca:problem:insufficient-stock`, «El ajuste dejaría el stock bajo cero.»), `StaleStockVersionException` (409, `urn:mangateca:problem:stale-stock-version`, «El stock cambió desde la última lectura.») e `InventoryNotFoundException` (404, `type` `about:blank`, `title` `HttpStatus.NOT_FOUND.getReasonPhrase()`, «Recurso no encontrado.»: copia exacta del contenido de `catalog/application/CatalogNotFoundException.java`). En `inventory.web`: `AdminTokenException` (401, `about:blank`, `title` `Unauthorized`, «Token de acceso inválido.»). — `main/application/InsufficientStockException.java`, `main/application/StaleStockVersionException.java`, `main/application/InventoryNotFoundException.java`, `main/web/AdminTokenException.java` — FR-003, FR-006, FR-007, FR-009, FR-020; research R10, R11
- [X] T016 [P] [CODE] Helper package-private `ConstraintNames.of(DataIntegrityViolationException) → Optional<String>`: copia de `catalog/application/ConstraintNames.java` (recorre la cadena de causas hasta `org.hibernate.exception.ConstraintViolationException` y devuelve `getConstraintName()`; **nunca** lee mensajes). Constantes `STOCK_LEVELS_PRODUCT_FK = "stock_levels_product_id_fkey"`, `STOCK_MOVEMENTS_PRODUCT_FK = "stock_movements_product_id_fkey"`, `STOCK_MOVEMENTS_PRODUCT_VERSION_UK = "stock_movements_product_version_uk"`. — `main/application/ConstraintNames.java` — FR-020; data-model §4; research R11

### Paginación (research R12)

- [X] T017 [P] [CODE] `PageParams` y `PageResponse` en `inventory.web`, copia de `catalog/web/PageParams.java` y `catalog/web/PageResponse.java` con las mismas reglas y mensajes (`page` 0..1 000 000, defecto 0; `size` 1..100, defecto 20; fuera de rango → 400; JSON `{content, page: {size, number, totalElements, totalPages}}`; `@ParameterObject`). Javadoc: copia deliberada; moverlos a `platform` cuando un tercer módulo pagine (R12). — `main/web/PageParams.java`, `main/web/PageResponse.java` — FR-011, FR-014; research R12

### Creación asíncrona de la fila de stock (test-first)

- [X] T018 [TEST] Crear `StockLevelInitializerIT` (`@SpringBootTest` + `@EnableScenarios` + `@Import(TestcontainersConfiguration.class)`; `Scenario` como parámetro del test; `CatalogTestData.clear()` y clasificaciones con `CatalogTestData`): (1) `scenario.stimulate(() -> productAdminService.create(command)).andWaitForStateChange(() -> stockLevels.findById(id))` (con `SecurityContext` de ADMIN, p. ej. `@WithMockUser(roles = "ADMIN")`) → fila con `quantity = 0`, `version = 0` y `updated_at` igual a `products.created_at` leído con `JdbcClient` (no `product.getCreatedAt()` en memoria: ver «Comparación de instantes»); (2) re-entrega: publicar de nuevo `ProductCreated` del mismo producto con otro `occurredAt` y esperar a que su publicación en `event_publication` tenga `completion_date` no nula → sigue habiendo una sola fila y `updated_at` no cambió; (3) producto ya eliminado: publicar `ProductCreated(UUID.randomUUID(), now)` y esperar a su publicación → `completion_date` no nula, ninguna fila creada, sin excepción. Sin `Thread.sleep`. — `test/StockLevelInitializerIT.java` — FR-001, FR-002; research R3, R15; depende de T007
- [X] T019 [CODE] `StockLevelCreator` (`@Component` en `inventory.application`) con un único método `@Transactional(propagation = Propagation.REQUIRES_NEW) public void createIfAbsent(UUID productId, Instant at)` que llama a `stockLevels.insertIfAbsent(productId, at)`. No captura excepciones (la transacción propia aísla el fallo de la FK). — `main/application/StockLevelCreator.java` — FR-001; research R3, R14; depende de T012
- [X] T020 [CODE] `StockLevelInitializer` (`@Component`) con `@ApplicationModuleListener void on(ProductCreated event)`: `creator.createIfAbsent(event.productId(), event.occurredAt())` en un `try`; `DataIntegrityViolationException` cuyo `ConstraintNames.of` es `stock_levels_product_id_fkey` → termina normalmente (el borrador ya se eliminó; la publicación queda completada); cualquier otra se relanza. Sin consulta previa a la fachada. — `main/application/StockLevelInitializer.java` — FR-001; data-model §4; research R3, R11; depende de T016, T018, T019

### Soporte de datos de prueba

- [X] T021 [P] [TEST] Crear `InventoryTestData` (`@Component` de test con `JdbcClient`, importable con `@Import`): `void stock(UUID productId, int quantity, long version)` (`INSERT … ON CONFLICT (product_id) DO UPDATE SET quantity = EXCLUDED.quantity, version = EXCLUDED.version`, `updated_at = now()`); `void movement(UUID productId, int delta, int quantityAfter, String reason, @Nullable String note, long stockVersion, Instant createdAt)` (admin fijo `00000000-0000-0000-0000-0000000000a1` / `admin@example.com`); `Optional<Map<String, Object>> findStock(UUID productId)`; `long countMovements(UUID productId)`; `List<Long> stockVersions(UUID productId)` (orden ascendente). Sin `clear()`: la cascada lo hace. — `test/support/InventoryTestData.java` — research R15; depende de T003

**Checkpoint**: `./mvnw verify` en verde y sin advertencias, con **todos los tests de 001–004
pasando sin cambiar ninguna aserción** (`git diff --stat main -- src/test` solo muestra
`TestSecurityConfiguration`, `FlywayMigrationIT` (lista de tablas) y archivos nuevos), más `InventoryMigrationIT`,
`AccessTokenIssuerTests`, `StockLevelTests`, `InventoryPropertiesTests`, `StockLevelInitializerIT`,
`SchemaDriftIT` con la entidad `StockLevel`, `ModularityTests` (`inventory → catalog` solo por la
API raíz) y `ApiApplicationTests`.

---

## Phase 3: User Story 1 - Consultar el stock de un producto (Priority: P1) 🎯 MVP

**Goal**: el administrador consulta cantidad, stock bajo, versión y fecha de un producto en
cualquier estado.

**Independent Test**: crear un producto como administrador y consultar su stock; consultar el
stock de un identificador inexistente.

### Tests for User Story 1

- [X] T022 [P] [US1] [TEST] Crear `StockQueryIT` (IT con HTTP, token ADMIN con `email`, `@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")`) — **Escenario 1**: `POST /api/v1/admin/products` (cuerpo válido con clasificaciones de `CatalogTestData`) → `GET /api/v1/admin/products/{id}/stock` → 200 con `productId`, `quantity = 0`, `lowStock = true`, `version = 0` y `updatedAt` igual al `createdAt` de `GET /api/v1/admin/products/{id}` (leído de la BD; **no** el de la respuesta del `POST`, que sale de la entidad en memoria y puede traer nanosegundos: ver «Comparación de instantes»); vale con o sin fila creada por el listener; además, para un producto de `CatalogTestData` **sin** fila, la misma respuesta con `updatedAt` = `products.created_at` leído con `JdbcClient`. — `test/StockQueryIT.java` — US1 Escenario 1; FR-001, FR-002, FR-013
- [X] T023 [P] [US1] [TEST] Crear `InventoryNotFoundIT` (IT con HTTP, token ADMIN con `email`) — **Escenario 2**: `GET /api/v1/admin/products/{uuid-inexistente}/stock` → 404 `application/problem+json`; su cuerpo, sin `instance`, es idéntico al de `GET /api/v1/admin/products/{uuid-inexistente}` (`catalog`). — `test/InventoryNotFoundIT.java` — US1 Escenario 2; FR-003, FR-020

### Implementation for User Story 1

- [X] T024 [P] [US1] [CODE] Record `StockView(UUID productId, int quantity, boolean lowStock, long version, Instant updatedAt)` con fábrica estática `of(StockLevel stock, int threshold)` y `empty(UUID productId, Instant createdAt)` (`quantity = 0`, `lowStock = true`, `version = 0`, `updatedAt = createdAt`: lectura sin fila, R3). — `main/application/StockView.java` — FR-002; data-model §8; research R3
- [X] T025 [US1] [CODE] `StockQueryService` (`@Service`, `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)` y `@PreAuthorize("hasRole('ADMIN')")` en la clase; inyecta `CatalogProducts`, `StockLevelRepository`, `InventoryProperties`): `StockView getStock(UUID productId)` → `catalogProducts.findAllById(List.of(productId))` vacío → `InventoryNotFoundException`; si no, `stockLevels.findById` → `StockView.of(stock, threshold)` o `StockView.empty(productId, snapshot.createdAt())`. — `main/application/StockQueryService.java` — FR-001, FR-002, FR-003, FR-013, FR-019; research R3, R14; depende de T006, T012, T014, T015, T024
- [X] T026 [US1] [CODE] Record `StockResponse(UUID productId, int quantity, boolean lowStock, long version, Instant updatedAt)` e `InventoryMapper` (`@Mapper(componentModel = "spring")`, MapStruct) con `StockResponse toResponse(StockView view)`. — `main/web/StockResponse.java`, `main/web/InventoryMapper.java` — FR-002; contrato `StockResponse`; depende de T024
- [X] T027 [US1] [CODE] `AdminStockController` (`@RestController`, `@RequestMapping("/api/v1/admin/products/{id}")`, `@Tag(name = "Admin Stock")`): `@GetMapping("/stock")` `@Operation(operationId = "getStock")` → `mapper.toResponse(service.getStock(id))`. `id` mal formado → 400 (handler existente). — `main/web/AdminStockController.java` — FR-002, FR-003; contrato `getStock`; depende de T025, T026

**Checkpoint**: `./mvnw verify` en verde con T022–T023.

---

## Phase 4: User Story 2 - Ajustar el stock (Priority: P1)

**Goal**: sumar o restar unidades con motivo, nota y versión; movimiento registrado en la misma
operación; conflictos de versión y de stock insuficiente distinguibles.

**Independent Test**: aplicar ajustes válidos e inválidos sobre un producto y comprobar la
cantidad resultante, la versión y que los rechazos no cambian nada.

### Tests for User Story 2

- [X] T028 [P] [US2] [TEST] Crear `AdjustmentReasonTests` (sin Spring): tabla completa de `accepts(delta)` (`@ParameterizedTest` con −1, 0 y 1 por motivo): `RESTOCK` solo `delta > 0`; `CORRECTION` `delta != 0`; `LOSS` solo `delta < 0`; `values()` es exactamente `RESTOCK, CORRECTION, LOSS`. — `test/domain/AdjustmentReasonTests.java` — FR-005; Constitución II, VI.2
- [X] T029 [US2] [TEST] Ampliar `StockLevelTests` — ajuste (`AdminRef` real, `Clock.fixed`): `RESTOCK 10` sobre 0 → `quantity = 10`, `updatedAt = clock.instant()` y movimiento con `delta = 10`, `quantityAfter = 10`, `stockVersion = version + 1`, `reason`, `adminId`, `adminEmail`, `createdAt = clock.instant()`; `CORRECTION +4` y `-4` sobre 10 → 14 y 6; `CORRECTION -10` sobre 10 → 0 aceptado; `LOSS -3` sobre 2 → `InsufficientStockException` de dominio y `quantity`/`updatedAt` **sin cambios**; `IllegalArgumentException` sin cambios para `delta = 0`, `100_001`, `-100_001`, `RESTOCK -3` y `LOSS 3`; `100_000` y `-100_000` (con stock suficiente) aceptados. — `test/domain/StockLevelTests.java` — FR-004, FR-005, FR-006; Edge Cases (corrección hasta 0, límite ±100 000); research R5; Constitución VI.2; depende de T011
- [X] T030 [P] [US2] [TEST] Crear `StockMovementTests` (sin Spring, movimientos creados con `StockLevel.adjust`): la nota `"  Caja dañada  "` se guarda como `"Caja dañada"`; `""` y `"   "` → `null`; `null` → `null`; 500 caracteres tras recortar aceptada (aunque con espacios externos supere 500); 501 → `IllegalArgumentException` y el stock no cambia; `id` no nulo y distinto en cada movimiento; `MAX_NOTE_LENGTH == 500`. — `test/domain/StockMovementTests.java` — FR-004, FR-010; Edge Cases (nota); research R5; Constitución VI.2
- [X] T031 [P] [US2] [TEST] Crear `AdminStockControllerTests` (`@WebMvcTest(AdminStockController.class)`, ver «Reglas»; `@MockitoBean StockQueryService`, `@MockitoBean StockAdjustmentService`) — validación del `POST /api/v1/admin/products/{id}/stock-movements` (en todos: 400 `application/problem+json`, `detail` sin el valor enviado y el servicio nunca se invoca): `delta: 100001` y `-100001` → `errors[].field = delta`; `delta` ausente → `delta`; `reason: "FOO"` y ausente → `reason`; `version` ausente y `-1` → `version`; nota de 501 caracteres tras recortar → `note`; nota de 500 caracteres + espacios externos → aceptada (servicio invocado con la nota recortada). Token ADMIN **sin** claim `email` y token con `sub` no UUID → 401 `application/problem+json` con `type` `about:blank`, servicio nunca invocado. Flujo feliz: cuerpo válido → 201 con `stock` y `movement` del resultado simulado. — `test/web/AdminStockControllerTests.java` — FR-004, FR-005, FR-019, FR-020; Edge Cases (validación del ajuste, nota); research R10, R16
- [X] T032 [P] [US2] [TEST] Crear `StockAdjustmentIT` (IT con HTTP, token ADMIN con `email = admin@example.com`, umbral 5 vía `@TestPropertySource`, productos con `CatalogTestData` y stock con `InventoryTestData`): **Escenario 1** — stock 0 (versión 0) → `POST …/stock-movements {"delta":10,"reason":"RESTOCK","version":0}` → 201, `stock.quantity = 10`, `stock.lowStock = false`, `stock.version = 1`, `movement.reason = RESTOCK`, `movement.adminId` = `sub` y `movement.adminEmail = admin@example.com`; en BD (`InventoryTestData`) 1 movimiento; **Escenario 2** — stock 2 → `LOSS -3` con versión vigente → 409 `urn:mangateca:problem:insufficient-stock`, el cuerpo no contiene `2` ni `-3` en `detail`, stock sigue en 2 y 0 movimientos; **Escenario 3** (`@ParameterizedTest`: `RESTOCK -3`, `LOSS 3`) — stock 10 → 400 con `errors[].field = delta` y stock sigue en 10; **Escenario 4** — `CORRECTION 0` → 400 con `errors[].field = delta`; **Escenario 5** (`@ParameterizedTest`: `+4 → 14`, `-4 → 6`) — stock 10 → `CORRECTION` → 201 con el resultado; **Escenario 7** — stock 2 con versión 3, ajuste `LOSS -3` con versión 2 → 409 `urn:mangateca:problem:stale-stock-version` y stock sin cambios; **Escenario 8** — producto `DRAFT` → `RESTOCK 5` → 201 y stock 5; **sin fila** (producto de `CatalogTestData` sin `InventoryTestData.stock`) → `RESTOCK 1` con `version: 0` → 201 y `stock.version = 1`; **independencia de versiones** (Clarify 1) — tras el ajuste, `GET /api/v1/admin/products/{id}` devuelve la misma `version` de producto que antes. — `test/StockAdjustmentIT.java` — US2 Escenarios 1, 2, 3, 4, 5, 7, 8; FR-004..FR-010; Clarifications (1.ª, 3.ª); SC-002
- [X] T033 [US2] [TEST] Ampliar `InventoryNotFoundIT` — **Escenario 9**: `POST /api/v1/admin/products/{uuid-inexistente}/stock-movements` con cuerpo válido → 404 con el mismo cuerpo que el del catálogo (sin `instance`); con cuerpo inválido (`{}`) → 400 (el cuerpo se valida antes de buscar). — `test/InventoryNotFoundIT.java` — US2 Escenario 9; FR-009; Edge Cases (cuerpo inválido sobre inexistente); depende de T023
- [X] T034 [P] [US2] [TEST] Crear `StockConcurrencyIT` (IT con HTTP, token ADMIN con `email`) — **Escenario 6**: producto con stock en versión 3 (`InventoryTestData.stock(id, 10, 3)`); el primero `POST` `RESTOCK 1` con versión 3 → 201; el segundo con versión 3 → 409 `stale-stock-version`; stock 11 y un solo movimiento (el del primero); **carrera real**: 8 hilos (`ExecutorService` + `CountDownLatch`) con la misma versión vigente → exactamente un 201 y siete 409 `stale-stock-version`, nunca 500; tras 5 ajustes secuenciales aceptados sobre otro producto sin fila, `InventoryTestData.stockVersions(id)` es exactamente `[1, 2, 3, 4, 5]` (sin huecos). — `test/StockConcurrencyIT.java` — US2 Escenario 6; FR-007; SC-003; research R6, R7

### Implementation for User Story 2

- [X] T035 [P] [US2] [CODE] `enum AdjustmentReason { RESTOCK, CORRECTION, LOSS }` con `boolean accepts(int delta)` por `switch` exhaustivo (`RESTOCK → delta > 0`, `CORRECTION → delta != 0`, `LOSS → delta < 0`); sin Strategy. — `main/domain/AdjustmentReason.java` — FR-005; data-model §5; research R5; depende de T028
- [X] T036 [P] [US2] [CODE] `record AdminRef(UUID id, String email)` (`requireNonNull` en ambos; email en blanco → `IllegalArgumentException`) y `InsufficientStockException` de dominio (`RuntimeException` sin estado HTTP, mensaje constante sin cantidades). — `main/domain/AdminRef.java`, `main/domain/InsufficientStockException.java` — FR-006, FR-010; data-model §5; research R5, R10
- [X] T037 [US2] [CODE] Entidad inmutable `StockMovement` (`@Entity @Table(name = "stock_movements")`, `@Getter`, sin setters, constructor `protected` para JPA): `@Id UUID id`; `product_id UUID productId`; `int delta`; `quantity_after int quantityAfter`; `@Enumerated(EnumType.STRING) @Column(length = 10) AdjustmentReason reason`; `@Column(length = 500) @Nullable String note`; `admin_id UUID adminId`; `@Column(name = "admin_email", length = 254) String adminEmail`; `stock_version long stockVersion`; `created_at Instant createdAt`; `public static final int MAX_NOTE_LENGTH = 500`; fábrica package-private `static StockMovement record(StockLevel stock, int delta, AdjustmentReason reason, @Nullable String note, AdminRef by, Instant at, long stockVersion)` que asigna `UUID.randomUUID()`, `quantityAfter = stock.getQuantity()` y normaliza la nota (`strip()`; vacía → `null`; «> 500 tras recortar» → `IllegalArgumentException`). Expone `static @Nullable String normalizeNote(@Nullable String)` para que la validación previa del ajuste la reutilice. — `main/domain/StockMovement.java` — FR-004, FR-010; data-model §1, §5; research R5; depende de T030, T035, T036
- [X] T038 [US2] [CODE] **`StockLevel.adjust(AdjustmentReason reason, int delta, @Nullable String note, AdminRef by, Clock clock) → StockMovement`**: en orden, sin modificar nada si algo falla: (1) `delta == 0`, `Math.abs(delta) > MAX_ADJUSTMENT` o `!reason.accepts(delta)` → `IllegalArgumentException`; (2) nota normalizada con `StockMovement.normalizeNote` (501 → `IllegalArgumentException`); (3) `Math.addExact(quantity, delta) < 0` → `InsufficientStockException` de dominio; (4) `quantity = resultado`, `updatedAt = clock.instant()`; (5) `return StockMovement.record(this, delta, reason, nota, by, updatedAt, version + 1)`. — `main/domain/StockLevel.java` — FR-004, FR-005, FR-006, FR-010; data-model §5, §9; research R5; depende de T029, T037
- [X] T039 [P] [US2] [CODE] `StockMovementRepository extends JpaRepository<StockMovement, UUID>` (sin métodos propios aún; el historial se añade en US3). — `main/domain/StockMovementRepository.java` — FR-010; data-model §5; depende de T037
- [X] T040 [P] [US2] [CODE] Records `StockAdjustmentCommand(UUID productId, int delta, AdjustmentReason reason, @Nullable String note, long version, AdminRef by)` y `StockAdjustmentResult(StockView stock, StockMovement movement)`. — `main/application/StockAdjustmentCommand.java`, `main/application/StockAdjustmentResult.java` — FR-004, FR-009; data-model §8; depende de T024, T036, T037
- [X] T041 [US2] [CODE] `StockAdjustmentService` (`@Service`, `@Transactional` (aislamiento por defecto) y `@PreAuthorize("hasRole('ADMIN')")` en la clase; inyecta `CatalogProducts`, `StockLevelRepository`, `StockMovementRepository`, `StockLevelCreator`, `InventoryProperties`, `Clock`): `StockAdjustmentResult adjust(StockAdjustmentCommand cmd)`. Orden (research R6): (1) `catalogProducts.findAllById(List.of(id))` vacío → `InventoryNotFoundException`; además inyecta `PlatformTransactionManager` y construye en el constructor un `TransactionTemplate` con `PROPAGATION_REQUIRES_NEW` y `readOnly = true` para el paso (5); (2) `stockLevels.findById`; si no hay fila, `creator.createIfAbsent(id, snapshot.createdAt())` en `try` (`DataIntegrityViolationException` con `stock_levels_product_id_fkey` → `InventoryNotFoundException`; otra → relanzar) y volver a cargar; (3) `cmd.version() != stock.getVersion()` → `StaleStockVersionException` **antes** de ajustar; (4) `stock.adjust(...)` traduciendo la `InsufficientStockException` de dominio a la de aplicación; (5) `stockLevels.saveAndFlush(stock)` y `stockMovements.saveAndFlush(movement)` dentro de un `try`: `ObjectOptimisticLockingFailureException` → comprobar la existencia con `requiresNewReadOnly.execute(tx -> !catalogProducts.findAllById(List.of(id)).isEmpty())` (transacción y sesión nuevas: la sesión que lanzó la excepción ya no es fiable, research R6) → si ya no existe `InventoryNotFoundException`, si existe `StaleStockVersionException`; `DataIntegrityViolationException` → `stock_movements_product_version_uk` → `StaleStockVersionException`, `stock_movements_product_id_fkey` → `InventoryNotFoundException`, otra → relanzar; (6) red de seguridad: `stock.getVersion() != movement.getStockVersion()` → `IllegalStateException`; (7) devolver `new StockAdjustmentResult(StockView.of(stock, threshold), movement)`. — `main/application/StockAdjustmentService.java` — FR-006..FR-010, FR-019; data-model §4; research R3, R6, R7, R11, R14; depende de T015, T016, T019, T038–T040
- [X] T042 [P] [US2] [CODE] Anotación de clase `@ValidStockAdjustment` y `ValidStockAdjustmentValidator` (patrón de `catalog/web/ValidPriceRange.java`): ignora `delta`/`reason` nulos o `reason` desconocido (los cubren `@NotNull`/`@Pattern`); registra en el nodo `delta` (`addPropertyNode("delta")`) `delta == 0`, `|delta| > StockLevel.MAX_ADJUSTMENT` o signo incompatible con `AdjustmentReason.valueOf(reason).accepts(delta)` (mensaje «el signo de delta no es compatible con el motivo» / «delta debe ser distinto de 0» / «delta debe estar entre -100000 y 100000»); en el nodo `note`, nota con más de `StockMovement.MAX_NOTE_LENGTH` caracteres tras `strip()`. Mensajes sin valores enviados. — `main/web/ValidStockAdjustment.java`, `main/web/ValidStockAdjustmentValidator.java` — FR-004, FR-005, FR-020; research R16; depende de T035, T037, T038
- [X] T043 [US2] [CODE] Record `StockAdjustmentRequest` anotado `@ValidStockAdjustment`: `@NotNull Integer delta`; `@NotNull @Pattern(regexp = "RESTOCK|CORRECTION|LOSS", message = "reason debe ser RESTOCK, CORRECTION o LOSS") String reason`; `@Nullable String note`; `@NotNull @PositiveOrZero Long version`. Método `StockAdjustmentCommand toCommand(UUID productId, AdminRef by)` (`AdjustmentReason.valueOf(reason)`). `@Schema` según el contrato (`minimum -100000`, `maximum 100000`, `maxLength 500`). — `main/web/StockAdjustmentRequest.java` — FR-004, FR-005; contrato `StockAdjustmentRequest`; research R16; depende de T040, T042
- [X] T044 [US2] [CODE] Records `StockMovementResponse(UUID id, int delta, int quantityAfter, AdjustmentReason reason, @Nullable String note, UUID adminId, String adminEmail, Instant createdAt)` (sin `stockVersion` ni `productId`, R7) y `StockAdjustmentResponse(StockResponse stock, StockMovementResponse movement)`. **Amplía** `InventoryMapper`: `StockMovementResponse toResponse(StockMovement movement)` y `StockAdjustmentResponse toResponse(StockAdjustmentResult result)`. — `main/web/StockMovementResponse.java`, `main/web/StockAdjustmentResponse.java`, `main/web/InventoryMapper.java` — FR-009, FR-010; contrato `StockMovementResponse`, `StockAdjustmentResponse`; depende de T026, T037, T040
- [X] T045 [US2] [CODE] **Amplía** `AdminStockController`: `@PostMapping("/stock-movements")` `@Operation(operationId = "createStockMovement")` `@ResponseStatus(HttpStatus.CREATED)` con `@Valid @RequestBody StockAdjustmentRequest` y `@AuthenticationPrincipal Jwt jwt`; método privado `AdminRef adminFrom(Jwt jwt)`: `sub` no UUID (`IllegalArgumentException` de `UUID.fromString`) o claim `email` ausente/en blanco → `AdminTokenException`; nunca toma la identidad del cuerpo. Sin cabecera `Location`. — `main/web/AdminStockController.java` — FR-004, FR-009, FR-010, FR-019; contrato `createStockMovement`; research R10; depende de T015, T041, T043, T044

**Checkpoint**: `./mvnw verify` en verde con T028–T034.

---

## Phase 5: User Story 5 - Disponibilidad pública (Priority: P1)

**Goal**: cualquier visitante consulta en una petición si hasta 100 productos publicados están
disponibles o agotados, sin cantidades.

**Independent Test**: sin autenticarse, consultar la disponibilidad de una mezcla de productos
publicados, borradores, despublicados e identificadores inexistentes.

### Tests for User Story 5

- [X] T046 [P] [US5] [TEST] Crear `StockAvailabilityControllerTests` (`@WebMvcTest(StockAvailabilityController.class)`, ver «Reglas», con `InventorySecurityConfiguration` en el `@Import`; `@MockitoBean StockAvailabilityService`; **sin** token) — cada fila de la tabla de research R9: parámetro ausente → 400 `errors[].field = productIds`; `productIds=` → 400 `productIds`; `productIds=a,,b` → 400 `productIds[1]`; `productIds=a, b` → 200 y el servicio recibe `[a, b]`; `productIds=a&productIds=` → 400; `productIds=abc` → 400 `field = productIds` con mensaje «Formato de valor inválido.»; **Escenario 3** (`@ParameterizedTest`: 101 identificadores, uno con formato inválido, lista vacía) → 400; 100 identificadores distintos → 200; 60 identificadores repetidos dos veces (120 en total) → 400 (Clarify 5). En los 400 el servicio nunca se invoca. — `test/web/StockAvailabilityControllerTests.java` — US5 Escenario 3; FR-017; Clarifications (5.ª); Edge Cases (100 exactos, repetidos > 100); research R9
- [X] T047 [P] [US5] [TEST] Crear `StockAvailabilityIT` (IT con HTTP **sin token**; productos con `CatalogTestData`, stock con `InventoryTestData`; cambios de estado con `PUT /api/v1/admin/products/{id}/status` y token ADMIN) — **Escenario 1**: P1 publicado con 4, P2 publicado con 0, B borrador con 10, X inexistente → `GET /api/v1/stock-availabilities?productIds=P1,P2,B,X` → 200 `[{P1, available: true}, {P2, available: false}]` en ese orden; **Escenario 2**: el JSON de cada elemento tiene exactamente las claves `productId` y `available` (sin `quantity`, `version`, `lowStock` ni umbral); **Escenario 4**: `productIds=P1,P1` → un solo elemento; orden de la petición: `productIds=P2,P1` → `[P2, P1]`; **Escenario 5**: publicado con 4, despublicarlo → la respuesta no lo contiene; republicarlo → vuelve con `available: true` (Edge Cases); **Escenario 6**: publicado con 0 → `POST …/stock-movements RESTOCK 3` (ADMIN) → la siguiente consulta da `available: true`; publicado sin fila de stock → `available: false`; ningún identificador publicado → `[]`; un token ADMIN válido recibe la misma respuesta que un invitado. — `test/StockAvailabilityIT.java` — US5 Escenarios 1, 2, 4, 5, 6; FR-015, FR-016, FR-017, FR-018; SC-001, SC-004, SC-005; Edge Cases (republicar, vacía, admin)

### Implementation for User Story 5

- [X] T048 [P] [US5] [CODE] Record `StockAvailability(UUID productId, boolean available)` y `StockAvailabilityService` (`@Service`, `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)`, **sin** `@PreAuthorize`): `List<StockAvailability> find(List<UUID> productIds)`: (1) `new LinkedHashSet<>(productIds)`; (2) `catalogProducts.findAllById(ids)` filtrando `status == ProductStatus.PUBLISHED`; (3) `stockLevels.findAllById(publicados)` en un `Map`; sin fila → cantidad 0; (4) resultado en el orden del `LinkedHashSet` con `available = quantity > 0`. 2 sentencias SQL fijas; inexistentes, borradores y despublicados salen del mismo filtro (indistinguibles). — `main/application/StockAvailability.java`, `main/application/StockAvailabilityService.java` — FR-015, FR-016, FR-017, FR-018; SC-004; data-model §8; research R9, R14; depende de T006, T012
- [X] T049 [P] [US5] [CODE] Records `StockAvailabilityQuery(@NotEmpty(message = "debe contener entre 1 y 100 identificadores") @Size(max = 100, message = "debe contener entre 1 y 100 identificadores") List<@NotNull UUID> productIds)` (enlazado con `@ModelAttribute`, patrón de `catalog/web/AdminVersionParam.java`; `@ParameterObject`) y `StockAvailabilityResponse(UUID productId, boolean available)`. — `main/web/StockAvailabilityQuery.java`, `main/web/StockAvailabilityResponse.java` — FR-015, FR-017; contrato `listStockAvailabilities`, `StockAvailabilityResponse`; research R9
- [X] T050 [US5] [CODE] `StockAvailabilityController` (`@RestController`, `@Tag(name = "Stock Availability")`): `@GetMapping("/api/v1/stock-availabilities")` `@Operation(operationId = "listStockAvailabilities")` `@SecurityRequirements` vacío (sin `bearerAuth`) con `@Valid @ModelAttribute StockAvailabilityQuery` → `List<StockAvailabilityResponse>`. **Amplía** `InventoryMapper`: `StockAvailabilityResponse toResponse(StockAvailability)`. — `main/web/StockAvailabilityController.java`, `main/web/InventoryMapper.java` — FR-015, FR-017; contrato `listStockAvailabilities`; depende de T048, T049
- [X] T051 [US5] [CONFIG] `InventorySecurityConfiguration` (`@Configuration(proxyBeanMethods = false)`), con la forma exacta de `catalog/config/CatalogSecurityConfiguration.java`: `@Bean @Order(3) SecurityFilterChain inventorySecurityFilterChain(HttpSecurity http)` con `securityMatcher` de `PathPatternRequestMatcher` para `GET`, `HEAD` y `OPTIONS` sobre la ruta exacta `/api/v1/stock-availabilities`, `permitAll`, CSRF deshabilitado, sesión `STATELESS`, `cors(Customizer.withDefaults())` y **sin** `oauth2ResourceServer` (un token caducado no da 401). Cualquier otro método cae en la cadena por defecto. — `main/config/InventorySecurityConfiguration.java` — FR-015, FR-019; research R9; Constitución V; depende de T046, T047

**Checkpoint**: `./mvnw verify` en verde con T046–T047.

---

## Phase 6: User Story 6 - Acceso restringido al administrador (Priority: P1)

**Goal**: solo los administradores ven cantidades y ajustan stock; la disponibilidad sigue
pública.

**Independent Test**: invocar las operaciones administrativas sin token, con un cliente y con un
administrador.

> **Sin tareas de implementación**: la regla `/api/v1/admin/**` → `hasRole("ADMIN")` ya existe en
> `SecurityConfiguration` (004) y responde 403 antes de validar el cuerpo; `@PreAuthorize` ya está
> en `StockQueryService` (T025) y `StockAdjustmentService` (T041). Las operaciones de US3 y US4 se
> cubren desde ya (la regla no depende de que existan los controladores).

### Tests for User Story 6

- [X] T052 [US6] [TEST] Crear `InventorySecurityIT` (IT con HTTP): `@ParameterizedTest` + `@MethodSource` con las **4 operaciones admin** (`GET /api/v1/admin/products/{uuid}/stock`, `POST` y `GET /api/v1/admin/products/{uuid}/stock-movements`, `GET /api/v1/admin/stock-levels`). **Escenario 1** — sin token, `POST` de un ajuste → 401 `application/problem+json` (y las 4 operaciones → 401); **Escenario 2** (`@ParameterizedTest`: cuerpo válido `{"delta":1,"reason":"RESTOCK","version":0}` e inválido `{}`) — token CUSTOMER → 403 `application/problem+json`, nunca 400; **Escenario 3** (`@ParameterizedTest` sobre las tres lecturas) — token CUSTOMER → 403; token ADMIN con `email` → ni 401 ni 403 en las 4. Disponibilidad: `GET /api/v1/stock-availabilities?productIds=<uuid>` sin token → 200, con un token caducado (`token(subject, roles, issuedAt, expiresAt)` en el pasado) → 200; `POST`, `PUT` y `DELETE` anónimos a esa ruta → 401. — `test/InventorySecurityIT.java` — US6 Escenarios 1, 2, 3; FR-015, FR-019; SC-006; Constitución V, VI.3; depende de T045, T051

**Checkpoint**: `./mvnw verify` en verde con T052.

---

## Phase 7: User Story 3 - Historial de movimientos (Priority: P2)

**Goal**: el administrador consulta el historial paginado de un producto, del más reciente al más
antiguo; eliminar un borrador borra su stock e historial.

**Independent Test**: registrar varios ajustes sobre un producto, consultar su historial paginado
y eliminar un borrador con historial.

### Tests for User Story 3

- [X] T053 [P] [US3] [TEST] Crear `StockHistoryIT` (IT con HTTP, token ADMIN con `email = admin@example.com`) — **Escenario 1**: tres ajustes por la API en orden A (`RESTOCK 5`), B (`RESTOCK 3`), C (`LOSS -1`) → `GET …/stock-movements?size=2` → `content` = [C, B]; `?page=1&size=2` → [A]; metadatos `page.size = 2`, `number`, `totalElements = 3`, `totalPages = 2`; **Escenario 2**: stock 7 → `LOSS -2` con nota `"Caja dañada"` → el movimiento del historial tiene `delta = -2`, `quantityAfter = 5`, `reason = LOSS`, `note = "Caja dañada"`, `adminId` = `sub`, `adminEmail = admin@example.com` y `createdAt` no nulo, y no contiene `stockVersion`; producto sin ajustes → 200 con `content` vacío y `totalElements = 0`; página fuera de rango (`page=50`) → 200 con `content` vacío. — `test/StockHistoryIT.java` — US3 Escenarios 1, 2; FR-010, FR-011; Edge Cases (sin ajustes, fuera de rango)
- [X] T054 [P] [US3] [TEST] Crear `DraftDeletionCascadeIT` (IT con HTTP, token ADMIN) — **Escenario 3**: borrador creado con `POST /api/v1/admin/products`, `RESTOCK 3` y `RESTOCK 2` (stock 5, dos movimientos) → `DELETE /api/v1/admin/products/{id}?version=<versión del producto>` → 204; `GET …/stock` → 404; `GET …/stock-movements` → 404; en BD `InventoryTestData.findStock(id)` vacío y `countMovements(id) = 0`. Además: tras `CatalogTestData.clear()` las tablas `stock_levels` y `stock_movements` quedan vacías (prueba que `clear()` no necesita cambios). El listado de stocks se añade en T062. — `test/DraftDeletionCascadeIT.java` — US3 Escenario 3; FR-012; Clarifications (1.ª: el borrado exige solo la versión del producto); research R4
- [X] T055 [US3] [TEST] Ampliar `InventoryNotFoundIT`: `GET /api/v1/admin/products/{uuid-inexistente}/stock-movements` → 404 con el mismo cuerpo que el del catálogo (sin `instance`). — `test/InventoryNotFoundIT.java` — FR-011; Edge Cases (historial de inexistente); depende de T033

### Implementation for User Story 3

- [X] T056 [US3] [CODE] **Amplía** `StockMovementRepository`: `Page<StockMovement> findByProductIdOrderByStockVersionDesc(UUID productId, Pageable pageable)` (usa el índice único `(product_id, stock_version)`; 2 sentencias: página + `count`). — `main/domain/StockMovementRepository.java` — FR-011; data-model §3, §5; research R7
- [X] T057 [US3] [CODE] **Amplía** `StockQueryService`: `Page<StockMovement> history(UUID productId, Pageable pageable)`: producto inexistente según la fachada → `InventoryNotFoundException`; si no, `findByProductIdOrderByStockVersionDesc`. El `Pageable` llega sin `Sort` (orden fijo, sin parámetro `sort`). — `main/application/StockQueryService.java` — FR-011, FR-019; research R7, R14; depende de T056
- [X] T058 [US3] [CODE] **Amplía** `AdminStockController`: `@GetMapping("/stock-movements")` `@Operation(operationId = "listStockMovements")` con `@Valid @ModelAttribute PageParams` → `PageResponse<StockMovementResponse>` (`PageResponse.from(page.map(mapper::toResponse))` o el equivalente de la copia de T017). — `main/web/AdminStockController.java` — FR-011; contrato `listStockMovements`; depende de T017, T044, T057

**Checkpoint**: `./mvnw verify` en verde con T053–T055.

---

## Phase 8: User Story 4 - Stock bajo (Priority: P2)

**Goal**: listado paginado de stocks ordenado por cantidad, con filtros combinables de stock bajo
y estado de publicación.

**Independent Test**: con productos en distintos estados y cantidades, consultar el listado de
stocks con y sin filtros.

### Tests for User Story 4

- [X] T059 [P] [US4] [TEST] Crear `StockLevelListIT` (IT con HTTP, token ADMIN, `@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")`; productos con `CatalogTestData` y filas con `InventoryTestData.stock`) — **Escenario 1**: stocks 0, 5 y 6 → `GET /api/v1/admin/stock-levels?lowStock=true` incluye 0 y 5 y excluye 6; **Escenario 2**: stocks 8, 0 y 3 sin filtros → orden 0, 3, 8; cada elemento con `productId`, `title`, `status`, `quantity`, `lowStock` y `version`; metadatos de paginación; dos productos con la misma cantidad → ordenados por `productId` ascendente; **Escenario 3**: productos `DRAFT`, `PUBLISHED` y `UNPUBLISHED` → `?status=PUBLISHED` solo devuelve el publicado; **Escenario 4**: un borrador con 2 y un publicado con 2 → `?lowStock=true&status=DRAFT` solo devuelve el borrador; `lowStock=false` no filtra; `status` sin productos → página vacía con metadatos; `page=50` → `content` vacío. — `test/StockLevelListIT.java` — US4 Escenarios 1, 2, 3, 4; FR-013, FR-014; Edge Cases (misma cantidad, fuera de rango)
- [X] T060 [P] [US4] [TEST] Crear `StockLevelLargeStatusFilterIT` (IT con HTTP, token ADMIN): con `JdbcClient`, con una editorial creada con `CatalogTestData` (`:publisherId`), inserta 70 000 borradores con `INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count, publication_date, cover_url, publisher_id, series_id, volume_number, created_at, version, updated_at, first_published_at) SELECT gen_random_uuid(), 'MANGA', 'DRAFT', 'Bulk ' || g, 'Sinopsis', 1000, NULL, 'es', 100, DATE '2024-01-01', 'https://example.com/c.jpg', :publisherId, NULL, NULL, now(), 0, now(), NULL FROM generate_series(1, 70000) AS g` (cumple `products_status_ck`, `products_first_published_ck` —`DRAFT` exige `first_published_at` nulo—, `price > 0`, `page_count > 0`, serie y volumen nulos juntos e `isbn` nulo; sin `product_authors`/`product_genres`, que ningún `CHECK` exige) y sus filas con `INSERT INTO stock_levels (product_id, quantity, version, updated_at) SELECT id, 0, 0, created_at FROM products WHERE title LIKE 'Bulk %'`; `GET /api/v1/admin/stock-levels?status=DRAFT&size=100` → 200 con `page.totalElements = 70000` y 100 elementos (el filtro viaja como un solo parámetro, R8). Limpia con `CatalogTestData.clear()` al terminar. — `test/StockLevelLargeStatusFilterIT.java` — FR-014; research R8, R15
- [X] T061 [P] [US4] [TEST] Crear `AdminStockLevelControllerTests` (`@WebMvcTest(AdminStockLevelController.class)`, ver «Reglas»; `@MockitoBean StockQueryService`): `status=FOO` → 400 `errors[].field = status`; `lowStock=abc` → 400 `errors[].field = lowStock` (contrato); `size=0`, `size=101`, `page=-1` y `page=1000001` → 400 con el mismo campo y mensaje que `catalog.web.PageParams` (detecta divergencias de la copia, R12); sin parámetros → el servicio recibe `lowStock = null`/`false`, `status = null` y `PageRequest.of(0, 20)`. — `test/web/AdminStockLevelControllerTests.java` — FR-014, FR-020; Edge Cases (estado desconocido); research R12
- [X] T062 [US4] [TEST] Ampliar `DraftDeletionCascadeIT` — **US3 Escenario 3** (resto): tras eliminar el borrador, `GET /api/v1/admin/stock-levels` no contiene su `productId`. — `test/DraftDeletionCascadeIT.java` — US3 Escenario 3; FR-012; depende de T054

### Implementation for User Story 4

- [X] T063 [US4] [CODE] **Amplía** `StockLevelRepository`: `@Query(nativeQuery = true, value = "SELECT * FROM stock_levels WHERE quantity <= :maxQuantity AND (:allProducts OR product_id = ANY (CAST(:productIds AS uuid[]))) ORDER BY quantity, product_id", countQuery = "SELECT count(*) FROM stock_levels WHERE quantity <= :maxQuantity AND (:allProducts OR product_id = ANY (CAST(:productIds AS uuid[])))") Page<StockLevel> findPageNative(@Param("maxQuantity") int maxQuantity, @Param("allProducts") boolean allProducts, @Param("productIds") String productIds, Pageable pageable)` y `default Page<StockLevel> findPage(@Nullable Integer maxQuantity, @Nullable Set<UUID> productIds, Pageable pageable)` que traduce `null` a valores neutros (`Integer.MAX_VALUE`, `allProducts = true`, `"{}"`) y arma el literal `{uuid1,uuid2,…}` solo con `UUID.toString()`. Sin parámetros `null`, sin `IN (:ids)` ni `HibernateCriteriaBuilder.arrayContains` (`@Incubating`). El `Pageable` no lleva `Sort`. — `main/domain/StockLevelRepository.java` — FR-014; data-model §3, §5; research R8; depende de T012
- [X] T064 [P] [US4] [CODE] Record `StockLevelItem(UUID productId, String title, ProductStatus status, int quantity, boolean lowStock, long version)`. — `main/application/StockLevelItem.java` — FR-014; data-model §8; depende de T004
- [X] T065 [US4] [CODE] **Amplía** `StockQueryService`: `Page<StockLevelItem> list(boolean lowStock, @Nullable ProductStatus status, Pageable pageable)`: (1) si hay `status`, `ids = catalogProducts.findIdsByStatus(status)`; vacío → `Page.empty(pageable)` con total 0, sin más consultas; (2) `stockLevels.findPage(lowStock ? threshold : null, ids, pageable)`; (3) `catalogProducts.findAllById(idsDeLaPágina)` en un `Map` (1 sentencia) y `StockLevelItem` por fila, conservando el orden de la página; una fila sin snapshot (imposible en la misma instantánea) se omite. Todo dentro de la transacción `REPEATABLE_READ` de la clase. — `main/application/StockQueryService.java` — FR-013, FR-014, FR-019; research R8, R14; Constitución IV (sin N+1); depende de T063, T064
- [X] T066 [P] [US4] [CODE] Records `StockLevelFilter(@Nullable Boolean lowStock, @Nullable ProductStatus status)` (`@ParameterObject`; `status` desconocido → fallo de enlace → 400 `field = status` por el handler existente) y `StockLevelItemResponse(UUID productId, String title, ProductStatus status, int quantity, boolean lowStock, long version)`. — `main/web/StockLevelFilter.java`, `main/web/StockLevelItemResponse.java` — FR-014; contrato `listStockLevels`, `StockLevelItemResponse`; research R8; depende de T004
- [X] T067 [US4] [CODE] `AdminStockLevelController` (`@RestController`, `@Tag(name = "Admin Stock")`): `@GetMapping("/api/v1/admin/stock-levels")` `@Operation(operationId = "listStockLevels")` con `@Valid @ModelAttribute StockLevelFilter` y `@Valid @ModelAttribute PageParams` → `service.list(Boolean.TRUE.equals(filter.lowStock()), filter.status(), params.toPageRequest())` → `PageResponse<StockLevelItemResponse>`. **Amplía** `InventoryMapper`: `StockLevelItemResponse toResponse(StockLevelItem)`. — `main/web/AdminStockLevelController.java`, `main/web/InventoryMapper.java` — FR-014; contrato `listStockLevels`; depende de T017, T065, T066

**Checkpoint**: `./mvnw verify` en verde con T059–T062.

---

## Phase 9: Polish & Cross-Cutting Concerns

**Purpose**: contrato OpenAPI, documentación y verificación de que 001–004 no cambian.

- [X] T068 [DOC] Contrastar `GET /v3/api-docs` (perfil `dev`, quickstart §5) con `contracts/openapi.yaml`: las 4 rutas, los 5 `operationId` (`getStock`, `createStockMovement`, `listStockMovements`, `listStockLevels`, `listStockAvailabilities`), los esquemas de petición y respuesta y `security: []` en la disponibilidad, con solo las divergencias aceptadas de la cabecera del contrato; corregir anotaciones `@Operation`/`@Schema`/`@Tag` si difieren. Las rutas de 003 y 004 no cambian (FR-021). — `main/web/AdminStockController.java`, `main/web/AdminStockLevelController.java`, `main/web/StockAvailabilityController.java` — FR-021; DoD (OpenAPI)
- [X] T069 [P] [DOC] Revisar que la nota de actualización de R11 en `specs/003-catalog-public-read/research.md` (ya en el árbol de trabajo) diga que `catalog` expone desde la 005 `ProductCreated`, `ProductStatus`, `ProductSnapshot` y `CatalogProducts`, y que `specs/002-identity-access/contracts/openapi.yaml` menciona el claim `email` (T009). — `specs/003-catalog-public-read/research.md`, `specs/002-identity-access/contracts/openapi.yaml` — research R2, R10
- [X] T070 [TEST] Verificar los archivos que no deben cambiar: `git diff --stat main -- src/test` solo muestra `TestSecurityConfiguration.java` como modificado (el resto son archivos nuevos); `git diff main -- src/main/resources/db/migration/V1* V2* V3* V4*`, `GlobalExceptionHandler`, `SecurityConfiguration`, `CatalogSecurityConfiguration`, los DTO y controladores de 003/004 y `pom.xml` vacíos; ninguna respuesta de 003/004 incluye `available` ni cantidades. — repositorio completo — FR-021; SC-005, SC-007
- [X] T071 [TEST] Ejecutar `quickstart.md` §1–§5 (tests, migración con backfill, claim `email`, los 13 escenarios manuales y OpenAPI) y anotar cualquier divergencia en la tarea que corresponda. — `specs/005-inventory/quickstart.md` — SC-001..SC-007
- [X] T072 [TEST] `./mvnw verify` completo sin advertencias (`-Xlint:all`) y revisión con el agente `spec-reviewer` contra `spec.md`, `plan.md` y la Constitución v5.0.0 antes del commit final. — repositorio completo — DoD

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 Setup (T001)
   │
Phase 2 Foundational (T002–T021)  ── bloquea todo
   │
   └── Phase 3 US1 Consultar stock (T022–T027)  🎯 MVP   crea InventoryMapper (T026) y AdminStockController (T027)
          │
          ├── Phase 4 US2 Ajustar stock (T028–T045)   amplía InventoryMapper y AdminStockController de US1
          │      │
          │      ├── Phase 5 US5 Disponibilidad (T046–T051)   T050 amplía InventoryMapper (US1); T047 Escenario 6 usa el POST de US2
          │      ├── Phase 6 US6 Acceso restringido (T052)    tras US2 y US5 (POST real y cadena @Order(3))
          │      └── Phase 7 US3 Historial (T053–T058)        lee los movimientos de US2; T058 usa StockMovementResponse (T044)
          │
          └── Phase 8 US4 Stock bajo (T059–T067)   T067 amplía InventoryMapper (US1); T062 depende de T054 (US3)
                 │
Phase 9 Polish (T068–T072)  tras todas las historias
```

- **US1** es independiente (solo Foundational).
- **US2** amplía archivos de US1 (`InventoryMapper`, `AdminStockController`); no es paralelizable
  con US1.
- **US5** y **US4** dependen de US1 (amplían `InventoryMapper`, T026). Sus servicios son
  independientes de US2; sus tests usan `InventoryTestData` y solo US5 Escenario 6 («un ajuste se
  refleja») necesita el `POST` de US2.
- **US3** necesita la entidad `StockMovement` y el `POST` de US2.
- **US6** no implementa nada: endurece la seguridad cuando ya existen el `POST` y la cadena
  pública.

### Dentro de cada fase

- `[TEST]` antes de la implementación que cubre (deben fallar o no compilar).
- Dominio → aplicación → web.
- Las tareas que amplían `StockLevel`, `StockLevelRepository`, `StockQueryService`,
  `InventoryMapper` o `AdminStockController` van en serie.
- Commit al cerrar cada fase aprobada.

## Parallel Opportunities (por fase)

| Fase | Tareas `[P]` |
|------|--------------|
| 1 Setup | — |
| 2 Foundational | T002 · T004 · T008 · T011 · T013 · T015 · T016 · T017; después T021 (tras T003) |
| 3 US1 | T022 · T023 · T024 |
| 4 US2 | T028 · T030 · T031 · T032 · T034; después T035 · T036; después T039 · T040 (tras T037); T042 (tras T038) |
| 5 US5 | T046 · T047; después T048 · T049 |
| 6 US6 | — |
| 7 US3 | T053 · T054 |
| 8 US4 | T059 · T060 · T061; después T064 · T066 |
| 9 Polish | T069 |

### Parallel Example: User Story 2

```bash
# Tests de US2 en paralelo (archivos distintos):
Task: "T028 AdjustmentReasonTests en test/domain/AdjustmentReasonTests.java"
Task: "T030 StockMovementTests en test/domain/StockMovementTests.java"
Task: "T031 AdminStockControllerTests en test/web/AdminStockControllerTests.java"
Task: "T032 StockAdjustmentIT en test/StockAdjustmentIT.java"
Task: "T034 StockConcurrencyIT en test/StockConcurrencyIT.java"

# Tipos de dominio en paralelo:
Task: "T035 AdjustmentReason en main/domain/AdjustmentReason.java"
Task: "T036 AdminRef e InsufficientStockException en main/domain/"
```

### Parallel Example: User Story 5

```bash
Task: "T046 StockAvailabilityControllerTests en test/web/StockAvailabilityControllerTests.java"
Task: "T047 StockAvailabilityIT en test/StockAvailabilityIT.java"
# después:
Task: "T048 StockAvailabilityService en main/application/StockAvailabilityService.java"
Task: "T049 StockAvailabilityQuery y StockAvailabilityResponse en main/web/"
```

---

## Trazabilidad FR → tareas

| FR | Tests | Implementación |
|----|-------|----------------|
| FR-001 | T002, T011, T018, T022 | T003, T007, T012, T019, T020, T025 |
| FR-002 | T002, T022 | T003, T012, T024–T027 |
| FR-003 | T023 | T015, T025, T027 |
| FR-004 | T002, T029, T030, T031, T032 | T003, T037, T038, T042, T043, T045 |
| FR-005 | T002, T028, T029, T031, T032 | T003, T035, T038, T042, T043 |
| FR-006 | T029, T032 | T015, T036, T038, T041 |
| FR-007 | T032, T034 | T012, T015, T041 |
| FR-008 | T032 | T041 |
| FR-009 | T032, T033 | T040, T041, T044, T045 |
| FR-010 | T008, T029, T030, T032, T053 | T003, T009, T037, T038, T041, T044, T045 |
| FR-011 | T053, T055 | T017, T056, T057, T058 |
| FR-012 | T002, T054, T062 | T003 (FK `ON DELETE CASCADE`) |
| FR-013 | T011, T013, T022, T059 | T012, T014, T024, T065 |
| FR-014 | T059, T060, T061 | T004–T006, T017, T063–T067 |
| FR-015 | T047, T052 | T048–T051 |
| FR-016 | T047 | T006, T048 |
| FR-017 | T046, T047 | T048, T049, T050 |
| FR-018 | T047 | T048 (sin caché) |
| FR-019 | T031, T052 | T025, T041 (`@PreAuthorize`), T045, T051 |
| FR-020 | T023, T031, T032, T061 | T015, T016, T042 |
| FR-021 | T070, suites 003/004 en cada checkpoint | T068 |

## Trazabilidad escenarios → tests

| Historia | Escenario | Test |
|----------|-----------|------|
| US1 | 1 recién creado con 0 y stock bajo | T022 |
| US1 | 2 inexistente | T023 |
| US2 | 1 reponer · 2 pérdida mayor · 3 signo incompatible ×2 · 4 cantidad cero · 5 corrección ×2 · 7 versión obsoleta + insuficiente · 8 borrador | T032 |
| US2 | 6 ajuste concurrente con versión obsoleta | T034 |
| US2 | 9 inexistente | T033 |
| US3 | 1 orden y paginación · 2 contenido del movimiento | T053 |
| US3 | 3 eliminar borrador con stock e historial | T054, T062 |
| US4 | 1 umbral incluido · 2 orden ascendente · 3 filtro por estado · 4 filtros combinados | T059 |
| US5 | 1 mezcla · 2 sin cantidades · 4 repetidos · 5 despublicar · 6 ajuste reflejado | T047 |
| US5 | 3 lista inválida ×3 | T046 |
| US6 | 1 invitado 401 · 2 cliente 403 ×2 · 3 cliente lecturas 403 ×3 | T052 |
| Datos | backfill de V5 y restricciones | T002 |
| Diseño | listener idempotente y producto eliminado | T018 |
| Diseño | filtro por estado con 70 000 IDs | T060 |
| Diseño | claim `email` del token | T008 |

## Implementation Strategy

### MVP (Foundational + US1 + US2)

1. Phase 1 + Phase 2 → esquema, API de `catalog`, claim `email`, fila de stock automática.
2. Phase 3 (US1) → el administrador ve el stock. **Validar** con T022–T023.
3. Phase 4 (US2) → el administrador ajusta el stock con trazabilidad. **Validar** con
   T028–T034. Es el mínimo útil: sin ajustes todo queda en 0.

### Entrega incremental

1. MVP (US1 + US2).
2. US5 → el catálogo público sabe qué está agotado (condición para la feature 006).
3. US6 → cierre de seguridad de las 4 operaciones admin.
4. US3 → trazabilidad visible en el panel.
5. US4 → listado de stock bajo.
6. Polish → OpenAPI, quickstart y verificación de 001–004.

Cada fase cierra con `./mvnw verify` en verde y su commit `feat(inventory): … (T0xx–T0yy)`.

## Notes

- `[P]` = archivos distintos y sin dependencias pendientes dentro de la fase.
- Ninguna tarea toca V1–V4: si un test de 001–004 necesita cambiar una aserción, es un defecto de
  esta feature (SC-007).
- El umbral se fija por despliegue (`mangateca.inventory.low-stock-threshold`); los IT que
  dependen de él lo fijan con `@TestPropertySource`.
- Los IT que crean productos por la API disparan el listener en segundo plano; una entrega tardía
  tras `CatalogTestData.clear()` viola la FK, se descarta y la publicación se completa (R3, R15).
