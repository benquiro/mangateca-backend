# Research: Shopping Cart

**Feature**: `006-shopping-cart` | **Fecha**: 2026-11-10 | **Constitución**: v5.0.0

Cada decisión sigue el formato Decisión / Razón / Alternativas. La spec y sus Clarifications
prevalecen; R0 registra la única discrepancia entre la spec y el código existente.

## R0. Discrepancia: precios con decimales en los ejemplos de la spec

- **Hallazgo**: los escenarios de US2 usan precios con decimales (10.50, 3.00, 21.00, 30.00, 10.00,
  12.00, 5.00). El catálogo modela el precio como `Money` en CLP, positivo y **sin decimales**
  (`catalog/domain/Money.java`), y la API de la 003 lo publica como `integer int64`. FR-018 prohíbe
  cambiar ese contrato.
- **Decisión**: el carrito usa el precio del catálogo tal cual (CLP entero). Los tests de US2
  escalan los ejemplos ×100 conservando las proporciones: 10.50 → 1050, 3.00 → 300, 21.00 → 2100,
  9.00 → 900, 30.00 → 3000, 10.00 → 1000, 12.00 → 1200, 24.00 → 2400, 5.00 → 500.
- **Razón**: la spec declara una sola moneda, la del catálogo (Assumptions); los valores son
  ilustrativos y lo que se verifica es la aritmética (precio vigente × cantidad, suma solo de líneas
  DISPONIBLE).
- **Alternativas**: admitir decimales en `Money` (rompe 003/004 y FR-018).
- **Resuelto (2026-11-10)**: los ejemplos de `spec.md` se actualizaron a CLP con los valores de
  arriba, con la aprobación del usuario (cambio de redacción, sin impacto normativo).

## R1. Módulo y fronteras

- **Decisión**: módulo vertical nuevo `cart` (`cart/{domain,application,web}`) con
  `@ApplicationModule(allowedDependencies = {"catalog", "inventory"})`. Usa solo APIs públicas:
  - `catalog`: método nuevo `CatalogProducts.findSaleInfoById(Collection<UUID>)` que devuelve el
    record público nuevo `ProductSaleInfo(id, title, coverUrl, price, status)` (`price` como
    `BigDecimal`, `status` como `ProductStatus` existente).
  - `inventory`: fachada concreta nueva `InventoryStock` en el paquete raíz con
    `Map<UUID, Integer> quantitiesOf(Collection<UUID>)` (producto sin fila → 0).
- **Razón**: Constitución I; mismo patrón que `CatalogProducts` en la 005. Ningún módulo existente
  conoce `cart`; no hay ciclos (`cart → inventory → catalog`, `cart → catalog`).
- **Alternativas**: ampliar `ProductSnapshot` con precio y portada (engorda la consulta del listado
  de stocks de la 005, que no los usa); exponer `StockAvailabilityService` (devuelve un booleano y
  filtra publicados: el carrito necesita la cantidad para distinguir AGOTADO de STOCK_INSUFICIENTE);
  SQL nativo contra `products`/`stock_levels` (viola I).

## R2. Ruta y forma de la API

- **Decisión**:

  | Operación | Método y ruta | Éxito |
  |-----------|---------------|-------|
  | Consultar | `GET /api/v1/carts/me` | 200 `CartResponse` |
  | Agregar | `POST /api/v1/carts/me/items` | 200 `CartResponse` |
  | Fijar cantidad | `PUT /api/v1/carts/me/items/{productId}` | 200 `CartResponse` |
  | Quitar línea | `DELETE /api/v1/carts/me/items/{productId}` | 200 `CartResponse` |
  | Vaciar | `DELETE /api/v1/carts/me/items` | 200 `CartResponse` |

- **Razón**: `carts` e `items` son colecciones en plural (IV). `me` es un segmento literal que ocupa
  la posición del identificador y siempre designa el carrito del usuario del token: no es un
  identificador enviado por el cliente (FR-016, V). Toda modificación responde 200 con el carrito
  completo (FR-015); agregar no es 201 porque puede actualizar una línea existente y el recurso
  devuelto es el carrito, no la línea. Vaciar es `DELETE` sobre la colección de líneas: el carrito
  sigue existiendo.
