---
description: "Task list for 023-reviews-ratings"
---

# Tasks: Reviews & Ratings

**Input**: Design documents from `/specs/023-reviews-ratings/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/reviews.yaml](contracts/reviews.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan:
  - Unitarios sin Spring ni BD de `Review` (invariantes y transiciones) y `ProductRating` (conteos,
    promedio `HALF_UP`, vacío) (VI.2).
  - Seguridad: 401/403 por ruta, 404 para la reseña ajena, anónimo solo `GET` de reseñas públicas (VI.3).
  - Un IT con PostgreSQL por historia que cubre cada escenario Given-When-Then de `spec.md` (tabla
    «Trazabilidad escenarios → tests»), más concurrencia (R11), migración `V13`, semilla y rendimiento
    (SC-005).
  - Sin tests de mappers, DTO ni getters. Sin tests de validaciones simples más allá de los 400 que pide
    la spec en US1-5 y US4-4 (`rating` fuera de 1..5, `comment` > 2000, `reason` vacío o > 500,
    `reason` con `VISIBLE`). Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT` y `FlywayMigrationIT` **ya existen**: no se
  genera tarea propia; corren en cada checkpoint y MUST seguir en verde. `ModularityTests` valida la
  dependencia nueva `review → catalog, order, identity` sin ciclos (R1).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y
  deben fallar (o no compilar) hasta que esa implementación exista.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class})`
  + `RestTestClient`, como `AdminOrderSearchIT`. Tokens con
  `TestTokens.token(userId, List.of("CUSTOMER"), email)` y `List.of("ADMIN")`; el `userId` MUST existir en
  `users` (lo crea `ReviewTestData`, T013) para que `UserDisplayNames` lo resuelva. Errores con
  `ProblemDetailsAssertions`. Reloj: `MutableClock` fijado en `2026-11-12T15:00:00Z`.
- **Aislamiento (la BD se comparte entre IT)**: los IT de `review` llaman en `@BeforeEach` y `@AfterEach`
  a `ReviewTestData.clear()`, `OrderTestData.clear()` y `CatalogTestData.clear()` (el resumen del
  catálogo y los listados de moderación son globales).
- **Fronteras de módulo (Principio I, R4–R6, R13)**: ninguna consulta de `review` toca `products`,
  `orders`, `order_lines`, `order_status_changes` ni `users`. `review` solo usa: `catalog.CatalogProducts`
  (`findAllById` → título y estado; `findSaleInfoById` → título, portada y estado),
  `order.CustomerPurchases`, `identity.UserDisplayNames`, e implementa `catalog.ProductRatings`.
  Sin claves foráneas de `reviews` a otras tablas.
- **Sin N+1 (Principio IV)**: títulos, nombres y resúmenes se resuelven **por lote** con los IDs de la
  página; nunca una llamada por elemento.
- **Seguridad (R8)**: `@PreAuthorize("hasRole('CUSTOMER')")` de clase en `ReviewAuthorService`;
  `@PreAuthorize("hasRole('ADMIN')")` de clase en `ReviewModerationService`; `ReviewQueryService` sin
  `@PreAuthorize` de clase, con `@PreAuthorize("hasRole('CUSTOMER')")` en `myReviews` y
  `reviewableProducts` y ninguno en `productReviews`. Identidad del autor y del administrador **solo** del
  `sub` del JWT (`review.web.CurrentUser`), nunca del cuerpo.
- **Transacciones e instantes (R14)**: `@Transactional` en `ReviewAuthorService` y
  `ReviewModerationService`; `@Transactional(readOnly = true)` en `ReviewQueryService`,
  `ReviewProductRatings`, `CustomerPurchases` y `UserDisplayNames`. Instantes con el `Clock` inyectado;
  IDs con `UUID.randomUUID()`; `Review` implementa `Persistable<UUID>` como `Order`.
- **Nombres de la API** (contrato): rutas `GET /api/v1/products/{productId}/reviews`,
  `GET|POST /api/v1/users/me/reviews`, `PUT|DELETE /api/v1/users/me/reviews/{reviewId}`,
  `GET /api/v1/users/me/reviewable-products`, `GET /api/v1/admin/reviews`,
  `PUT /api/v1/admin/reviews/{reviewId}/status`. `operationId`: `listProductReviews`, `listMyReviews`,
  `createReview`, `updateMyReview`, `deleteMyReview`, `listReviewableProducts`, `adminListReviews`,
  `adminChangeReviewStatus`. Tags: `Reviews`, `My Reviews`, `Admin Reviews`. Respuestas:
  `PublicReviewResponse {id, rating, comment?, authorDisplayName, createdAt, editedAt?, verifiedPurchase}`,
  `MyReviewResponse {id, productId, productTitle, rating, comment?, createdAt, editedAt?, status, hiddenReason?}`,
  `AdminReviewResponse {id, productId, productTitle, authorId, authorDisplayName, rating, comment?, createdAt, editedAt?, status, hiddenReason?, hiddenBy?, hiddenAt?}`,
  `ReviewableProductResponse {productId, title, coverUrl, lastDeliveredAt}`. `?` = ausente en el JSON
  (`@JsonInclude(NON_NULL)`, como `CartItemResponse`). Páginas `{content, page{size, number, totalElements, totalPages}}`.
- **Tipos de problema** (`urn:mangateca:problem:`, R9): `review-product-unavailable` (409),
  `review-product-not-received` (409), `review-already-exists` (409), `review-status-conflict` (409);
  `ReviewNotFoundException` → 404 `about:blank` con detalle «Recurso no encontrado.». Validación: 400 con
  `errors[{field, message}]` del `GlobalExceptionHandler` existente (sin advice nuevo).
- **Orden de comprobación (R9)**: crear → validación (400) → producto `PUBLISHED` (409 no disponible,
  también si no existe) → recibido (409 not-received) → duplicado (409 already-exists). Editar → reseña
  propia (404) → no oculta (409 estado) → producto `PUBLISHED` (409 no disponible). Borrar → reseña propia
  (404), sin más condiciones.
- **Archivos que no se modifican**: `GlobalExceptionHandler`, `CatalogSecurityConfiguration`
  (`PUBLIC_CATALOG_PATHS` no cambia), firmas existentes de `ProductQueryService` (`search`, `detail`,
  `volumes`), V1–V12, semilla V1–V6, `pom.xml`, contratos de administración del catálogo. Los contratos
  públicos del catálogo solo **añaden** el campo `rating`.
- **Sin PII en logs**: no se registran comentarios, motivos ni correos; sin métricas nuevas; sin eventos
  ni registros de `audit` (R16).
- **Fuera de alcance** (spec): votos de utilidad, respuestas de la tienda, fotos, denuncias, filtro de
  lenguaje, ordenar o filtrar el catálogo por calificación, notificaciones, `GET` de una reseña
  individual, historial de moderación, límite de tasa propio.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas **una
  vez cumplidas sus dependencias**. **Nunca** en tareas que tocan `ReviewRepository`,
  `ReviewAuthorService`, `ReviewQueryService`, `ReviewMapper` o `MyReviewController` (compartidos entre
  historias).
- **[USn]**: historia de `spec.md` (US1 crear, US2 leer y resumen, US3 editar/borrar/mis reseñas,
  US4 moderar, US5 por reseñar).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (003)**» marca un archivo existente de la feature 003 (análogo para otras).
- Abreviaturas de ruta: `review/` = `src/main/java/com/mangateca/api/review/`,
  `catalog/` = `src/main/java/com/mangateca/api/catalog/`, `order/` = `src/main/java/com/mangateca/api/order/`,
  `identity/` = `src/main/java/com/mangateca/api/identity/`, `platform/` = `src/main/java/com/mangateca/api/platform/`,
  `treview/` = `src/test/java/com/mangateca/api/review/`, `tcatalog/` = `src/test/java/com/mangateca/api/catalog/`,
  `tapi/` = `src/test/java/com/mangateca/api/`. Las demás rutas son completas desde la raíz.

---

## Phase 1: Setup (migración V13 y esqueleto del módulo)

**Purpose**: tabla `reviews` con sus restricciones e índices (data-model, R13) y el módulo `review`
vacío reconocido por Modulith. Sin datos.

- [X] T001 [TEST] Crear `ReviewMigrationIT` (JDBC directo, mismo estilo que `AdminAuditMigrationIT`): (1) `flyway_schema_history` contiene la versión `13` con éxito; (2) columnas de `reviews` con tipo y nulabilidad exactos de data-model (`id UUID` PK, `product_id UUID NOT NULL`, `author_id UUID NOT NULL`, `rating SMALLINT NOT NULL`, `comment VARCHAR(2000)` nulable, `status VARCHAR(16) NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `edited_at TIMESTAMPTZ`, `hidden_reason VARCHAR(500)`, `hidden_by UUID`, `hidden_at TIMESTAMPTZ`); (3) un `INSERT` rechazado por cada `CHECK`: `rating` 0 y 6 (`CHECK (rating BETWEEN 1 AND 5)`), `comment = '   '` (`CHECK (comment IS NULL OR btrim(comment) <> '')`), `status = 'DELETED'` (`CHECK (status IN ('VISIBLE','HIDDEN'))`), `HIDDEN` sin `hidden_by` y `VISIBLE` con `hidden_reason` (`reviews_hidden_consistency_ck`), `edited_at < created_at` (`reviews_edited_after_created_ck`); (4) segunda fila con el mismo `(author_id, product_id)` → violación de `reviews_author_product_uk`; (5) existen en `pg_indexes` `reviews_product_created_idx` (`product_id, created_at DESC, id DESC`), `reviews_product_rating_visible_idx` (`product_id, rating` con `WHERE` sobre `status` `'VISIBLE'`) y `reviews_created_idx` (`created_at DESC, id DESC`); (6) `reviews` no tiene claves foráneas (`information_schema.table_constraints` sin `FOREIGN KEY`). Debe fallar hasta T002. — `tapi/persistence/ReviewMigrationIT.java` — FR-003, FR-005; data-model; R13
- [X] T002 [MIGRATION] Crear `V13__create_reviews.sql`: comentario `-- Feature 023: reseñas de compra verificada (data-model, research R13).`; `CREATE TABLE reviews` con las 11 columnas de data-model y las restricciones nombradas `reviews_rating_ck CHECK (rating BETWEEN 1 AND 5)`, `reviews_comment_ck CHECK (comment IS NULL OR btrim(comment) <> '')`, `reviews_status_ck CHECK (status IN ('VISIBLE','HIDDEN'))`, `reviews_hidden_consistency_ck CHECK ((status = 'HIDDEN' AND hidden_reason IS NOT NULL AND hidden_by IS NOT NULL AND hidden_at IS NOT NULL) OR (status = 'VISIBLE' AND hidden_reason IS NULL AND hidden_by IS NULL AND hidden_at IS NULL))`, `reviews_edited_after_created_ck CHECK (edited_at IS NULL OR edited_at >= created_at)`, `reviews_author_product_uk UNIQUE (author_id, product_id)`; y los 3 índices de R13. Sin FK. Si `FlywayMigrationIT` fija la última versión (V12), actualizarla a V13. T001, `SchemaDriftIT` y `FlywayMigrationIT` en verde. — `src/main/resources/db/migration/V13__create_reviews.sql` — R13; Constitución IV
- [X] T003 [CODE] Crear el esqueleto del módulo: `review/package-info.java` con `@NullMarked` y `@ApplicationModule(displayName = "Reviews", allowedDependencies = { "catalog", "order", "identity" })` (mismo formato que `order/package-info.java`), y `package-info.java` con `@NullMarked` en `review/domain`, `review/application`, `review/web` y `review/config`. `ModularityTests` en verde. — `review/package-info.java`, `review/{domain,application,web,config}/package-info.java` — R1; Constitución I, IV (JSpecify)

