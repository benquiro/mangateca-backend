---
description: "Task list for 034-store-discovery-commerce"
---

# Tasks: Descubrimiento, comercio y fidelización de la tienda

**Input**: Design documents from `/specs/034-store-discovery-commerce/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Constitución**: v9.0.0 (enmienda MAJOR aprobada el 2026-11-15 con ADR-020, T001–T002). Las once
historias pueden implementarse; las rutas anónimas de US7, US9 y US10 ya están en la lista cerrada del
principio V.

## Reglas de esta lista

- **Tests (Principio VI)**: solo los que fija el plan:
  - Unitarios sin Spring para invariantes: oferta (`ProductOffer`), precio efectivo, fusión de carritos
    (`Cart.absorb`), transiciones de devolución y de suscripción, tope de reembolso (`Order`).
  - IT con `@SpringBootTest` + `RestTestClient` + Testcontainers PostgreSQL (`@ServiceConnection`) y `Clock`
    fijo para flujos felices, seguridad y caducidad; `@DataJpaTest` para órdenes, recuentos y sugerencias.
  - Seguridad mínima: admin sin rol (403), devolución de otro cliente (404), carrito con credencial ajena
    (404), sin token en `/carts/me/merges` (401).
  - Sin tests de DTO, mappers ni getters. Sin objetivo de cobertura. Mocks solo en I/O (pasarela,
    `EmailSender`, `Clock`).
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT`, `OpenApiContractIT`, `PublicContractTests`,
  `ApiExamplesSeedIT`, `WalkthroughsIT` y `SeedDataIT` **ya existen** y MUST seguir en verde en cada
  checkpoint. Sin dependencias Maven nuevas.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y deben
  fallar (o no compilar) hasta que exista.
- **Compatibilidad 1.1.0 (FR-029, SC-007)**: todo parámetro y campo nuevo es opcional/aditivo; los tests
  existentes de catálogo, carrito y pedidos no cambian sus expectativas salvo las que pide la spec (`price`
  refleja la oferta vigente; `minPrice`/`maxPrice` y `sort=price` usan el precio efectivo).
- **Semilla (CLAUDE.md, desde la 011)**: `res/db/seed/V13__store_discovery_commerce.sql` se construye por
  historia: cada fase añade su sección (la primera que se implemente crea el archivo), amplía
  `seed.assert_invariants()` y documenta en `docs/seed-data.md` (sección «Descubrimiento y comercio (034)»).
  `./mvnw test -Dtest=SeedDataIT` MUST pasar antes de cada commit.
- **Migraciones**: versiones fijas `V28`–`V32` (data-model). Ninguna aplicada (V1–V27) se modifica. Si una
  historia se implementa fuera del orden de versiones (p. ej. US11 antes que US7), las bases locales se
  recrean con `make reset`.
- **DTO y mapeo (IV)**: toda entrada/salida HTTP nueva es un `record` mapeado con MapStruct en el mapper
  del módulo (`catalog/web/CatalogMapper.java`, `cart/web/CartMapper.java`, `order/web/OrderMapper.java`);
  los módulos nuevos crean el suyo (`newsletter/web/NewsletterMapper.java`, `contact/web/ContactMapper.java`).
- **Correos (I)**: `newsletter` y `contact` validan el formato con `@Email @Size(max = 254)` en el DTO y lo
  comprueban en su constructor de dominio; MUST NOT usar `identity.domain.Email` (tipo interno de otro módulo).
- **Sin PII en registros**: ni correos, nombres, mensajes ni credenciales en logs; métricas con dimensiones
  finitas (`EmailType`, cuota).
- **Revisión**: `spec-reviewer` al cerrar cada fase, incluida la cobertura de los escenarios semilla.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una vez
  cumplidas sus dependencias. **Nunca** en tareas que tocan archivos compartidos entre historias:
  `ProductSpecifications`, `ProductSearchRequest`, `ProductQueryService`, `CatalogCache`,
  `CatalogSecurityConfiguration`, `CatalogMapper`, `ProductSummaryResponse`, `ProductDetailResponse`, `Cart`,
  `Quota`,
  `V13__store_discovery_commerce.sql`, `docs/seed-data.md`.
- **[USn]**: historia de `spec.md`.
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (NNN)**» marca un archivo existente de la feature NNN.
- Abreviaturas de ruta: `api/` = `src/main/java/com/mangateca/api/`; `catalog/`, `cart/`, `order/`,
  `inventory/`, `review/`, `mail/`, `platform/`, `newsletter/`, `contact/` = `api/<módulo>/`; `t<módulo>/` =
  `src/test/java/com/mangateca/api/<módulo>/`; `tseed/` = `src/test/java/com/mangateca/api/platform/seed/`;
  `res/` = `src/main/resources/`.

---

## Phase 1: Setup (gobierno y documentación previa)

**Purpose**: enmienda constitucional y ADR que habilitan las rutas anónimas nuevas (R13). Completada; ya no
bloquea ninguna historia.

- [X] T001 [DOC] Enmienda MAJOR **v9.0.0** del principio V en `.specify/memory/constitution.md` (commit propio
  en la rama 034 por decisión del 2026-11-15, como v7.0.0 en la 012 y v8.0.0 en la 028; la desviación de
  Governance, que pide un PR dedicado, queda registrada en plan.md): añade a la lista cerrada de acceso anónimo
  `POST /api/v1/guest-carts`, `/api/v1/guest-carts/current/**`, `POST /api/v1/newsletter-subscriptions`,
  `POST /api/v1/newsletter-subscription-confirmations`, `POST /api/v1/newsletter-unsubscriptions` y
  `POST /api/v1/contact-messages`; declara que la credencial del carrito de invitado **no es un mecanismo de
  autenticación** (no crea `Authentication`, no concede rol, solo identifica un recurso; MUST ser opaca, de
  ≥ 256 bits, guardarse solo como hash y viajar en cabecera); exige límite por origen en todas esas rutas;
  actualiza el informe de impacto de sincronización — R13
- [X] T002 [P] [DOC] `docs/adr/ADR-020-guest-carts-and-public-forms.md`: credencial de invitado (32 bytes
  `SecureRandom`, Base64-URL, SHA-256 en BD, cabecera `Guest-Cart-Token`), fusión por `POST
  /carts/me/merges` en vez de campo en `login` (sin dependencia `identity → cart`), formularios anónimos de
  boletín y contacto, cuotas `GUEST_CART_CREATION` 20/h, `NEWSLETTER` 5/h y `CONTACT` 5/h por IP — R12, R13,
  R17

---

## Phase 2: Foundational (proyección `product_metrics` y migración V28)

**Purpose**: la proyección del catálogo que ordenan y filtran US1, US2 y US4 (R1), y el esquema `V28` que
usan US1–US4, US6 y US8.

**⚠️ CRITICAL**: US1, US2, US3, US4, US6 y US8 no pueden empezar hasta completar esta fase. US5, US7, US9,
US10 y US11 solo necesitan T003 cuando muestran o escriben `product_metrics`.

- [X] T003 [MIGRATION] `res/db/migration/V28__catalog_discovery.sql` (solo creación/ampliación; nada de
  V1–V27):
  - `product_metrics`: `product_id UUID PRIMARY KEY REFERENCES products ON DELETE CASCADE`, `in_stock BOOLEAN
    NOT NULL DEFAULT false`, `units_sold_30d INTEGER NOT NULL DEFAULT 0 CHECK (>= 0)`, `sales_refreshed_at
    TIMESTAMPTZ NULL`, `rating_count INTEGER NOT NULL DEFAULT 0 CHECK (>= 0)`, `rating_sum INTEGER NOT NULL
    DEFAULT 0 CHECK (rating_sum >= 0 AND rating_sum <= 5 * rating_count)`; **backfill** desde `stock_levels`
    (`quantity > 0`), `reviews` `VISIBLE` y unidades de pedidos `PAID`/`SHIPPED`/`DELIVERED` cuya fila `PAID`
    de `order_status_changes` es de los últimos 30 días (mismo criterio que `OrderReportRepository`);
  - `authors.biography TEXT NULL` (`CHECK char_length <= 2000`), `authors.image_url VARCHAR` NULL con la
    misma longitud y `CHECK` https que `products.cover_url`; `publishers.description TEXT NULL` (≤ 2.000),
    `publishers.image_url` ídem;
  - `product_images (product_id UUID REFERENCES products ON DELETE CASCADE, position SMALLINT CHECK (position
    BETWEEN 0 AND 9), url VARCHAR NOT NULL` https, `alt_text VARCHAR(300) NOT NULL CHECK (btrim(alt_text) <>
    '')`, `PRIMARY KEY (product_id, position))`;
  - `collections (id UUID PK, slug VARCHAR(80) UNIQUE NOT NULL CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    title VARCHAR(150) NOT NULL` no vacío, `description TEXT NULL` (≤ 2.000), `image_url VARCHAR NULL` https,
    `position INTEGER NOT NULL CHECK (>= 0)`, `status VARCHAR(16) NOT NULL CHECK IN ('DRAFT','PUBLISHED')`,
    `created_at`, `updated_at`, `version`), índice `(status, position, slug)`;
  - `collection_products (collection_id REFERENCES collections ON DELETE CASCADE, product_id REFERENCES
    products ON DELETE CASCADE, position SMALLINT NOT NULL CHECK (position BETWEEN 0 AND 49), PRIMARY KEY
    (collection_id, product_id), UNIQUE (collection_id, position))` + índice en `product_id`;
  - índices GIN de expresión `to_tsvector('simple', catalog_normalize(…))` sobre `products.title`,
    `authors.name` y `series.name` (sin `CONCURRENTLY`) — R1, R7, R9, R10, R11, data-model
