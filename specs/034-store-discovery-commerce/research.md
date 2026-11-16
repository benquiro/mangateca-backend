# Research: Descubrimiento, comercio y fidelización de la tienda

**Feature**: `034-store-discovery-commerce` | **Fecha**: 2026-11-15 | **Spec**: [spec.md](spec.md)

Cada decisión parte del código actual (rutas `src/main/java/com/mangateca/api/…`). No hay «NEEDS
CLARIFICATION» abiertos: la spec tiene 7 clarificaciones y este documento resuelve el resto.

## R1. Límites de módulo: el catálogo no puede leer ventas, stock ni reseñas

**Hecho**: `catalog` solo depende de `platform` e `identity`; `order`, `inventory` y `review` dependen
de `catalog` (no al revés). Las valoraciones ya cruzan la frontera con el puerto `catalog.ProductRatings`,
implementado en `review.application.ReviewProductRatings`.

**Decisión**: una **proyección propia del catálogo**, tabla `product_metrics` (una fila por producto:
`in_stock`, `units_sold_30d`, `rating_count`, `rating_sum`), escrita por los módulos dueños del dato a
través de una fachada pública del catálogo, `catalog.ProductMetrics`:

| Columna | Quién escribe | Cuándo | Consistencia |
|---------|---------------|--------|--------------|
| `in_stock` | `inventory` | en la misma transacción que cambia `quantity` (reserva, liberación, ajuste, devolución) | inmediata (FR-005) |
| `rating_count`, `rating_sum` | `review` | en la misma transacción que crea, edita, oculta o muestra una reseña (recalcula el agregado del producto) | inmediata (FR-002) |
| `units_sold_30d` | trabajo programado del catálogo vía el puerto `catalog.RecentProductSales` (implementado en `order`) | cada hora | ≤ 1 h (FR-001) |

Cada escritura es un `INSERT … ON CONFLICT (product_id) DO UPDATE SET <solo su columna>`, de modo que
los tres escritores no compiten por la entidad ni por `@Version`.

**Alternativas descartadas**:
- Subconsultas nativas del catálogo sobre `orders`, `stock_levels` o `reviews`: rompe el principio I a
  nivel de datos y acopla el SQL del catálogo al esquema de otros tres módulos.
- Columnas en `products`: cada escritura tocaría la fila versionada que edita el administrador
  (conflictos de bloqueo optimista) y mezcla datos de catálogo con datos operativos.
- Eventos asíncronos (`@ApplicationModuleListener`): introducen retraso en stock y valoraciones, que la
  spec exige sin retraso.

## R2. «Más vendidos» (FR-001)

**Hecho**: `order.domain.OrderReportRepository` (`:13-33`) ya cuenta unidades de pedidos `PAID`,
`SHIPPED` y `DELIVERED`, fechadas por la fila `PAID` del historial (`order_status_changes`), para el
informe de administración.

**Decisión**: `order` implementa `catalog.RecentProductSales.unitsSoldSince(Instant)` reutilizando esa
consulta (devuelve `Map<UUID, Long>`). `catalog.scheduling.ProductSalesRefreshJob` (`@Scheduled` cada
hora + `@SchedulerLock`, como `AbandonedCartCleanupJob`) reemplaza `units_sold_30d` en una transacción:
fija las unidades devueltas y pone 0 en el resto, y al confirmar sube una generación nueva `SALES` de
`SharedGenerations`. Las páginas con `sort=bestSelling` añaden `SALES` a su clave de caché, así que el
retraso máximo es el intervalo del trabajo (≤ 1 h, FR-001) y no se le suma el TTL de 10 min. La migración y la semilla calculan el valor inicial con
el mismo criterio, así que el orden funciona desde el primer arranque.

**Orden**: `units_sold_30d DESC, first_published_at DESC, id` (empates de la spec). Los productos sin fila
cuentan 0 (`coalesce`).