**Checkpoint**: `./mvnw verify -Dit.test='ReviewMigrationIT,FlywayMigrationIT,SchemaDriftIT'` y `ModularityTests` en verde.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: entidad `Review` con sus invariantes, contrato del resumen en `catalog`, fachadas de
lectura nuevas en `order` e `identity`, excepciones, infraestructura web del módulo y soporte de tests.
Al cerrar la fase no hay rutas nuevas; 001–022 siguen en verde.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Dominio (tests obligatorios VI.2, test-first)

- [X] T004 [P] [TEST] Crear `ReviewTests` (unitario, sin Spring), con `now = 2026-11-12T15:00:00Z`: (1) `Review.create(p, a, 4, "  Muy buena edición  ", now)` → `VISIBLE`, `rating = 4`, `comment = "Muy buena edición"`, `createdAt = now`, `editedAt`, `hiddenReason`, `hiddenBy`, `hiddenAt` nulos; (2) `comment = "   "` y `null` → `comment` nulo; (3) `rating` 0 y 6 → `IllegalArgumentException`; (4) comentario de 2000 caracteres tras recortar se acepta y de 2001 se rechaza (`IllegalArgumentException`), con espacios extra a los lados que no cuentan; (5) `edit(5, "Nuevo", now + 1 día)` → reemplaza ambos, `editedAt = now + 1 día`, `createdAt` intacto; `edit(3, null, …)` borra el comentario; (6) `hide("  Lenguaje ofensivo  ", admin, t)` → `HIDDEN` con motivo recortado, `hiddenBy = admin`, `hiddenAt = t`; motivo vacío tras recortar o de 501 caracteres → `IllegalArgumentException`; 500 se acepta; (7) `hide` sobre `HIDDEN`, `show` sobre `VISIBLE` y `edit` sobre `HIDDEN` → `ReviewTransitionException` (excepción de dominio) sin cambiar ningún campo; (8) `show()` → `VISIBLE` con motivo, administrador y fecha nulos; después `edit` se permite. Debe fallar hasta T006. — `treview/domain/ReviewTests.java` — FR-005, FR-006, FR-008, FR-019–FR-021; data-model «Transiciones»
- [X] T005 [P] [TEST] Crear `ProductRatingTests` (unitario, sin Spring): (1) `of({5:1, 4:2})` → `count = 3`, `average = 4.3` (`BigDecimal` escala 1, comparar con `isEqualByComparingTo` y `scale() == 1`), `distribution = {1:0, 2:0, 3:0, 4:2, 5:1}` (US2-1); (2) redondeo a un decimal mitad hacia arriba: `{5:1, 4:3}` (17/4 = 4.25) → `4.3`; `{5:1, 2:3}` (11/4 = 2.75) → `2.8`; `{4:1, 5:1}` → `4.5`; `{5:1, 3:2}` (11/3 = 3.666…) → `3.7`; `{5:5}` → `5.0` con escala 1; (3) `empty()` y `of({})` → `count = 0`, `average` nulo, distribución con las 5 claves en 0 (US2-3); (4) clave 0 o 6 en `of` → `IllegalArgumentException`; (5) el constructor canónico rechaza conteo negativo, `count` distinto de la suma, o claves distintas de 1..5 (`IllegalArgumentException`); (6) `distribution()` es inmutable. Debe fallar hasta T007. — `tcatalog/ProductRatingTests.java` — FR-014, FR-015; SC-003; R3
- [X] T006 [CODE] Crear `ReviewStatus` (`VISIBLE`, `HIDDEN`), `ReviewTransitionException extends RuntimeException` (mismo estilo que `order/domain/OrderTransitionException`; sin estado HTTP: la capa de aplicación la traduce a `ReviewStatusConflictException`) y la entidad `Review` (`@Entity @Table(name = "reviews")`, `@Getter`, constructor protegido sin argumentos, sin `@Data`, `implements Persistable<UUID>` como `Order`), columnas de data-model con `rating` `short`/`int` mapeado a `SMALLINT` (lo que exija `SchemaDriftIT`), `status` `@Enumerated(STRING)`. Fábrica `static Review create(UUID productId, UUID authorId, int rating, @Nullable String comment, Instant now)` y métodos `edit(int rating, @Nullable String comment, Instant now)`, `hide(String reason, UUID adminId, Instant now)`, `show()` con las precondiciones y efectos de la tabla «Transiciones» de data-model: `rating` en 1..5; `comment` recortado, vacío → `null`, ≤ 2000 caracteres; `reason` recortado de 1..500; violación de estado → `ReviewTransitionException`, lanzada **antes** de modificar cualquier campo. T004 en verde. — `review/domain/ReviewStatus.java`, `review/domain/ReviewTransitionException.java`, `review/domain/Review.java` — FR-005, FR-006, FR-008, FR-019–FR-021; Constitución II
- [X] T007 [P] [CODE] Crear en la raíz de `catalog` el record público `ProductRating(long count, @Nullable BigDecimal average, Map<Integer, Long> distribution)` con las invariantes del constructor compacto y las fábricas `of(Map<Integer, Long> countsByStars)` y `empty()` de data-model/R3 (`average = sum(stars × n) / count` con `setScale(1, RoundingMode.HALF_UP)`, `null` si `count = 0`; `distribution` copiada con `Map.copyOf` y las claves 1..5), y la interfaz pública `ProductRatings` con `Map<UUID, ProductRating> findByProductIds(Collection<UUID> productIds)` (Javadoc: «solo reseñas visibles; un producto sin reseñas visibles no aparece en el mapa»). T005 en verde. — `catalog/ProductRating.java`, `catalog/ProductRatings.java` — FR-014, FR-015; R2, R3

### Repositorio, fachadas de otros módulos y excepciones