- [X] T004 [TEST] `tcatalog/ProductMetricsIT.java`: cada escritor de `ProductMetrics` actualiza solo su
  columna (`in_stock`, `rating_count`/`rating_sum`, `units_sold_30d`) sin pisar las demás; crea la fila si no
  existe; `rating_sum > 5 * rating_count` es rechazado por la BD — R1
- [X] T005 [CODE] `catalog/domain/ProductMetric.java` (entidad `@Getter`, solo lectura desde el catálogo) y
  `catalog/domain/ProductMetricRepository.java` con tres `INSERT … ON CONFLICT (product_id) DO UPDATE SET
  <solo su columna>` nativos y `findAllByProductIdIn(Collection<UUID>)` (una consulta por página) — R1
- [X] T006 [CODE] Fachada pública concreta `catalog/ProductMetrics.java` (`@Component`, `@NullMarked`):
  `updateInStock(UUID productId, boolean inStock)`, `updateRating(UUID productId, int count, int sum)`,
  `replaceUnitsSold(Map<UUID, Long> units, Instant refreshedAt)` (fija los devueltos y pone 0 en el resto en
  una sola transacción) — R1, R2
- [X] T007 [TEST] `tinventory/InventoryProductMetricsIT.java`: reserva, liberación, ajuste manual y alta de
  stock dejan `product_metrics.in_stock = (quantity > 0)` en la misma transacción (rollback ⇒ sin cambio) —
  R1, FR-005
- [X] T008 [CODE] **Modifica (005)**: toda variación de `StockLevel.quantity` llama a
  `ProductMetrics.updateInStock` en la misma transacción — `inventory/InventoryReservations.java`,
  `inventory/InventoryStock.java`, `inventory/application/StockAdjustmentService.java`,
  `inventory/application/StockLevelInitializer.java`, `inventory/application/StockLevelCreator.java` (todo punto
  que persiste `StockLevel.quantity`; reutilizar un único método privado/colaborador por
  servicio; no duplicar la regla `quantity > 0`) — R1
- [X] T009 [P] [TEST] `treview/ReviewProductMetricsIT.java`: crear, editar, ocultar y volver a mostrar una
  reseña recalcula `rating_count`/`rating_sum` solo con reseñas `VISIBLE` — R1, FR-002, edge case de reseñas
  ocultas
- [X] T010 [P] [CODE] **Modifica (010)**: `review/application/ReviewAuthorService.java` y
  `review/application/ReviewModerationService.java` recalculan el agregado del producto (misma consulta que
  `ReviewRepository` para la media visible) y llaman a `ProductMetrics.updateRating` en la misma transacción
  — R1

**Checkpoint**: `./mvnw verify` verde; `ModularityTests` sin dependencias nuevas (`inventory → catalog` y
`review → catalog` ya existen).

---

## Phase 3: User Story 1 - Ordenar y filtrar el catálogo para el inicio (Priority: P1) 🎯 MVP

**Goal**: el listado acepta `sort=bestSelling`, `sort=rating`, `publishedFrom`/`publishedTo` y `available`.

**Independent Test**: con productos con ventas, reseñas, fechas de publicación y stock distintos, pedir el
listado con cada orden y filtro nuevo y comprobar orden y contenido (quickstart 1–4).

### Tests

- [X] T011 [US1] [TEST] `tcatalog/application/query/ProductQueryServiceIT.java` (**Modifica (031)**, solo
  casos nuevos): escenarios 1 (10, 3, 0 ventas), 3 (media 4,5 con 12 reseñas antes que media 5 con 1), 4
  (rango del mes actual), 5 (`available=true` sin stock 0), 6 (orden nuevo + texto, género, autor,
  editorial, serie, tipo y precio a la vez); empates por `first_published_at DESC, id` y paginación estable;
  productos sin ventas o sin mínimo de reseñas al final, no excluidos; **SC-001**: cada sección del inicio
  (más vendidos, mejor valorados, próximos lanzamientos = `publishedFrom=<mañana>&sort=publicationDate`,
  novedades del mes) sale de una sola petición al listado; por HTTP (`RestTestClient`): `sort` desconocido,
  `publishedFrom > publishedTo` y fecha mal formada ⇒ 400, `available=false` o ausente no filtra —
  FR-001–FR-004, FR-011, SC-001, edge cases
- [X] T012 [P] [US1] [TEST] `tcatalog/scheduling/ProductSalesRefreshJobIT.java` con `Clock` fijo: escenario 2
  (50 unidades de hace 40 días ⇒ 0); pedidos cancelados y pendientes de pago no cuentan; segunda ejecución
  pone 0 a lo que salió de la ventana; cada ejecución sube la generación `SALES` y una página
  `sort=bestSelling` cacheada antes refleja las ventas nuevas en la siguiente petición — FR-001, edge case

### Implementation

- [X] T013 [US1] [CODE] Puerto `catalog/RecentProductSales.java` (`Map<UUID, Long> unitsSoldSince(Instant
  since)`; única interfaz nueva, excepción 1 de VII) e implementación
  `order/application/reporting/RecentProductSalesAdapter.java` reutilizando la consulta de
  `order/domain/OrderReportRepository.java` (pedidos `PAID`, `SHIPPED`, `DELIVERED` fechados por su fila
  `PAID`) — R2
- [X] T014 [US1] [CODE] `catalog/scheduling/ProductSalesRefreshJob.java`: `@Scheduled` cada hora +
  `@SchedulerLock` (mismo patrón que `cart/scheduling/AbandonedCartCleanupJob.java`), ventana fija
  `Duration.ofDays(30)` con `Clock`, llama a `ProductMetrics.replaceUnitsSold` y, tras confirmar, sube la
  generación nueva `SALES` (**Modifica** `platform/SharedGenerations.java`, `Region.SALES`); cron y lock en
  `res/application.yaml` — R2, FR-001
- [X] T015 [US1] [CODE] **Modifica (003/031)** `catalog/web/ProductSearchRequest.java`: valores de `sort`
  `bestSelling` y `rating`; `publishedFrom`/`publishedTo` (`LocalDate` ISO, opcionales, inclusivos);
  `available` (`Boolean`); validación de clase nueva `catalog/web/ValidPublicationRange.java` +
  `ValidPublicationRangeValidator.java` (como `ValidPriceRange`) — R4, FR-003, FR-004, FR-011
- [X] T016 [US1] [CODE] **Modifica (003/031)** `catalog/domain/ProductSearchCriteria.java` y
  `catalog/domain/ProductSpecifications.java`: filtro de rango sobre `Product.publicationDate`; filtro
  `available` con entity join JPA 3.2 `root.join(ProductMetric.class, JoinType.LEFT)` + `on` y `in_stock =
  true`; órdenes `bestSelling` = `coalesce(units_sold_30d, 0) DESC, first_published_at DESC, id` y `rating` =
  `(rating_count >= 3) DESC, round(rating_sum::numeric / nullif(rating_count, 0), 1) DESC NULLS LAST,
  first_published_at DESC, id` (1 decimal, mismo redondeo `HALF_UP` que `catalog/ProductRating.java`) — R2, R3, R4
- [X] T017 [US1] [CODE] **Modifica (003)** `catalog/domain/ProductRepository.java` y
  `catalog/application/query/ProductQueryService.java`: los órdenes nuevos solo afectan al paso de
  identificadores de la paginación en dos pasos; límites de página actuales sin cambios — R2, FR-011