**Implementación del orden con Criteria**: entity join de JPA 3.2 (`root.join(ProductMetric.class,
JoinType.LEFT)` con `on`), compatible con la paginación en dos pasos de `ProductRepository` (`:66-76`):
el orden solo afecta al paso de identificadores.

## R3. «Mejor valorados» (FR-002)

**Hecho**: la valoración que muestra el producto se calcula en `review` (`ReviewRepository:45-50`, solo
`VISIBLE`) y se sirve desde `review.product-ratings` (`RatingCache`), invalidada por la generación
`RATINGS` de `SharedGenerations`.

**Decisión**: el orden usa `rating_sum / rating_count` de `product_metrics`, con el mismo redondeo que
`RatingOverviewResponse.average` (el valor se redondea en SQL con la misma escala que el DTO, para que el
orden y el valor mostrado no difieran por decimales). Orden:
`(rating_count >= 3) DESC, average DESC, first_published_at DESC, id`. Los productos sin reseñas o con
menos de 3 van después de los que alcanzan el mínimo, también ordenados por media (edge case: aparecen,
no se excluyen).

**Caché**: las páginas ordenadas por valoración añaden a su clave la generación `RATINGS` además de la de
`CATALOG`, para que el orden no quede atrás del valor mostrado.

## R4. Rango de publicación y «solo disponibles» (FR-003, FR-004, FR-005)

- `publishedFrom` / `publishedTo` (`LocalDate`, ISO, inclusivos) sobre `Product.publicationDate`.
  `publishedFrom > publishedTo` → 400 con la validación de clase, como `@ValidPriceRange`.
- `available=true` filtra `product_metrics.in_stock = true`; `false` o ausente no filtra (edge case).
- Cada tarjeta del listado añade `available` (boolean). Se lee de `product_metrics` por los ids de la
  página **después** de la caché (como las valoraciones), con una sola consulta por página, así que la
  marca nunca queda vieja por la caché. Las páginas con `available=true` no usan la caché de páginas: su
  conjunto depende del stock, que cambia sin subir la generación `CATALOG` (mismo criterio que R6).
  Criterio idéntico a `StockAvailabilityService` (`PUBLISHED` y `quantity > 0`): el listado solo contiene
  publicados y `in_stock` es `quantity > 0`.

## R5. Ofertas y precio efectivo (FR-012–FR-014a)

**Hecho**: el carrito no fija precio: lee `CatalogProducts.findSaleInfoById` en cada consulta
(`CartQueryService:63-90`); el pedido fija `OrderLine` con ese mismo precio y lanza
`OrderTotalChangedException` si difiere del `expectedTotal` (`OrderCheckoutService:84-121`). La caché del
catálogo tiene TTL de 10 min.

**Decisión**:
1. Tabla `product_offers` en `catalog` (precio de venta, precio anterior, `starts_at`, `ends_at`, periodo
   semiabierto `[starts_at, ends_at)`). Una oferta está vigente si `starts_at <= now < ends_at` con el
   `Clock` del sistema (FR-014): sin trabajos al inicio o fin.
2. **Un único punto de precio**: `CatalogProducts.findSaleInfoById` devuelve el precio efectivo en el
   instante de la llamada. Carrito y pedido no cambian: el carrito lo muestra al consultarlo y el pedido
   lo fija al crearse (escenarios 5 y 6). Si la oferta termina entre la consulta del carrito y la
   creación del pedido, el 409 existente `OrderTotalChangedException` protege al cliente.
3. En listado y ficha, `price` pasa a ser el precio efectivo y se añade `offer {salePrice,
   previousPrice, endsAt}` (nulo sin oferta vigente). Campo aditivo (FR-029).
4. **Exactitud frente a la caché** (SC-006): las entradas cacheadas guardan las ventanas de oferta del
   producto (no un precio resuelto) y la respuesta se resuelve con el `Clock` al servirla. Las consultas
   cuyo **conjunto o orden** depende del precio efectivo (`onSale=true`, `minPrice`/`maxPrice`,
   `sort=price`) no usan la caché de páginas. El resto de páginas sí la usa, y cualquier cambio de
   ofertas del administrador sube la generación `CATALOG`.
