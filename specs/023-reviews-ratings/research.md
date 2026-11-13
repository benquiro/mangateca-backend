# Research: Reviews & Ratings

**Feature**: 023-reviews-ratings | **Fecha**: 2026-11-12 | **Constitución**: v6.0.0

Cada decisión resuelve una incógnita del Technical Context de [plan.md](plan.md). Las rutas de
código son relativas a `src/main/java/com/mangateca/api/`.

## R1. Módulo nuevo `review` y dirección de dependencias

- **Decision**: módulo vertical nuevo `review` con `allowedDependencies = {"catalog", "order",
  "identity"}`. Ningún módulo existente depende de `review`.
- **Rationale**: la reseña es un agregado propio (estados, moderación, unicidad) que cambia por
  razones distintas a las del producto o la orden. Necesita leer tres módulos: estado, título y
  portada del producto (`catalog`), entregas del cliente (`order`) y nombre visible (`identity`).
  Hoy `order → catalog, inventory, cart`; `catalog` e `identity` no dependen de nadie, así que
  `review → catalog, order, identity` no crea ciclos.
- **Alternatives considered**:
  - Dentro de `catalog`: obligaría a `catalog → order`, ciclo con `order → catalog`.
  - Dentro de `order`: la elegibilidad vive ahí, pero la lectura pública por producto y el resumen
    en el catálogo no son responsabilidad de la orden, y `catalog` seguiría necesitando el resumen.

## R2. Resumen de calificaciones en las respuestas del catálogo (FR-014, FR-015)

- **Decision**: puerto público en la raíz de `catalog`: interfaz `catalog.ProductRatings` con
  `Map<UUID, ProductRating> findByProductIds(Collection<UUID>)` y el record
  `catalog.ProductRating`. `review` lo implementa (`review.application.ReviewProductRatings`) con
  una única consulta agregada. Punto de integración en `catalog`: `ProductQueryService` devuelve hoy
  entidades `Product` y los controladores las mapean con `CatalogMapper`; sus firmas actuales no
  cambian. Se añade `ProductQueryService.ratingsOf(Collection<UUID>)`, que delega en el puerto;
  `ProductController` (lista y detalle) y `SeriesController` (volúmenes) lo llaman con los IDs de la
  página o del producto y pasan el resumen al mapper (`toSummary(Product, ProductRating)`,
  `toDetail(Product, ProductRating)`). Un producto sin reseñas visibles no aparece en el mapa y se
  representa con `ProductRating.empty()`. Los `@WebMvcTest` `ProductControllerTests` y
  `SeriesControllerTests` simulan ese método nuevo.
- **Rationale**: inversión de dependencia exigida por la frontera de módulos (Principio I y VII,
  excepción 1: fachada pública expuesta a otros módulos). `catalog` sigue sin depender de nadie a
  nivel de tipos; `review → catalog` ya existe. Cálculo en lectura: consistencia inmediata
  (FR-024, SC-004) sin columnas desnormalizadas.
- **Alternatives considered**:
  - `catalog` depende de `review`: ciclo (`review → catalog`).
  - Columnas desnormalizadas en `products` actualizadas por eventos de `review`: el listener en
    `catalog` referenciaría el tipo de evento de `review` (mismo ciclo) y duplica estado que puede
    divergir.
  - Endpoint de resumen aparte y que el frontend lo combine: incumple FR-014/FR-015 (el detalle y
    el listado MUST incluirlo) y añade N peticiones por página.

## R3. Promedio y distribución (FR-014)

- **Decision**: `ProductRating` se construye con `ProductRating.of(Map<Integer, Long> countsByStars)`;
  una clave ausente vale 0 y una clave fuera de 1..5 lanza `IllegalArgumentException`. Invariantes
  en el constructor compacto: conteos ≥ 0, `count` = suma de la distribución, distribución con
  exactamente las claves 1..5. `average` = `sum(stars × count) / count` en
  `BigDecimal` con `setScale(1, RoundingMode.HALF_UP)`; `null` si `count = 0`.
- **Rationale**: la regla de redondeo (mitad hacia arriba) y el caso vacío son la lógica con riesgo
  de SC-003; un record con fábrica es testeable sin Spring ni BD (VI.2). El record vive en
  `catalog` porque es el contrato del puerto (R2); así no hay un tipo duplicado ni un mapeo extra.