- [X] T018 [US1] [CODE] **Modifica (003)** `catalog/application/CatalogCache.java`: las páginas con
  `sort=rating` añaden a la clave la generación `RATINGS` de `platform/SharedGenerations.java` además de
  `CATALOG`, y las de `sort=bestSelling` la generación `SALES` (retraso ≤ 1 h sin sumar el TTL); las páginas con `available=true` no usan la caché de páginas (el stock cambia sin subir la
  generación; mismo criterio que R6) — R3, R4
- [X] T019 [US1] [SEED] Crear `res/db/seed/V13__store_discovery_commerce.sql` (sección US1): pedidos pagados
  en los últimos 30 días que ordenan ≥ 3 productos (10, 3, 0 unidades); un producto con ventas solo de hace
  40 días; un producto con ≥ 3 reseñas visibles y media alta, otro con media 5 y 1 reseña, uno con una reseña
  oculta; productos con `publication_date` en el mes siguiente y en el actual; recalcula `product_metrics`
  con el mismo criterio que V28; amplía `seed.assert_invariants()` (`product_metrics` coherente con stock y
  reseñas); documenta ids en `docs/seed-data.md` — FR-030, R19
- [X] T020 [US1] [DOC] Ejemplos de `listProducts` con los parámetros nuevos en
  `res/openapi/examples/` (archivo del catálogo) y contrato regenerado con `./mvnw test
  -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true` — FR-031

**Checkpoint**: quickstart 1–4; `SeedDataIT` y `./mvnw verify` verdes.

---

## Phase 4: User Story 2 - Disponibilidad y recuentos en el listado (Priority: P1)

**Goal**: cada tarjeta trae `available`; `GET /api/v1/product-facets` devuelve recuentos por grupo y total.

**Independent Test**: pedir una página y comprobar `available` contra `GET /stock-availabilities`; pedir
recuentos con y sin filtros y comparar `total` con `page.totalElements` (quickstart 5–6).

### Tests

- [X] T021 [US2] [TEST] `tcatalog/ProductAvailabilityListingIT.java`: escenario 1 (marca coherente con
  `inventory/application/StockAvailabilityService.java`); la marca no queda vieja tras un cambio de stock con
  la página cacheada; en SQL, una sola consulta extra por página para la marca
  (`tcatalog/support/QueryCounter.java`); para el cliente (SC-002), la página con marca y los recuentos salen
  de 2 peticiones HTTP (`listProducts` + `getProductFacets`) — FR-005, SC-002
- [X] T022 [P] [US2] [TEST] `tcatalog/application/query/ProductFacetServiceIT.java`: escenarios 2 (7
  publicados de Shōnen, 2 no publicados ⇒ 7), 3 (filtro de editorial ⇒ géneros dentro de la editorial y
  `total` = `totalElements` del listado), 4 (con `genreId` activo, cada género cuenta como si se eligiera él;
  editoriales, autores y series solo dentro de Shōnen); grupos sin publicados no aparecen; 100 % de recuentos
  coinciden con el listado; **tope**: con 55 autores publicados, `authors` trae 50 por `count DESC, name,
  id`, y con `authorId` activo de un autor fuera de los 50 primeros, ese autor ocupa el último puesto —
  FR-006, SC-004, IV, edge case

### Implementation

- [X] T023 [US2] [CODE] **Modifica (003)** `catalog/application/query/ProductCard.java`,
  `catalog/web/ProductSummaryResponse.java` y `ProductQueryService.java` (**desviación**: `ProductCard` y
  `ProductQueryService` no cambian, la tarjeta cacheada quedaría vieja; `CatalogReads.availableAmong` lo lee y
  `CatalogMapper.toSummary(card, rating, available)` lo une): campo `available` (boolean) leído de
  `ProductMetricRepository.findAllByProductIdIn` por los ids de la página **después** de la caché (como las
  valoraciones) — R4, FR-005
- [X] T024 [US2] [CODE] `catalog/application/query/ProductFacetService.java` (`@Transactional(readOnly =
  true)`): 5 consultas Criteria con `ProductSpecifications` (total con todos los filtros; género, autor,
  editorial y serie con todos **excepto** el suyo, agrupando por id y nombre, `ORDER BY count DESC, name, id
  LIMIT 50`; si el filtro del grupo está activo y su opción no entró, una consulta puntual por id la pone en el
  último puesto), solo `PUBLISHED`; región de
  caché nueva `catalog.product-facets` (Caffeine, clave = filtros normalizados + generación `CATALOG`) sin
  caché cuando hay `minPrice`/`maxPrice` o `available=true` (`onSale` se añade en US5) — R6
- [X] T025 [US2] [CODE] `catalog/web/ProductFacetController.java` (`GET /api/v1/product-facets`, mismos filtros
  que el listado sin `page`, `size` ni `sort`; reutiliza `ProductSearchRequest` sin esos campos o un record
  hermano con las mismas validaciones), `catalog/web/ProductFacetsResponse.java` (mapeo en `CatalogMapper`) según
  `contracts/catalog.yaml` (`getProductFacets`) — R6, FR-006
- [X] T026 [US2] [CODE] **Modifica** `catalog/config/CatalogSecurityConfiguration.java`: `GET
  /api/v1/product-facets` anónimo (lectura de catálogo, permitido por el principio V) — R18
- [X] T027 [US2] [SEED] `V13` (sección US2): al menos un producto publicado sin stock y uno con stock en la
  misma página; un género con publicados y no publicados para el recuento; documentar en
  `docs/seed-data.md` — FR-030
- [X] T028 [US2] [DOC] Ejemplos de `getProductFacets` y del campo `available` en `listProducts`; contrato
  regenerado — FR-031

**Checkpoint**: quickstart 5–6; `SeedDataIT` verde.

---

## Phase 5: User Story 3 - Fichas de autor y de editorial (Priority: P1)

**Goal**: `GET /api/v1/authors/{id}` y `/publishers/{id}` públicas; `PUT /api/v1/admin/{authors|publishers}/{id}/profile`.

**Independent Test**: como admin, completar biografía e imagen; como visitante, pedir la ficha; id
inexistente ⇒ 404 (quickstart 7).

### Tests

- [X] T029 [US3] [TEST] `tcatalog/ClassificationProfileIT.java`: escenarios 1 (nombre, biografía, imagen y
  `publishedTitleCount` solo de `PUBLISHED`), 2 (campos nulos sin error), 3 (404), 4 (`imageUrl` no https ⇒
  400; biografía > 2.000 ⇒ 400); **compatibilidad**: el `PUT` existente de autor/editorial (1.1.0) no borra
  `biography`/`description` ni `imageUrl`; editorial con la misma batería — FR-009, FR-010, FR-029
- [X] T030 [P] [US3] [TEST] `tcatalog/AdminSecurityIT.java` (**Modifica (004)**): `PUT …/profile` sin token ⇒
  401, con `CUSTOMER` ⇒ 403 — V

### Implementation

- [X] T031 [US3] [CODE] **Modifica (003)** `catalog/domain/Author.java` y `catalog/domain/Publisher.java`:
  campos `biography`/`description` (≤ 2.000) e `imageUrl` (https, misma longitud y regex que
  `Product.COVER_URL_*`) validados en un método `updateProfile(…)` del dominio — R9, II
- [X] T032 [US3] [CODE] `catalog/application/admin/ClassificationProfileService.java` (`@PreAuthorize("hasRole('ADMIN')")`,
  sube la generación `CATALOG`) y lectura pública en
  `catalog/application/query/ClassificationQueryService.java` (**Modifica (003)**) con `publishedTitleCount`
  calculado al leer (no se guarda) — R9
- [X] T033 [US3] [CODE] `catalog/web/ClassificationController.java` (**Modifica**: `getAuthor`,
  `getPublisher`), `catalog/web/AdminClassificationController.java` (**Modifica**: `updateAuthorProfile`,
  `updatePublisherProfile`), DTO nuevos `catalog/web/AdminAuthorProfileRequest.java`,
  `AdminPublisherProfileRequest.java`, `AuthorProfileResponse.java`, `PublisherProfileResponse.java` (mapeo en
  `CatalogMapper`) según
  `contracts/catalog.yaml` (`@Valid`, `@Size(max = 2000)`, patrón https) — R9
- [X] T034 [US3] [CODE] **Modifica** `catalog/config/CatalogSecurityConfiguration.java`: `GET
  /api/v1/authors/*` y `/api/v1/publishers/*` anónimos — R18
- [X] T035 [US3] [SEED] `V13` (sección US3): un autor y una editorial con ficha completa (biografía o
  descripción + imagen https); uno de cada sin ellas; documentar ids — FR-030