- [X] T008 [CODE] Crear `ReviewRepository extends JpaRepository<Review, UUID>` con los métodos comunes a varias historias: `boolean existsByAuthorIdAndProductId(UUID authorId, UUID productId)`; `@Lock(PESSIMISTIC_WRITE) @Query("select r from Review r where r.id = :id and r.authorId = :authorId") Optional<Review> findOwnForUpdate(UUID id, UUID authorId)`; `@Lock(PESSIMISTIC_WRITE) @Query("select r from Review r where r.id = :id") Optional<Review> findForUpdate(UUID id)`. Javadoc del repositorio: «Toda escritura bloquea la reseña antes (research R11)». Las consultas de cada historia se añaden en su fase. — `review/domain/ReviewRepository.java` — FR-003, FR-007; R11
- [X] T009 [P] [CODE] Crear las excepciones de R9, todas `extends ErrorResponseException` con el mismo estilo que `OrderStatusConflictException`: `ReviewNotFoundException` (404, `about:blank`, detalle «Recurso no encontrado.»), `ReviewProductUnavailableException` (409, `urn:mangateca:problem:review-product-unavailable`, «El producto no está disponible.»), `ProductNotReceivedException` (409, `…:review-product-not-received`, «No has recibido este producto.»), `ReviewAlreadyExistsException` (409, `…:review-already-exists`, «Ya reseñaste este producto.»), `ReviewStatusConflictException` (409, `…:review-status-conflict`, «La reseña no admite este cambio en su estado actual.»). Los servicios capturan `ReviewTransitionException` del dominio y lanzan `ReviewStatusConflictException`, como `order` hace con `OrderTransitionException` → `OrderStatusConflictException`. — `review/application/ReviewNotFoundException.java`, `ReviewProductUnavailableException.java`, `ProductNotReceivedException.java`, `ReviewAlreadyExistsException.java`, `ReviewStatusConflictException.java` — FR-002–FR-004, FR-007, FR-008, FR-021; R9
- [X] T010 [P] [CODE] **Modifica (007)** `OrderRepository`: añade (a) `@Query("select count(o) > 0 from CustomerOrder o join o.lines l where o.customerId = :customerId and o.status = com.mangateca.api.order.domain.OrderStatus.DELIVERED and l.productId = :productId") boolean existsDeliveredWithProduct(UUID customerId, UUID productId)` (ajustar nombres de atributos a la entidad real `Order`/`OrderLine`); (b) una consulta que devuelva, por producto, `max(changedAt)` de los cambios a `DELIVERED` de las órdenes `DELIVERED` del cliente, como proyección `(UUID productId, Instant lastDeliveredAt)` (JPQL si `order_status_changes` está mapeada como entidad o colección de `Order`; si no, `nativeQuery` sobre `orders`, `order_lines` y `order_status_changes`, que son tablas del propio módulo `order`). Si `OrderRepository` supera ~80 líneas con esto, crear en su lugar `order/domain/OrderPurchaseRepository` (Spring Data `Repository<Order, UUID>`, solo lectura) y anotarlo. Crear en la raíz de `order` el record público `ReceivedProduct(UUID productId, Instant lastDeliveredAt)` (con `Objects.requireNonNull`) y la fachada pública `CustomerPurchases` (`@Service`, `@Transactional(readOnly = true)`, mismo estilo que `CatalogProducts`) con `boolean hasReceived(UUID customerId, UUID productId)` y `List<ReceivedProduct> findReceivedProducts(UUID customerId)`. Los IT de `order` existentes siguen en verde. — `order/domain/OrderRepository.java`, `order/ReceivedProduct.java`, `order/CustomerPurchases.java` — FR-002, FR-023; R4
- [X] T011 [P] [CODE] **Modifica (002)** `UserRepository`: añade `@Query("select new com.mangateca.api.identity.domain.UserDisplayName(u.id, u.displayName) from User u where u.id in :ids") List<UserDisplayName> findDisplayNamesByIdIn(Collection<UUID> ids)` con el record de proyección `identity.domain.UserDisplayName(UUID id, String displayName)` (ajustar el atributo al nombre real del campo de nombre visible de `User`). Crear la fachada pública `identity.UserDisplayNames` (`@Service`, `@Transactional(readOnly = true)`) con `Map<UUID, String> findByIds(Collection<UUID> ids)` (colección vacía → mapa vacío sin consultar). — `identity/domain/UserRepository.java`, `identity/domain/UserDisplayName.java`, `identity/UserDisplayNames.java` — FR-013, FR-018; edge case «cambia su nombre visible»; R6
- [X] T012 [P] [CODE] Crear la infraestructura web del módulo, copiando la convención vigente de otro módulo (R12): `PageParams` (`page` ≥ 0 por defecto 0, `size` 1..100 por defecto 20, fuera de rango → 400 en su campo) y `PageResponse<T>(List<T> content, PageMetadata page)` con `static from(Page<T>)`, iguales a los de `order/web`; `CurrentUser` paquete-privado que obtiene el `UUID` del `sub` del `Jwt` (patrón de `identity/web/CurrentUser` y `order/web/TokenClaims`); `ReviewMapper` MapStruct (`componentModel = "spring"`, misma configuración que `OrderMapper`), vacío por ahora. — `review/web/PageParams.java`, `review/web/PageResponse.java`, `review/web/CurrentUser.java`, `review/web/ReviewMapper.java` — Constitución IV; R12

### Soporte de tests

- [X] T013 [P] [TEST] Crear el soporte de tests del módulo: `ReviewTestData` (con `JdbcClient`, como `OrderTestData`): `clear()` (`DELETE FROM reviews` y los usuarios que haya creado), `UUID customer(String displayName)` y `UUID admin(String displayName)` que insertan una fila en `users` con rol, estado y columnas obligatorias según V3/V9 y `UserRepositoryIT` y correo único (`displayName` normalizado + UUID corto), `void rename(UUID userId, String displayName)`, `UUID review(UUID productId, UUID authorId, int rating, @Nullable String comment, Instant createdAt)` (fila `VISIBLE`), `UUID hiddenReview(…, String reason, UUID adminId, Instant hiddenAt)`, `UUID editedReview(…, Instant editedAt)`, `Map<String, Object> row(UUID reviewId)` y `long count()`. `ReviewClient` (con `RestTestClient`, como `OrderClient`): `productReviews(UUID productId, String query, @Nullable String token)`, `myReviews(String query, String token)`, `create(Object body, @Nullable String token)`, `update(UUID id, Object body, String token)`, `delete(UUID id, @Nullable String token)`, `reviewableProducts(String query, String token)`, `adminList(String query, @Nullable String token)`, `changeStatus(UUID id, Object body, @Nullable String token)`. Las entregas de los tests usan `OrderTestData.order(customerId, email, DELIVERED, createdAt, paidAt, quantities, unitPrices, titles)` (`DELIVERED` en `paidAt + 2 días`) y los productos `CatalogTestData.product(…).status(…)`. — `treview/support/ReviewTestData.java`, `treview/support/ReviewClient.java` — Constitución VI; research R14

**Checkpoint**: `./mvnw verify` en verde (sin rutas nuevas; `ReviewTests`, `ProductRatingTests` y `ModularityTests` incluidos).

---

## Phase 3: User Story 1 - Calificar un producto recibido (Priority: P1) 🎯 MVP

**Goal**: un cliente con una orden `DELIVERED` de un producto `PUBLISHED` crea su única reseña, visible
de inmediato.

**Independent Test**: con un cliente que tiene una orden `DELIVERED` de P, `POST /api/v1/users/me/reviews`
devuelve 201 y la reseña existe; con otro cliente sin esa compra, 409 `review-product-not-received`.

### Tests for User Story 1 ⚠️

- [X] T014 [US1] [TEST] Crear `ReviewCreateIT`, un test por escenario: (1) US1-1: cliente con orden `DELIVERED` de P; `{productId: P, rating: 4, comment: "Muy buena edición"}` → 201 con `status: VISIBLE`, `rating: 4`, ese `comment`, `productId`, `productTitle`, `createdAt = 2026-11-12T15:00:00Z`, sin `editedAt` ni `hiddenReason`; la fila existe en `reviews`; `GET /api/v1/products/{P}/reviews` no se usa aquí (lo cubre US2), se verifica en BD; (2) US1-2: `{rating: 5}` sin `comment` → 201 sin `comment` en el JSON y `comment` nulo en BD; edge case: `comment: "   "` → igual que ausente; `"  x  "` → `"x"`; (3) US1-3: cuatro clientes cuya única orden con P está en `PENDING_PAYMENT`, `PAID`, `SHIPPED` y `CANCELLED` → 409 `review-product-not-received` cada uno, sin filas nuevas; (4) US1-4: cliente con P recibido en **dos** órdenes `DELIVERED` que ya reseñó P → 409 `review-already-exists`, una sola fila; (5) US1-5: `rating` 0 y 6 → 400 con `errors[rating]`; `comment` de 2001 caracteres tras recortar → 400 con `errors[comment]`; (6) US1-6: P recibido y luego `UNPUBLISHED` → 409 `review-product-unavailable`; también con un `productId` inexistente y uno en `DRAFT`; (7) US1-7: sin token → 401; token `ADMIN` (con una orden `DELIVERED` de P a su nombre) → 403; (8) orden de comprobación (R9): cliente que **no** recibió un producto `UNPUBLISHED` → 409 `review-product-unavailable` (no `not-received`). Debe fallar hasta T018. — `treview/ReviewCreateIT.java` — FR-001–FR-006; US1-1…US1-7

### Implementation for User Story 1

- [X] T015 [P] [US1] [CODE] Crear `CreateReviewRequest(@NotNull UUID productId, @NotNull @Min(1) @Max(5) Integer rating, @Nullable @Size(max = 2000) String comment)` que normaliza `comment` en el constructor compacto (`strip()`; vacío → `null`) antes de que Bean Validation valide el valor normalizado (R10). — `review/web/CreateReviewRequest.java` — FR-005; R10
- [X] T016 [P] [US1] [CODE] Crear el record de vista `MyReview(UUID id, UUID productId, String productTitle, int rating, @Nullable String comment, Instant createdAt, @Nullable Instant editedAt, ReviewStatus status, @Nullable String hiddenReason)` y `MyReviewResponse` con los mismos campos y `@JsonInclude(NON_NULL)`. — `review/application/MyReview.java`, `review/web/MyReviewResponse.java` — FR-010; data-model «Vistas de lectura»
- [X] T017 [US1] [CODE] Crear `ReviewAuthorService` (`@Service`, `@Transactional`, `@PreAuthorize("hasRole('CUSTOMER')")` de clase; inyecta `ReviewRepository`, `CatalogProducts`, `CustomerPurchases`, `Clock`) con `MyReview create(UUID authorId, UUID productId, int rating, @Nullable String comment)`: producto vía `CatalogProducts.findAllById(Set.of(productId))`, ausente o no `PUBLISHED` → `ReviewProductUnavailableException`; `!customerPurchases.hasReceived(authorId, productId)` → `ProductNotReceivedException`; `existsByAuthorIdAndProductId` → `ReviewAlreadyExistsException`; `Review.create(…, clock.instant())` y `saveAndFlush`; una `DataIntegrityViolationException` cuya causa nombra `reviews_author_product_uk` → `ReviewAlreadyExistsException` (cualquier otra se relanza) (R11). Devuelve `MyReview` con el título del producto. — `review/application/ReviewAuthorService.java` — FR-001–FR-006; R9, R11
- [X] T018 [US1] [CODE] Añadir a `ReviewMapper` `MyReviewResponse toResponse(MyReview review)` y crear `MyReviewController` (`@RestController @RequestMapping("/api/v1/users/me")`, `@Tag(name = "My Reviews")`, `@SecurityRequirement` como `AdminOrderController`) con `POST /reviews` (`operationId = "createReview"`, `@Valid @RequestBody CreateReviewRequest`, 201 con el cuerpo `MyReviewResponse`, `@ApiResponse` 400/401/403/409 con `ProblemDetail`), autor desde `CurrentUser`. T014 en verde. — `review/web/ReviewMapper.java`, `review/web/MyReviewController.java` — FR-001, FR-006; contrato `createReview`