5. **No solapamiento**: comprobación en la aplicación (409 `offer-overlap`, mensaje claro) y restricción
   `EXCLUDE USING gist (product_id WITH =, tstzrange(starts_at, ends_at) WITH &&)` como respaldo ante
   concurrencia (extensión `btree_gist`, incluida en la imagen oficial `postgres:18`; no es una
   dependencia Maven). `SQLState 23P01` se traduce al mismo 409.
6. Validación: `previousPrice > salePrice` y `endsAt > startsAt` en el constructor del dominio
   (`ProductOffer`) y en el DTO (400 por campo).

**Alternativas descartadas**:
- Trabajo programado que cambie `products.price` al inicio y fin: viola FR-014 (sin procesos) y pierde el
  precio normal si el trabajo falla.
- Clave de caché con la «época» de ofertas (número de bordes ya pasados): exacta, pero exige un
  componente en memoria sincronizado entre instancias; la exclusión de tres variantes de consulta es más
  simple con el volumen actual.
- Fijar el precio en la línea del carrito: contradice el escenario 6 (el carrito ya mostraba el precio
  normal).

## R6. Recuentos por filtro (FR-006)

**Decisión**: `GET /api/v1/product-facets` acepta los mismos filtros que el listado (sin `page`, `size`
ni `sort`) y ejecuta 5 consultas Criteria con `ProductSpecifications`: total con todos los filtros, y una
por grupo (género, autor, editorial, serie) con todos los filtros **excepto el de ese grupo**, agrupando
por id y nombre. Cada grupo se acota a 50 opciones (`count DESC, name, id`, `LIMIT 50`; principio IV);
si el filtro del grupo está activo y su opción queda fuera, ocupa el último puesto (una consulta puntual
más por id). Solo productos publicados; los grupos sin productos no aparecen (edge case). El total
reutiliza exactamente la especificación del listado, así que coincide con `totalElements` (SC-004).

**Caché**: región nueva `catalog.product-facets` (Caffeine, clave = filtros normalizados + generación
`CATALOG`), con las mismas exclusiones que R5 (precio) y además `available=true` (el stock cambia sin
subir la generación).

**Alternativa descartada**: devolver los recuentos dentro de la respuesta del listado: cambia el coste de
cada página aunque el cliente no los pida, y la spec permite 2 consultas (SC-002).

## R7. Sugerencias de búsqueda (FR-007, SC-003)

**Hecho**: la base ya tiene `unaccent`, `pg_trgm` y `catalog_normalize()` (`V3`), y `to_tsvector('simple',
…)` con GIN (`V20`).

**Decisión**: `GET /api/v1/search-suggestions?q=` devuelve `{titles[≤5], authors[≤5], series[≤5]}`.
Coincidencia por **prefijo de palabra** con `to_tsvector('simple', catalog_normalize(name)) @@
to_tsquery('simple', '<w1>:* & <w2>:*')`: cada palabra es prefijo («on pi» encuentra «One Piece»). Índices GIN
de expresión nuevos sobre `products.title`, `authors.name` y `series.name`. Los términos se normalizan y
se reducen a caracteres de palabra antes de construir el `tsquery` (sin inyección de operadores). Menos de
2 caracteres útiles → listas vacías, sin consultar. Autores y series solo con `EXISTS` de un producto
publicado. Orden: títulos por `first_published_at DESC`; autores y series por nombre.

**Límite de solicitudes**: la cuota `GENERAL` (120/min por IP, `Quota.java`) ya aplica a esta ruta y
satisface FR-027; no se añade otra.

**Sin caché propia**: tres consultas indexadas con `LIMIT 5`; la verificación de SC-003 con Gatling (feature
025) decide si hace falta.