- [X] T036 [US3] [DOC] Ejemplos de `getAuthor`, `getPublisher`, `updateAuthorProfile`,
  `updatePublisherProfile`; contrato regenerado — FR-031

**Checkpoint**: quickstart 7; `SeedDataIT` verde.

---

## Phase 6: User Story 4 - Sugerencias de búsqueda y productos relacionados (Priority: P1)

**Goal**: `GET /api/v1/search-suggestions?q=` y `GET /api/v1/products/{id}/related`.

**Independent Test**: prefijo «one» ⇒ títulos, autores y series; tomo 3 de una serie ⇒ otros tomos primero
(quickstart 8–9).

### Tests

- [X] T037 [US4] [TEST] `tcatalog/domain/ProductSuggestionRepositoryIT.java` (`@DataJpaTest` +
  Testcontainers, `@Import(SearchSuggestionService.class)`): escenario 1 (hasta 5 por tipo, prefijo de palabra: «piece» encuentra «One Piece», sin
  mayúsculas ni tildes; «on pi» también encuentra «One Piece»); autores y series sin publicados no aparecen; producto retirado no aparece; texto con
  operadores `& | ! : ( ) '` no rompe la consulta ni inyecta operadores; escenario 2 (`q` con menos de 2
  caracteres útiles ⇒ listas vacías sin consultar la BD) — FR-007, R7, edge cases
- [X] T038 [P] [US4] [TEST] `tcatalog/application/query/RelatedProductServiceIT.java`: escenarios 3 (serie por
  `volumeNumber`, luego autor, luego género por `first_published_at DESC`; sin repetidos ni el propio; ≤ 12),
  4 (lista vacía), 5 (producto no publicado ⇒ 404 como la ficha); un tomo, título del autor o del género no
  publicado nunca aparece como relacionado; al retirar de la publicación un producto que ya salía en una
  respuesta cacheada, la siguiente petición deja de devolverlo (sube la generación `CATALOG`, edge case);
  tarjetas con valoración y `available` — FR-008, R8, edge case

### Implementation

- [X] T039 [US4] [CODE] `catalog/domain/ProductSuggestionRepository.java`: tres consultas nativas con
  `to_tsvector('simple', catalog_normalize(name)) @@ to_tsquery('simple', :query)` y `LIMIT 5` (títulos
  publicados por `first_published_at DESC`; autores y series con `EXISTS` de un producto publicado, por
  nombre), parámetro enlazado; constructor de `tsquery` en `catalog/domain/SuggestionQuery.java` que
  normaliza, reduce a caracteres de palabra y une `w1:* & w2:* & wN:*` (cada palabra como prefijo) — R7
- [X] T040 [US4] [CODE] `catalog/application/query/SearchSuggestionService.java` (`readOnly`, sin caché) y
  `catalog/web/SearchSuggestionController.java` + `SearchSuggestionsResponse.java` (`titles`, `authors`,
  `series`) según `contracts/catalog.yaml` (`getSearchSuggestions`); cuota `GENERAL` existente (FR-027) — R7
- [X] T041 [US4] [CODE] `catalog/application/query/RelatedProductService.java`: tres consultas acotadas en
  orden de prioridad deduplicadas en Java hasta 12; región de caché `catalog.related-products` (clave = id +
  generación `CATALOG`); tarjetas completadas como el listado; endpoint `listRelatedProducts` en
  `catalog/web/ProductController.java` (**Modifica**) — R8
- [X] T042 [US4] [CODE] **Modifica** `catalog/config/CatalogSecurityConfiguration.java`: `GET
  /api/v1/search-suggestions` y `/api/v1/products/*/related` anónimos — R18
- [X] T043 [US4] [SEED] `V13` (sección US4): una serie con 5 tomos publicados, un autor con otros títulos fuera
  de la serie, y un producto aislado sin serie, autor ni género compartidos; nombres con tildes para las
  sugerencias; documentar — FR-030
- [X] T044 [US4] [DOC] Ejemplos de `getSearchSuggestions` y `listRelatedProducts`; contrato regenerado — FR-031

**Checkpoint**: quickstart 8–9; P1 completo (US1–US4) entregable como incremento.

---

## Phase 7: User Story 5 - Ofertas (Priority: P2)

**Goal**: ofertas con vigencia exacta; `price` = precio efectivo en catálogo, carrito y pedido; filtro
`onSale`.

**Independent Test**: crear una oferta vigente; verla con `onSale=true` y `offer.previousPrice`; avanzar el
`Clock` tras `endsAt` y comprobar que deja de estar en oferta (quickstart 10–12).

### Tests

- [X] T045 [US5] [TEST] `tcatalog/domain/ProductOfferTests.java` (unitario): `previousPrice <= salePrice` ⇒
  excepción; `endsAt <= startsAt` ⇒ excepción; `isActiveAt(now)` con periodo semiabierto `[startsAt, endsAt)`
  (en `startsAt` vigente, en `endsAt` no); precio efectivo = `salePrice` si hay vigente, si no `price` —
  FR-012, FR-014, FR-014a
- [X] T046 [P] [US5] [TEST] `tcatalog/ProductOfferIT.java` con `Clock` fijo: escenarios 1 (listado y ficha con
  `price` efectivo y `offer {salePrice, previousPrice, endsAt}`), 2 (futura o vencida sin `offer`), 3
  (`onSale=true`), 4 (400 por campo); solape ⇒ 409 `offer-overlap` (aplicación y respaldo `23P01`
  concurrente); la oferta deja de mostrarse en el instante exacto aunque la página esté cacheada (SC-006);
  `minPrice`/`maxPrice` y `sort=price` usan el precio efectivo — FR-012–FR-014, SC-006
- [X] T047 [P] [US5] [TEST] `torder/OrderOfferPriceIT.java`: escenarios 5 (carrito y línea del pedido con
  precio de venta) y 6 (la oferta termina antes de crear el pedido ⇒ precio normal y el carrito ya lo
  mostraba; `OrderTotalChangedException` existente protege el `expectedTotal`); un pedido creado no cambia
  si la oferta empieza o termina después — FR-014a
- [X] T048 [P] [US5] [TEST] `tcatalog/AdminSecurityIT.java` (**Modifica**): rutas de ofertas sin token ⇒ 401,
  con `CUSTOMER` ⇒ 403 — V

### Implementation

- [X] T049 [US5] [MIGRATION] `res/db/migration/V29__product_offers.sql`: `CREATE EXTENSION IF NOT EXISTS
  btree_gist`; `product_offers (id UUID PK, product_id UUID NOT NULL REFERENCES products ON DELETE CASCADE,
  sale_price NUMERIC(12,0) NOT NULL CHECK (sale_price > 0), previous_price NUMERIC(12,0) NOT NULL CHECK
  (previous_price > sale_price), starts_at TIMESTAMPTZ NOT NULL, ends_at TIMESTAMPTZ NOT NULL CHECK (ends_at >
  starts_at), created_at, updated_at, version)`, índice en `product_id`, `EXCLUDE USING gist (product_id WITH
  =, tstzrange(starts_at, ends_at, '[)') WITH &&)` con nombre constante en
  `catalog/application/admin/ConstraintNames.java` — R5, data-model
- [X] T050 [US5] [CODE] `catalog/domain/ProductOffer.java` (entidad `@Getter`, `Money`, invariantes en el
  constructor y en `update(…)`, `isActiveAt(Instant)`) y `catalog/domain/ProductOfferRepository.java`
  (vigente por producto, ventanas por lote de ids, solapes) — R5
- [X] T051 [US5] [CODE] **Modifica (003/007)** `catalog/CatalogProducts.java` (`findSaleInfoById`) y su
  `SaleInfo`: devuelve el precio efectivo en el instante de la llamada (`Clock`); carrito y pedido no cambian —
  R5, FR-014a
- [X] T052 [US5] [CODE] **Modifica** `catalog/application/CatalogCache.java`,
  `catalog/application/query/ProductQueryService.java`, `ProductCard.java`, `ProductDetails.java`: las
  entradas cacheadas guardan las ventanas de oferta (no un precio resuelto) y la respuesta se resuelve con el
  `Clock` al servir; `onSale=true`, `minPrice`/`maxPrice` y `sort=price` no usan la caché de páginas, y la caché de
  recuentos (`ProductFacetService`) excluye también `onSale=true` — R5 (punto 4), R6, SC-006