**Checkpoint**: `./mvnw verify -Dit.test=ReviewCreateIT` en verde; US1 funcional sola.

---

## Phase 4: User Story 2 - Ver las reseñas y la calificación de un producto (Priority: P1)

**Goal**: cualquier visitante lee las reseñas visibles de un producto publicado y el catálogo muestra
el resumen de calificaciones en el detalle (con distribución) y en el listado.

**Independent Test**: con un producto con reseñas visibles 5, 4, 4 y una oculta de 1 (insertadas con
`ReviewTestData`), `GET /api/v1/products/{id}` trae `rating {average: 4.3, count: 3, distribution}` y
`GET /api/v1/products/{id}/reviews` solo las 3 visibles.

### Tests for User Story 2 ⚠️

- [X] T019 [US2] [TEST] Crear `ProductReviewsIT`, un test por escenario, siempre **sin token** salvo donde se indica: (1) US2-1: P `PUBLISHED` con visibles 5, 4, 4 y oculta 1 → `GET /api/v1/products/{P}` trae `rating.average = 4.3`, `rating.count = 3` y `rating.distribution = [{stars:5,count:1},{stars:4,count:2},{stars:3,count:0},{stars:2,count:0},{stars:1,count:0}]` (5 elementos, de 5 a 1); (2) US2-2: `GET /api/v1/products?size=100` → el elemento de P trae `rating {average: 4.3, count: 3}` sin `distribution`, y `GET /api/v1/series/{id}/volumes` (P como volumen de una serie) trae el mismo `rating`; (3) US2-3: Q `PUBLISHED` sin reseñas visibles (solo una oculta) → detalle con `count: 0`, sin `average` y distribución en 0; listado con `count: 0` sin `average`; (4) US2-4: `GET /api/v1/products/{P}/reviews` → solo las 3 visibles, de la más reciente a la más antigua, cada una con `id`, `rating`, `comment`, `authorDisplayName` (nombre visible actual), `createdAt`, `editedAt` solo en la editada, `verifiedPurchase: true`; el cuerpo crudo no contiene `authorId`, el UUID del autor ni su correo (SC-006); `page.totalElements = 3`; paginación `size=2` → 2 y luego 1; (5) US2-5: `sort=rating,desc` → 5, 4, 4 con las dos de 4 de la más reciente a la más antigua; `sort=rating,asc` → 4, 4, 5 con el mismo desempate; (6) US2-6: producto en `DRAFT`, en `UNPUBLISHED` y un UUID inexistente → 404; (7) edge case: el autor cambia su nombre visible (`ReviewTestData.rename`) → la lista muestra el nombre nuevo; (8) edge case: P pasa a `UNPUBLISHED` y luego a `PUBLISHED` → sus reseñas y su resumen reaparecen iguales; (9) FR-011: la misma lista con token `CUSTOMER` y con token `ADMIN` → 200 con el mismo contenido. Debe fallar hasta T026. — `treview/ProductReviewsIT.java` — FR-011–FR-016, FR-024; US2-1…US2-6; SC-003, SC-004, SC-006

### Implementation for User Story 2

- [X] T020 [US2] [CODE] **Modifica (023)** `ReviewRepository`: añade (a) `Page<Review> findByProductIdAndStatus(UUID productId, ReviewStatus status, Pageable pageable)` (el servicio pasa el `Sort` resuelto); (b) el record de proyección `RatingCountRow(UUID productId, int rating, long count)` y `@Query("select new com.mangateca.api.review.domain.RatingCountRow(r.productId, r.rating, count(r)) from Review r where r.status = com.mangateca.api.review.domain.ReviewStatus.VISIBLE and r.productId in :productIds group by r.productId, r.rating") List<RatingCountRow> countVisibleByProductIdIn(Collection<UUID> productIds)` (debe usar `reviews_product_rating_visible_idx`). — `review/domain/ReviewRepository.java`, `review/domain/RatingCountRow.java` — FR-011, FR-012, FR-014–FR-016; R13
- [X] T021 [US2] [CODE] Crear `ReviewProductRatings implements catalog.ProductRatings` (`@Service`, `@Transactional(readOnly = true)`): colección vacía → mapa vacío sin consultar; una única llamada a `countVisibleByProductIdIn`; agrupa por producto y construye `ProductRating.of(countsByStars)`. — `review/application/ReviewProductRatings.java` — FR-014, FR-015, FR-016, FR-024; R2
- [X] T022 [US2] [CODE] Crear el record `PublicReview(UUID id, int rating, @Nullable String comment, String authorDisplayName, Instant createdAt, @Nullable Instant editedAt, boolean verifiedPurchase)` (siempre `true`, sin `authorId`) y `ReviewQueryService` (`@Service`, `@Transactional(readOnly = true)`, **sin** `@PreAuthorize` de clase; inyecta `ReviewRepository`, `CatalogProducts`, `UserDisplayNames`) con `Page<PublicReview> productReviews(UUID productId, Pageable pageable)`: producto ausente o no `PUBLISHED` (vía `CatalogProducts.findAllById`) → `ReviewNotFoundException`; página de `VISIBLE` con el orden recibido + desempate `createdAt DESC, id DESC`; nombres con **una** llamada a `UserDisplayNames.findByIds` sobre los autores de la página; un autor sin nombre → `IllegalStateException` (violación de invariante, R6). — `review/application/PublicReview.java`, `review/application/ReviewQueryService.java` — FR-011–FR-013, FR-016; R6, R12
- [X] T023 [P] [US2] [CODE] Crear `ProductReviewSearchRequest` (`page`, `size` como `PageParams`; `sort` con `@Pattern` de lista blanca `createdAt,desc|rating,desc|rating,asc`, por defecto `createdAt,desc`; `toPageable()` que traduce a `Sort` con desempate `createdAt DESC, id DESC`, mismo patrón que `ProductSearchRequest`), `PublicReviewResponse` (`@JsonInclude(NON_NULL)`) y `ProductReviewController` (`@RestController @RequestMapping("/api/v1/products/{productId}/reviews")`, `@Tag(name = "Reviews")`, `@SecurityRequirements` vacío como `ProductController`, `operationId = "listProductReviews"`, `@ApiResponse` 200/400/404). Añadir a `ReviewMapper` `PublicReviewResponse toResponse(PublicReview)` (en serie con T018 si se trabaja en paralelo). — `review/web/ProductReviewSearchRequest.java`, `review/web/PublicReviewResponse.java`, `review/web/ProductReviewController.java`, `review/web/ReviewMapper.java` — FR-011–FR-013; contrato `listProductReviews`
- [X] T024 [P] [US2] [CODE] Crear `ReviewSecurityConfiguration` (`@Configuration(proxyBeanMethods = false)`, bean `@Order(4) SecurityFilterChain reviewSecurityFilterChain`), mismo patrón que `CatalogSecurityConfiguration` e `InventorySecurityConfiguration`: `securityMatcher` solo para `GET`, `HEAD`, `OPTIONS` en `/api/v1/products/*/reviews`, `permitAll`, CSRF deshabilitado, `STATELESS`, `cors(withDefaults())`. **Modifica (020)** `SecurityConfiguration`: solo el Javadoc del `Customizer<HttpSecurity>` para enumerar la cadena nueva («seis cadenas»). — `review/config/ReviewSecurityConfiguration.java`, `platform/security/SecurityConfiguration.java` — FR-011; R8; Constitución V
- [X] T025 [US2] [CODE] **Modifica (003)** respuestas del catálogo (cambio **aditivo**): crear `RatingOverviewResponse(@Nullable BigDecimal average, long count)` y `RatingSummaryResponse(@Nullable BigDecimal average, long count, List<StarCount> distribution)` con el record anidado `RatingSummaryResponse.StarCount(int stars, long count)` (5 elementos de 5 a 1), ambos con `@JsonInclude(NON_NULL)` para omitir `average`; añadir el componente `RatingOverviewResponse rating` al final de `ProductSummaryResponse` y `RatingSummaryResponse rating` al final de `ProductDetailResponse`; en `CatalogMapper`, cambiar `toSummary(Product)` y `toDetail(Product)` por `toSummary(Product product, ProductRating rating)` y `toDetail(Product product, ProductRating rating)` (más los `default` de conversión `ProductRating → RatingOverviewResponse/RatingSummaryResponse`); `toAdminSummary`/`toAdminDetail` no cambian. — `catalog/web/RatingOverviewResponse.java`, `catalog/web/RatingSummaryResponse.java`, `catalog/web/ProductSummaryResponse.java`, `catalog/web/ProductDetailResponse.java`, `catalog/web/CatalogMapper.java` — FR-014, FR-015; data-model «Cambios en respuestas existentes»
- [X] T026 [US2] [CODE] **Modifica (003/004)** `ProductQueryService`: inyecta `ProductRatings` y añade `Map<UUID, ProductRating> ratingsOf(Collection<UUID> productIds)` que delega en el puerto (sin cambiar `search`, `detail` ni `volumes`). **Modifica (003)** `ProductController` (`list`: una llamada a `ratingsOf` con los IDs de la página y `mapper.toSummary(p, ratings.getOrDefault(p.getId(), ProductRating.empty()))`; `get`: `ratingsOf(Set.of(id))` y `toDetail`) y `SeriesController.volumes` (igual que `list`). T019 en verde. — `catalog/application/ProductQueryService.java`, `catalog/web/ProductController.java`, `catalog/web/SeriesController.java` — FR-014, FR-015, FR-024; R2
- [X] T027 [US2] [TEST] **Modifica (003)** `ProductControllerTests` y `SeriesControllerTests`: simular `productService.ratingsOf(any())` (mapa vacío por defecto y un `ProductRating` concreto en un caso) y comprobar `rating` en el JSON del listado, detalle y volúmenes. Buscar en `tcatalog/` y `tapi/platform/seed/` las aserciones que comparan el JSON **completo** de lista o detalle público (`json().isEqualTo`, `isStrictlyEqualTo` o equivalentes) y añadir el campo `rating` esperado; ninguna otra aserción cambia. **Modifica (003)** `ProductQueryServiceIT` (`@DataJpaTest` que importa solo `ProductQueryService`): añadir `@MockitoBean ProductRatings` para que el contexto arranque con la dependencia nueva de T026; `EXPECTED_STATEMENTS_PER_SEARCH = 3` no cambia (`search` no consulta reseñas). Revisar los demás tests de `tcatalog/` que construyan `ProductQueryService` en un contexto parcial y aplicar lo mismo. `CatalogSecurityIT`, `AdminPublicVisibilityIT` y `ProductQueryServiceIT` en verde. — `tcatalog/web/ProductControllerTests.java`, `tcatalog/web/SeriesControllerTests.java`, `tcatalog/application/ProductQueryServiceIT.java` (y los que aparezcan) — FR-014, FR-015; plan «Archivos existentes que se modifican»