**Alternativas descartadas**: `ILIKE 'term%'` (no es prefijo de palabra: «piece» no encontraría «One
Piece»); `ILIKE '%term%'` con trigramas (coincidencias a mitad de palabra, ruido).

## R8. Productos relacionados (FR-008)

**Decisión**: `GET /api/v1/products/{id}/related` (404 si el producto no está publicado, igual que la
ficha). Tres consultas acotadas en orden de prioridad, deduplicadas en Java hasta 12: misma serie (por
`volumeNumber`), mismo autor (por `first_published_at DESC`), mismo género (ídem); siempre publicados y
sin el propio producto. Las tarjetas se completan con valoración, disponibilidad y oferta como el
listado. Caché nueva `catalog.related-products` (clave = id + generación `CATALOG`); los precios se
resuelven al servir (R5).

**Alternativa descartada**: una consulta `UNION` con prioridad: más difícil de leer y no ahorra nada con
`LIMIT 12`.

## R9. Fichas de autor y editorial (FR-009, FR-010)

**Decisión**: columnas nuevas `authors.biography`, `authors.image_url`, `publishers.description`,
`publishers.image_url` (texto ≤ 2.000, URL https con la misma regla que `Product.COVER_URL_REGEX`).
Públicas: `GET /api/v1/authors/{id}` y `GET /api/v1/publishers/{id}` con `publishedTitleCount`. Admin:
sub-recurso singular `PUT /api/v1/admin/authors/{id}/profile` y `…/publishers/{id}/profile`.

**Por qué un sub-recurso y no ampliar el `PUT` existente**: un cliente 1.1.0 que renombra un autor con el
`PUT` actual borraría la biografía que no conoce (semántica de reemplazo), contra FR-029. El sub-recurso
es una propiedad única del recurso y lo permite el principio IV.

## R10. Colecciones (FR-015, FR-016)

**Decisión**: tablas `collections` (slug único, título, descripción, imagen, `position`, estado
`DRAFT|PUBLISHED`) y `collection_products` (orden explícito, máximo 50, sin repetidos). Admin: CRUD en
`/api/v1/admin/collections`, publicación con `PUT …/{id}/status` (como productos), productos con `PUT
…/{id}/products` (reemplazo de la lista ordenada). Público: `GET /api/v1/collections` (paginado, orden
`position, slug`) y `GET /api/v1/collections/{slug}`. Los productos no publicados se filtran al leer
(escenario 2), no se borran de la colección: vuelven si se republican. Slug repetido → 409
`collection-slug-taken`. Caché de las lecturas públicas en `catalog.collections` con la generación
`CATALOG`; los precios se resuelven al servir.

## R11. Galería de imágenes (FR-020)

**Decisión**: tabla `product_images (product_id, position, url, alt_text)`, PK `(product_id, position)`.
Admin: `PUT /api/v1/admin/products/{id}/images` reemplaza la lista completa (0..10, URL https, texto
alternativo obligatorio ≤ 300). La ficha añade `images: [{url, altText}]` en orden (lista vacía si no hay).
Se carga con la ficha (consulta por id, sin N+1) y se invalida con la generación `CATALOG`.

## R12. Carrito sin sesión (FR-017–FR-019)

**Hecho**: `carts.customer_id` es `NOT NULL`; `Cart` aplica `MAX_LINE_QUANTITY=10` y `MAX_LINES=50`, y las
escrituras bloquean el carrito (`PESSIMISTIC_WRITE`). Rutas del cliente: `/api/v1/carts/me/items…`.

**Decisión**:
1. **Mismo agregado**: `Cart` admite un dueño cliente **o** una credencial de invitado. `carts` añade
   `guest_token_hash` (SHA-256, único) y `last_activity_at`; `customer_id` pasa a admitir nulos con
   `CHECK (num_nonnulls(customer_id, guest_token_hash) = 1)`. Mismas reglas de cantidad, líneas y stock
   sin duplicar código.