- [X] T053 [US5] [CODE] **Modifica** `ProductSearchRequest.java`, `ProductSearchCriteria.java`,
  `ProductSpecifications.java`: filtro `onSale` (existe oferta con `starts_at <= now < ends_at`); rango y orden
  de precio sobre el precio efectivo (`coalesce` de la oferta vigente) — R5, FR-013
- [X] T054 [US5] [CODE] **Modifica** `catalog/web/ProductSummaryResponse.java` y `ProductDetailResponse.java`:
  `price` efectivo y `offer` (nulo sin vigente) con `salePrice`, `previousPrice`, `endsAt` — R5, FR-013, FR-029
- [X] T055 [US5] [CODE] `catalog/application/admin/OfferAdminService.java` (`@PreAuthorize` ADMIN, comprobación
  de solape ⇒ `OfferOverlapException` 409 `offer-overlap`, traducción de `23P01` al mismo 409, sube la
  generación `CATALOG`), `catalog/web/AdminProductOfferController.java` (`listProductOffers`,
  `createProductOffer`, `updateProductOffer`, `deleteProductOffer`) y DTO `AdminProductOfferRequest.java`
  (`@Valid`, validación de clase `previousPrice > salePrice`, `endsAt > startsAt`) /
  `AdminProductOfferResponse.java` (mapeo en `CatalogMapper`); tipo de problema registrado según ADR-019 en
  `platform/web/GlobalExceptionHandler.java` o el mapeo del módulo — R5, FR-012
- [X] T056 [US5] [SEED] `V13` (sección US5): oferta vigente (relativa al momento de carga), futura y vencida;
  `seed.assert_invariants()` comprueba que no hay solapes; documentar — FR-030
- [X] T057 [US5] [DOC] Ejemplos de las 4 operaciones de ofertas y del campo `offer`; contrato regenerado —
  FR-031

**Checkpoint**: quickstart 10–12; tests existentes de carrito y pedidos verdes (SC-007).

---

## Phase 8: User Story 6 - Colecciones y destacados editoriales (Priority: P2)

**Goal**: colecciones con slug, posición y lista ordenada de productos; lectura pública solo de publicadas.

**Independent Test**: crear y publicar una colección con 3 productos; pedir el listado y la colección por
slug (quickstart 13).

### Tests

- [X] T058 [P] [US6] [TEST] `tcatalog/CollectionIT.java`: escenarios 1 (orden de productos), 2 (producto
  retirado no aparece y vuelve al republicarse), 3 (borrador ⇒ 404 y fuera del listado), 4 (slug repetido ⇒
  409 `collection-slug-taken`), 5 (orden por `position, slug`); listado paginado (máx. 100 por página); más de 50
  productos, productos repetidos o slug fuera de `^[a-z0-9]+(-[a-z0-9]+)*$` ⇒ 400 — FR-015, FR-016
- [X] T059 [P] [US6] [TEST] `tcatalog/AdminSecurityIT.java` (**Modifica**): rutas `/admin/collections/**` sin
  token ⇒ 401, con `CUSTOMER` ⇒ 403 — V

### Implementation

- [X] T060 [US6] [CODE] `catalog/domain/Collection.java`, `CollectionProduct.java`, `CollectionStatus.java`
  (enum `DRAFT`, `PUBLISHED`), `CollectionRepository.java` (productos de la colección en una consulta, solo
  publicados en la lectura pública) — R10
- [X] T061 [US6] [CODE] `catalog/application/query/CollectionService.java` (lectura pública, región de caché
  `catalog.collections` con generación `CATALOG`, precios resueltos al servir) y
  `catalog/application/admin/CollectionAdminService.java` (`@PreAuthorize` ADMIN, CRUD, `status`, reemplazo de
  productos, slug repetido ⇒ `CollectionSlugTakenException`, sube `CATALOG`) — R10
- [X] T062 [US6] [CODE] `catalog/web/CollectionController.java` (`listCollections`, `getCollection`),
  `catalog/web/AdminCollectionController.java` (`listAdminCollections`, `createCollection`,
  `getAdminCollection`, `updateCollection`, `deleteCollection`, `updateCollectionStatus`,
  `replaceCollectionProducts`) y sus DTO según `contracts/catalog.yaml` (mapeo en `CatalogMapper`) — R10
- [X] T063 [US6] [CODE] **Modifica** `catalog/config/CatalogSecurityConfiguration.java`: `GET
  /api/v1/collections` y `/api/v1/collections/*` anónimos — R18
- [X] T064 [US6] [SEED] `V13` (sección US6): «coleccionismo» y bloque principal publicadas con posiciones; una
  en borrador; una con un producto retirado; `seed.assert_invariants()` comprueba ≤ 50 por colección;
  documentar — FR-030
- [X] T065 [US6] [DOC] Ejemplos de las 9 operaciones de colecciones; contrato regenerado — FR-031

**Checkpoint**: quickstart 13; `SeedDataIT` verde.

---

## Phase 9: User Story 8 - Galería de imágenes del producto (Priority: P2)

**Goal**: hasta 10 imágenes adicionales ordenadas por producto en la ficha.

**Independent Test**: guardar 3 imágenes en un orden; ver la ficha (quickstart 16).

### Tests

- [X] T066 [US8] [TEST] `tcatalog/ProductImageIT.java`: escenarios 1 (orden y `altText`, además de la
  portada), 2 (lista vacía), 3 (11 imágenes ⇒ 400; URL no https ⇒ 400; `altText` vacío o > 300 ⇒ 400);
  reemplazo completo; sin N+1 en la ficha; y en `tcatalog/AdminSecurityIT.java` (**Modifica**, como
  T030/T048/T059) `PUT …/images` sin token ⇒ 401 y con `CUSTOMER` ⇒ 403 — FR-020, V

### Implementation

- [X] T067 [US8] [CODE] `catalog/domain/ProductImage.java` + `ProductImageRepository.java` (PK `(product_id,
  position)`, `position` 0..9, `alt_text VARCHAR(300) NOT NULL` no vacío) — R11
- [X] T068 [US8] [CODE] `catalog/application/admin/ProductImageAdminService.java` (`@PreAuthorize` ADMIN,
  reemplaza la lista 0..10, sube `CATALOG`); `replaceProductImages` en
  `catalog/web/AdminProductController.java` (**Modifica**) con `AdminProductImagesRequest.java`
  (`@Size(max = 10)`, https, `@NotBlank @Size(max = 300) altText`) — R11
- [X] T069 [US8] [CODE] **Modifica** `catalog/application/query/ProductDetails.java`,
  `ProductQueryService.java` y `catalog/web/ProductDetailResponse.java`: `images: [{url, altText}]` en orden,
  cargadas con la ficha en una consulta por id — R11
- [X] T070 [US8] [SEED] `V13` (sección US8): un producto con 3 imágenes; documentar — FR-030
- [X] T071 [US8] [DOC] Ejemplo de `replaceProductImages` y del campo `images` en `getProduct`; contrato
  regenerado — FR-031

**Checkpoint**: quickstart 16.

---

## Phase 10: User Story 7 - Carrito sin sesión (Priority: P2)

**Goal**: carrito de invitado con credencial opaca en `Guest-Cart-Token`; fusión idempotente con
`POST /api/v1/carts/me/merges`; caducidad a 30 días.

**Independent Test**: crear un carrito anónimo y añadir productos; iniciar sesión con un cliente con carrito;
fusionar y comprobar que el anónimo deja de existir (quickstart 14–15).

### Tests

- [X] T072 [US7] [TEST] `tcart/domain/CartAbsorbTests.java` (unitario): escenario 2 (A ×2 + A ×1, B ×1 ⇒ A ×3,
  B ×1); recorte a `min(10, stock)` (motivos `LINE_MAXIMUM` y `STOCK`); producto con stock 0 o ausente del
  mapa de stock (no publicado) ⇒ línea omitida con `UNAVAILABLE` y `resultingQuantity = 0`; líneas que
  superan 50 ⇒ omitidas con `CART_FULL`; `MergeResult.adjustedLines` indica cada ajuste con
  `requestedQuantity` y `resultingQuantity` según `contracts/guest-carts.yaml` — FR-018, edge case
- [X] T073 [P] [US7] [TEST] `tcart/GuestCartIT.java` con `Clock` fijo: escenario 1 (crear con primera línea ⇒
  201 con `guestCartToken`; consultar, cambiar cantidades, quitar líneas y vaciar con las mismas reglas que
  `/carts/me`; dos creaciones devuelven credenciales distintas y la BD solo guarda su SHA-256); escenario 3 (credencial inventada, caducada ≥ 30 días y ya fusionada ⇒ el mismo 404
  `about:blank`); las lecturas no renuevan `last_activity_at`; escenario 4 (`/orders/**` sin JWT ⇒ 401) —
  FR-017, FR-028