**Checkpoint**: `./mvnw verify -Dit.test='ProductReviewsIT,ReviewCreateIT,CatalogSecurityIT'` y los tests de `catalog/web` en verde; US1 y US2 funcionan juntas e independientes.

---

## Phase 5: User Story 3 - Editar o borrar mi reseña (Priority: P2)

**Goal**: el autor edita su reseña visible, borra la suya en cualquier estado y lista todas las suyas.

**Independent Test**: editar una reseña propia de 3 a 5 estrellas cambia el promedio del detalle del
producto; borrarla la quita del resumen y permite crear otra.

### Tests for User Story 3 ⚠️

- [X] T028 [US3] [TEST] Crear `MyReviewsIT`, un test por escenario: (1) US3-1: reseña visible propia de 3 creada el `2026-11-10`; reloj en `2026-11-12T15:00:00Z`; `PUT {rating: 5, comment: "Mejor de lo que esperaba"}` → 200 con `rating: 5`, ese comentario, `editedAt = 2026-11-12T15:00:00Z`, `createdAt` sin cambios; `GET /api/v1/products/{P}` refleja el nuevo promedio (FR-024); `PUT {rating: 4}` sin comentario borra el comentario; (2) US3-2: `DELETE` → 204; la fila no existe; el resumen de P baja; un nuevo `POST` del mismo cliente para P → 201 (FR-009); (3) US3-3: reseña de otro cliente → `PUT` y `DELETE` → 404 con detalle «Recurso no encontrado.», sin cambios en BD; mismo 404 para un UUID inexistente; (4) US3-4: reseña propia `HIDDEN` → `PUT` → 409 `review-status-conflict` sin cambios; `DELETE` → 204; edge case: un `POST` posterior crea una reseña `VISIBLE`; (5) US3-5: reseña propia de un producto `UNPUBLISHED` → `PUT` → 409 `review-product-unavailable`; `DELETE` → 204; (6) US3-6: cliente con 3 reseñas (una `HIDDEN` con motivo) en fechas distintas y reseñas de otro cliente → `GET /api/v1/users/me/reviews` devuelve solo las suyas, de la más reciente a la más antigua, con `productId`, `productTitle`, `rating`, `comment`, `createdAt`, `editedAt` si lo hay, `status`, y `hiddenReason` solo en la oculta (sin `hiddenBy` ni `hiddenAt`); `size=2` pagina; (7) FR-001/FR-010: token `ADMIN` en `GET`, `PUT` y `DELETE` → 403; sin token → 401. Debe fallar hasta T033. — `treview/MyReviewsIT.java` — FR-007–FR-010, FR-024; US3-1…US3-6

### Implementation for User Story 3

- [X] T029 [P] [US3] [CODE] Crear `UpdateReviewRequest(@NotNull @Min(1) @Max(5) Integer rating, @Nullable @Size(max = 2000) String comment)` con la misma normalización que `CreateReviewRequest` (R10). — `review/web/UpdateReviewRequest.java` — FR-005, FR-008; R10
- [X] T030 [US3] [CODE] **Modifica (023)** `ReviewRepository`: añade `Page<Review> findByAuthorId(UUID authorId, Pageable pageable)` (el servicio pasa `Sort.by(DESC, "createdAt", "id")`). — `review/domain/ReviewRepository.java` — FR-010; R12
- [X] T031 [US3] [CODE] **Modifica (023)** `ReviewAuthorService`: añade `MyReview edit(UUID authorId, UUID reviewId, int rating, @Nullable String comment)` con este orden exacto (R9): (1) `findOwnForUpdate` o `ReviewNotFoundException`; (2) `review.getStatus() == HIDDEN` → `ReviewStatusConflictException`; (3) producto ausente o no `PUBLISHED` (vía `CatalogProducts.findAllById`) → `ReviewProductUnavailableException`; (4) `review.edit(rating, comment, clock.instant())`, traduciendo una `ReviewTransitionException` a `ReviewStatusConflictException` por defensa. Ninguna comprobación ocurre después de mutar la entidad y `void delete(UUID authorId, UUID reviewId)` (`findOwnForUpdate` o 404; `delete`). — `review/application/ReviewAuthorService.java` — FR-007–FR-009; R9, R11
- [X] T032 [US3] [CODE] **Modifica (023)** `ReviewQueryService`: añade `@PreAuthorize("hasRole('CUSTOMER')") Page<MyReview> myReviews(UUID authorId, Pageable pageable)` con los títulos de los productos de la página resueltos con **una** llamada a `CatalogProducts.findAllById` (productos en cualquier estado). — `review/application/ReviewQueryService.java` — FR-010; Constitución IV (sin N+1)
- [X] T033 [US3] [CODE] **Modifica (023)** `MyReviewController`: añade `GET /reviews` (`operationId = "listMyReviews"`, `@Valid PageParams`), `PUT /reviews/{reviewId}` (`operationId = "updateMyReview"`, `@Valid @RequestBody UpdateReviewRequest`, 200) y `DELETE /reviews/{reviewId}` (`operationId = "deleteMyReview"`, 204), con sus `@ApiResponse` del contrato. T028 en verde. — `review/web/MyReviewController.java` — FR-007–FR-010; contrato `listMyReviews`, `updateMyReview`, `deleteMyReview`

**Checkpoint**: `./mvnw verify -Dit.test='MyReviewsIT,ReviewCreateIT,ProductReviewsIT'` en verde.

---

## Phase 6: User Story 4 - Moderar reseñas (Priority: P2)

**Goal**: el administrador lista todas las reseñas con filtros, oculta una con motivo y la vuelve a mostrar.

**Independent Test**: ocultar una reseña visible con motivo la quita de la lista pública y del resumen;
mostrarla la devuelve.

### Tests for User Story 4 ⚠️

- [X] T034 [US4] [TEST] Crear `ReviewModerationIT`, un test por escenario: (1) US4-1: reseña visible de P; `PUT /api/v1/admin/reviews/{id}/status {status: HIDDEN, reason: "  Lenguaje ofensivo  "}` con token `ADMIN` → 200 `AdminReviewResponse` con `status: HIDDEN`, `hiddenReason: "Lenguaje ofensivo"`, `hiddenBy` = ID del administrador, `hiddenAt = 2026-11-12T15:00:00Z`; deja de aparecer en `GET /api/v1/products/{P}/reviews` y en `rating` del detalle y del listado (SC-004); el contenido (`rating`, `comment`, `createdAt`, `editedAt`) no cambia (FR-022); (2) US4-2: `{status: VISIBLE}` → 200 sin `hiddenReason`, `hiddenBy` ni `hiddenAt`; reaparece en la lista pública y en el resumen; `GET /api/v1/users/me/reviews` del autor ya no trae `hiddenReason`; (3) US4-3: ocultar una oculta y mostrar una visible → 409 `review-status-conflict`, la fila idéntica antes y después; (4) US4-4: `reason` ausente, `"   "` y de 501 caracteres con `HIDDEN` → 400 `errors[reason]`; `{status: VISIBLE, reason: "x"}` → 400 `errors[reason]`; (5) US4-5: reseñas de 3 productos (uno `UNPUBLISHED` y uno `DRAFT`), calificaciones y estados variados → `GET /api/v1/admin/reviews` sin filtros devuelve todas, de la más reciente a la más antigua, cada una con `productId`, `productTitle`, `authorId`, `authorDisplayName`, y datos de ocultación solo en las ocultas; `productId=…`, `status=HIDDEN`, `rating=4` y su combinación (`productId` + `status` + `rating`) devuelven exactamente las que cumplen todos; `size=2` pagina; (6) US4-6: token `CUSTOMER` en `GET /admin/reviews` y en `PUT …/status` → 403; sin token → 401; (7) reseña inexistente en `PUT …/status` → 404; (8) edge case: autor bloqueado (feature 010, estado de cuenta en `users`) → su reseña visible sigue en la lista pública y el administrador la oculta. Debe fallar hasta T038. — `treview/ReviewModerationIT.java` — FR-016–FR-022, FR-024; US4-1…US4-6; SC-004