2. **Credencial**: 32 bytes de `SecureRandom` en Base64-URL (patrón de `PasswordRecoveryService`), solo
   devuelta en la creación; en BD solo su hash. Viaja en la cabecera `Guest-Cart-Token` (nunca en la URL,
   para que no quede en registros).
3. **Rutas anónimas**: `POST /api/v1/guest-carts` (crea, opcionalmente con una primera línea; 201 con la
   credencial y el carrito) y `/api/v1/guest-carts/current[/items[/{productId}]]` con los mismos métodos
   que `/carts/me`. «current» identifica el carrito de la credencial presentada, como `me` identifica el
   del token.
4. **Fusión**: `POST /api/v1/carts/me/merges` (rol `CUSTOMER`) con `{guestCartToken}`, que el frontend
   llama justo después de `login` o `register`. Bloquea primero el carrito del cliente y después el
   anónimo (orden fijo, sin interbloqueos); suma cantidades, recorta al máximo por línea, al stock actual y
   a 50 líneas; borra el anónimo y devuelve el carrito con `adjustedLines`. Repetirla con la misma
   credencial responde 404 sin tocar el carrito del cliente: la fusión no suma dos veces (FR-018).
5. **Inválida, caducada o fusionada** → 404 `about:blank` idéntico en los tres casos (FR-028). Caducada =
   `last_activity_at` de hace 30 días o más, aunque el trabajo de limpieza no haya pasado aún.
6. **Actividad** = creación y cada escritura (añadir, cambiar, quitar y vaciar un carrito con líneas; vaciar uno ya vacío no escribe). Las lecturas no escriben
   (`readOnly`), así que no renuevan el plazo.
7. **Limpieza** (FR-019): regla nueva en `AbandonedCartCleanupJob` para borrar carritos de invitado con
   `last_activity_at` de más de 30 días.
8. **Pago**: `/orders/**` ya exige `CUSTOMER`; un carrito de invitado no tiene ruta de pago (escenario 4).
9. **Límite**: cuota nueva `GUEST_CART_CREATION` (20/h por IP) sobre `POST /api/v1/guest-carts`.

**Por qué un endpoint de fusión y no un campo en `login`/`register`**: `identity` no depende de `cart` y
`login` no publica eventos; meter la credencial en el cuerpo de `login` obligaría a una dependencia
`identity → cart` o a viajar una credencial en un evento. El resultado para el usuario es el mismo
(fusión al iniciar sesión o registrarse), con contratos de `auth` intactos (FR-029).

**Alternativa descartada**: tablas `guest_carts`/`guest_cart_items` separadas: duplican todas las reglas
del agregado y la fusión tendría que copiar entre dos modelos.

## R13. Enmienda constitucional (principio V)

**Estado**: aprobada el 2026-11-15 (constitución v9.0.0, ADR-020).

**Hecho**: el principio V limita el acceso anónimo a lectura de catálogo y reseñas, a los endpoints de
entrada de `auth` y a la notificación de pagos; cualquier otro «MUST NOT añadirse sin enmienda». Fichas,
recuentos, sugerencias, relacionados y colecciones son lectura de catálogo (permitidos). **No lo son**:
carrito de invitado, boletín (suscripción, confirmación, baja) y contacto.

**Decisión**: enmienda MAJOR **v9.0.0** en un PR dedicado, con ADR-020, antes de implementar esas rutas
(precedentes: v7.0.0 en la feature 012 y v8.0.0 en la 028). Contenido de la enmienda:
- Añade a la lista cerrada: `POST /api/v1/guest-carts`, `/api/v1/guest-carts/current/**`,
  `POST /api/v1/newsletter-subscriptions`, `POST /api/v1/newsletter-subscription-confirmations`,
  `POST /api/v1/newsletter-unsubscriptions` y `POST /api/v1/contact-messages`.