- [X] T074 [P] [US7] [TEST] `tcart/CartMergeIT.java`: escenario 2 de punta a punta; repetir la fusión ⇒ 404 sin
  tocar el carrito del cliente; cliente sin carrito ⇒ se crea con las líneas del invitado; dos fusiones
  concurrentes de la misma credencial suman una sola vez (orden de bloqueo cliente → invitado) — FR-018,
  SC-005
- [X] T075 [P] [US7] [TEST] `tcart/GuestCartSecurityIT.java`: `POST /carts/me/merges` sin token ⇒ 401; con
  credencial de otro carrito ⇒ 404; cabecera mal formada ⇒ 400 antes de la aplicación; la credencial no crea
  `Authentication` (`/carts/me` con solo `Guest-Cart-Token` ⇒ 401); 21.ª creación en una hora desde la misma
  IP ⇒ 429 con `Retry-After` — R12, R13, FR-027
- [X] T076 [P] [US7] [TEST] `tcart/AbandonedCartCleanupIT.java` (**Modifica (007)**): carrito de invitado con
  31 días sin actividad ⇒ borrado; de 29 días ⇒ conservado; regla existente de clientes sin cambios — FR-019

### Implementation

- [X] T077 [US7] [MIGRATION] `res/db/migration/V30__guest_carts.sql`: `ALTER TABLE carts ALTER COLUMN
  customer_id DROP NOT NULL`; `ADD COLUMN guest_token_hash CHAR(64) NULL UNIQUE`; `ADD COLUMN last_activity_at
  TIMESTAMPTZ NOT NULL DEFAULT now()`; `CHECK (num_nonnulls(customer_id, guest_token_hash) = 1)`; índice
  parcial `(last_activity_at) WHERE guest_token_hash IS NOT NULL`; el índice único de `customer_id` se
  mantiene — R12, data-model
- [X] T078 [US7] [CODE] **Modifica (007)** `cart/domain/Cart.java`: dueño cliente **o** invitado (fábricas
  `forCustomer`/`forGuest`), `touch(Instant)` en creación y cada escritura, `isExpiredAt(Instant)` (≥ 30
  días), `absorb(Cart guest, Map<UUID, Integer> stock)` → `cart/domain/MergeResult.java` (record con
  `adjustedLines`); reglas `MAX_LINE_QUANTITY = 10` y `MAX_LINES = 50` reutilizadas, no duplicadas;
  `cart/domain/GuestCartToken.java` (generación con `SecureRandom` y hash, patrón de
  `identity/application/password/PasswordRecoveryService.java`) — R12
- [X] T079 [US7] [CODE] **Modifica** `cart/domain/CartRepository.java`: `findByGuestTokenHashForUpdate`
  (`PESSIMISTIC_WRITE`), lectura por hash, borrado de invitados con `last_activity_at < :limit` — R12
- [X] T080 [US7] [CODE] `cart/application/GuestCartService.java` (crear con primera línea opcional, leer,
  añadir, cambiar, quitar, vaciar; reutiliza la lógica de `CartService`/`CartQueryService` en vez de
  reimplementarla; caducada ⇒ `CartNotFoundException`) y `cart/application/CartMergeService.java`
  (`@PreAuthorize` CUSTOMER; bloquea cliente y luego invitado; suma, recorta, borra el invitado en la misma
  transacción) — R12
- [X] T081 [US7] [CODE] `cart/web/GuestCartController.java` (`createGuestCart`, `getGuestCart`,
  `addGuestCartItem`, `updateGuestCartItem`, `removeGuestCartItem`, `clearGuestCart`; cabecera
  `Guest-Cart-Token` validada) y `cart/web/CartMergeController.java` (`mergeGuestCart`, `{guestCartToken}` en
  el cuerpo) con DTO según `contracts/guest-carts.yaml` (mapeo en `cart/web/CartMapper.java`) — R12
- [X] T082 [US7] [CODE] Cadena de seguridad nueva en `cart/config/` (`@Order` + `securityMatcher`
  `/api/v1/guest-carts`, `/api/v1/guest-carts/current/**`, anónima); `/carts/**` sigue exigiendo `CUSTOMER`;
  cuota `GUEST_CART_CREATION` (20/h por IP) en `platform/security/Quota.java` (**Modifica**) sobre `POST
  /api/v1/guest-carts` — R17, R18
- [X] T083 [US7] [CODE] **Modifica (007)** `cart/scheduling/AbandonedCartCleanupJob.java` y
  `cart/application/AbandonedCartCleanupService.java`: regla de invitados con más de 30 días — FR-019
- [X] T084 [US7] [SEED] `V13` (sección US7): un carrito de invitado vigente (hash de una credencial
  documentada en `docs/seed-data.md`) y uno de hace 31 días — FR-030
- [X] T085 [US7] [DOC] Ejemplos de las 7 operaciones de `contracts/guest-carts.yaml` en
  `res/openapi/examples/cart.json`; contrato regenerado — FR-031

**Checkpoint**: quickstart 14–15; tests existentes de carrito verdes.

---

## Phase 11: User Story 9 - Boletín (Priority: P3)

**Goal**: módulo `newsletter` con doble confirmación, baja idempotente y retención.

**Independent Test**: suscribir, confirmar con el enlace y darse de baja; comprobar cada estado (quickstart
17–19).

### Tests

- [X] T086 [US9] [TEST] `tnewsletter/domain/NewsletterSubscriptionTests.java` (unitario): `PENDING →
  CONFIRMED` solo con credencial vigente (≤ 7 días); `PENDING | CONFIRMED → UNSUBSCRIBED` anula `email` y
  ambos hashes; reenvío en `PENDING` invalida las credenciales anteriores; `CONFIRMED` no cambia al
  resuscribirse — FR-021, FR-022, FR-028a
- [X] T087 [P] [US9] [TEST] `tnewsletter/NewsletterIT.java` con `Clock` fijo y `EmailSender` simulado:
  escenarios 1 (202 + correo `NEWSLETTER_CONFIRMATION` con enlaces de confirmación y baja con fragmento
  `#token=`), 2 (204), 3 (respuesta idéntica para correo existente, sin duplicar), 4 (baja dos veces ⇒ 204 y
  204, fila `UNSUBSCRIBED` sin correo), 6 (pendiente de 8 días ⇒ 404 genérico `newsletter-link-invalid` y
  fila borrada); reenvíos limitados a 3/día por correo (descarte silencioso, edge case de la spec); limpieza diaria borra
  `PENDING` de más de 7 días; listado admin solo `CONFIRMED`, paginado — FR-021–FR-023, FR-028, FR-028a
- [X] T088 [P] [US9] [TEST] `tnewsletter/NewsletterSecurityIT.java`: 6.ª suscripción en una hora desde la
  misma IP ⇒ 429 con `Retry-After` (escenario 5); confirmación y baja comparten la cuota; `GET
  /admin/newsletter-subscriptions` sin token ⇒ 401, `CUSTOMER` ⇒ 403; ningún correo ni credencial en los
  registros — FR-027, V

### Implementation

- [X] T089 [US9] [MIGRATION] `res/db/migration/V31__newsletter_contact.sql` (crear; US10 añade su tabla al
  mismo archivo): `newsletter_subscriptions (id UUID PK, email VARCHAR(254) NULL, status VARCHAR(16) NOT NULL
  CHECK IN ('PENDING','CONFIRMED','UNSUBSCRIBED'), confirmation_token_hash CHAR(64) NULL UNIQUE,
  confirmation_expires_at TIMESTAMPTZ NULL, unsubscribe_token_hash CHAR(64) NULL UNIQUE, created_at,
  confirmed_at, unsubscribed_at)`; `UNIQUE` de `email` entre no nulos; `CHECK` por estado: `PENDING` exige
  email, ambos hashes y expiración; `CONFIRMED` exige email, `confirmed_at` y hash de baja; `UNSUBSCRIBED`
  exige `email IS NULL` y `unsubscribed_at` — R14, data-model
- [X] T090 [US9] [CODE] Módulo nuevo `newsletter/package-info.java` (`@ApplicationModule(allowedDependencies =
  {"mail", "platform::security"})`, `@NullMarked`) y `package-info.java` `@NullMarked` en cada subpaquete;
  `newsletter/domain/NewsletterSubscription.java`, `NewsletterStatus.java`,
  `NewsletterSubscriptionRepository.java` (email en minúsculas, formato comprobado en el dominio, sin
  `identity.domain.Email`) — R14, I