### Implementation for User Story 4

- [X] T035 [P] [US4] [CODE] Crear `ReviewStatusRequest(@NotNull ReviewStatus status, @Nullable String reason)` que normaliza `reason` en el constructor compacto (`strip()`; vacío → `null`), anotado con la restricción de clase `@ValidStatusChange` y su validador `ValidStatusChangeValidator`: con `HIDDEN`, `reason` obligatorio de 1..500 caracteres; con `VISIBLE`, `reason` MUST ser `null`; `status` nulo → válido para esta restricción (lo reporta `@NotNull`); el error se reporta en la propiedad `reason` con `buildConstraintViolationWithTemplate(…).addPropertyNode("reason").addConstraintViolation()` y `disableDefaultConstraintViolation()`, para que el handler existente produzca `errors[reason]`. — `review/web/ReviewStatusRequest.java`, `review/web/ValidStatusChange.java`, `review/web/ValidStatusChangeValidator.java` — FR-019, FR-020; R10
- [X] T036 [P] [US4] [CODE] Crear `ReviewSpecifications.from(@Nullable UUID productId, @Nullable ReviewStatus status, @Nullable Integer rating)` (patrón de `OrderSpecifications`; cada filtro nulo se omite; combinación AND) y `AdminReviewSearchRequest` (`productId`, `status`, `rating` con `@Min(1) @Max(5)`, `page`, `size` como `PageParams`; `toPageable()` con `createdAt DESC, id DESC`). **Modifica (023)** `ReviewRepository`: añade `JpaSpecificationExecutor<Review>` (en serie con T020/T030). — `review/domain/ReviewSpecifications.java`, `review/web/AdminReviewSearchRequest.java`, `review/domain/ReviewRepository.java` — FR-018; R12
- [X] T037 [US4] [CODE] Crear el record `ModeratedReview(UUID id, UUID productId, String productTitle, UUID authorId, String authorDisplayName, int rating, @Nullable String comment, Instant createdAt, @Nullable Instant editedAt, ReviewStatus status, @Nullable String hiddenReason, @Nullable UUID hiddenBy, @Nullable Instant hiddenAt)` y `ReviewModerationService` (`@Service`, `@Transactional`, `@PreAuthorize("hasRole('ADMIN')")` de clase; inyecta `ReviewRepository`, `CatalogProducts`, `UserDisplayNames`, `Clock`): `@Transactional(readOnly = true) Page<ModeratedReview> list(…filtros, Pageable)` con títulos y nombres por lote (una llamada a cada fachada por página, productos en cualquier estado); `ModeratedReview changeStatus(UUID adminId, UUID reviewId, ReviewStatus status, @Nullable String reason)` con `findForUpdate` o `ReviewNotFoundException`, y `review.hide(reason, adminId, clock.instant())` o `review.show()`, traduciendo `ReviewTransitionException` a `ReviewStatusConflictException`. Sin métodos de edición ni borrado (FR-022). — `review/application/ModeratedReview.java`, `review/application/ReviewModerationService.java` — FR-017–FR-022; R8, R11
- [X] T038 [US4] [CODE] Crear `AdminReviewResponse` (`@JsonInclude(NON_NULL)`), añadir a `ReviewMapper` `AdminReviewResponse toResponse(ModeratedReview)`, y crear `AdminReviewController` (`@RestController @RequestMapping("/api/v1/admin/reviews")`, `@Tag(name = "Admin Reviews")`, `@SecurityRequirement` como `AdminOrderController`) con `GET` (`operationId = "adminListReviews"`, `@Valid @ModelAttribute AdminReviewSearchRequest`) y `PUT /{reviewId}/status` (`operationId = "adminChangeReviewStatus"`, `@Valid @RequestBody ReviewStatusRequest`, 200), administrador desde `CurrentUser`, `@ApiResponse` del contrato. T034 en verde. — `review/web/AdminReviewResponse.java`, `review/web/ReviewMapper.java`, `review/web/AdminReviewController.java` — FR-017–FR-021; contrato `adminListReviews`, `adminChangeReviewStatus`

**Checkpoint**: `./mvnw verify -Dit.test='ReviewModerationIT,MyReviewsIT,ProductReviewsIT'` en verde.

---

## Phase 7: User Story 5 - Saber qué productos puedo reseñar (Priority: P3)

**Goal**: el cliente ve los productos publicados que recibió y aún no reseñó.

**Independent Test**: un cliente que recibió A, B y C y reseñó A obtiene B y C.

### Tests for User Story 5 ⚠️

- [X] T039 [US5] [TEST] Crear `ReviewableProductsIT`, un test por escenario: (1) US5-1: cliente con A, B y C recibidos (C entregado el día más reciente, luego B; A reseñado) → `GET /api/v1/users/me/reviewable-products` devuelve `[C, B]` con `productId`, `title`, `coverUrl` y `lastDeliveredAt` = instante del cambio a `DELIVERED` más reciente de ese producto; B recibido en **dos** órdenes → una sola entrada con la entrega más reciente; `size=1` → C en la página 0 y B en la página 1, `totalElements = 2`; (2) US5-2: B `UNPUBLISHED` → no aparece y `totalElements = 1`; (3) US5-3: D solo en órdenes `PAID` y `SHIPPED` → no aparece; (4) productos recibidos por **otro** cliente no aparecen; (5) tras `POST` de una reseña de C → C deja de aparecer; tras `DELETE` → vuelve (FR-024); (6) token `ADMIN` → 403; sin token → 401. Debe fallar hasta T041. — `treview/ReviewableProductsIT.java` — FR-023, FR-024; US5-1…US5-3

### Implementation for User Story 5

- [X] T040 [US5] [CODE] **Modifica (023)** `ReviewRepository`: añade `@Query("select r.productId from Review r where r.authorId = :authorId") Set<UUID> findProductIdsByAuthorId(UUID authorId)`. Crear el record `ReviewableProduct(UUID productId, String title, String coverUrl, Instant lastDeliveredAt)`. **Modifica (023)** `ReviewQueryService`: añade `@PreAuthorize("hasRole('CUSTOMER')") Page<ReviewableProduct> reviewableProducts(UUID customerId, Pageable pageable)` según R5: `CustomerPurchases.findReceivedProducts` − `findProductIdsByAuthorId` → **una** llamada a `CatalogProducts.findSaleInfoById` → solo `PUBLISHED` → orden `lastDeliveredAt DESC, productId ASC` → `new PageImpl<>(subList, pageable, total)`. — `review/domain/ReviewRepository.java`, `review/application/ReviewableProduct.java`, `review/application/ReviewQueryService.java` — FR-023; R5
- [X] T041 [US5] [CODE] Crear `ReviewableProductResponse`, añadir a `ReviewMapper` `ReviewableProductResponse toResponse(ReviewableProduct)` y **Modifica (023)** `MyReviewController`: `GET /reviewable-products` (`operationId = "listReviewableProducts"`, `@Valid PageParams`). T039 en verde. — `review/web/ReviewableProductResponse.java`, `review/web/ReviewMapper.java`, `review/web/MyReviewController.java` — FR-023; contrato `listReviewableProducts`

**Checkpoint**: `./mvnw verify -Dit.test='ReviewableProductsIT'` y todos los IT de `review` en verde.

---

## Phase 8: Seguridad, concurrencia y rendimiento (transversal)

**Purpose**: VI.3 en las 8 operaciones, R11 con peticiones reales concurrentes y SC-005 con volumen.