- **Alternatives considered**: `AVG(rating)` + `ROUND` en SQL: redondeo de PostgreSQL sobre
  `numeric` es mitad lejos de cero (igual para positivos), pero deja la regla fuera de un test
  unitario y exige una segunda consulta para la distribución.

## R4. Elegibilidad y fecha de entrega (FR-002, FR-023)

- **Decision**: fachada pública nueva `order.CustomerPurchases` (`@Service`, `readOnly`):
  - `boolean hasReceived(UUID customerId, UUID productId)`: existe una orden del cliente en
    `DELIVERED` con una línea de ese producto.
  - `List<ReceivedProduct> findReceivedProducts(UUID customerId)`: por producto, la fecha de
    entrega más reciente = `max(order_status_changes.changed_at)` con `status = 'DELIVERED'` de las
    órdenes `DELIVERED` del cliente. `ReceivedProduct(UUID productId, Instant lastDeliveredAt)` es
    un record en la raíz de `order`.
- **Rationale**: la entrega solo se registra en `order_status_changes` (no hay `delivered_at` en
  `orders`). `DELIVERED` es final (feature 008), así que la elegibilidad no se revoca. Ninguna
  consulta de `review` toca tablas de `order` (Principio I, igual que 021 R1). El índice
  `orders_customer_created_idx (customer_id, …)` acota la búsqueda por cliente.
- **Alternatives considered**: guardar en la reseña el ID de la orden que la habilita: la spec no
  lo pide, y la unicidad es por producto, no por orden.

## R5. «Productos por reseñar» paginados (FR-023)

- **Decision**: `ReviewQueryService.reviewableProducts` combina en memoria:
  `CustomerPurchases.findReceivedProducts` − productos que el cliente ya reseñó (consulta propia por
  `author_id`) → `CatalogProducts.findSaleInfoById` → solo `PUBLISHED` → orden por
  `lastDeliveredAt DESC, productId` → `PageImpl` con la página pedida.
- **Rationale**: los tres filtros viven en tres módulos y no se puede unir por SQL sin violar el
  Principio I. El conjunto está acotado por los productos distintos que un cliente recibió en toda su
  historia (decenas o cientos), así que el costo es bajo y la respuesta sí está paginada con máximo
  (Principio IV).
- **Alternatives considered**: consulta nativa con `JOIN` sobre `orders`, `products` y `reviews`:
  más rápida a gran escala pero rompe la frontera de módulos.

## R6. Nombre visible del autor (FR-013, FR-018)

- **Decision**: fachada pública nueva `identity.UserDisplayNames` (`@Service`, `readOnly`) con
  `Map<UUID, String> findByIds(Collection<UUID>)`, una consulta por página. La reseña guarda solo
  `author_id`; el nombre se resuelve en cada lectura.
- **Rationale**: el edge case exige mostrar el nombre **actual**. Una consulta por lote evita N+1.
  Las cuentas no se borran (features 002, 010), así que un autor sin nombre es una violación de
  invariante y produce 500.
- **Alternatives considered**: copiar el nombre en la reseña: quedaría desactualizado al cambiarlo
  (feature 009).

## R7. Rutas HTTP

- **Decision**:

  | Operación | Ruta | Acceso |
  |-----------|------|--------|
  | Reseñas visibles de un producto | `GET /api/v1/products/{productId}/reviews` | anónimo |
  | Mis reseñas | `GET /api/v1/users/me/reviews` | CUSTOMER |
  | Crear | `POST /api/v1/users/me/reviews` (cuerpo con `productId`) | CUSTOMER |
  | Editar | `PUT /api/v1/users/me/reviews/{reviewId}` | CUSTOMER (autor) |
  | Borrar | `DELETE /api/v1/users/me/reviews/{reviewId}` | CUSTOMER (autor) |
  | Productos por reseñar | `GET /api/v1/users/me/reviewable-products` | CUSTOMER |
  | Listado de moderación | `GET /api/v1/admin/reviews` | ADMIN |
  | Ocultar / mostrar | `PUT /api/v1/admin/reviews/{reviewId}/status` | ADMIN |

- **Rationale**: escrituras del cliente bajo `users/me` (convención de `users/me/addresses`): la
  identidad sale del token y una reseña ajena responde 404 (FR-007). La visibilidad es una propiedad
  única manipulada con `PUT` sobre un sub-recurso singular, como `PUT /admin/products/{id}/status`;
  sin verbos `/hide` o `/show` (Principio IV). Sin `GET` de una reseña individual: la spec no lo
  pide (VII).