- [X] T091 [US9] [CODE] **Modifica (009)** `mail/EmailType.java` (`NEWSLETTER_CONFIRMATION`),
  `mail/FrontendLinks.java` (`/newsletter/confirm#token=…`, `/newsletter/unsubscribe#token=…`) y plantilla del
  correo de confirmación junto a las existentes en `res/` — R14
- [X] T092 [US9] [CODE] `newsletter/application/NewsletterService.java` (subscribe siempre igual; confirm 404
  genérico y borrado si caducó; unsubscribe siempre éxito; reenvío limitado con
  `platform/security/SharedRateLimiter.java` `consumeWindow`) y `NewsletterAdminService.java`
  (`@PreAuthorize` ADMIN, solo `CONFIRMED`, paginado máx. 100) — R14
- [X] T093 [US9] [CODE] `newsletter/scheduling/NewsletterPendingCleanupJob.java` (diario, `@SchedulerLock`,
  borra `PENDING` con más de 7 días; cron en `res/application.yaml`) — FR-028a
- [X] T094 [US9] [CODE] `newsletter/web/` (`subscribeNewsletter` 202, `confirmNewsletterSubscription` 204/404,
  `unsubscribeNewsletter` 204, `listNewsletterSubscriptions`) según `contracts/newsletter-contact.yaml`, DTO
  con `@Email @Size(max = 254)` y `newsletter/web/NewsletterMapper.java` (MapStruct);
  `newsletter/config/NewsletterSecurityConfiguration.java` (cadena anónima para los 3 `POST`); cuota
  `NEWSLETTER` (5/h por IP) en `platform/security/Quota.java` (**Modifica**) — R14, R17, R18
- [X] T095 [US9] [SEED] `V13` (sección US9): suscripción pendiente, pendiente de hace 8 días, confirmada y dada
  de baja (correos `.example`); documentar — FR-030
- [X] T096 [US9] [DOC] Ejemplos de las 4 operaciones del boletín en un archivo nuevo
  `res/openapi/examples/newsletter.json`; contrato regenerado — FR-031

**Checkpoint**: quickstart 17–19; `ModularityTests` con `newsletter → {mail, platform::security}`.

---

## Phase 12: User Story 10 - Formulario de contacto (Priority: P3)

**Goal**: módulo `contact` con envío anónimo, bandeja de administración y retención de 24 meses.

**Independent Test**: enviar un mensaje válido, verlo pendiente como admin y marcarlo atendido (quickstart
20).

### Tests

- [ ] T097 [US10] [TEST] `tcontact/ContactMessageIT.java` con `Clock` fijo: escenarios 1 (201 `{id, status:
  PENDING, createdAt}` sin reenviar datos), 2 (mensaje vacío o correo mal formado ⇒ 400 por campo; mensaje >
  5.000 ⇒ 400), 3 (listado paginado `created_at DESC, id`, filtro `status`, `PENDING → HANDLED` idempotente);
  limpieza borra mensajes de 25 meses y conserva los de 23 — FR-024, FR-028a
- [ ] T098 [P] [US10] [TEST] `tcontact/ContactSecurityIT.java`: 6.º envío en una hora desde la misma IP ⇒ 429
  con `Retry-After` (escenario 4); rutas admin sin token ⇒ 401, `CUSTOMER` ⇒ 403; ni nombre, ni correo, ni
  contenido en registros — FR-027, V

### Implementation

- [ ] T099 [US10] [MIGRATION] `res/db/migration/V31__newsletter_contact.sql` (añadir; crear si US9 no existe):
  `contact_messages (id UUID PK, name VARCHAR(100) NOT NULL` no vacío, `email VARCHAR(254) NOT NULL, subject
  VARCHAR(150) NOT NULL` no vacío, `message VARCHAR(5000) NOT NULL` no vacío, `status VARCHAR(16) NOT NULL
  CHECK IN ('PENDING','HANDLED'), created_at TIMESTAMPTZ NOT NULL, handled_at TIMESTAMPTZ NULL`, `CHECK
  (status <> 'HANDLED' OR handled_at IS NOT NULL)`), índice `(status, created_at DESC)` — R15, data-model
- [ ] T100 [US10] [CODE] Módulo nuevo `contact/package-info.java` (`@ApplicationModule(allowedDependencies =
  {"platform"})`, `@NullMarked`); `contact/domain/ContactMessage.java` (formato de correo comprobado en el constructor, sin
  `identity.domain.Email`),
  `ContactMessageStatus.java`, `ContactMessageRepository.java` — R15
- [ ] T101 [US10] [CODE] `contact/application/ContactMessageService.java` y `ContactMessageAdminService.java`
  (`@PreAuthorize` ADMIN, listado paginado máx. 100, detalle, `markHandled` idempotente);
  `contact/scheduling/ContactMessageRetentionJob.java` (diario, `@SchedulerLock`, borra > 24 meses; cron en
  `res/application.yaml`) — R15, FR-028a
- [ ] T102 [US10] [CODE] `contact/web/` (`sendContactMessage`, `listContactMessages`, `getContactMessage`,
  `updateContactMessageStatus`) según `contracts/newsletter-contact.yaml`, DTO con `@Email @Size(max = 254)`
  y `contact/web/ContactMapper.java` (MapStruct);
  `contact/config/ContactSecurityConfiguration.java` (cadena anónima para el `POST`); cuota `CONTACT` (5/h por
  IP) en `platform/security/Quota.java` (**Modifica**) — R15, R17, R18
- [ ] T103 [US10] [SEED] `V13` (sección US10): un mensaje pendiente y uno atendido; documentar — FR-030
- [ ] T104 [US10] [DOC] Ejemplos de las 4 operaciones de contacto en `res/openapi/examples/contact.json`;
  contrato regenerado — FR-031

**Checkpoint**: quickstart 20; `ModularityTests` con `contact → {platform}`.

---

## Phase 13: User Story 11 - Solicitud de devolución (Priority: P3)

**Goal**: solicitudes de devolución con decisión del admin, recepción, reembolso idempotente por la pasarela y
reposición `RETURN` solo tras el reembolso.

**Independent Test**: con un pedido entregado, crear una solicitud; aceptarla; confirmar la recepción dos
veces y comprobar un solo reembolso y una sola reposición (quickstart 21–23).

### Tests

- [ ] T105 [US11] [TEST] `torder/domain/ReturnRequestTests.java` (unitario): transiciones válidas del diagrama
  de data-model y rechazo del resto (`decide` solo desde `PENDING`; `REJECTED` exige comentario; recepción
  desde `ACCEPTED`/`REFUND_FAILED`; `REFUNDED` sin efecto); `refund_amount = Σ unit_price × quantity > 0`;
  y en `torder/domain/OrderTests.java` (**Modifica**) el tope: `Σ refund_amount` de `REFUNDED` + nuevo ≤ total
  pagado — FR-025, FR-026, FR-026c
- [ ] T106 [P] [US11] [TEST] `torder/ReturnRequestIT.java` con `Clock` fijo: escenarios 1 (201 `PENDING`
  visible en `getOrder.returnRequests`), 2 (no entregado ⇒ 409 `order-not-delivered`; entregado hace > 10
  días ⇒ 409 `return-window-closed`, con el límite exacto: 10 días ⇒ 201, 10 días + 1 s ⇒ 409; de otro cliente ⇒ 404), 3 (mismas unidades en una solicitud pendiente, aceptada,
  reembolsada o con reembolso fallido ⇒ 409 `return-units-unavailable`), 4 (rechazada con comentario libera unidades); cantidad mayor que la comprada
  ⇒ 400; motivo fuera de la lista ⇒ 400; comentario > 1.000 ⇒ 400 — FR-025, FR-026, edge case
- [ ] T107 [P] [US11] [TEST] `torder/ReturnReceiptIT.java` con pasarela simulada: escenarios 5 (aceptar ⇒
  esperando recepción), 6 (recepción ⇒ `REFUNDED`, importe correcto, movimiento `RETURN` con `order_id`,
  stock +N, `product_metrics.in_stock` actualizado), 7 (pasarela falla ⇒ `REFUND_FAILED`, sin stock; reintento
  ⇒ `REFUNDED`); recepción repetida y dos concurrentes ⇒ un solo reembolso (misma clave
  `nameUUIDFromBytes("return-refund:" + id)`) y una sola reposición — FR-026a, FR-026b
- [ ] T108 [P] [US11] [TEST] `torder/ReturnRequestSecurityIT.java`: crear sin token ⇒ 401; rutas
  `/admin/return-requests/**` con `CUSTOMER` ⇒ 403; propiedad del pedido desde `sub` (anti IDOR, 404) — V

