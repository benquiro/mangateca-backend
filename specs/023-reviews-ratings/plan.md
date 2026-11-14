# Implementation Plan: Reviews & Ratings

**Branch**: `023-reviews-ratings` | **Date**: 2026-11-12 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/023-reviews-ratings/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

Un cliente que recibió un producto (orden `DELIVERED`) lo califica de 1 a 5 estrellas con un
comentario opcional; la reseña se publica de inmediato como compra verificada. Visitantes leen las
reseñas visibles de un producto publicado, y el detalle y el listado del catálogo muestran el
resumen de calificaciones. El autor edita o borra la suya; el administrador la oculta con motivo o
la vuelve a mostrar.

Decisiones clave (detalle en [research.md](research.md)):

1. **Módulo nuevo `review`** con dependencias `catalog`, `order`, `identity`; ningún módulo depende
   de él (R1).
2. **Resumen en el catálogo** por inversión de dependencia: puerto `catalog.ProductRatings`
   implementado por `review`, calculado en lectura con una consulta agregada por página (R2).
3. **Promedio** en el record `catalog.ProductRating`: `BigDecimal`, 1 decimal, `HALF_UP`, ausente
   sin reseñas (R3).
4. **Fachadas de solo lectura nuevas**: `order.CustomerPurchases` (elegibilidad y última entrega) e
   `identity.UserDisplayNames` (nombre visible actual por lote) (R4, R6).
5. **Rutas**: lectura anónima en `/products/{id}/reviews`; escrituras del cliente en
   `/users/me/reviews`; moderación en `/admin/reviews` y `PUT /admin/reviews/{id}/status` (R7).
6. **Concurrencia**: `UNIQUE (author_id, product_id)` + bloqueo pesimista en editar, borrar, ocultar
   y mostrar (R11).