- **Alternatives considered**: `POST /api/v1/products/{id}/reviews` para crear: mezcla en la misma
  ruta lectura anónima y escritura de cliente, y separa la creación de la edición.

## R8. Seguridad

- **Decision**:
  - Cadena nueva `review.config.ReviewSecurityConfiguration` `@Order(4)` con `permitAll` solo para
    `GET`, `HEAD`, `OPTIONS` en `/api/v1/products/*/reviews`, con el mismo patrón que
    `CatalogSecurityConfiguration` e `InventorySecurityConfiguration`. El `Customizer<HttpSecurity>`
    de 020 (límite de tasa y cabeceras) se aplica solo a la nueva cadena.
  - `/api/v1/users/**` (cadena principal: CUSTOMER o ADMIN) y `/api/v1/admin/**` (ADMIN) ya cubren el
    resto. `@PreAuthorize("hasRole('CUSTOMER')")` de clase en `ReviewAuthorService` da 403 al
    administrador (FR-001); `@PreAuthorize("hasRole('ADMIN')")` de clase en
    `ReviewModerationService`. `ReviewQueryService` sirve también la lectura anónima, así que no
    lleva `@PreAuthorize` de clase: `myReviews` y `reviewableProducts` llevan
    `@PreAuthorize("hasRole('CUSTOMER')")` de método y `productReviews` ninguno.
  - Identidad desde `sub` del JWT con un helper paquete-privado `review.web.CurrentUser` (patrón de
    `identity/web/CurrentUser` y `order/web/TokenClaims`).
- **Rationale**: el patrón `/api/v1/products/*` de `catalog` coincide con un único segmento, así que
  no captura `/products/{id}/reviews`. La constitución permite lectura anónima de reseñas públicas
  (V). La cadena vive en el módulo dueño de la ruta.
- **Alternatives considered**: añadir la ruta a `PUBLIC_CATALOG_PATHS`: obliga a `catalog` a conocer
  una ruta de `review`.

## R9. Errores

- **Decision**: excepciones `ErrorResponseException` en `review.application`, tipo
  `urn:mangateca:problem:<kebab>`:

  | Excepción | Estado | `type` | Caso |
  |-----------|--------|--------|------|
  | `ReviewNotFoundException` | 404 | `about:blank` | reseña ajena o inexistente; producto no publicado o inexistente en la lectura pública |
  | `ReviewProductUnavailableException` | 409 | `review-product-unavailable` | crear o editar con producto no `PUBLISHED` o inexistente (FR-004) |
  | `ProductNotReceivedException` | 409 | `review-product-not-received` | sin orden `DELIVERED` con el producto (FR-002) |
  | `ReviewAlreadyExistsException` | 409 | `review-already-exists` | segunda reseña del mismo producto (FR-003) |
  | `ReviewStatusConflictException` | 409 | `review-status-conflict` | editar una oculta (FR-008); ocultar una oculta o mostrar una visible (FR-021) |

  Validación: 400 con `errors[{field, message}]` del `GlobalExceptionHandler` existente.
- **Rationale**: el proyecto usa 409 para reglas de negocio y no usa 422; los `type` distintos
  permiten al frontend distinguir cada caso. 403 queda reservado al rol.
- **Orden de comprobación al crear**: validación → producto `PUBLISHED` → recibido → duplicado. Al
  editar: reseña propia (404) → no oculta (409 estado) → producto `PUBLISHED` (409 no disponible).

## R10. Normalización y validación de entrada (FR-005, FR-019)

- **Decision**: los records de entrada normalizan en su constructor compacto (`strip()`; vacío →
  `null`) y Bean Validation valida el valor normalizado: `rating` `@NotNull @Min(1) @Max(5)`,
  `comment` `@Size(max = 2000)`. `ReviewStatusRequest(status, reason)`: `status` `@NotNull`;
  restricción de clase `@ValidStatusChange` que exige `reason` 1..500 si `status = HIDDEN` y su
  ausencia si `VISIBLE`, reportando el error en la propiedad `reason`.
- **Rationale**: «hasta 2000 caracteres tras recortar» exige recortar antes de validar; hacerlo en
  el record mantiene `@Valid` antes de la capa de aplicación (Higiene Operacional). La restricción
  de clase con `addPropertyNode("reason")` produce `errors[reason]` con el handler existente. Un
  `reason` enviado al mostrar se rechaza en lugar de ignorarse en silencio.
- El dominio (`Review`) repite las invariantes (II): un objeto inválido no puede existir aunque se
  construya sin pasar por HTTP.