- **Alternativas**: `/api/v1/cart` (segmento singular de primer nivel: no es ni colección ni
  sub-recurso, IV no lo admite); `/api/v1/users/me/cart` (el sub-recurso singular cabe en IV, pero
  `/users/me` no existe y la ruta sugeriría un recurso de `identity`); `PATCH` con deltas (FR-012
  pide un valor absoluto).

## R3. Autorización antes que validación (FR-016)

- **Decisión**: una regla de URL en la cadena por defecto de `platform`:
  `.requestMatchers("/api/v1/carts/**").hasRole("CUSTOMER")`, antes de `anyRequest()`. Además,
  `@PreAuthorize("hasRole('CUSTOMER')")` en `CartService` (defensa en profundidad, V).
- **Razón**: `@Valid @RequestBody` se evalúa al resolver argumentos, antes de cualquier
  `@PreAuthorize` del controlador o del servicio; solo una regla del filtro garantiza 403 a ADMIN
  con cuerpo inválido, igual que `/api/v1/admin/**`. Sin token, la cadena ya responde 401.
- **Alternativas**: cadena propia `@Order(4)` en `cart.config` (repite la configuración del
  resource server y obliga a importar `ProblemDetailsAuthenticationEntryPoint` y el
  `AccessDeniedHandler`, internos de `platform.security`); validar el cuerpo a mano después de
  `@PreAuthorize` (contradice la Higiene: `@Valid` antes de la aplicación).
- **Costo**: `platform` conoce un prefijo de ruta de otro módulo (cadena de texto, sin tipos Java);
  `SecurityConfiguration` de la 001 cambia en una línea sin cambiar ningún contrato existente.

## R4. Identidad del cliente

- **Decisión**: `customerId = UUID.fromString(jwt.getSubject())` con `@AuthenticationPrincipal Jwt`.
  Un `sub` ausente o que no es UUID responde 401 con `CartTokenException` (mismo cuerpo que
  `AdminTokenException` de la 005).
- **Razón**: V (identidad del token); `AccessTokenIssuer` ya emite `sub = userId`.
- **Alternativas**: consultar `identity` (dependencia innecesaria); `carts.customer_id` con FK a
  `users` (acopla tablas de `identity`; la 005 tampoco la puso en `admin_id`; los usuarios no se
  eliminan hoy).

## R5. Concurrencia: bloqueo pesimista por carrito (FR-015, Edge Cases)

- **Decisión**: cada operación de escritura, en una transacción `@Transactional`:
  1. Asegura la fila del carrito (solo agregar): `INSERT INTO carts … ON CONFLICT (customer_id)
     DO NOTHING` (consulta nativa `@Modifying`).
  2. Bloquea el carrito: `@Lock(PESSIMISTIC_WRITE) Optional<Cart> findByCustomerId(UUID)`
     (`SELECT … FOR UPDATE` sobre la fila de `carts`, sin `fetch join`).
  3. Carga las líneas (colección perezosa, una sentencia), aplica la operación en el agregado y
     confirma.
  Sin `@Version` ni versión en el contrato.
- **Razón**: serializa las operaciones de un mismo cliente sin afectar a otros. Dos agregados
  simultáneos: el segundo espera, ve la línea y suma (nunca duplica: además, único
  `(cart_id, product_id)`). Fijar o quitar: gana el último en obtener el bloqueo. Agregar y vaciar:
  quedan en un orden u otro, nunca un 500. Los límites (stock, 10, 50) se evalúan sobre el estado
  bloqueado. Dos primeros agregados: el segundo `INSERT` espera al índice único y no hace nada.
- **Alternativas**: `@Version` (contradice Clarify 3: un conflicto optimista obligaría a reintentar
  o a responder 409); `UPSERT` con `quantity = quantity + :q` (no puede evaluar stock, máximo por
  línea ni máximo de líneas sobre el estado vigente sin otra carrera); `SERIALIZABLE` (fallos de
  serialización que habría que reintentar).