- [X] T042 [P] [TEST] Crear `ReviewSecurityIT` (matriz parametrizada como `AdminReportSecurityIT`): (1) `GET /api/v1/products/{P}/reviews` → 200 sin token, 200 con `CUSTOMER` y con `ADMIN`, y 200 con token inválido (la cadena anónima ignora el token, como fija `CatalogSecurityIT` para el catálogo); `POST`, `PUT` y `DELETE` sobre `/api/v1/products/{P}/reviews` sin token → 401 (la cadena anónima solo abre `GET/HEAD/OPTIONS`); (2) `GET|POST /users/me/reviews`, `PUT|DELETE /users/me/reviews/{id}`, `GET /users/me/reviewable-products` → 401 sin token, 401 con token inválido, 403 con `ADMIN`, 2xx/4xx de negocio con `CUSTOMER`; (3) `GET /admin/reviews`, `PUT /admin/reviews/{id}/status` → 401 sin token, 401 con token inválido, 403 con `CUSTOMER`, 200 con `ADMIN`; (4) IDOR (FR-007): reseña de A editada y borrada con el token de B → 404 y la fila intacta; un `authorId` en el cuerpo del `POST` se ignora (la reseña queda a nombre del `sub`); (5) SC-006: ninguna respuesta de `GET /products/{P}/reviews` contiene el correo ni el UUID de ningún autor. — `treview/ReviewSecurityIT.java` — FR-001, FR-007, FR-011, FR-013, FR-017; SC-006; Constitución V, VI.3
- [X] T043 [P] [TEST] Crear `ReviewConcurrencyIT` (patrón de `OrderConcurrencyIT`/`AdminOrderConcurrencyIT`: `ExecutorService` + `CountDownLatch` con peticiones HTTP reales): (1) edge case/FR-003: 8 `POST` simultáneos del mismo cliente para el mismo producto → exactamente un 201 y siete 409 `review-already-exists` (ningún 500), una sola fila; (2) R11: `PUT` del autor y `PUT …/status {HIDDEN}` del administrador simultáneos, repetido 20 veces → al final la reseña está siempre `HIDDEN` con datos de ocultación coherentes (el oculto prevalece: o la edición se aplicó antes y la ocultación después, o la edición recibió 409); nunca `VISIBLE` con `hidden_*` nulos tras un 200 del administrador; (3) `DELETE` del autor y `PUT …/status` simultáneos → sin 500; la fila o no existe (y la otra petición devolvió 404) o refleja la ocultación. — `treview/ReviewConcurrencyIT.java` — FR-003, FR-008, FR-021; edge cases «simultáneas» y «el estado oculto prevalece»; R11
- [X] T044 [P] [TEST] Crear `ReviewPerformanceIT` (mismo patrón que `AdminReportPerformanceIT`: inserción masiva por SQL con `generate_series`, calentamiento y `Duration` por consulta con mensaje en el `as`): 10.000 productos `PUBLISHED` (columnas según `CatalogTestData`/V2) y 100.000 reseñas repartidas (un producto «caliente» con 5.000, el resto distribuido; 10 % `HIDDEN` con datos de ocultación coherentes) y los usuarios autores necesarios; medir por HTTP sin token: `GET /api/v1/products?size=100` (listado con calificaciones), `GET /api/v1/products/{caliente}` (detalle) y `GET /api/v1/products/{caliente}/reviews` con los 3 `sort` y una página profunda (`page=40, size=100`) → cada una < 1 s. Comprobar con `EXPLAIN` que la consulta agregada usa `reviews_product_rating_visible_idx` y la lista por defecto `reviews_product_created_idx`. Limpia sus datos en `@AfterAll`. — `treview/ReviewPerformanceIT.java` — SC-005; R13

**Checkpoint**: `./mvnw verify -Dit.test='ReviewSecurityIT,ReviewConcurrencyIT,ReviewPerformanceIT'` en verde.

---

## Phase 9: Datos semilla (CLAUDE.md, desde 011)

**Purpose**: versión semilla `V7__reviews.sql` con los escenarios de FR-025 (plan «Escenarios
semilla», R15), su documentación y su verificación contra un cálculo SQL independiente (SC-003).

- [X] T045 [SEED] Crear `V7__reviews.sql` (leer antes `docs/seed-data.md`, `db/seed/V1__seed_support.sql`, `V4__orders_and_inventory.sql` y `V6__admin_audit.sql` para reutilizar clientes, productos, órdenes, el patrón de IDs y la definición vigente de `seed.assert_invariants()`). IDs de reseñas `5eed0000-0011-4000-8000-NNNNNNNNNNNN`. Añadir las órdenes `DELIVERED` que falten (líneas, historial `PENDING_PAYMENT → PAID → SHIPPED → DELIVERED` e intento `APPROVED`, siguiendo `V4`) para que **P** tenga al menos 4 clientes distintos que lo recibieron. Escenarios: (a) P con ≥ 3 reseñas `VISIBLE` de clientes distintos con al menos 3 calificaciones distintas (p. ej. 5, 4, 2); (b) una de ellas con `edited_at` posterior a `created_at`; (c) una reseña de P `HIDDEN` por `admin@mangateca.com` con motivo, `hidden_at` posterior a `created_at`; (d) **Q** `PUBLISHED` sin ninguna reseña; (e) un cliente con una orden `DELIVERED` de **R** y sin reseña de R; (f) un cliente con una orden `PAID` o `SHIPPED` de **S** y ninguna `DELIVERED` de S. `created_at` relativos a la carga como el resto de la semilla. Reemplazar `seed.assert_invariants()` (`CREATE OR REPLACE`) conservando todas las comprobaciones previas y añadiendo: todo autor de reseña es `CUSTOMER` con una orden `DELIVERED` propia que contiene el producto; campos de ocultación coherentes con `status` y `hidden_by` es `ADMIN`; `rating` en 1..5; unicidad autor-producto. — `src/main/resources/db/seed/V7__reviews.sql` — FR-025; plan «Escenarios semilla»; R15
- [X] T046 [TEST] **Modifica (011)** `SeedDataIT`: (1) `shouldRecordEverySeedVersionAsApplied` incluye `V7`; (2) test nuevo `shouldHaveEveryReviewScenario`: P con ≥ 3 visibles y ≥ 3 calificaciones distintas, una editada y una oculta con motivo; Q `PUBLISHED` sin reseñas; el cliente de R lo ve en `GET /api/v1/users/me/reviewable-products` (login con la contraseña de la semilla) y el cliente de S no ve S y recibe 409 `review-product-not-received` al intentar reseñarlo (sin persistir: verificar el 409 y que `reviews` no cambia); (3) test nuevo `shouldMatchRatingSummariesWithIndependentSql` (SC-003): para P, Q y R, `rating` de `GET /api/v1/products/{id}` y del listado coincide con `count(*)`, `round(avg(rating)::numeric, 1)` y la distribución calculados por SQL directo sobre `reviews where status = 'VISIBLE'`; (4) la lista pública de P no contiene la reseña oculta. `shouldFailWithRecreateHintWhenAnInvariantIsViolated` sigue en verde con las invariantes nuevas. — `tapi/platform/seed/SeedDataIT.java` — FR-025; SC-003; CLAUDE.md
- [X] T047 [P] [DOC] **Modifica (011)** `docs/seed-data.md`: sección «Reseñas» (código de entidad `0011`) con una tabla por escenario (ID, producto P/Q/R/S con su título, cliente y su correo, estado), el resumen esperado de P (`count`, `average`, distribución), la reseña editada y la oculta con su motivo, y cómo probar cada flujo (quickstart §3). Actualizar el catálogo de códigos de entidad y la lista de versiones semilla (V7). — `docs/seed-data.md` — FR-025; CLAUDE.md

**Checkpoint**: `./mvnw verify -Dit.test=SeedDataIT` en verde (carga completa V1–V7 con la migración V13). MUST pasar antes de cada commit.

---

## Phase 10: Polish & Cross-Cutting Concerns

- [X] T048 [DOC] Contrastar `/v3/api-docs` con [contracts/reviews.yaml](contracts/reviews.yaml): 8 operaciones con su `operationId`, tag, parámetros (`page`, `size` con `maximum 100`, `sort` con su enum, filtros `productId`, `status`, `rating`), códigos de estado, `required` de los esquemas de respuesta y el campo `rating` añadido a `ProductSummaryResponse`/`ProductDetailResponse` (`average` opcional, `distribution` de 5 elementos); corregir anotaciones springdoc (no el contrato) ante discrepancias, salvo error real del contrato, que se corrige y se anota en «Notas de implementación». — `review/web/*.java`, `catalog/web/*.java`, `specs/023-reviews-ratings/contracts/reviews.yaml` — Constitución DoD (OpenAPI)
- [X] T049 [DOC] Ejecutar [quickstart.md](quickstart.md) §1 (`./mvnw verify` sin advertencias, carga completa de la semilla incluida), §3 escenarios 1–19 sobre la semilla y §4; marcar tareas completadas y anotar desviaciones en «Notas de implementación». — `specs/023-reviews-ratings/tasks.md` — SC-001–SC-006; CLAUDE.md (semilla antes del commit)

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 Setup V13 + módulo (T001–T003)
   └─▶ Phase 2 Foundational (T004–T013)
          ├─▶ Phase 3 US1 crear (T014–T018)                     🎯 MVP
          ├─▶ Phase 4 US2 leer + resumen del catálogo (T019–T027) 🎯 MVP
          ├─▶ Phase 5 US3 editar/borrar/mis reseñas (T028–T033)
          ├─▶ Phase 6 US4 moderar (T034–T038)
          └─▶ Phase 7 US5 por reseñar (T039–T041)
                 (US1–US5 independientes en comportamiento: los IT insertan reseñas con ReviewTestData)
                        └─▶ Phase 8 Seguridad, concurrencia, rendimiento (T042–T044)  (necesita las 8 rutas)
                               └─▶ Phase 9 Semilla (T045–T047)
                                      └─▶ Phase 10 Polish (T048–T049)