- Aclara que la credencial del carrito de invitado **no es un mecanismo de autenticación**: no crea
  `Authentication`, no concede rol, solo identifica un recurso; MUST ser opaca, de ≥ 256 bits, guardarse
  solo como hash y viajar en cabecera. Así no amplía «los únicos mecanismos distintos de JWT».
- Exige límite por origen en todas esas rutas.

## R14. Boletín (FR-021–FR-023, FR-027, FR-028, FR-028a)

**Decisión**: módulo nuevo `newsletter` (depende de `mail` y `platform`).
- Tabla `newsletter_subscriptions`: `email` (nulo tras la baja, único entre no nulos, normalizado en
  minúsculas), `status PENDING|CONFIRMED|UNSUBSCRIBED`, `confirmation_token_hash`,
  `confirmation_expires_at`, `unsubscribe_token_hash`, `created_at`, `confirmed_at`, `unsubscribed_at`.
- `POST /api/v1/newsletter-subscriptions {email}` → siempre **202** sin cuerpo informativo. Correo nuevo:
  fila `PENDING` + correo de confirmación con enlace de confirmación (7 días) y de baja. Pendiente: genera
  credenciales nuevas (invalida las anteriores) y reenvía. Confirmada: no hace nada. Reenvíos limitados por
  correo (3 correos de confirmación al día, contando el primero, con `SharedRateLimiter.consumeWindow`, descarte silencioso) para no usar el formulario para
  inundar un buzón.
- `POST /api/v1/newsletter-subscription-confirmations {token}` → 204 si confirma; 404
  `newsletter-link-invalid` genérico si la credencial no existe, ya se usó o caducó (y entonces borra la
  fila pendiente, escenario 6). No revela correos: la credencial es secreta.
- `POST /api/v1/newsletter-unsubscriptions {token}` → **siempre 204**. Si la credencial corresponde a una
  suscripción, pasa a `UNSUBSCRIBED`, anula `email` y ambos hashes (FR-028a); el resto de veces no hace
  nada (idempotente, escenario 4).
- Enlaces del frontend como `FrontendLinks.resetPassword()`: `/newsletter/confirm#token=…` y
  `/newsletter/unsubscribe#token=…` (fragmento: no viaja al servidor del frontend ni a sus registros).
- `EmailType.NEWSLETTER_CONFIRMATION` nuevo (las métricas son por tipo). El envío de campañas queda fuera.
- Admin: `GET /api/v1/admin/newsletter-subscriptions` paginado, solo `CONFIRMED` (FR-023).
- Limpieza diaria (`@Scheduled` + `@SchedulerLock`): borra `PENDING` de más de 7 días.
- Cuota nueva `NEWSLETTER` (5/h por IP) sobre las tres rutas.

## R15. Contacto (FR-024, FR-027, FR-028a)

**Decisión**: módulo nuevo `contact` (depende de `platform`). Tabla `contact_messages` (`name` ≤ 100,
`email` ≤ 254, `subject` ≤ 150, `message` ≤ 5.000, `status PENDING|HANDLED`, `created_at`,
`handled_at`). `POST /api/v1/contact-messages` → 201 `{id, status, createdAt}` (sin reenviar los datos).
Admin: `GET /api/v1/admin/contact-messages?status=` paginado por `created_at DESC, id`, `GET …/{id}`, y
`PUT …/{id}/status {status: HANDLED}`. Cuota nueva `CONTACT` (5/h por IP). Retención: trabajo diario que
borra mensajes de más de 24 meses. Ni nombre, ni correo, ni contenido en registros.

**Por qué dos módulos y no uno «engagement»**: cambian por razones distintas (comunicación comercial con
doble confirmación frente a bandeja de soporte) y no comparten datos ni reglas.

## R16. Solicitudes de devolución (FR-025–FR-026c)

