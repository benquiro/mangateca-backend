---
description: "Task list for 004-catalog-admin"
---

# Tasks: Catalog Admin

**Input**: Design documents from `/specs/004-catalog-admin/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/openapi.yaml](contracts/openapi.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que la spec pide explícitamente
  («cada escenario de aceptación … MUST tener un test automatizado»):
  - Seguridad de las 26 operaciones admin: anónimo 401, CUSTOMER 403 con cuerpo válido e
    inválido, ADMIN permitido (`AdminSecurityIT`, T010 y T067).
  - Invariantes de dominio de `Product`, `PublicationStatus` y las cuatro clasificaciones como
    tests unitarios sin Spring ni BD (`ProductTests`, `PublicationStatusTests`,
    `ClassificationTests`), con `Clock.fixed`/`Clock.offset`.
  - Un test por cada escenario Given-When-Then de `spec.md` (tabla «Trazabilidad escenarios →
    tests»).
  - Con Testcontainers (PostgreSQL 18 real, nunca H2): unicidad sin tildes, clasificación en
    uso, concurrencia, conversión de datos de V4 y visibilidad en el catálogo público.
  - Sin tests de CRUD trivial, mappers, DTO ni getters. Sin objetivo de cobertura.
  - Los casos borde de `spec.md` que no son escenarios Given-When-Then ni están en la lista
    anterior (p. ej. renombrar una clasificación usada por publicados, editar o cambiar de
    estado sin `version`, cuerpo inválido sobre un id inexistente) se implementan en sus tareas
    pero **no** tienen test propio: son tests opcionales del Principio VI.
  - SC-001 («crear y publicar en < 2 min desde el panel») depende del frontend y no tiene tarea
    en el backend (plan, «Performance Goals»).
- `ModularityTests` (`ApplicationModules.verify()`) y `ApiApplicationTests` **ya existen**
  (feature 001) y cubren `catalog` sin cambios: no se genera tarea; corren en cada checkpoint.
  `SchemaDriftIT` valida las columnas nuevas de V4 contra las entidades (`ddl-auto=validate`).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación
  que cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **Mocks**: solo `ProductAdminService` / `ClassificationAdminService` en `@WebMvcTest` (con
  entidades reales creadas por las fábricas de dominio y `Clock.fixed`; `version` asignada con
  `ReflectionTestUtils`, R18) y `Clock` en los tests de dominio. Los IT no usan mocks.
- **Datos de prueba** solo en `src/test`, con `CatalogTestData` (único soporte de la 003 que
  cambia, T006) o con las fábricas de dominio. Cada IT llama a `CatalogTestData.clear()` al
  empezar. **Ningún `INSERT` en V4.**
- **`@WebMvcTest` admin**: mismo `@Import` que
  `src/test/java/com/mangateca/api/catalog/web/ProductControllerTests.java` (`SecurityConfiguration`,
  `IdentitySecurityConfiguration`, `JwtKeyConfiguration`, `ProblemDetailsResponseWriter`,
  `ProblemDetailsAuthenticationEntryPoint`, `ProblemDetailsAccessDeniedHandler`,
  `CatalogSecurityConfiguration`, `CatalogMapperImpl`), `MockMvcTester` y peticiones con
  `SecurityMockMvcRequestPostProcessors.jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))`.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` +
  `RestTestClient`, tokens con `TestSecurityConfiguration.TestTokens` (`roles = ["ADMIN"]` o
  `["CUSTOMER"]`), como `src/test/java/com/mangateca/api/catalog/CatalogSecurityIT.java`.
- **Desviación respecto del mensaje de generación (orden de «novedades»)**: se pidió cambiar el
  mapa de orden de `ProductSearchRequest` a `firstPublishedAt`. El plan lo descartó (research R11,
  opción B, confirmada el 2026-11-07) porque rompe la aserción de
  `ProductControllerTests.java:168` e incumpliría el checkpoint de Foundational (tests de la 003
  sin cambiar aserciones, SC-004). Se aplica el plan: **`ProductSearchRequest` no cambia** y
  `ProductQueryService.search` traduce `createdAt → firstPublishedAt` solo en el público (T009).
- **US7 (Acceso restringido) no tiene fase propia** (fases US1–US6, como se pidió). Sus
  escenarios se cubren así: Escenarios 1 y 2 (401/403) en Foundational junto a la regla de
  seguridad (T010, T011), completados con respuestas reales de ADMIN en Polish (T067); Escenario 3
  (el público no expone datos admin) en Polish (T068). Se referencian como «US7 Escenario n» en la
  columna de requisito, sin etiqueta de historia.
- **Archivos que no se modifican**: V1–V3, `GlobalExceptionHandler`, `CatalogSecurityConfiguration`,
  `IdentitySecurityConfiguration`, `ClassificationQueryService`, `AuthorRepository`,
  `ProductSearchCriteria`, `ProductSearchRequest`, controladores y DTO públicos, `CatalogFixtures`,
  `pom.xml`, `application*.yaml` y ningún test de 001–003 (solo el soporte `CatalogTestData`).
- **Fuera de alcance** (spec): stock, imágenes, importación, auditoría, descuentos, eventos,
  canonicalización de ISBN-10/13, gestión de usuarios.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias** («depende de …»). **Nunca** en tareas que tocan
  `pom.xml`, `application*.yml`, `V4__catalog_admin.sql`, `Product`, `ProductSpecifications`,
  `ProductSearchRequest`, `CatalogTestData`, `CatalogMapper`, `SecurityConfiguration` o
  `GlobalExceptionHandler`.