7. **Semilla**: versión nueva `V7__reviews.sql` y sección «Reseñas» en `docs/seed-data.md` (R15).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7 con
`oauth2-resource-server`, MVC, Bean Validation), Spring Modulith 2.1.2, MapStruct, springdoc-openapi,
Lombok (solo entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V13__create_reviews.sql` (tabla `reviews`, 5
restricciones `CHECK`, 1 única, 3 índices). Versión semilla nueva `db/seed/V7__reviews.sql`.
V1–V12 y semilla V1–V6 intactas.

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring (`Review`, `ProductRating`);
`@SpringBootTest` + Testcontainers `@ServiceConnection` para escenarios, seguridad, semilla y
rendimiento; `TestSecurityConfiguration.TestTokens`; `@JdbcTest` para `ReviewMigrationIT`.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-005, lista de reseñas de un producto y listado del catálogo con
calificaciones en menos de 1 s con 100.000 reseñas y 10.000 productos. Listado del catálogo = sus
consultas actuales + 1 consulta agregada sobre los IDs de la página (índice parcial). Lista de
reseñas = 1 lectura de producto + 1 página + 1 `count` + 1 lote de nombres (R13).

**Constraints**: consistencia inmediata en listas y resúmenes (FR-024); ninguna lectura pública
expone `authorId` ni correo (SC-006); contratos del catálogo solo con campos añadidos; ninguna
consulta de `review` toca tablas de otro módulo.

**Scale/Scope**: 8 operaciones HTTP nuevas, 2 respuestas del catálogo con un campo nuevo, 1 módulo
con 1 entidad y 3 servicios de aplicación, 3 tipos públicos nuevos en otros módulos, 1 cadena de
seguridad, 1 migración, 1 versión semilla.

No quedan «NEEDS CLARIFICATION»: la spec tiene 5 clarificaciones y research.md (R1–R16) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Módulo vertical `review/{domain,application,web,config}` | ✅ |
| I | Límites verificados con Modulith | `review` → `catalog`, `order`, `identity`; sin ciclos (R1); `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | `CatalogProducts`, `ProductRatings`, `ProductRating` (raíz de `catalog`); `CustomerPurchases`, `ReceivedProduct` (raíz de `order`); `UserDisplayNames` (raíz de `identity`). Sin SQL sobre tablas ajenas ni FK entre módulos (R5, R13) | ✅ |
| I | Terceros como puerto | No hay integraciones nuevas | N/A |
| II | Invariantes en el dominio | `Review.create`, `edit`, `hide`, `show` (calificación, comentario, motivo, transiciones); `ProductRating` (conteos, promedio); `CHECK` en BD como respaldo | ✅ |
| II | Dinero / VO de negocio | Sin dinero; promedio en `BigDecimal` | N/A |
| III | APIs estables; sin dependencias nuevas | Spring Data (`@Lock`, JPQL, proyecciones), Bean Validation (restricción de clase), `java.time` | ✅ |
| III | DTO, VO y proyecciones como `record` | Peticiones, respuestas, vistas (`PublicReview`, `MyReview`, `ModeratedReview`, `ReviewableProduct`), `ProductRating`, `ReceivedProduct` | ✅ |
| III | Lombok solo en entidades, sin `@Data` | `Review` con `@Getter` y constructor protegido | ✅ |
| IV | Flyway versionado | `V13__create_reviews.sql` nueva; ninguna aplicada se modifica | ✅ |
| IV | `ddl-auto=validate`, `open-in-view=false` | Sin cambios; la entidad coincide con `V13` (`ReviewMigrationIT`) | ✅ |
| IV | Sin N+1 | Resúmenes por lote de IDs; nombres por lote; títulos y portadas por lote | ✅ |
| IV | `@Transactional` en aplicación, `readOnly` en consultas | `ReviewAuthorService`, `ReviewModerationService` (escritura); `ReviewQueryService` y `ReviewProductRatings` (`readOnly`); fachadas nuevas `readOnly` | ✅ |
| IV | DTO + MapStruct | `ReviewMapper` (nuevo) en `review.web`; `CatalogMapper` añade el mapeo de `rating` | ✅ |
| IV | Rutas plurales, sin verbos | `/products/{id}/reviews`, `/users/me/reviews`, `/users/me/reviewable-products`, `/admin/reviews`, sub-recurso singular `/admin/reviews/{id}/status` con `PUT` (R7) | ✅ |
| IV | Un único advice; `ProblemDetail` | Excepciones `ErrorResponseException` con `urn:mangateca:problem:review-*`; advice sin cambios (R9) | ✅ |
| IV | Listados paginados con máximo | Los 4 listados nuevos con `page`/`size` (20, máx. 100) (R12) | ✅ |
| IV | JSpecify | `package-info.java` `@NullMarked` en cada paquete de `review`; opcionales `@Nullable` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | Cadena `review` solo abre `GET/HEAD/OPTIONS /api/v1/products/*/reviews`; `/users/**` y `/admin/**` ya exigen token y rol; `@PreAuthorize` de clase en `ReviewAuthorService` (CUSTOMER) y `ReviewModerationService` (ADMIN), y de método en las consultas del cliente de `ReviewQueryService`, cuya lectura pública queda sin rol (R8) | ✅ |
| V | Acceso anónimo limitado | Solo lectura de reseñas públicas, permitida expresamente por V | ✅ |
| V | Anti IDOR / identidad del token | `authorId` del `sub`; editar y borrar filtran por `id` y `author_id` → 404 a otros (FR-007) | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests` + arranque; (2) unitarios de `Review` y `ProductRating`; (3) 401/403 por ruta, 404 ajeno, anónimo solo lectura; (4) flujo feliz de crear, leer, editar, borrar, moderar | ✅ |
| VI | Testcontainers; mocks solo en I/O | IT con PostgreSQL real; `Clock` fijo | ✅ |
| VI | Cero advertencias | Sin cambios en la configuración del compilador | ✅ |
| VII | Sin interfaces especulativas | `ProductRatings`: puerto público exigido por la frontera de módulos (excepción 1); el resto, clases concretas, `Repository` y MapStruct | ✅ |
| VII | Sin requisitos no pedidos | Sin votos de utilidad, respuestas, fotos, denuncias, ordenar el catálogo por calificación, `GET` de una reseña ni historial de moderación | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO de entrada con `@Valid` | Peticiones normalizadas en el constructor compacto y validadas; `@ValidStatusChange` (R10) | ✅ |
| Hig. | Sin PII en logs; métricas finitas | Sin logs de comentarios ni correos; sin métricas nuevas | ✅ |
| DoD | OpenAPI | [contracts/reviews.yaml](contracts/reviews.yaml) a contrastar con `/v3/api-docs` | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade 1 módulo, 1 tabla,
8 rutas, 1 puerto público en `catalog`, 2 fachadas de lectura y 1 cadena de seguridad; ninguna
dependencia, evento ni advice nuevo, y ningún contrato existente pierde o cambia campos.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Módulo `review` | Agregado propio con reglas de tres módulos; en `catalog` u `order` crea un ciclo (R1) | Meterlo en `catalog` (`catalog → order` y `order → catalog`) | 1 módulo más en Modulith |
| Interfaz `catalog.ProductRatings` | FR-014/FR-015 exigen el resumen en respuestas de `catalog`, que no puede depender de `review` (R2) | `catalog → review` (ciclo) o columnas desnormalizadas por eventos (mismo ciclo, estado duplicado) | 1 interfaz con 1 implementación; los `@WebMvcTest` de `catalog` simulan `ratingsOf` |
| `ProductRating` en `catalog` | Tipo del contrato del puerto con la regla de redondeo testeable (R3) | Record en `review` + mapeo a otro en `catalog` (2 tipos iguales) | La regla de cálculo vive en el módulo que la muestra |
| `CustomerPurchases` y `UserDisplayNames` | `review` necesita entregas y nombres sin tocar tablas ajenas (R4, R6) | SQL con `JOIN` a `orders` y `users` (rompe el Principio I) | 2 clases públicas de lectura |
| «Por reseñar» paginado en memoria | Tres filtros en tres módulos (R5) | `JOIN` nativo entre módulos | Carga los productos recibidos de un cliente (acotado por su historia) |
| Tres servicios en `review.application` | Autor (escritura propia), moderación (ADMIN) y consultas cambian por razones y roles distintos; un `@PreAuthorize` de clase por servicio | Un servicio único con `@PreAuthorize` por método (mezcla roles y transacciones) | 3 clases |
| Restricción `@ValidStatusChange` | `reason` obligatorio o prohibido según `status`, reportado en `errors[reason]` (R10) | Comprobar en el servicio y lanzar 400 a mano (validación después de la capa de aplicación) | 1 anotación + 1 validador |
| Cadena de seguridad `review` | Lectura anónima de `/products/*/reviews` sin que `catalog` conozca rutas ajenas (R8) | Añadir la ruta a `PUBLIC_CATALOG_PATHS` | 1 `SecurityFilterChain` más (`@Order(4)`) |
| Bloqueo pesimista | Edición concurrente con ocultación no debe revertir `HIDDEN` (R11) | `@Version` (añade un conflicto que la spec no define) | `SELECT … FOR UPDATE` por operación de escritura |
| Copias de `PageParams`/`PageResponse` | Convención vigente por módulo (R12) | Tipo compartido en `platform` (cambia 5 módulos) | 2 records duplicados |

## Project Structure

### Documentation (this feature)

```text
specs/023-reviews-ratings/
├── plan.md               # Este archivo
├── research.md           # Phase 0 (R1–R16)
├── data-model.md         # Phase 1
├── quickstart.md         # Phase 1
├── contracts/
│   └── reviews.yaml      # Phase 1: 8 operaciones nuevas + 2 respuestas ampliadas
├── checklists/
│   └── requirements.md   # /speckit-specify
└── tasks.md              # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V13__create_reviews.sql   # nuevo
src/main/resources/db/seed/V7__reviews.sql                # nuevo
docs/seed-data.md                                         # modificado: sección «Reseñas», código 0011

src/main/java/com/mangateca/api/
├── review/                                   # módulo nuevo
│   ├── package-info.java                     # @ApplicationModule(allowedDependencies = {"catalog","order","identity"})
│   ├── domain/
│   │   ├── Review.java                       # entidad: create, edit, hide, show
│   │   ├── ReviewStatus.java                 # VISIBLE, HIDDEN
│   │   ├── ReviewTransitionException.java    # transición inválida; la aplicación la traduce a 409
│   │   ├── RatingCountRow.java               # proyección (productId, rating, count)
│   │   ├── ReviewSpecifications.java         # filtros combinables del listado de moderación
│   │   └── ReviewRepository.java             # @Lock, páginas, agregado por lote, IDs reseñados
│   ├── application/
│   │   ├── ReviewAuthorService.java          # CUSTOMER: create, edit, delete
│   │   ├── ReviewModerationService.java      # ADMIN: list, changeStatus
│   │   ├── ReviewQueryService.java           # público, mis reseñas, por reseñar
│   │   ├── ReviewProductRatings.java         # implements catalog.ProductRatings
│   │   ├── PublicReview.java, MyReview.java, ModeratedReview.java, ReviewableProduct.java
│   │   ├── ReviewNotFoundException.java, ReviewProductUnavailableException.java,
│   │   │   ProductNotReceivedException.java, ReviewAlreadyExistsException.java,
│   │   │   ReviewStatusConflictException.java
│   ├── web/
│   │   ├── ProductReviewController.java      # GET /api/v1/products/{id}/reviews
│   │   ├── MyReviewController.java           # /api/v1/users/me/reviews[/{id}], /reviewable-products
│   │   ├── AdminReviewController.java        # /api/v1/admin/reviews, /{id}/status
│   │   ├── CreateReviewRequest.java, UpdateReviewRequest.java, ReviewStatusRequest.java,
│   │   │   ValidStatusChange.java, ValidStatusChangeValidator.java,
│   │   │   ProductReviewSearchRequest.java, AdminReviewSearchRequest.java
│   │   ├── PublicReviewResponse.java, MyReviewResponse.java, AdminReviewResponse.java,
│   │   │   ReviewableProductResponse.java
│   │   ├── PageParams.java, PageResponse.java
│   │   ├── CurrentUser.java                  # sub del JWT → UUID
│   │   └── ReviewMapper.java                 # MapStruct
│   └── config/ReviewSecurityConfiguration.java   # @Order(4), GET anónimo de reseñas
├── catalog/
│   ├── ProductRatings.java                   # nuevo: puerto público
│   ├── ProductRating.java                    # nuevo record público
│   ├── application/ProductQueryService.java  # modificado: + ratingsOf(ids), delega en el puerto
│   └── web/
│       ├── ProductController.java            # modificado: lista y detalle piden ratingsOf
│       ├── SeriesController.java             # modificado: volúmenes piden ratingsOf
│       ├── ProductSummaryResponse.java       # modificado: + rating {average?, count}
│       ├── ProductDetailResponse.java        # modificado: + rating {average?, count, distribution}
│       ├── RatingOverviewResponse.java, RatingSummaryResponse.java   # nuevos (StarCount anidado)
│       └── CatalogMapper.java                # modificado: toSummary/toDetail(Product, ProductRating)
├── order/
│   ├── CustomerPurchases.java                # nuevo: fachada pública de lectura
│   ├── ReceivedProduct.java                  # nuevo record público
│   └── domain/OrderRepository.java           # modificado (o repositorio de lectura nuevo): 2 consultas
├── identity/
│   ├── UserDisplayNames.java                 # nuevo: fachada pública de lectura
│   └── domain/UserRepository.java            # modificado: nombres por lote de IDs
│       domain/UserDisplayName.java           # nuevo: proyección (id, displayName)
└── platform/security/SecurityConfiguration.java  # solo el comentario del Customizer: «seis cadenas»

src/test/java/com/mangateca/api/
├── review/
│   ├── domain/ReviewTests.java               # unitario: invariantes y transiciones
│   ├── ReviewCreateIT.java                   # US1
│   ├── ProductReviewsIT.java                 # US2: lista pública, orden, resumen en catálogo
│   ├── MyReviewsIT.java                      # US3
│   ├── ReviewModerationIT.java               # US4
│   ├── ReviewableProductsIT.java             # US5
│   ├── ReviewConcurrencyIT.java              # creación simultánea; edición frente a ocultación
│   ├── ReviewSecurityIT.java                 # 401/403/404 ajeno; anónimo solo GET
│   └── ReviewPerformanceIT.java              # SC-005
├── catalog/ProductRatingTests.java           # unitario: promedio, redondeo, vacío
├── persistence/ReviewMigrationIT.java        # V13: CHECK, única, índices
└── platform/seed/SeedDataIT.java             # modificado: escenarios de reseñas y resúmenes vs SQL
```

**Structure Decision**: módulo vertical nuevo `review` con `domain`, `application`, `web` y
`config`, y tipos públicos mínimos en la raíz de `catalog`, `order` e `identity`. `/api/v1/users/**`
y `/api/v1/admin/**` de `SecurityConfiguration` ya cubren las rutas autenticadas. La ubicación
exacta de las consultas nuevas de `order` (repositorio existente o uno de lectura) se fija en
`/speckit-tasks` según el tamaño de `OrderRepository`.

### Archivos existentes que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `catalog/application/ProductQueryService.java` | 003/004 | + `ratingsOf(Collection<UUID>)`, que delega en `ProductRatings`; `search`, `detail` y `volumes` no cambian | No |
| `catalog/web/ProductController.java`, `SeriesController.java` | 003 | Piden `ratingsOf` con los IDs de la página o del producto y lo pasan al mapper | Aditivo (ver respuestas) |
| `catalog/web/ProductControllerTests.java`, `SeriesControllerTests.java` | 003 | Simulan `ratingsOf` | No (test) |
| `catalog/application/ProductQueryServiceIT.java` | 003 | `@MockitoBean ProductRatings` (el `@DataJpaTest` solo importa `ProductQueryService`) | No (test) |
| `catalog/web/ProductSummaryResponse.java` | 003 | + `rating` | Aditivo (`GET /products`, `GET /series/{id}/volumes`) |
| `catalog/web/ProductDetailResponse.java` | 003 | + `rating` | Aditivo (`GET /products/{id}`) |
| `catalog/web/CatalogMapper.java` | 003 | Mapeo con el resumen | No |
| `order/domain/OrderRepository.java` | 007 | + existencia de entrega y última entrega por producto | No |
| `identity/domain/UserRepository.java` | 002 | + nombres por lote | No |
| `platform/security/SecurityConfiguration.java` | 020 | Comentario: el `Customizer` llega a seis cadenas | No |
| `docs/seed-data.md` | 011 | + sección «Reseñas», código de entidad `0011` | No |
| `SeedDataIT.java` | 011 | + aserciones de reseñas | No (test) |

Los tests de catálogo existentes que comparan el JSON completo de lista o detalle se ajustan al
campo nuevo en `/speckit-tasks`.

## Escenarios semilla (CLAUDE.md, desde la feature 011)

Versión nueva `src/main/resources/db/seed/V7__reviews.sql` (R15), con IDs
`5eed0000-0011-4000-8000-NNNNNNNNNNNN`. Añade, sobre órdenes `DELIVERED` existentes y las que falten:

| Escenario (FR-025) | Contenido |
|--------------------|-----------|
| Producto `P` con varias reseñas visibles | ≥ 3 reseñas visibles de clientes distintos con al menos 3 calificaciones distintas (p. ej. 5, 4, 2) |
| Reseña editada | Una de `P` con `edited_at` posterior a `created_at` |
| Reseña oculta con motivo | Una de `P` en `HIDDEN`, ocultada por `admin@mangateca.com` con motivo |
| Producto publicado sin reseñas | `Q`, `PUBLISHED`, sin ninguna reseña |
| Cliente con producto recibido sin reseñar | Cliente con orden `DELIVERED` de `R` y sin reseña de `R` |
| Cliente con producto pagado o enviado sin entregar | Cliente con orden `PAID` o `SHIPPED` de `S` y sin ninguna `DELIVERED` de `S` |

`seed.assert_invariants()` se reemplaza para comprobar además: autor `CUSTOMER` con orden `DELIVERED`
que contiene el producto, campos de ocultación coherentes con el estado, calificación 1..5 y
unicidad autor-producto. `docs/seed-data.md` documenta cada escenario con su ID, cliente y el
resumen esperado de `P`. `SeedDataIT` comprueba los escenarios y que los resúmenes coinciden con un
cálculo SQL independiente (SC-003).

La carga completa de la semilla (V1–V7, con la migración `V13`) MUST pasar antes del commit.

## Complexity Tracking

Sin violaciones de la Constitución. Única abstracción nueva: la interfaz `catalog.ProductRatings`,
justificada por la frontera de módulos (Principio VII, excepción 1) en la tabla de trade-offs.