**Hecho**: `refunds` tiene `UNIQUE(order_id)` y `UNIQUE(payment_attempt_id)` (`V8`), así que no admite un
segundo reembolso por pedido. `PaymentGateway.refund(RefundRequest(orderId, paymentReference, amount,
idempotencyKey))` ya es idempotente por clave. La entrega no tiene columna: es la fila `DELIVERED` de
`order_status_changes` (`CustomerPurchases.findReceivedProducts`). `AdminOrderService:139-185` reembolsa en
tres pasos: TX1 bloquea y prepara, llamada HTTP fuera del bloqueo, TX2 finaliza de forma idempotente.

**Decisión**: todo en `order`.
1. Tablas `return_requests` y `return_request_lines (return_request_id, order_line_id, quantity)`. El
   reembolso de la devolución se guarda en la propia solicitud (`refund_amount`,
   `refund_gateway_reference`, `refunded_at`), no en `refunds`: no se toca la restricción ni el flujo de
   cancelación.
2. Estados: `PENDING → ACCEPTED | REJECTED`; `ACCEPTED → REFUNDED | REFUND_FAILED`; `REFUND_FAILED →
   REFUNDED | REFUND_FAILED`. Transiciones solo en el agregado `ReturnRequest` (sealed no hace falta: enum
   + métodos de transición).
3. **Creación** (`POST /api/v1/orders/{id}/return-requests`, `CUSTOMER`): bloquea el pedido del cliente
   (`findCustomerOrderForUpdate`, 404 si es de otro); exige `DELIVERED` y entrega hace ≤ 10 días (`Clock`,
   `Duration.ofDays(10)`) o 409 `return-window-closed` / `order-not-delivered`; cantidades ≥ 1 y ≤ las
   compradas (400); y que lo ya incluido en solicitudes `PENDING`, `ACCEPTED`, `REFUNDED` o
   `REFUND_FAILED` más lo pedido no supere lo comprado por línea (409 `return-units-unavailable`). Las
   rechazadas liberan sus unidades (escenario 4).
4. **Decisión del administrador**: `PUT /api/v1/admin/return-requests/{id}/status {status: ACCEPTED |
   REJECTED, comment}`; solo desde `PENDING` (409 si no).
5. **Recepción**: `PUT /api/v1/admin/return-requests/{id}/receipt` (propiedad única: la recepción). Desde
   `ACCEPTED` o `REFUND_FAILED`, reembolsa con clave `nameUUIDFromBytes("return-refund:" + id)` (estable
   entre reintentos) por `Σ unitPrice × quantity` de las líneas devueltas; solo si la pasarela responde,
   TX2 marca `REFUNDED` y repone stock con `InventoryReturns.restock(orderId, Map)` → movimiento `RETURN`.
   Si falla, TX2 marca `REFUND_FAILED` sin tocar stock. Desde `REFUNDED` responde 200 sin hacer nada
   (repetición idempotente). Dos confirmaciones concurrentes usan la misma clave, la pasarela deduplica y
   TX2 bajo el bloqueo del pedido solo repone una vez (FR-026b).
6. **Tope** (FR-026c): antes de reembolsar, `Σ refund_amount` de las devoluciones `REFUNDED` del pedido +
   el importe nuevo ≤ total pagado; por construcción ya se cumple (unidades ≤ compradas, precio fijado), y
   la comprobación explícita en el agregado `Order` lo garantiza ante datos inconsistentes.
7. **Motivo** `ReturnReason {DAMAGED, WRONG_ITEM, NOT_AS_DESCRIBED, CHANGED_MIND}` (la lista fija de
   FR-025) + comentario opcional ≤ 1.000.
8. **Vista del cliente**: `OrderDetailResponse` añade `returnRequests[]` (aditivo); se cargan con una
   consulta por pedido, sin N+1.
9. **Inventario**: `MovementReason.RETURN` nuevo (es el «DEVOLUCION» de la spec: los valores de los
   enums del código están en inglés, como `RESTOCK` u `ORDER`), con `order_id`. La restricción
   `stock_movements_reason_ck` se reemplaza en una migración nueva. Fachada pública nueva
   `inventory.InventoryReturns` (`order` ya depende de `inventory`); también actualiza
   `product_metrics.in_stock` (R1).