- **[USn]**: historia de `spec.md` (US1–US6).
- **Tipo**: `[TEST]`, `[CODE]`, `[CONFIG]`, `[MIGRATION]` o `[DOC]`.
- «**Modifica (00x)**» marca un archivo existente de las features 001–003.
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/catalog/`,
  `test/` = `src/test/java/com/mangateca/api/catalog/`. Las demás rutas son completas desde la
  raíz del repositorio.
- Commit al cerrar cada fase: `feat(catalog): … (T0xx–T0yy)` (Conventional Commits, sin trailers).

---

## Phase 1: Setup

**Purpose**: lo que el plan exija antes de empezar.

> **Sin tareas.** El plan no añade dependencias Maven ni ADR («Sin dependencias nuevas, sin
> ADR»), no cambia `application*.yaml` y la estructura del módulo `catalog` ya existe desde la
> feature 003 (paquetes `domain`, `application`, `web`, `config` con `@NullMarked`).

**Checkpoint**: nada que verificar; `./mvnw verify` sigue como en `main`.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: esquema V4, estados y campos nuevos de `Product`, separación de la búsqueda entre
público y admin, datos de prueba de la 003 adaptados, regla de seguridad `/api/v1/admin/**` y las
excepciones 409.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V4 (test-first)

- [X] T001 [P] [TEST] Crear `CatalogAdminMigrationIT` (`@JdbcTest` + `@AutoConfigureTestDatabase(replace = NONE)` + `@Import(TestcontainersConfiguration.class)`; inyecta el bean `PostgreSQLContainer`, porque el contenedor solo existe como `@Bean` de esa configuración): con el `JdbcTemplate` del contexto ejecuta `CREATE DATABASE` de una base nueva y construye para ella un `DataSource` propio (URL derivada de `container.getJdbcUrl()`, mismo usuario y clave), sobre el que ejecuta `Flyway.configure().dataSource(…).target("3").migrate()` (la base por defecto del contexto ya está en V4 y no se toca), inserta por JDBC una editorial, un género, un autor y dos productos con sus filas en `product_authors`/`product_genres` —uno `PUBLISHED` con `created_at = T1` y otro `UNPUBLISHED` con `created_at = T2`— y migra a `target("4")`. Afirma: (1) el `UNPUBLISHED` pasa a `DRAFT` con `first_published_at IS NULL`; (2) el `PUBLISHED` sigue `PUBLISHED` con `first_published_at = T1`; (3) ambos con `updated_at = created_at` y `version = 0`; (4) en `pg_constraint` existen `products_status_ck` y `products_first_published_ck` y **no** `products_status_check`; (5) en `pg_indexes` no existe `products_pub_created_idx` y existen `products_pub_first_published_idx`, `genres_name_normalized_uk`, `publishers_name_normalized_uk` y `series_name_normalized_uk`; (6) `UPDATE` de un `DRAFT` con `first_published_at` no nulo falla por `products_first_published_ck`; (7) insertar el género `accion` tras `Acción` falla por `genres_name_normalized_uk`. Debe fallar hasta T002. — `src/test/java/com/mangateca/api/persistence/CatalogAdminMigrationIT.java` — FR-003, FR-011, FR-013, FR-014, FR-015; Clarifications (3.ª); Assumptions; research R2
- [X] T002 [MIGRATION] Crear `V4__catalog_admin.sql` (V1–V3 intactas) con las sentencias de data-model §2, **en este orden**:
  1. `ALTER TABLE products DROP CONSTRAINT products_status_check;` (sin `IF EXISTS`: debe fallar si el nombre es otro).
  2. `UPDATE products SET status = 'DRAFT' WHERE status = 'UNPUBLISHED';`
  3. `ALTER TABLE products ADD CONSTRAINT products_status_ck CHECK (status IN ('DRAFT', 'PUBLISHED', 'UNPUBLISHED'));`
  4. `ALTER TABLE products ADD COLUMN version BIGINT NOT NULL DEFAULT 0;`
  5. `ALTER TABLE products ADD COLUMN updated_at TIMESTAMPTZ;` → `UPDATE products SET updated_at = created_at;` → `ALTER TABLE products ALTER COLUMN updated_at SET NOT NULL;`
  6. `ALTER TABLE products ADD COLUMN first_published_at TIMESTAMPTZ;` → `UPDATE products SET first_published_at = created_at WHERE status = 'PUBLISHED';` → `ALTER TABLE products ADD CONSTRAINT products_first_published_ck CHECK ((status = 'DRAFT') = (first_published_at IS NULL));`
  7. `DROP INDEX products_pub_created_idx;` → `CREATE INDEX products_pub_first_published_idx ON products (first_published_at, id) WHERE status = 'PUBLISHED';`
  8. `CREATE UNIQUE INDEX genres_name_normalized_uk ON genres (catalog_normalize(name));` y lo mismo para `publishers_name_normalized_uk` y `series_name_normalized_uk`.
  9. Sin `INSERT`, sin índices para el listado admin, sin cambios en FKs ni en `authors`.
  — `src/main/resources/db/migration/V4__catalog_admin.sql` — FR-003, FR-011, FR-013, FR-014, FR-015; data-model §1–§3; research R2; depende de T001

### Estados de publicación (test obligatorio VI.2, test-first)

- [X] T003 [P] [TEST] Crear `PublicationStatusTests` (JUnit 5 + AssertJ, sin Spring): `@ParameterizedTest` con la tabla 3×3 de data-model §6 — `canTransitionTo` es `true` solo para `DRAFT→PUBLISHED`, `PUBLISHED→UNPUBLISHED` y `UNPUBLISHED→PUBLISHED`; `false` para las otras seis, incluidas las tres al mismo estado y todas hacia `DRAFT`; `values()` es exactamente `DRAFT, PUBLISHED, UNPUBLISHED`. — `test/domain/PublicationStatusTests.java` — FR-014; Constitución II, VI.2
- [X] T004 [P] [CODE] **Modifica (003)** `PublicationStatus`: añadir `DRAFT` (orden `DRAFT, PUBLISHED, UNPUBLISHED`) y `boolean canTransitionTo(PublicationStatus target)` con `switch` sobre `this` (sin patrón State, research R1). Javadoc: solo `PUBLISHED` es visible públicamente. — `main/domain/PublicationStatus.java` — FR-014; research R1; depende de T003

### Campos nuevos de `Product` y datos de prueba

- [X] T005 [CODE] **Modifica (003)** `Product`: añadir solo los atributos (las fábricas y mutadores van en US2–US6): `@Version @Column(name = "version", nullable = false) private @Nullable Long version;` (envoltorio `Long`, `null` antes del primer `persist`, research R4); `@Column(name = "updated_at", nullable = false) private Instant updatedAt;`; `@Column(name = "first_published_at") private @Nullable Instant firstPublishedAt;`. Los expone el `@Getter` existente; sin setters. — `main/domain/Product.java` — FR-011, FR-013, FR-015; data-model §5; depende de T002, T004
- [X] T006 [TEST] **Modifica (003)** `CatalogTestData`: el `INSERT INTO products` añade `updated_at` (= `createdAt` del builder) y `first_published_at` (= `createdAt`, salvo `status = DRAFT`, que inserta `NULL`); `version` toma su `DEFAULT 0`. Ningún otro cambio en el builder ni en `clear()`. Los productos `UNPUBLISHED` de la 003 quedan con fecha de primera publicación (válido para el `CHECK`) y siguen invisibles. — `test/support/CatalogTestData.java` — SC-004; research R18; depende de T002

### Búsqueda compartida entre público y admin

- [X] T007 [CODE] **Modifica (003)** `ProductSpecifications`: extraer `public static Specification<Product> matching(ProductSearchCriteria criteria)` con los filtros actuales de texto, tipo, género, autor, editorial, serie y precio **sin** estado; añadir `public static Specification<Product> hasStatus(@Nullable PublicationStatus status)` (neutra si es `null`); `from(criteria)` pasa a `published().and(matching(criteria))` con el mismo comportamiento. No se duplican `matchesText` ni los `EXISTS`. — `main/domain/ProductSpecifications.java` — FR-018, FR-023; research R10; depende de T004
- [X] T008 [P] [CODE] **Modifica (003)** `ProductRepository`: añadir `default Page<Product> findPage(Specification<Product> spec, Pageable pageable)` con el flujo en dos pasos que hoy está en `ProductQueryService.search` (página de IDs con `findBy(spec, q -> q.as(ProductId.class).page(pageable))`, `findAllByIdIn(ids)` con su `@EntityGraph`, reordenar según la página de IDs y `new PageImpl<>(…, pageable, total)`; sin segunda consulta si no hay IDs). Tres sentencias, igual que hoy. — `main/domain/ProductRepository.java` — Constitución IV (sin N+1); research R10
- [X] T009 [CODE] **Modifica (003)** `ProductQueryService.search`: reescribir el `Sort` del `Pageable` recibido sustituyendo la propiedad `createdAt` por `firstPublishedAt` (método privado; conserva sentido, el desempate por `id` y las demás claves) y delegar en `productRepository.findPage(ProductSpecifications.from(criteria), traducido)`. `volumes` no cambia (su orden `volumeNumber` no se toca). Javadoc: «en el catálogo público, la clave `createdAt` ordena por la fecha de primera publicación (FR-015)». `ProductSearchRequest` **no** se modifica. — `main/application/ProductQueryService.java` — FR-015, FR-023; research R10, R11; depende de T005, T007, T008

### Seguridad del espacio admin (test obligatorio VI.3, test-first)

- [X] T010 [P] [TEST] Crear `AdminSecurityIT` (IT con HTTP, ver «Reglas»): `@ParameterizedTest` + `@MethodSource` con las **26 operaciones** del contrato (`GET`/`POST /api/v1/admin/products`; `GET`/`PUT`/`DELETE /api/v1/admin/products/{uuid}`; `PUT /api/v1/admin/products/{uuid}/status`; y `GET`/`POST` de colección + `GET`/`PUT`/`DELETE` de `/{uuid}` para `authors`, `publishers`, `genres` y `series`), cada una con un cuerpo válido y uno inválido (`{}`; en `DELETE /products/{uuid}`, sin `version`). Casos: (a) sin token → 401 `application/problem+json`; (b) token CUSTOMER con cuerpo válido → 403 `application/problem+json`; (c) token CUSTOMER con cuerpo inválido → 403 (nunca 400); (d) token ADMIN → ni 401 ni 403 (hasta que existan los controladores responde 404/405; T067 lo endurece a la respuesta de éxito). — `test/AdminSecurityIT.java` — FR-021; SC-005; US7 Escenarios 1 y 2; Constitución V, VI.3
- [X] T011 [CONFIG] **Modifica (001)** `SecurityConfiguration`: en la cadena por defecto, `.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")` justo antes de `.anyRequest().authenticated()`. Nada más cambia (`@EnableMethodSecurity` ya está activo; `CatalogSecurityConfiguration` no cubre `/admin`). — `src/main/java/com/mangateca/api/platform/security/SecurityConfiguration.java` — FR-021; research R9; depende de T010

### Excepciones 409 (`catalog.application`)

Todas con el patrón de `src/main/java/com/mangateca/api/identity/application/EmailAlreadyInUseException.java`: `extends ErrorResponseException`, `HttpStatus.CONFLICT`, `ProblemDetail` con `type` URN propio y `detail` constante **sin valores del usuario ni nombres de restricciones** (research R8). `GlobalExceptionHandler` no se toca.

- [X] T012 [P] [CODE] `IsbnAlreadyInUseException` (`urn:mangateca:problem:isbn-already-in-use`, «El ISBN ya está en uso.»), `VolumeAlreadyInUseException` (`urn:mangateca:problem:volume-already-in-use`, «El número de volumen ya está en uso en la serie.») y `StaleProductVersionException` (`urn:mangateca:problem:stale-version`, «El producto cambió desde la última lectura.»). — `main/application/IsbnAlreadyInUseException.java`, `main/application/VolumeAlreadyInUseException.java`, `main/application/StaleProductVersionException.java` — FR-009, FR-011, FR-022
- [X] T013 [P] [CODE] `ClassificationNameAlreadyInUseException` (`urn:mangateca:problem:classification-name-already-in-use`, «Ya existe una clasificación con ese nombre.») y `ClassificationInUseException` (`urn:mangateca:problem:classification-in-use`, «La clasificación está en uso por algún producto.»). — `main/application/ClassificationNameAlreadyInUseException.java`, `main/application/ClassificationInUseException.java` — FR-003, FR-004, FR-022
- [X] T014 [P] [CODE] `StatusTransitionNotAllowedException` (`urn:mangateca:problem:status-transition-not-allowed`, «El cambio de estado no está permitido.») y `ProductNotDeletableException` (`urn:mangateca:problem:product-not-deletable`, «Solo se pueden eliminar productos en borrador.»). — `main/application/StatusTransitionNotAllowedException.java`, `main/application/ProductNotDeletableException.java` — FR-014, FR-020, FR-022

**Checkpoint**: `./mvnw verify` en verde y sin advertencias, con **todos los tests de 001, 002 y
003 pasando sin cambiar ninguna aserción** (el único archivo de test existente modificado es
`CatalogTestData`; comprobar con `git diff --stat main -- src/test`), más `CatalogAdminMigrationIT`
(conversión de datos de V4), `PublicationStatusTests`, `AdminSecurityIT`, `SchemaDriftIT` con las
columnas nuevas, `ModularityTests` y `ApiApplicationTests`.

---

## Phase 3: User Story 1 - Gestionar clasificaciones (Priority: P1) 🎯 MVP

**Goal**: CRUD admin de autores, editoriales, géneros y series con unicidad sin tildes y bloqueo
de eliminación en uso.

**Independent Test**: con token ADMIN, crear, renombrar, listar, consultar y eliminar
clasificaciones de cada tipo; comprobar unicidad de nombres y el 409 al eliminar una en uso.

### Tests for User Story 1

- [X] T015 [P] [US1] [TEST] Crear `ClassificationTests` (sin Spring): para `Author`, `Publisher`, `Genre` y `Series`, `create` y `rename` recortan (`" Acción "` → `"Acción"`); `null`, `""` y `"   "` → `IllegalArgumentException`; longitud máxima exacta aceptada y +1 rechazada (200 en autores, editoriales y series; 100 en géneros), medida tras recortar; `Series.create`/`describe` con descripción vacía o en blanco → `IllegalArgumentException`; `create` asigna un `id` no nulo y distinto en cada llamada; `rename`/`describe` válidos cambian el valor. — `test/domain/ClassificationTests.java` — FR-001; Edge Cases (recorte, vacío tras recortar); Constitución II, VI.2
- [X] T016 [P] [US1] [TEST] Crear `AdminClassificationControllerTests` (`@WebMvcTest({AdminClassificationController.class, AdminSeriesController.class})`, ver «Reglas»; `@MockitoBean ClassificationAdminService`): **Escenario 8** — `POST /api/v1/admin/series` con `{"name":"Dragon Ball"}` → 400 `application/problem+json` con `errors[].field = "description"` y el servicio nunca se invoca. — `test/web/AdminClassificationControllerTests.java` — US1 Escenario 8; FR-001, FR-022
- [X] T017 [P] [US1] [TEST] Crear `ClassificationAdminIT` (IT con HTTP, token ADMIN) — unicidad: **Escenario 1** — con el género `Acción`, `POST /api/v1/admin/genres {"name":"accion"}` → 409 `type = urn:mangateca:problem:classification-name-already-in-use` y el cuerpo no contiene `accion` ni el nombre de la restricción; **Escenario 2** — con `Acción` y `Drama`, `PUT` de `Drama` a `ACCIÓN` → 409 del mismo tipo y `GET /api/v1/admin/genres/{id}` sigue devolviendo `Drama`; **Escenario 3** — dos `POST /api/v1/admin/authors {"name":"Juan Pérez"}` → dos 201 con `id` distinto; **concurrencia** (Edge Cases) — dos `POST /api/v1/admin/genres` simultáneos (`ExecutorService` + `CountDownLatch`) con `Shōnen` y ` shonen ` (mismo nombre normalizado): exactamente un 201 y un 409 `classification-name-already-in-use`, nunca 500. — `test/application/ClassificationAdminIT.java` — US1 Escenarios 1, 2, 3; FR-003, FR-022; Edge Cases (concurrencia)
- [X] T018 [US1] [TEST] Ampliar `ClassificationAdminIT` — uso y listados: **Escenario 4** — con un producto `DRAFT` con el género `Acción` (`CatalogTestData`), `DELETE /api/v1/admin/genres/{id}` → 409 `urn:mangateca:problem:classification-in-use` y el `GET` admin del género sigue respondiendo 200; **Escenario 5** — un género sin productos → `DELETE` 204 y su `GET` admin → 404; **Escenario 6** — una serie cuyo único volumen está en `DRAFT` aparece en `GET /api/v1/admin/series`, `GET /api/v1/admin/series/{id}` → 200, y **no** aparece en `GET /api/v1/series` y `GET /api/v1/series/{id}` → 404; **Escenario 7** (`@ParameterizedTest` sobre `authors`, `publishers`, `genres`, `series`) — con nombres insertados desordenados, uno sin productos y otro solo con un producto `UNPUBLISHED`, `GET /api/v1/admin/{tipo}` → 200 ordenado por nombre (y por `id` a igual nombre), incluye ambos, y `page.size = 20`, `page.number = 0`, `page.totalElements` y `page.totalPages` correctos. — `test/application/ClassificationAdminIT.java` — US1 Escenarios 4, 5, 6, 7; FR-002, FR-004; depende de T017

### Implementation for User Story 1

- [X] T019 [US1] [CODE] Helper de dominio package-private `ClassificationNames.require(@Nullable String name, int maxLength)` (rechaza `null`, recorta con `strip()`, exige no vacío y `≤ maxLength`, devuelve el recortado; `IllegalArgumentException` si falla). **Modifica (003)** `Author` y `Publisher`: constante pública `NAME_MAX_LENGTH = 200`, `static create(String name)` (asigna `UUID.randomUUID()`) y `rename(String name)`, ambos vía `ClassificationNames.require`. — `main/domain/ClassificationNames.java`, `main/domain/Author.java`, `main/domain/Publisher.java` — FR-001; data-model §5; research R7; depende de T015
- [X] T020 [US1] [CODE] **Modifica (003)** `Genre` (`NAME_MAX_LENGTH = 100`, `create(name)`, `rename(name)`) y `Series` (`NAME_MAX_LENGTH = 200`, `create(name, description)`, `rename(name)`, `describe(description)`; la descripción se exige no vacía tras `strip()`), con `ClassificationNames.require`. — `main/domain/Genre.java`, `main/domain/Series.java` — FR-001; data-model §5; research R7; depende de T019
- [X] T021 [P] [US1] [CODE] **Modifica (003)** `GenreRepository`, `PublisherRepository` y `SeriesRepository`: `@Query("select count(x) > 0 from Genre x where function('catalog_normalize', x.name) = function('catalog_normalize', :name) and x.id <> :excludedId") boolean existsByNormalizedName(@Param("name") String name, @Param("excludedId") UUID excludedId)` (y equivalentes para `Publisher` y `Series`). Si Hibernate 7 no traduce `function(...)`, usar `nativeQuery = true` (riesgo del plan). `findVisible`/`findVisibleById` no cambian. — `main/domain/GenreRepository.java`, `main/domain/PublisherRepository.java`, `main/domain/SeriesRepository.java` — FR-003; data-model §7; research R7
- [X] T022 [P] [US1] [CODE] **Modifica (003)** `ProductRepository`: consultas derivadas `boolean existsByAuthorsId(UUID)`, `existsByGenresId(UUID)`, `existsByPublisherId(UUID)` y `existsBySeriesId(UUID)`, sin filtro de estado. — `main/domain/ProductRepository.java` — FR-004; research R12
- [X] T023 [P] [US1] [CODE] Helper package-private `ConstraintNames.of(DataIntegrityViolationException) → Optional<String>`: recorre la cadena de causas hasta `org.hibernate.exception.ConstraintViolationException` y devuelve `getConstraintName()`; **nunca** lee mensajes (contienen valores). Generaliza `AuthenticationService.violatesEmailUniqueIndex`. — `main/application/ConstraintNames.java` — FR-022; research R8
- [X] T024 [P] [US1] [CODE] DTO de entrada (records): `AdminNameRequest(@NotBlank @MaxStrippedLength(Author.NAME_MAX_LENGTH) String name)` (autores y editoriales), `AdminGenreRequest(@NotBlank @MaxStrippedLength(Genre.NAME_MAX_LENGTH) String name)` y `AdminSeriesRequest(@NotBlank @MaxStrippedLength(Series.NAME_MAX_LENGTH) String name, @NotBlank String description)`; mensajes en castellano. — `main/web/AdminNameRequest.java`, `main/web/AdminGenreRequest.java`, `main/web/AdminSeriesRequest.java` — FR-001; contrato `AdminNameRequest`, `AdminGenreRequest`, `AdminSeriesRequest`; depende de T019, T020
- [X] T025 [US1] [CODE] `ClassificationAdminService` (`@Service`, `@Transactional` y `@PreAuthorize("hasRole('ADMIN')")` en la clase; `@Transactional(readOnly = true)` en listados y detalles). Por tipo (autor, editorial, género, serie): `list(Pageable)` con `findAll` y orden fijo `name ASC, id ASC`; `get(UUID)` → `CatalogNotFoundException` si no existe; `create`; `rename` (serie: `update(id, name, description)` con `rename` + `describe`); `delete`. Géneros, editoriales y series: `existsByNormalizedName(nombreRecortado, id)` (al crear, el `id` recién generado; al renombrar, el propio) → `ClassificationNameAlreadyInUseException`; autores sin unicidad. `saveAndFlush` dentro de `try` con `DataIntegrityViolationException` → `ConstraintNames.of`: `*_name_normalized_uk` → 409 nombre duplicado. `delete`: `productRepository.existsBy…Id` → `ClassificationInUseException`; `delete` + `flush` en `try`: FK `products_publisher_id_fkey`, `products_series_id_fkey`, `product_authors_author_id_fkey`, `product_genres_genre_id_fkey` → `ClassificationInUseException`; cualquier otra se relanza. Usa siempre la entidad devuelta por `save`. — `main/application/ClassificationAdminService.java` — FR-001..FR-004, FR-021, FR-022; data-model §8; research R7, R8, R9, R12, R16; depende de T013, T019–T023
- [X] T026 [P] [US1] [CODE] `AdminClassificationController` (`@RestController`, `@Tag(name = "Admin Classifications")`, `@Operation(operationId = …)` según el contrato): para `/api/v1/admin/authors` y `/api/v1/admin/publishers` (`@Valid @RequestBody AdminNameRequest`) y `/api/v1/admin/genres` (`AdminGenreRequest`): `GET` colección con `@Valid @ModelAttribute PageParams` → `PageResponse<NamedResponse>`; `POST` → 201 `NamedResponse`; `GET /{id}` y `PUT /{id}` → 200 `NamedResponse`; `DELETE /{id}` → 204. Usa los `toNamed` existentes de `CatalogMapper` (sin modificarlo). — `main/web/AdminClassificationController.java` — FR-001..FR-004; contrato `adminListAuthors` … `adminDeleteGenre`; depende de T024, T025
- [X] T027 [P] [US1] [CODE] `AdminSeriesController` (`@Tag(name = "Admin Series")`): `/api/v1/admin/series` con `GET` paginado → `PageResponse<SeriesResponse>`, `POST` (`@Valid AdminSeriesRequest`) → 201, `GET /{id}`, `PUT /{id}` → 200 `SeriesResponse`, `DELETE /{id}` → 204. Usa `CatalogMapper.toSeries` existente. — `main/web/AdminSeriesController.java` — FR-001, FR-002, FR-004; contrato `adminListSeries` … `adminDeleteSeries`; depende de T024, T025

**Checkpoint**: `./mvnw verify` en verde con T015–T018; `AdminSecurityIT` sigue en verde (las
rutas de clasificaciones ya responden con éxito a ADMIN).

---

## Phase 4: User Story 2 - Crear productos (Priority: P1)

**Goal**: crear productos válidos en `DRAFT`, invisibles en el público, con conflictos de ISBN y
volumen y 400 por referencia inexistente.

**Independent Test**: con clasificaciones de `CatalogTestData`, crear productos válidos e
inválidos y comprobar estado inicial, respuesta e invisibilidad pública.

### Tests for User Story 2

- [X] T028 [P] [US2] [TEST] Crear `ProductTests` (sin Spring, `Clock.fixed`, clasificaciones con sus fábricas, `Money.clp`, `Isbn`) — creación: `Product.create(data, clock)` deja `status = DRAFT`, `id` no nulo, `createdAt = updatedAt = clock.instant()`, `firstPublishedAt = null`, `version = null` y copia autores y géneros; cada regla de FR-007 rechazada con `IllegalArgumentException` (`@ParameterizedTest`): título en blanco o de 301, sinopsis en blanco, idioma en blanco o de 36, `pageCount` 0 y negativo, autores vacíos, géneros vacíos, editorial nula, `type` nulo, `publicationDate` nula, `price` nulo, portada `http://…`, portada de 2049, serie sin volumen, volumen sin serie, volumen 0; límites exactos aceptados (título 300, idioma 35, portada 2048). — `test/domain/ProductTests.java` — FR-005, FR-006, FR-007; Constitución II, VI.2
- [X] T029 [P] [US2] [TEST] Crear `AdminProductControllerTests` (`@WebMvcTest(AdminProductController.class)`, ver «Reglas»; `@MockitoBean ProductAdminService`): **Escenario 2** (`@ParameterizedTest` sobre un cuerpo válido alterado) — sin autores (`authorIds: []`) → `errors[].field = authorIds`; `price: 0` → `price`; `coverUrl: "http://…"` → `coverUrl`; ISBN `978-4-08-882011-9` (dígito verificador inválido) → `isbn`; en los cuatro: 400 `application/problem+json`, el `detail` no contiene el valor enviado y el servicio nunca se invoca. — `test/web/AdminProductControllerTests.java` — US2 Escenario 2; FR-007, FR-022
- [X] T030 [P] [US2] [TEST] Crear `ProductAdminIT` (IT con HTTP, token ADMIN, clasificaciones con `CatalogTestData`) — creación: **Escenario 1** — `POST /api/v1/admin/products` con todos los datos obligatorios → 201 con `id`, `version = 0`, `status = DRAFT`, `firstPublishedAt = null`; el producto **no** aparece en `GET /api/v1/products`, ni en `GET /api/v1/products?q=<título>`, `GET /api/v1/products/{id}` → 404, ni en `GET /api/v1/series/{id}/volumes`; su autor, género y editorial (sin otros publicados) no aparecen en `GET /api/v1/authors`, `/genres`, `/publishers`; **Escenario 3** — con un producto existente de ISBN `9784088820118`, crear otro con `978-4-08-882011-8` → 409 `urn:mangateca:problem:isbn-already-in-use`; **Escenario 4** — con el volumen 3 de una serie, crear otro volumen 3 de esa serie → 409 `urn:mangateca:problem:volume-already-in-use`; **Escenario 5** — `publisherId` inexistente → 400 con `errors[].field = publisherId`; **riesgo `persist`/`merge`** (plan «Riesgos», research R4) — `JpaEntityInformationSupport.getEntityInformation(Product.class, entityManager).isNew(Product.create(data, clock))` es `true` (con `@Version Long` nula, Spring Data elige `persist`; con `merge` habría un `SELECT` previo que una cuenta de cargas no detecta). — `test/application/ProductAdminIT.java` — US2 Escenarios 1, 3, 4, 5; FR-005, FR-006, FR-008, FR-009, FR-022
- [X] T031 [P] [US2] [TEST] Crear `ProductConcurrencyIT` (IT con HTTP, token ADMIN) — creación concurrente (Edge Cases): dos `POST /api/v1/admin/products` simultáneos (`ExecutorService` + `CountDownLatch`) con el mismo ISBN → exactamente un 201 y un 409 `isbn-already-in-use`; ídem con la misma serie y volumen → un 201 y un 409 `volume-already-in-use`; nunca 500. — `test/application/ProductConcurrencyIT.java` — FR-009, FR-022; Edge Cases (concurrencia)

### Implementation for User Story 2

- [X] T032 [US2] [CODE] **Modifica (003)** `Product` + nuevo record `ProductData(ProductType type, String title, String synopsis, Set<Author> authors, Publisher publisher, Set<Genre> genres, @Nullable Isbn isbn, String language, int pageCount, LocalDate publicationDate, Money price, String coverUrl, @Nullable Series series, @Nullable Integer volumeNumber)` (sin lógica). En `Product`: constantes públicas `TITLE_MAX_LENGTH = 300`, `LANGUAGE_MAX_LENGTH = 35`, `COVER_URL_MAX_LENGTH = 2048`, `COVER_URL_REGEX = "^https://\\S+$"`; `static Product create(ProductData data, Clock clock)` (`UUID.randomUUID()`, `DRAFT`, `createdAt = updatedAt = clock.instant()`, `firstPublishedAt = null`); `private void apply(ProductData)` que **valida todas** las reglas antes de asignar nada (`type`, `publisher`, `publicationDate`, `price` no nulos; `title` no vacío y ≤ 300; `synopsis` no vacía; `language` no vacío y ≤ 35; `pageCount > 0`; ≥ 1 autor y ≥ 1 género; `coverUrl` cumple `COVER_URL_REGEX` y ≤ 2048; serie y volumen juntos con volumen > 0) y reemplaza colecciones con `clear()` + `addAll()`. — `main/domain/Product.java`, `main/domain/ProductData.java` — FR-005, FR-006, FR-007; data-model §5; research R6; depende de T028
- [X] T033 [P] [US2] [CODE] `UnknownReferenceException extends ErrorResponseException`: 400, `type` `about:blank`, `detail` «La petición contiene campos inválidos.» y propiedad `errors` con una lista de un record propio anidado `FieldError(String field, String message)` (sin usar `GlobalExceptionHandler.FieldErrorItem`, Principio I); campos posibles `authorIds`, `genreIds`, `publisherId`, `seriesId`, con mensaje constante sin valores. — `main/application/UnknownReferenceException.java` — FR-008, FR-022; research R8
- [X] T034 [P] [US2] [CODE] Record `ProductCommand` (datos con IDs: `ProductType type`, `String title`, `String synopsis`, `Set<UUID> authorIds`, `UUID publisherId`, `Set<UUID> genreIds`, `@Nullable Isbn isbn`, `String language`, `int pageCount`, `LocalDate publicationDate`, `Money price`, `String coverUrl`, `@Nullable UUID seriesId`, `@Nullable Integer volumeNumber`); los `Set` se copian con `LinkedHashSet` en el constructor compacto (autor o género repetido cuenta como uno). — `main/application/ProductCommand.java` — FR-006; Edge Cases (IDs repetidos); data-model §9
- [X] T035 [P] [US2] [CODE] `@ValidIsbn` (anotación de campo) y `ValidIsbnValidator` (`null` es válido; si no, `Isbn.parse(value).isPresent()`), con el patrón de `ValidPriceRange`. — `main/web/ValidIsbn.java`, `main/web/ValidIsbnValidator.java` — FR-007; Edge Cases (ISBN con guiones); research R15
- [X] T036 [P] [US2] [CODE] `@ValidSeriesVolume` (anotación de clase) y `ValidSeriesVolumeValidator` para `AdminProductRequest`: si solo uno de `seriesId`/`volumeNumber` está presente, registra la violación en el que falta (`addPropertyNode`). — `main/web/ValidSeriesVolume.java`, `main/web/ValidSeriesVolumeValidator.java` — FR-007; Edge Cases (serie sin volumen); research R15
- [X] T037 [US2] [CODE] Record `AdminProductRequest` anotado `@ValidSeriesVolume`, con interfaz marcadora anidada `OnReplace`: `@NotBlank @Size(max = Product.TITLE_MAX_LENGTH) title`; `@NotNull ProductType type`; `@NotBlank synopsis`; `@NotEmpty Set<@NotNull UUID> authorIds`; `@NotNull UUID publisherId`; `@NotEmpty Set<@NotNull UUID> genreIds`; `@Nullable @ValidIsbn String isbn`; `@NotBlank @Size(max = Product.LANGUAGE_MAX_LENGTH) language`; `@NotNull @Positive Integer pageCount`; `@NotNull LocalDate publicationDate`; `@NotNull @Positive Long price`; `@NotBlank @Size(max = Product.COVER_URL_MAX_LENGTH) @Pattern(regexp = Product.COVER_URL_REGEX) coverUrl`; `@Nullable UUID seriesId`; `@Nullable @Positive Integer volumeNumber`; `@Nullable @NotNull(groups = OnReplace.class) @PositiveOrZero Long version`. Método `ProductCommand toCommand()` (`Isbn` con `Isbn.parse(...).orElseThrow()`, `Money.clp(price)`). Decisión firme: se usa `@Size` (no `@MaxStrippedLength`, T024) en `title`, `language` y `coverUrl`, porque `Product.apply` (T032, data-model §5) no recorta con `strip()` los textos: valida y guarda el valor tal cual, así que `@Size` coincide con la longitud que mide el dominio y con `length` de la columna. `@MaxStrippedLength` queda reservada a los campos que el dominio sí recorta (nombres de clasificaciones, R6/R7); si algún día `Product` recortara un texto, ese campo pasaría a `@MaxStrippedLength` en el mismo cambio. `synopsis` no tiene máximo y `coverUrl` además rechaza espacios con `COVER_URL_REGEX`. — `main/web/AdminProductRequest.java` — FR-006, FR-007; contrato `AdminProductRequest`; research R15; depende de T032, T034, T035, T036
- [X] T038 [P] [US2] [CODE] Record `AdminProductDetailResponse` con los campos del contrato: los del detalle público (`id`, `title`, `type`, `synopsis`, `authors`, `publisher`, `genres`, `isbn`, `language`, `pageCount`, `publicationDate`, `price` `long`, `coverUrl`, `series`, `volumeNumber`) más `PublicationStatus status`, `long version`, `Instant createdAt`, `Instant updatedAt`, `@Nullable Instant firstPublishedAt`. — `main/web/AdminProductDetailResponse.java` — FR-011, FR-019; contrato `AdminProductDetailResponse`
- [X] T039 [US2] [CODE] **Modifica (003)** `CatalogMapper`: `AdminProductDetailResponse toAdminDetail(Product product)`, reutilizando `toNamed`, `toSeries`/`toNamed(Series)`, `Isbn → String` y `toLong(Money)` existentes. Los métodos públicos no cambian. — `main/web/CatalogMapper.java` — FR-019; research R15; depende de T038
- [X] T040 [P] [US2] [CODE] **Modifica (003)** `ProductRepository`: `@EntityGraph(attributePaths = {"authors", "genres", "publisher", "series"}) Optional<Product> findWithDetailsById(UUID id)` (sin filtro de estado), `boolean existsByIsbnAndIdNot(Isbn isbn, UUID id)` y `boolean existsBySeriesIdAndVolumeNumberAndIdNot(UUID seriesId, Integer volumeNumber, UUID id)`. — `main/domain/ProductRepository.java` — FR-009, FR-010; data-model §7; research R13
- [X] T041 [US2] [CODE] `ProductAdminService` (`@Service`, `@Transactional` y `@PreAuthorize("hasRole('ADMIN')")` en la clase; inyecta repositorios y el `Clock` existente por tipo): `Product create(ProductCommand)`. Orden: resolver referencias (`findAllById` de autores y géneros comparando tamaños, `findById` de editorial y serie; acumular todos los campos fallidos en una única `UnknownReferenceException`; entidades reales, no `getReferenceById`, R14) → `ProductData` → `Product.create(data, clock)` → `existsByIsbnAndIdNot(isbn, product.getId())` → `IsbnAlreadyInUseException` → `existsBySeriesIdAndVolumeNumberAndIdNot` → `VolumeAlreadyInUseException` → `saveAndFlush` en `try` con `DataIntegrityViolationException` → `ConstraintNames.of`: `products_isbn_uk` → ISBN 409, `products_series_volume_uk` → volumen 409, `products_publisher_id_fkey`/`products_series_id_fkey`/`product_authors_author_id_fkey`/`product_genres_genre_id_fkey` → `UnknownReferenceException` del campo correspondiente; cualquier otra se relanza. Métodos privados de resolución y comprobación reutilizables por `replace` (US3). — `main/application/ProductAdminService.java` — FR-005, FR-006, FR-008, FR-009, FR-021, FR-022; data-model §8; research R4, R8, R13, R14, R16; depende de T012, T023, T032–T034, T040
- [X] T042 [US2] [CODE] `AdminProductController` (`@RestController`, `@RequestMapping("/api/v1/admin/products")`, `@Tag(name = "Admin Products")`): `POST` con `@Valid @RequestBody AdminProductRequest` → `service.create(request.toCommand())` → `@ResponseStatus(CREATED)` `mapper.toAdminDetail(...)`, sin `Location` (`operationId = adminCreateProduct`). — `main/web/AdminProductController.java` — FR-005, FR-006; contrato `adminCreateProduct`; research R15; depende de T037, T039, T041

**Checkpoint**: `./mvnw verify` en verde con T028–T031.

---

## Phase 5: User Story 3 - Editar productos (Priority: P1)

**Goal**: reemplazo completo de un producto en cualquier estado con control de versión.

**Independent Test**: editar un producto con la versión vigente y con una obsoleta, y verificar
el resultado y el catálogo público.

### Tests for User Story 3

- [X] T043 [P] [US3] [TEST] Ampliar `ProductTests` — reemplazo: `replace(data, Clock.offset(...))` reemplaza todos los datos y colecciones, deja `updatedAt` en el nuevo instante y no cambia `id`, `status`, `createdAt` ni `firstPublishedAt`; con datos que violan FR-007 lanza `IllegalArgumentException` y el producto queda **intacto** (ningún campo cambió). — `test/domain/ProductTests.java` — FR-007, FR-010, FR-013; Constitución II, VI.2
- [X] T044 [P] [US3] [TEST] Ampliar `ProductConcurrencyIT` — **Escenario 1**: dos administradores leen la versión N (respuesta de creación); el primero `PUT /api/v1/admin/products/{id}` con N → 200; el segundo con N → 409 `urn:mangateca:problem:stale-version`; en la BD (`JdbcClient`) el producto conserva los cambios del primero y su versión; **carrera real**: dos `PUT` simultáneos con la misma versión vigente → exactamente un 200 y un 409 `stale-version`, nunca 500. — `test/application/ProductConcurrencyIT.java` — US3 Escenario 1; FR-011; SC-002
- [X] T045 [P] [US3] [TEST] Ampliar `ProductAdminIT` — edición: **Escenario 2** — producto `PUBLISHED` con precio 9990 (`CatalogTestData`, versión 0) → `PUT` con `price: 12990` y `version: 0` → 200, y `GET /api/v1/products/{id}` muestra 12990; **Escenario 3** — edición válida → `version` distinta de la anterior y `updatedAt` posterior al previo; **Escenario 4** — editar manteniendo el mismo ISBN y el mismo volumen de su serie → 200. — `test/application/ProductAdminIT.java` — US3 Escenarios 2, 3, 4; FR-010, FR-012, FR-013

### Implementation for User Story 3

- [X] T046 [US3] [CODE] **Modifica (003)** `Product`: `void replace(ProductData data, Clock clock)` → `apply(data)` + `updatedAt = clock.instant()`; no toca `status`, `createdAt` ni `firstPublishedAt`. — `main/domain/Product.java` — FR-010, FR-013; data-model §5; depende de T043
- [X] T047 [US3] [CODE] `ProductAdminService.replace(UUID id, long version, ProductCommand)`: `findWithDetailsById` → `CatalogNotFoundException`; `version ≠ product.getVersion()` → `StaleProductVersionException` sin tocar nada; referencias → ISBN y volumen excluyendo el propio `id` → `product.replace(data, clock)` → `flush` en `try`: `ObjectOptimisticLockingFailureException` → `StaleProductVersionException`; `DataIntegrityViolationException` traducida igual que en `create`. — `main/application/ProductAdminService.java` — FR-010, FR-011, FR-012, FR-013; data-model §8; research R4; depende de T046
- [X] T048 [US3] [CODE] `AdminProductController`: `PUT /{id}` con `@Validated({Default.class, AdminProductRequest.OnReplace.class}) @RequestBody AdminProductRequest` (el cuerpo se valida antes de buscar el producto) → `service.replace(id, request.version(), request.toCommand())` → 200 `toAdminDetail` (`operationId = adminReplaceProduct`). — `main/web/AdminProductController.java` — FR-010, FR-011; contrato `adminReplaceProduct`; depende de T047

**Checkpoint**: `./mvnw verify` en verde con T043–T045.

---

## Phase 6: User Story 4 - Publicar y despublicar (Priority: P1)

**Goal**: ciclo `DRAFT → PUBLISHED → UNPUBLISHED → PUBLISHED` con fecha de primera publicación
fija y transiciones prohibidas como 409.

**Independent Test**: recorrer el ciclo comprobando el catálogo público y `firstPublishedAt` en
cada paso, e intentar transiciones prohibidas.

### Tests for User Story 4

- [X] T049 [P] [US4] [TEST] Ampliar `ProductTests` — estados: `publish` de un `DRAFT` → `PUBLISHED`, `firstPublishedAt = updatedAt = now`; `unpublish` → `UNPUBLISHED`, `firstPublishedAt` sin cambio, `updatedAt` nuevo; republicar → `PUBLISHED` con `firstPublishedAt` igual al de la primera publicación y `updatedAt` nuevo; `unpublish` de `DRAFT`, `publish` de `PUBLISHED` y `unpublish` de `UNPUBLISHED` → `IllegalStateException` sin cambiar estado ni fechas. — `test/domain/ProductTests.java` — FR-013, FR-014, FR-015; Constitución II, VI.2
- [X] T050 [P] [US4] [TEST] Ampliar `ProductAdminIT` — estado: **Escenario 1** — `DRAFT` → `PUT /api/v1/admin/products/{id}/status {"status":"PUBLISHED","version":N}` → 200 con `firstPublishedAt` no nulo, y el producto aparece en `GET /api/v1/products` y `GET /api/v1/products/{id}` → 200; **Escenario 5** (`@ParameterizedTest`: `PUBLISHED→DRAFT`, `PUBLISHED→PUBLISHED`, `UNPUBLISHED→DRAFT`, `DRAFT→UNPUBLISHED`, con la versión vigente) → 409 `urn:mangateca:problem:status-transition-not-allowed` y en la BD el estado y la versión no cambian; **Escenario 6** — `DRAFT` editado (`PUT`) tras leerlo → publicar con la versión leída → 409 `stale-version` y sigue `DRAFT`. — `test/application/ProductAdminIT.java` — US4 Escenarios 1, 5, 6; FR-011, FR-014, FR-017
- [X] T051 [P] [US4] [TEST] Crear `AdminPublicVisibilityIT` (IT con HTTP; `CatalogTestData` + API admin): **Escenario 2** — A en `DRAFT` con `createdAt` anterior a B, B `PUBLISHED`; publicar A → en `GET /api/v1/products` (orden por defecto, «novedades») A aparece antes que B; **Escenario 3** — producto `PUBLISHED`, único publicado de su autor y volumen de una serie; despublicarlo → `GET /api/v1/products/{id}` → 404 con el mismo cuerpo (salvo `instance`) que un UUID inexistente, ausente de `GET /api/v1/products` y de `?q=<título>`, ausente de `GET /api/v1/series/{id}/volumes`, y su autor ausente de `GET /api/v1/authors`; **Escenario 4** — `UNPUBLISHED` con primera publicación F (`CatalogTestData`, F = `createdAt`) → publicar → reaparece en el público y `firstPublishedAt` de la respuesta admin y de la BD sigue siendo F. — `test/catalog/AdminPublicVisibilityIT.java` — US4 Escenarios 2, 3, 4; FR-012, FR-015, FR-016; SC-003

### Implementation for User Story 4

- [X] T052 [US4] [CODE] **Modifica (003)** `Product`: `void publish(Clock clock)` (exige `status.canTransitionTo(PUBLISHED)` o `IllegalStateException`; `status = PUBLISHED`; `firstPublishedAt = now` solo si es `null`; `updatedAt = now`) y `void unpublish(Clock clock)` (exige `canTransitionTo(UNPUBLISHED)`; `status = UNPUBLISHED`; `updatedAt = now`). — `main/domain/Product.java` — FR-013, FR-014, FR-015; data-model §5, §6; research R1, R3; depende de T049
- [X] T053 [P] [US4] [CODE] Record `AdminProductStatusRequest(@NotNull PublicationStatus status, @NotNull @PositiveOrZero Long version)`. — `main/web/AdminProductStatusRequest.java` — FR-014, FR-017; contrato `AdminProductStatusRequest`
- [X] T054 [US4] [CODE] `ProductAdminService.changeStatus(UUID id, PublicationStatus target, long version)`: `findWithDetailsById` → 404; versión → `StaleProductVersionException`; `!product.getStatus().canTransitionTo(target)` → `StatusTransitionNotAllowedException` (pedir `DRAFT` siempre es 409) **antes** de llamar al dominio; `switch` sobre `target`: `publish(clock)` / `unpublish(clock)`; `flush` en `try` con `ObjectOptimisticLockingFailureException` → `StaleProductVersionException`. — `main/application/ProductAdminService.java` — FR-011, FR-013..FR-017; research R1, R4; depende de T014, T052
- [X] T055 [US4] [CODE] `AdminProductController`: `PUT /{id}/status` con `@Valid @RequestBody AdminProductStatusRequest` → 200 `toAdminDetail` (`operationId = adminChangeProductStatus`). — `main/web/AdminProductController.java` — FR-014, FR-017; contrato `adminChangeProductStatus`; depende de T053, T054

**Checkpoint**: `./mvnw verify` en verde con T049–T051.

---

## Phase 7: User Story 5 - Listado y detalle administrativos de productos (Priority: P1)

**Goal**: listado paginado de productos en todos los estados con los filtros públicos más
`status`, y detalle admin.

**Independent Test**: con productos en los tres estados, consultar el listado con y sin filtro de
estado y el detalle de cada uno.

### Tests for User Story 5

- [X] T056 [US5] [TEST] Ampliar `ProductAdminIT` — listado y detalle: **Escenario 1** — productos `DRAFT`, `PUBLISHED` y `UNPUBLISHED`; `GET /api/v1/admin/products` sin filtros → los tres estados, con `page.*` correctos y cada elemento con `status` y `version` (FR-011, FR-019); **Escenario 2** — `?status=DRAFT` → solo `DRAFT`; **Escenario 3** — `?sort=createdAt,asc` y `?sort=createdAt,desc` ordenan por la fecha de creación (incluye un `DRAFT` sin primera publicación y un publicado cuya `first_published_at` se fija por JDBC en un orden distinto al de creación); **Escenario 4** — `GET /api/v1/admin/products/{id}` de un `DRAFT` nunca publicado → 200 con los datos públicos, `status = DRAFT`, `version`, `createdAt`, `updatedAt` y `firstPublishedAt = null`. — `test/application/ProductAdminIT.java` — US5 Escenarios 1, 2, 3, 4; FR-011, FR-018, FR-019

### Implementation for User Story 5

- [X] T057 [P] [US5] [CODE] Record `AdminProductSummaryResponse(UUID id, String title, ProductType type, List<NamedResponse> authors, long price, String coverUrl, @Nullable NamedResponse series, @Nullable Integer volumeNumber, PublicationStatus status, long version)` (contrato; tarjeta pública + `status` + `version`). — `main/web/AdminProductSummaryResponse.java` — FR-019; contrato `AdminProductSummaryResponse`
- [X] T058 [US5] [CODE] **Modifica (003)** `CatalogMapper`: `AdminProductSummaryResponse toAdminSummary(Product product)`. — `main/web/CatalogMapper.java` — FR-019; research R15; depende de T057
- [X] T059 [US5] [CODE] `ProductAdminService`: `@Transactional(readOnly = true) Page<Product> list(ProductSearchCriteria criteria, @Nullable PublicationStatus status, Pageable pageable)` → `productRepository.findPage(ProductSpecifications.matching(criteria).and(ProductSpecifications.hasStatus(status)), pageable)` **sin** traducir `createdAt` (ordena por creación); `@Transactional(readOnly = true) Product get(UUID id)` → `findWithDetailsById` o `CatalogNotFoundException`. — `main/application/ProductAdminService.java` — FR-018, FR-019; research R10, R11, R16
- [X] T060 [US5] [CODE] `AdminProductController`: `GET` con `@Valid @ModelAttribute ProductSearchRequest` (sin cambios) + `@RequestParam(required = false) @Nullable PublicationStatus status` → `PageResponse.from(service.list(request.toCriteria(), status, request.toPageable()).map(mapper::toAdminSummary))` (por defecto `createdAt,desc`); `GET /{id}` → 200 `toAdminDetail` (`operationId = adminListProducts`, `adminGetProduct`). — `main/web/AdminProductController.java` — FR-018, FR-019; contrato `adminListProducts`, `adminGetProduct`; depende de T058, T059

**Checkpoint**: `./mvnw verify` en verde con T056.

---

## Phase 8: User Story 6 - Eliminar borradores (Priority: P3)

**Goal**: eliminar definitivamente solo borradores, con versión vigente, sin tocar sus
clasificaciones.

**Independent Test**: eliminar un borrador y comprobar que sus clasificaciones siguen; intentar
eliminar productos en otros estados.

### Tests for User Story 6

- [X] T061 [P] [US6] [TEST] Ampliar `ProductTests` — `isDeletable()` es `true` en `DRAFT` y `false` en `PUBLISHED` y `UNPUBLISHED` (estados alcanzados con `publish`/`unpublish`). — `test/domain/ProductTests.java` — FR-020; Constitución II, VI.2
- [X] T062 [P] [US6] [TEST] Ampliar `ProductAdminIT` — eliminación: **Escenario 1** — `DRAFT` con un autor, un género y una editorial → `DELETE /api/v1/admin/products/{id}?version=N` → 204; su `GET` admin → 404 y el autor, el género y la editorial siguen respondiendo 200 en `GET /api/v1/admin/{authors|genres|publishers}/{id}`; **Escenario 2** — `DRAFT` editado (`PUT`) tras leerlo → `DELETE` con la versión leída → 409 `stale-version` y el borrador sigue con los cambios de la edición; **Escenario 3** (`@ParameterizedTest`: `PUBLISHED`, `UNPUBLISHED`) → `DELETE` con la versión vigente → 409 `urn:mangateca:problem:product-not-deletable` y el producto sigue existiendo. — `test/application/ProductAdminIT.java` — US6 Escenarios 1, 2, 3; FR-011, FR-020

### Implementation for User Story 6

- [X] T063 [US6] [CODE] **Modifica (003)** `Product`: `boolean isDeletable()` → `status == DRAFT`. — `main/domain/Product.java` — FR-020; data-model §5; depende de T061
- [X] T064 [P] [US6] [CODE] Record `AdminVersionParam(@NotNull @PositiveOrZero Long version)` para enlazar `?version=` con `@ModelAttribute` (omitirlo → 400 con `errors[].field = version`). — `main/web/AdminVersionParam.java` — FR-011, FR-020; Edge Cases (eliminar sin versión); research R5
- [X] T065 [US6] [CODE] `ProductAdminService.delete(UUID id, long version)`: `findWithDetailsById` → 404; versión → `StaleProductVersionException`; `!product.isDeletable()` → `ProductNotDeletableException`; `delete` + `flush` en `try` con `ObjectOptimisticLockingFailureException` → `StaleProductVersionException`. Las filas de `product_authors`/`product_genres` caen por `ON DELETE CASCADE`; las clasificaciones no se tocan. — `main/application/ProductAdminService.java` — FR-011, FR-020; data-model §8; research R4; depende de T014, T063
- [X] T066 [US6] [CODE] `AdminProductController`: `DELETE /{id}` con `@Valid @ModelAttribute AdminVersionParam` → 204 (`operationId = adminDeleteProduct`). — `main/web/AdminProductController.java` — FR-020; contrato `adminDeleteProduct`; depende de T064, T065

**Checkpoint**: `./mvnw verify` en verde con T061–T062.

---

## Phase 9: Polish & Cross-Cutting Concerns

- [ ] T067 [P] [TEST] Completar `AdminSecurityIT`: con datos de `CatalogTestData`, el caso ADMIN de T010 pasa a exigir la respuesta de éxito de cada una de las 26 operaciones (201 en `POST`, 200 en `GET`/`PUT`, 204 en `DELETE`; en `DELETE /products/{uuid}` un `DRAFT` con su versión) y, en las respuestas con cuerpo, su forma mínima: clasificaciones con `id` y el `name` enviado (series también `description`), productos con `id`, `status` y `version`, listados con `content` y `page`; los casos 401/403 de T010 no cambian. Añadir seguridad de método: con `SecurityContextHolder` poblado con un `TestingAuthenticationToken` de `ROLE_CUSTOMER`, invocar directamente un método de `ProductAdminService` y otro de `ClassificationAdminService` → `AccessDeniedException`. — `test/AdminSecurityIT.java` — FR-021; SC-005; US7 Escenarios 1 y 2; Constitución V, VI.3
- [ ] T068 [P] [TEST] Ampliar `AdminPublicVisibilityIT` — **US7 Escenario 3**: producto creado y publicado por la API admin; el JSON crudo de `GET /api/v1/products`, `GET /api/v1/products/{id}` y `GET /api/v1/series/{id}/volumes` no contiene las claves `status`, `version`, `createdAt`, `updatedAt` ni `firstPublishedAt`. — `test/catalog/AdminPublicVisibilityIT.java` — US7 Escenario 3; FR-023; SC-006
- [ ] T069 [DOC] Contrastar `GET /v3/api-docs` (perfil `dev`) con `contracts/openapi.yaml`: 11 rutas y 26 operaciones admin con sus `operationId`, tags y `bearerAuth`; las 8 rutas públicas de la 003 sin cambios (FR-023). Anotar en la cabecera del contrato cualquier divergencia aceptada nueva; una divergencia no aceptada se corrige en el controlador afectado en una tarea aparte. — `specs/004-catalog-admin/contracts/openapi.yaml` — FR-023; Definition of Done
- [ ] T070 [P] [DOC] **Modifica (001–003)** `README.md`: añadir a la tabla de endpoints las rutas `/api/v1/admin/**` (productos, estado, autores, editoriales, géneros, series) con «rol ADMIN». — `README.md` — FR-021; plan «Archivos existentes que se modifican»
- [ ] T071 [DOC] Ejecutar `quickstart.md` §1, §2, §4 y §7 contra el perfil `dev` (detección de nombres duplicados, migración, escenarios manuales y `EXPLAIN` de «novedades» con `products_pub_first_published_idx`) y corregir en `quickstart.md` cualquier paso que no coincida con lo implementado. — `specs/004-catalog-admin/quickstart.md` — SC-001, SC-003; depende de T069

**Checkpoint final**: `./mvnw verify` en verde, cero advertencias (`-Xlint:all,-processing`), tests
de 001–003 sin cambios de aserciones y `quickstart.md` reproducido.

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 Setup (vacía)
        │
        ▼
Phase 2 Foundational ──────────────┬──────────────────────────┐
                                   │                          │
                                   ▼                          ▼
                     Phase 3 US1 Clasificaciones   Phase 4 US2 Crear productos
                                   │                          │
                                   │            ┌─────────────┼──────────────┐
                                   │            ▼             ▼              │
                                   │   Phase 5 US3 Editar   Phase 7 US5      │
                                   │            │           Listado/detalle  │
                                   │     ┌──────┴──────┐                     │
                                   │     ▼             ▼                     │
                                   │ Phase 6 US4   Phase 8 US6               │
                                   │ Publicar      Eliminar                  │
                                   │     │             │                     │
                                   └─────┴──────┬──────┴─────────────────────┘
                                                ▼
                                   Phase 9 Polish (T067 necesita las 26 operaciones)
```

- **US1** y **US2** solo dependen de Foundational (los tests de US2 crean las clasificaciones con
  `CatalogTestData`, no con la API de US1).
- **US3, US4, US5 y US6** dependen de US2 (`ProductAdminService`, `AdminProductController`,
  `Product.create`, `findWithDetailsById`).
- **US4** y **US6** dependen además de US3: sus escenarios de «versión obsoleta» editan el
  producto con `PUT` (US4 Escenario 6, US6 Escenario 2).
- **US5** solo depende de US2.
- `ProductAdminService`, `AdminProductController`, `Product`, `ProductTests` y `ProductAdminIT`
  se amplían en US2→US3→US4→US5→US6: aunque US5 sea independiente de US3/US4, se recomienda el
  orden secuencial para no editar esos archivos a la vez.
- **Polish** depende de todas las historias.

### Dentro de cada fase

- `[TEST]` primero (fallan o no compilan), después dominio → repositorios → servicio → DTO/mapper
  → controlador.
- Foundational: T001→T002; T003→T004; T002+T004→T005; T002→T006; T004→T007; T005+T007+T008→T009;
  T010→T011; T012–T014 sin dependencias.

## Parallel Opportunities (por fase)

Grupos que pueden arrancar a la vez (separados por «·»), una vez cumplidas las dependencias:

| Fase | Tareas `[P]` |
|------|--------------|
| 1 Setup | — |
| 2 Foundational | T001 · T003 · T008 · T010 · T012 · T013 · T014; después T004 (tras T003) |
| 3 US1 | T015 · T016 · T017; después T021 · T022 · T023; después T024 (tras T019–T020); después T026 · T027 (tras T025) |
| 4 US2 | T028 · T029 · T030 · T031; después T033 · T034 · T035 · T036 · T038 · T040 |
| 5 US3 | T043 · T044 · T045 |
| 6 US4 | T049 · T050 · T051; después T053 |
| 7 US5 | T057 |
| 8 US6 | T061 · T062; después T064 |
| 9 Polish | T067 · T068 · T070 |

### Parallel Example: User Story 2

```text
# Tests (archivos distintos):
T028 ProductTests · T029 AdminProductControllerTests · T030 ProductAdminIT · T031 ProductConcurrencyIT
# Tras T032 (Product + ProductData, secuencial):
T033 UnknownReferenceException · T034 ProductCommand · T035 @ValidIsbn · T036 @ValidSeriesVolume ·
T038 AdminProductDetailResponse · T040 ProductRepository
# Secuencial: T037 → T039 → T041 → T042
```

## Trazabilidad FR → tareas

| FR | Tests | Implementación |
|----|-------|----------------|
| FR-001 | T015, T016 | T019, T020, T024, T025, T026, T027 |
| FR-002 | T018 | T025, T026, T027 |
| FR-003 | T001, T017 | T002, T013, T021, T025 |
| FR-004 | T018 | T013, T022, T025 |
| FR-005 | T028, T030 | T032, T041, T042 |
| FR-006 | T028, T030 | T032, T034, T037, T041, T042 |
| FR-007 | T028, T029, T043 | T032, T035, T036, T037 |
| FR-008 | T030 | T033, T041 |
| FR-009 | T030, T031 | T012, T040, T041 |
| FR-010 | T043, T045 | T040, T046, T047, T048 |
| FR-011 | T001, T044, T050, T056, T062 | T002, T005, T012, T038, T047, T048, T054, T057, T064, T065 |
| FR-012 | T045, T051 | T047 |
| FR-013 | T001, T043, T045, T049 | T002, T005, T046, T052, T054 |
| FR-014 | T001, T003, T049, T050 | T002, T004, T014, T052, T053, T054, T055 |
| FR-015 | T001, T049, T051 | T002, T005, T009, T052 |
| FR-016 | T051 | T007 (`from` = `published() ∧ matching`), T054 |
| FR-017 | T050 | T053, T054, T055 |
| FR-018 | T056 | T007, T008, T059, T060 |
| FR-019 | T056 | T038, T039, T057, T058, T059, T060 |
| FR-020 | T061, T062 | T014, T063, T064, T065, T066 |
| FR-021 | T010, T067 | T011, T025, T041 (`@PreAuthorize`) |
| FR-022 | T016, T017, T018, T029, T030, T031 | T012, T013, T014, T023, T025, T033, T041 |
| FR-023 | T068, suite 003 en cada checkpoint | T007, T009, T069 |

## Trazabilidad escenarios → tests

| Historia | Escenario | Test |
|----------|-----------|------|
| US1 | 1 nombre repetido sin tilde · 2 renombrar a existente · 3 autores homónimos | T017 |
| US1 | 4 eliminar en uso · 5 eliminar sin uso · 6 serie solo con borrador · 7 listados ×4 | T018 |
| US1 | 8 serie sin descripción | T016 |
| US2 | 1 crear válido · 3 ISBN usado · 4 volumen repetido · 5 editorial inexistente | T030 |
| US2 | 2 datos inválidos ×4 | T029 |
| US3 | 1 edición concurrente con versión obsoleta | T044 |
| US3 | 2 precio visible en público · 3 versión y fecha cambian · 4 no es duplicado de sí mismo | T045 |
| US4 | 1 publicar · 5 transiciones prohibidas ×4 · 6 cambio de estado con versión obsoleta | T050 |
| US4 | 2 orden de novedades · 3 despublicar · 4 republicar conserva F | T051 |
| US5 | 1 todos los estados · 2 filtro DRAFT · 3 orden por creación · 4 detalle de borrador | T056 |
| US6 | 1 eliminar borrador · 2 versión obsoleta · 3 no borrador ×2 | T062 |
| US7 | 1 invitado 401 · 2 cliente 403 ×2 | T010, T067 |
| US7 | 3 el público no expone datos admin | T068 |
| Edge | concurrencia: mismo nombre de género | T017 |
| Edge | concurrencia: mismo ISBN / mismo volumen | T031 |
| Datos | conversión de V4 | T001 |

## Implementation Strategy

### MVP (Foundational + US1 + US2)

US1 sola ya entrega valor (clasificaciones gestionables), pero el catálogo solo crece cuando se
pueden crear productos: el MVP útil es Foundational → US1 → US2. Validar con los checkpoints y
`quickstart.md` §4.2–§4.3.

### Entrega incremental

1. Foundational → la 003 sigue en verde, V4 aplicada, `/api/v1/admin/**` cerrado a no-ADMIN.
2. US1 → clasificaciones desde la API.
3. US2 → productos como borrador.
4. US3 → edición con concurrencia.
5. US4 → publicación (los productos llegan a la tienda).
6. US5 → vista admin de todos los estados.
7. US6 → limpieza de borradores.
8. Polish → seguridad completa con respuestas reales, contrato, README y quickstart.

## Notes

- `[P]` = archivos distintos dentro de la fase y sin dependencias pendientes.
- Verificar que cada `[TEST]` falla antes de implementar.
- Commit al cerrar cada fase aprobada (Conventional Commits con IDs de tarea, sin trailers).
- Riesgos del plan con su test: `function('catalog_normalize', …)` en JPQL (T017/T021),
  `persist` vs `merge` con `@Version Long` (T030), excepción optimista en el `commit` (T044).