- **Costo**: una sentencia `FOR UPDATE` por escritura; las operaciones del mismo cliente se
  encolan (milisegundos). `FOR UPDATE` no se combina con `left join fetch` (PostgreSQL lo rechaza
  en el lado nulo), por eso las líneas se cargan aparte.
- **Stock sin bloqueo**: el carrito lee `stock_levels` sin bloquearlo (FR-006: no reserva).

## R6. Lectura del carrito sin N+1 y en una instantánea

- **Decisión**: `CartQueryService.get` con `@Transactional(readOnly = true, isolation =
  REPEATABLE_READ)`: (1) carrito + líneas con `@EntityGraph`; (2) `findSaleInfoById` en lote;
  (3) `quantitiesOf` en lote. Tres sentencias fijas, cualquiera sea el número de líneas. Sin
  carrito: respuesta vacía sin crear la fila (FR-001).
- **Razón**: IV (sin N+1); misma instantánea para catálogo e inventario (R14 de la 005).
- **Alternativas**: leer producto por línea (N+1).
- Las escrituras construyen la respuesta con las mismas dos lecturas en lote, dentro de su
  transacción, después de aplicar el cambio.

## R7. Reglas del dominio

- **Decisión**: agregado `Cart` (entidad) con `List<CartItem>`; `CartItem` sin setters públicos.
  Reglas en el dominio (II), con resultados de stock y publicación pasados como argumentos:
  - `Cart.add(productId, quantity, stock, now)`; `Cart.changeQuantity(productId, quantity, stock,
    published)`; `Cart.remove(productId)`; `Cart.clear()`.
  - Constantes `MAX_LINE_QUANTITY = 10`, `MAX_LINES = 50`.
  - `CartLineStatus.of(@Nullable ProductStatus, int stock, int quantity)` → `AVAILABLE`,
    `INSUFFICIENT_STOCK`, `OUT_OF_STOCK`, `UNAVAILABLE` (FR-009).
  - `CartSummary` (record) calcula subtotales, total (`BigDecimal`) y unidades solo con líneas
    `AVAILABLE` (FR-010).
- **Orden de comprobación al agregar** (determinista y documentado en el contrato):
  1. Cuerpo (`@Valid`: `productId` no nulo, `quantity` 1..10) → 400.
  2. Producto inexistente o no PUBLICADO → 404 (FR-005).
  3. Cantidad resultante > 10 → 400 con `errors[].field = "quantity"` (FR-007).
  4. Stock 0 → 409 `out-of-stock`; cantidad resultante > stock → 409 `insufficient-stock` (FR-006).
  5. Línea nueva con 50 líneas ya presentes → 409 `cart-full` (FR-007).
- **Fijar cantidad** (FR-012): línea inexistente o producto no PUBLICADO → 404; se rechaza cuando
  `nueva > stock` **y** `nueva ≥ actual`, con tipo `out-of-stock` si el stock es 0 y
  `insufficient-stock` si no. Reducir (`nueva < actual`) siempre se acepta. Con `nueva = actual`
  se aplica la regla literal de FR-012 («mayor que el stock actual»), con el tipo de agotado cuando
  el stock es 0.
- **Quitar**: línea inexistente o carrito inexistente → 404 (FR-013), en cualquier estado de la
  línea. **Vaciar**: sin carrito o vacío → 200 vacío, sin crear la fila (FR-014).
- **Razón**: los invariantes viven en el agregado y se prueban sin Spring (VI-2: stock, totales).
- **Alternativas**: reglas en el servicio (difíciles de probar sin BD); `sealed` para el estado de
  línea (un `enum` con fábrica estática basta: variantes sin datos).

## R8. Orden de las líneas

- **Decisión**: columna `position INTEGER` (siguiente = máximo + 1 dentro del bloqueo) además de
  `added_at`; la consulta ordena por `position`.