**Alternativa descartada**: reutilizar `refunds` quitando sus restricciones únicas: cambia datos y
garantías de la feature 008 que hoy evitan reembolsos dobles en cancelaciones.

## R17. Límites de solicitudes (FR-027)

| Cuota nueva | Ruta | Límite por IP |
|-------------|------|---------------|
| `GUEST_CART_CREATION` | `POST /api/v1/guest-carts` | 20/h |
| `NEWSLETTER` | `POST` de suscripción, confirmación y baja | 5/h |
| `CONTACT` | `POST /api/v1/contact-messages` | 5/h |
| (existente) `GENERAL` | sugerencias y el resto | 120/min |

Se declaran en `platform.security.Quota` con el mismo `RateLimitFilter` (Redis con respaldo en memoria),
429 `ProblemDetail` + `Retry-After` sin cambios.

## R18. Seguridad de rutas

Cada módulo declara sus rutas anónimas en su propia `SecurityFilterChain` con `@Order` y
`securityMatcher` (patrón actual):
- `catalog` (`@Order(2)`) añade `GET` de `/product-facets`, `/search-suggestions`, `/products/*/related`,
  `/authors/*`, `/publishers/*`, `/collections`, `/collections/*`.
- `cart` (cadena nueva) para `/guest-carts`, `/guest-carts/current/**`. `/carts/**` sigue exigiendo
  `CUSTOMER` (incluida la fusión).
- `newsletter` y `contact` (cadenas nuevas) para sus `POST`.
- `/admin/**` sigue exigiendo `ADMIN`; además `@PreAuthorize` en cada servicio de administración nuevo.

## R19. Datos semilla (FR-030, CLAUDE.md)

Semilla `db/seed/V13__store_discovery_commerce.sql` y sección nueva en `docs/seed-data.md`:

| Escenario | Datos |
|-----------|-------|
| Ventas recientes | pedidos pagados en los últimos 30 días que ordenan ≥ 3 productos; uno con ventas solo de hace 40 días |
| Valoraciones | un producto con ≥ 3 reseñas visibles y media alta; otro con media 5 y 1 reseña; uno con una reseña oculta |
| Próximos lanzamientos | productos con `publication_date` en el mes siguiente |
| Ofertas | vigente (relativa al momento de carga), futura y vencida |
| Colecciones | «coleccionismo» y bloque principal publicadas con posiciones; una en borrador; una con un producto retirado |
| Fichas | un autor y una editorial con biografía/descripción e imagen; uno sin ellas |
| Galería | un producto con 3 imágenes |
| Carrito anónimo | uno vigente (hash de una credencial documentada) y uno de hace 31 días |
| Boletín | pendiente, pendiente de hace 8 días, confirmada y dada de baja |
| Contacto | pendiente y atendido |
| Devoluciones | pendiente, rechazada, aceptada, reembolsada (con movimiento `RETURN`) y con reembolso fallido |

Termina con `seed.assert_invariants()` ampliado (oferta sin solapes, colección ≤ 50, `product_metrics`
coherente con stock y reseñas). `SeedDataIT` debe pasar antes del commit.

## R20. Versión y documentación de la API (FR-029, FR-031)

Todos los cambios son aditivos: parámetros opcionales, campos nuevos en respuestas y operaciones nuevas.
`price` mantiene tipo y significado («lo que se cobra») y ahora refleja ofertas. Publicación **1.2.0** con
`scripts/publish-api-docs.sh 1.2.0`; contrato regenerado con `OpenApiContractIT`
(`-Dmangateca.openapi.update=true`); ejemplos por `operationId` en `src/main/resources/openapi/examples/`.
No hace falta `docs/api/acknowledgements/1.2.0.md` porque no hay cambios incompatibles.