## R11. Concurrencia (FR-003, edge cases)

- **Decision**:
  - Unicidad: `UNIQUE (author_id, product_id)` (`reviews_author_product_uk`). El servicio comprueba
    antes con `existsByAuthorIdAndProductId` y guarda con `saveAndFlush`; una
    `DataIntegrityViolationException` con ese nombre de constraint se traduce a
    `ReviewAlreadyExistsException`.
  - Editar, borrar, ocultar y mostrar cargan la reseña con `@Lock(PESSIMISTIC_WRITE)`.
- **Rationale**: dos creaciones simultáneas pasan la comprobación previa; solo la constraint lo
  garantiza. Hibernate actualiza todas las columnas: sin bloqueo, una edición concurrente con una
  ocultación podría reescribir `status = VISIBLE`. Con `SELECT … FOR UPDATE` la segunda operación ve
  el estado ya cambiado y aplica FR-008/FR-021 («el estado oculto prevalece»).
- **Alternatives considered**: `@Version`: obliga a un tercer tipo de conflicto (versión obsoleta)
  que la spec no define.

## R12. Paginación y orden

- **Decision**: copias propias de `PageParams` y `PageResponse` en `review.web` (convención de cada
  módulo: tamaño 20, máximo 100, fuera de rango → 400). Orden:
  - Público: parámetro `sort` con lista blanca `createdAt,desc` (defecto), `rating,desc`,
    `rating,asc`; desempate `createdAt DESC, id DESC` (FR-012).
  - Mis reseñas y moderación: `createdAt DESC, id DESC`.
  - Por reseñar: `lastDeliveredAt DESC, productId` (R5).
- **Rationale**: misma convención que `ProductSearchRequest` (patrón + lista blanca) y que los
  listados existentes.

## R13. Esquema e índices (SC-005)

- **Decision**: migración `V13__create_reviews.sql` con la tabla `reviews` (ver
  [data-model.md](data-model.md)) y los índices:
  - `reviews_author_product_uk` `UNIQUE (author_id, product_id)`: unicidad, «mis reseñas» y
    exclusión de reseñados.
  - `reviews_product_created_idx (product_id, created_at DESC, id DESC)`: lista pública por defecto
    y filtro por producto del administrador.
  - `reviews_product_rating_visible_idx (product_id, rating) WHERE status = 'VISIBLE'`: resumen por
    lote de IDs (solo índice).
  - `reviews_created_idx (created_at DESC, id DESC)`: listado de moderación sin filtros.
  - Sin claves foráneas a `products` ni `users`: convención del proyecto entre módulos
    (`order_lines.product_id` y `orders.customer_id` tampoco las tienen).
- **Rationale**: el listado del catálogo añade una consulta agregada sobre ≤ 100 IDs; la lista de
  reseñas por producto filtra por un producto (decenas a miles de filas). `ReviewPerformanceIT`
  mide SC-005 con 100.000 reseñas y 10.000 productos.

## R14. Transacciones e instantes

- **Decision**: `@Transactional` en los servicios de `review.application`, `readOnly = true` en
  consultas. `created_at`, `edited_at` y `hidden_at` como `Instant` del `Clock` inyectado
  (`TIMESTAMPTZ`). IDs con `UUID.randomUUID()` en Java; la entidad implementa `Persistable<UUID>`
  como `Order`.
- **Rationale**: convenciones vigentes; el `Clock` fijo es la única sustitución en tests.

## R15. Datos semilla (CLAUDE.md, FR-025)

- **Decision**: versión semilla nueva `db/seed/V7__reviews.sql` con código de entidad `0011` para
  reseñas, y las órdenes `DELIVERED` que falten (con líneas e historial `DELIVERED`, siguiendo el
  patrón de `V4`) para que al menos tres clientes distintos hayan recibido el mismo producto.
  Escenarios: ver la sección «Escenarios semilla» de [plan.md](plan.md). `seed.assert_invariants()`
  se reemplaza añadiendo: toda reseña tiene un autor `CUSTOMER` con una orden `DELIVERED` que
  contiene el producto; los campos de ocultación son coherentes con el estado; calificación 1..5.
- **Rationale**: la feature añade la entidad Reseña y sus estados; la semilla debe mostrar cada uno.

## R16. Auditoría y eventos

- **Decision**: sin eventos de dominio ni registros en `audit` (Clarifications 2026-11-12, FR-019 y
  FR-020). La moderación vigente queda en la propia reseña.