### Implementation

- [ ] T109 [US11] [MIGRATION] `res/db/migration/V32__return_requests.sql`: `return_requests (id UUID PK,
  order_id UUID NOT NULL REFERENCES orders` indexada, `customer_id UUID NOT NULL, reason VARCHAR(24) NOT NULL
  CHECK IN ('DAMAGED','WRONG_ITEM','NOT_AS_DESCRIBED','CHANGED_MIND'), customer_comment VARCHAR(1000) NULL,
  status VARCHAR(16) NOT NULL CHECK IN ('PENDING','ACCEPTED','REJECTED','REFUNDED','REFUND_FAILED'),
  admin_comment VARCHAR(1000) NULL` (obligatorio en `REJECTED`), `refund_amount NUMERIC(12,0) NOT NULL CHECK
  (> 0), refund_gateway_reference VARCHAR NULL` (obligatorio en `REFUNDED`), `refund_failure_count SMALLINT
  NOT NULL DEFAULT 0, created_at, decided_at, received_at, refunded_at, updated_at, version)`;
  `return_request_lines (return_request_id REFERENCES return_requests ON DELETE CASCADE, order_line_id
  REFERENCES order_lines, quantity SMALLINT NOT NULL CHECK (> 0), PRIMARY KEY (return_request_id,
  order_line_id))`; reemplaza `stock_movements_reason_ck` añadiendo `RETURN` — R16, data-model
- [ ] T110 [US11] [CODE] **Modifica (005)** `inventory/domain/MovementReason.java` (`RETURN`, con `order_id`) y
  fachada pública nueva `inventory/InventoryReturns.java` (`restock(UUID orderId, Map<UUID, Integer>
  quantities)`: movimiento `RETURN` y `ProductMetrics.updateInStock` en la misma transacción, reutilizando el
  mismo colaborador que T008) — R16, FR-026a
- [ ] T111 [US11] [CODE] `order/domain/ReturnRequest.java`, `ReturnRequestLine.java`, `ReturnReason.java`,
  `ReturnStatus.java`, `ReturnRequestRepository.java` (por pedido en una consulta; unidades comprometidas por
  línea en estados no `REJECTED`); **Modifica (006)** `order/domain/Order.java` con la comprobación del tope —
  R16, FR-026c
- [ ] T112 [US11] [CODE] `order/application/returns/ReturnRequestService.java` (`CUSTOMER`;
  `findCustomerOrderForUpdate`; `DELIVERED` y entrega por la fila `DELIVERED` de `order_status_changes` ≤
  `Duration.ofDays(10)`; validación de unidades) y `order/application/returns/AdminReturnRequestService.java`
  (`@PreAuthorize` ADMIN; listado paginado, detalle, `decide`, `confirmReceipt` en TX1 / llamada a
  `PaymentGateway.refund` fuera del bloqueo / TX2 idempotente, como
  `order/application/admin/AdminOrderService.java`); excepciones con tipos `order-not-delivered`,
  `return-window-closed`, `return-units-unavailable`, `return-request-state`, `refund-failed` (ADR-019) —
  R16
- [ ] T113 [US11] [CODE] `order/web/ReturnRequestController.java` (`createReturnRequest`),
  `order/web/AdminReturnRequestController.java` (`listReturnRequests`, `getReturnRequest`,
  `decideReturnRequest`, `confirmReturnReceipt`), DTO según `contracts/returns.yaml` (mapeo en
  `order/web/OrderMapper.java`); **Modifica (006)**
  `order/web/OrderDetailResponse.java` con `returnRequests[]` cargadas en una consulta por pedido — R16
- [ ] T114 [US11] [SEED] `V13` (sección US11): solicitudes pendiente, rechazada, aceptada, reembolsada (con
  movimiento `RETURN`) y con reembolso fallido sobre pedidos entregados de la semilla; documentar — FR-030
- [ ] T115 [US11] [DOC] Ejemplos de las 5 operaciones de `contracts/returns.yaml` y de `returnRequests` en
  `getOrder` (`res/openapi/examples/` de pedidos); contrato regenerado — FR-031

**Checkpoint**: quickstart 21–23; tests existentes de reembolso por cancelación verdes (feature 008 intacta).

---

## Phase 14: Polish & Cross-Cutting Concerns

- [ ] T116 [TEST] Simulación de sugerencias en `load-test/` (patrón de la feature 025) sobre la semilla: p95 <
  300 ms — SC-003
- [ ] T117 [DOC] Publicación **1.2.0**: `scripts/publish-api-docs.sh 1.2.0`, contrato final con
  `OpenApiContractIT`, sin `docs/api/acknowledgements/1.2.0.md` (sin cambios incompatibles) — FR-031, R20
- [ ] T118 [SEED] Revisión final de `V13` y `docs/seed-data.md`: cada estado y flujo de FR-030 tiene al menos un
  ejemplo y su id documentado; `./mvnw test -Dtest=SeedDataIT` y `ApiExamplesSeedIT` verdes — FR-030, SC-008
- [ ] T119 [TEST] `./mvnw verify` completo (cero advertencias, `ModularityTests`, `SchemaDriftIT`,
  `PublicContractTests`, `WalkthroughsIT`) y quickstart manual 1–23 — SC-001–SC-008

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (T001–T002)**: completadas (v9.0.0 aprobada el 2026-11-15); ya no bloquean US7, US9 ni US10.
- **Foundational (T003–T010)**: bloquea US1, US2, US3, US4, US6 y US8 (esquema `V28`) y la marca
  `available` de cualquier tarjeta.
- **US1 → US2**: US2 reutiliza los filtros nuevos de `ProductSpecifications` (T016) en los recuentos.
- **US3, US4, US6, US8**: tras Foundational; independientes entre sí, pero comparten
  `CatalogSecurityConfiguration`, `ProductDetailResponse` y `V13` (secuenciales en esos archivos).
- **US5**: tras Foundational; toca `ProductSpecifications`, `CatalogCache` y las respuestas de producto
  (después de US1/US2 para no chocar en esos archivos).
- **US7, US9, US10**: sin bloqueo por la enmienda (T001 completada). US10 depende de US9 solo por compartir
  `V31` (o lo crea).
- **US11**: tras Foundational (T008 para la reposición coherente con `product_metrics`); no depende de T001.
- **Polish**: tras las historias que se entreguen.

### Orden sugerido (plan)

1. T001–T002 completadas.
2. P1: Foundational → US1 → US2 → US3 → US4.
3. P2: US5 → US6, US8 → US7.
4. P3: US9, US10 → US11.
5. Semilla, ejemplos y contrato al cerrar cada fase; publicación 1.2.0 al final.

### Within Each User Story

- Tests antes que la implementación (deben fallar o no compilar).
- Migración → dominio → aplicación → web/seguridad → semilla → ejemplos y contrato.

---

## Parallel Opportunities

- T002 con cualquier fase.
- Foundational: T009–T010 (review) en paralelo con T007–T008 (inventory) tras T005–T006.
- Dentro de cada historia, las tareas `[TEST]` marcadas `[P]` en paralelo.
- Historias en paralelo solo en módulos distintos: US11 (`order`, `inventory`) con US3/US4/US6/US8
  (`catalog`); US9 (`newsletter`) con US10 (`contact`) salvo `V31`, `Quota` y `V13`.

### Parallel Example: User Story 11

```bash
# Tests de US11 tras T105:
Task: "T106 ReturnRequestIT en src/test/java/com/mangateca/api/order/ReturnRequestIT.java"
Task: "T107 ReturnReceiptIT en src/test/java/com/mangateca/api/order/ReturnReceiptIT.java"
Task: "T108 ReturnRequestSecurityIT en src/test/java/com/mangateca/api/order/ReturnRequestSecurityIT.java"
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Foundational (T003–T010).
2. US1 (T011–T020).
3. **STOP and VALIDATE**: quickstart 1–4, `SeedDataIT`, `./mvnw verify`.

### Incremental Delivery

1. P1 (US1–US4) → incremento entregable.
2. P2 (US5, US6, US8, US7) → entregable.
3. P3 (US9, US10) → entregable.
4. US11 en cualquier momento tras Foundational.
5. Cada fase cierra con semilla, ejemplos, contrato regenerado y `spec-reviewer`.

### Commits

- 2–4 commits agrupados por fase (Conventional Commits con los IDs, p. ej.
  `feat(catalog): add best-selling and rating sorts (T011-T020)`), sin trailers.