```

Archivos compartidos entre historias (aplicar en serie si se trabaja en paralelo):
`ReviewRepository` (T008, T020, T030, T036, T040), `ReviewAuthorService` (T017, T031),
`ReviewQueryService` (T022, T032, T040), `ReviewMapper` (T018, T023, T038, T041) y
`MyReviewController` (T018, T033, T041).

US3 (T033) amplía `MyReviewController`, creado en US1 (T018); si US3 se hace antes que US1, crear el
controlador allí con `@RequestMapping("/api/v1/users/me")` y añadir el `POST` después.

### Dentro de cada fase

- Setup: T001 → T002 → T003.
- Foundational: (T004, T005) → (T006, T007); T008 tras T006; T009 junto a T006; T010, T011, T012 y T013 en paralelo con T004–T009.
- US1: T014 → (T015, T016) → T017 → T018.
- US2: T019 → T020 → T021 → T022 → (T023, T024, T025) → T026 → T027.
- US3: T028 → (T029, T030) → T031 → T032 → T033.
- US4: T034 → (T035, T036) → T037 → T038.
- US5: T039 → T040 → T041.
- Transversal: T042, T043 y T044 en paralelo, tras T018, T027, T033, T038 y T041.
- Semilla: T045 → T046; T047 en paralelo con T046.
- Polish: T048 → T049.

## Parallel Opportunities (por fase)

- Foundational: T004 y T005; luego T006 y T007; T009, T010, T011, T012 y T013 en cualquier momento de la fase.
- US1: T015 y T016.
- US2: T023, T024 y T025 (el `ReviewMapper` de T023 en serie con T018).
- US3: T029 y T030.
- US4: T035 y T036.
- Transversal: T042, T043 y T044. Semilla: T046 y T047.

### Parallel Example: Foundational

```text
Tras T003:
  T004 ReviewTests                 (treview/domain/ReviewTests.java)
  T005 ProductRatingTests          (tcatalog/ProductRatingTests.java)
  T010 CustomerPurchases           (order/CustomerPurchases.java, order/ReceivedProduct.java, order/domain/OrderRepository.java)
  T011 UserDisplayNames            (identity/UserDisplayNames.java, identity/domain/UserRepository.java)
  T012 web del módulo              (review/web/PageParams.java, PageResponse.java, CurrentUser.java, ReviewMapper.java)
  T013 ReviewTestData/ReviewClient (treview/support/…)
después:
  T006 Review + ReviewStatus       (review/domain/…)
  T007 ProductRating + puerto      (catalog/ProductRating.java, catalog/ProductRatings.java)
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T017 (`@PreAuthorize` CUSTOMER), T018 | T014 (7), T042 (2) |
| FR-002 | T010, T017 | T014 (1)(3), T046 |
| FR-003 | T002 (única), T008, T017 | T001 (4), T014 (4), T043 (1) |
| FR-004 | T017, T031 | T014 (6)(8), T028 (5) |
| FR-005 | T002, T006, T015, T029 | T001 (3), T004 (1)–(4), T014 (2)(5) |
| FR-006 | T006, T017 | T004 (1), T014 (1) |
| FR-007 | T008, T031 | T028 (3), T042 (4) |
| FR-008 | T006, T031 | T004 (5)(7), T028 (1)(4) |
| FR-009 | T031 | T028 (2)(4)(5) |
| FR-010 | T016, T030, T032, T033 | T028 (6) |
| FR-011 | T022, T023, T024 | T019 (4)(6)(9), T042 (1) |
| FR-012 | T020, T023 | T019 (4)(5) |
| FR-013 | T011, T022, T023 | T019 (4)(7), T042 (5) |
| FR-014 | T007, T020, T021, T025, T026 | T005, T019 (1)(3) |
| FR-015 | T007, T021, T025, T026 | T005, T019 (2)(3), T027 |
| FR-016 | T020, T021, T022 | T019 (1)(4), T034 (1) |
| FR-017 | T037 (`@PreAuthorize` ADMIN), T038 | T034 (6), T042 (3) |
| FR-018 | T036, T037, T038 | T034 (5) |
| FR-019 | T006, T035, T037 | T004 (6), T034 (1)(4) |
| FR-020 | T006, T035, T037 | T004 (8), T034 (2)(4) |
| FR-021 | T006, T037 | T004 (7), T034 (3), T043 (2) |
| FR-022 | T037 (sin métodos de edición ni borrado), T038 | T034 (1) |
| FR-023 | T010, T040, T041 | T039 |
| FR-024 | Cálculo en lectura sin caché: T021, T022, T026 | T028 (1)(2), T034 (1)(2), T039 (5) |
| FR-025 | T045, T047 | T046 |

SC-001 (publicar en menos de 1 minuto) es de experiencia de usuario: lo cubre una sola petición
`POST` (T014 (1)); no requiere tarea propia. SC-002 → T014 (3)(4), T043 (1). SC-003 → T005, T019 (1),
T046 (3). SC-004 → T034 (1). SC-005 → T001–T002, T044. SC-006 → T019 (4), T042 (5).

## Trazabilidad escenarios → tests

| Escenario | Test |
|-----------|------|
| US1-1 … US1-7 | T014 (1)–(7) |
| US2-1 … US2-6 | T019 (1)–(6) |
| US3-1 … US3-6 | T028 (1)–(6) |
| US4-1 … US4-6 | T034 (1)–(6) |
| US5-1 … US5-3 | T039 (1)–(3) |
| Edge: varias órdenes del mismo producto | T014 (4), T039 (1) |
| Edge: cambio de nombre visible | T019 (7) |
| Edge: cuenta bloqueada | T034 (8) |
| Edge: despublicar y volver a publicar | T019 (8) |
| Edge: creación simultánea | T043 (1) |
| Edge: comentario solo con espacios / recorte | T004 (2), T014 (2) |
| Edge: borrar una oculta y crear otra | T028 (4) |
| Edge: edición frente a ocultación | T004 (7), T043 (2) |

## Implementation Strategy

### MVP (Setup + Foundational + US1 + US2)

Phase 1–4: el cliente reseña lo que recibió y cualquier visitante ve las reseñas y la calificación en
el catálogo. US1 sola no entrega valor visible al comprador; US2 sola no tiene reseñas reales que mostrar
fuera de la semilla, por eso el MVP son ambas (las dos son P1).

### Entrega incremental

1. Setup + Foundational → `./mvnw verify` (001–022 en verde, sin rutas nuevas).
2. US1 + US2 → crear y leer reseñas; resumen en el catálogo (MVP).
3. US3 → editar, borrar y mis reseñas.
4. US4 → moderación (puede ir en paralelo con US3, salvo `ReviewRepository` y `ReviewMapper`).
5. US5 → productos por reseñar.
6. Seguridad, concurrencia y rendimiento → semilla → Polish.

## Notes

- Commits sugeridos (agrupados, Conventional Commits con IDs):
  1. `feat(review): add reviews table, review module and rating summary in catalog (T001–T027)`
  2. `feat(review): add review editing, moderation and reviewable products (T028–T041)`
  3. `test(review): cover reviews security, concurrency, performance and seed data (T042–T049)`
- El commit 1 incluye la migración `V13` (tabla nueva, sin datos) y el cambio aditivo de dos contratos
  públicos del catálogo (`rating`): revisarlos como parte de esa unidad.
- La verificación que carga la semilla completa (`SeedDataIT`) MUST pasar antes de cada commit (CLAUDE.md).
- Tipos añadidos al árbol del plan tras `/speckit-analyze`: `ReviewTransitionException` (T006,
  convención de `OrderTransitionException`), `UserDisplayName` (T011, proyección por lote de nombres),
  `StarCount` (T025, record anidado en `RatingSummaryResponse`), `ValidStatusChangeValidator` (T035) y
  `ReviewSpecifications` (T036, filtros combinables con el patrón de `OrderSpecifications`).

## Notas de implementación (desviaciones)

- **Semilla (T045)**: no había ningún producto recibido por 4 clientes distintos, así que `V7` añade dos órdenes
  `DELIVERED` de P (con líneas, historial, pago aprobado, movimiento de stock y entradas de auditoría `ORDER_STATUS`);
  el stock de P baja 2 unidades. P es *Harry Potter y la piedra filosofal* (producto 10), Q = 39, R = 3 y S = 22.
- **OpenAPI (T048)**: `docs/api/openapi.json` se regeneró y `OpenApiContractIT` pasó; las 8 operaciones coinciden con el
  contrato en `operationId`, tag, parámetros y códigos. Los esquemas de respuesta no declaran `required` (springdoc no
  lo emite en este proyecto), a diferencia de `contracts/reviews.yaml`. `GET /products/{productId}/reviews` se añadió
  a `ANONYMOUS` en `OpenApiContractIT`.
- **Tests existentes ajustados**: `FlywayMigrationIT` (tabla `reviews`), `ProductControllerTests` (campo `rating`),
  `ProductQueryServiceIT` (`@MockitoBean ProductRatings`).
- **Quickstart (T049)**: los escenarios del quickstart §3 están cubiertos por los IT de `review` y por `SeedDataIT`;
  no se ejecutó a mano contra una instancia local.

## Phase 11: Convergence

- [X] T050 Actualizar a «seis cadenas» las referencias que siguen diciendo «cinco» tras añadir la cadena `review`: `docs/security.md` §4, `SecurityHeaders.java` (Javadoc) y `SecurityHeadersIT.java` (Javadoc), y añadir las rutas anónimas de reseñas a la lista de rutas que el límite de peticiones cuenta por dirección en `docs/security.md` §1 per plan: Archivos existentes que se modifican (`SecurityConfiguration`, «seis cadenas») (partial)
- [X] T051 [TEST] Cubrir la cadena `review` en las pruebas transversales de seguridad: en `SecurityHeadersIT`, comprobar que `GET /api/v1/products/{id}/reviews` (200 anónimo y 404 de producto inexistente) trae las cabeceras de seguridad de la API, y que el límite de peticiones cuenta esa ruta por dirección aunque lleve token per plan: R8 (el `Customizer` global llega a la cadena `review`) y Constitution V (partial)