- **Razón**: FR-008 exige el orden del primer agregado; con un `Clock` fijo en los tests, dos
  `added_at` iguales empatarían. Quitar una línea intermedia no rellena su hueco. El número de la
  última línea (o todos, tras vaciar) sí puede reutilizarse: el siguiente se calcula sobre las
  líneas presentes y V6 no guarda una marca máxima por carrito. El orden visible no cambia, porque
  toda línea nueva queda después de las existentes (desviación aceptada en T041).
- **Alternativas**: solo `added_at` + desempate por `product_id` (no refleja el orden real en un
  empate).

## R9. Precio y dinero

- **Decisión**: `ProductSaleInfo.price` es `BigDecimal` (escala 0, CLP); `CartSummary` suma con
  `BigDecimal`; el DTO publica `unitPrice`, `subtotal` y `total` como `integer int64`
  (`longValueExact()` en el mapper), igual que `price` en la 003.
- **Razón**: Constitución II; el `Money` de `catalog` es interno.
- **Alternativas**: `long` en el dominio (II lo prohíbe para dinero).

## R10. Errores (FR-017)

- **Decisión**: excepciones `ErrorResponseException` en `cart.application`, sin advice nuevo:
  - `CartNotFoundException` — 404, cuerpo idéntico al 404 del catálogo.
  - `ProductOutOfStockException` — 409, `type = urn:mangateca:problem:product-out-of-stock`.
  - `CartInsufficientStockException` — 409, `type = urn:mangateca:problem:cart-insufficient-stock`.
  - `CartFullException` — 409, `type = urn:mangateca:problem:cart-full`.
  - `CartLineQuantityException` — 400, `errors = [{field: "quantity", message}]`, mismo formato
    que Bean Validation.
  Los `detail` son constantes y nunca incluyen stock ni valores del usuario.
- **Razón**: FR-017 exige tipos distintos; `urn:mangateca:problem:insufficient-stock` ya existe en
  la 005 con otro significado (ajuste bajo cero), por eso el del carrito lleva prefijo propio.
- **Alternativas**: reutilizar el tipo de la 005 (mismo `type` para dos problemas distintos).

## R11. Persistencia

- **Decisión**: `V6__create_cart.sql` con `carts` y `cart_items`; FK `cart_items.product_id →
  products ON DELETE CASCADE` (como la 005); `cart_items.cart_id → carts ON DELETE CASCADE`;
  `CHECK (quantity BETWEEN 1 AND 10)`; únicos `carts(customer_id)` y
  `cart_items(cart_id, product_id)`; `carts.customer_id` sin FK.
- **Razón**: IV (Flyway, V1–V5 intactas); la cascada hacia `products` es inalcanzable hoy (solo se
  eliminan borradores y un borrador nunca entra al carrito; un producto publicado no vuelve a
  borrador), pero mantiene la integridad sin tocar el borrado de la 004.
- **Alternativas**: sin FK a `products` (líneas huérfanas sin título que mostrar).
- El máximo de 50 líneas no se expresa con un `CHECK` (es una regla entre filas): vive en el
  agregado y se evalúa bajo el bloqueo de R5.

## R12. Tests (Constitución VI + petición explícita de la spec)

- **Obligatorios**: `ModularityTests` (con `cart`); unitarios de `Cart`, `CartLineStatus` y
  `CartSummary` sin Spring; seguridad: 401 sin token en las 5 operaciones, 403 ADMIN en consultar
  y agregar con cuerpo válido e inválido, aislamiento entre clientes; flujo feliz de cada endpoint.
- **Por petición de la spec**: un test por escenario de aceptación (US1–US4).
- **Concurrencia**: `CartConcurrencyIT` con dos hilos y `CountDownLatch`: dos agregados del mismo
  producto (suma, una sola línea), agregado ↔ vaciado (nunca 500), dos fijar (gana el último sin
  409).
- **Slice web**: `CartControllerTests` (`@WebMvcTest`, servicios mockeados) para validación y
  mapeo; ITs con Testcontainers para escenarios.
- **Datos**: precios en CLP (R0); productos y stock creados con la API de admin o con
  `CatalogTestData`/`InventoryTestData` existentes.
