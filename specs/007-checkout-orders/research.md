# Research: Checkout & Orders

**Feature**: `007-checkout-orders` | **Fecha**: 2026-11-10 | **Constitución**: v5.0.0

La spec no tiene «NEEDS CLARIFICATION» (5 clarificaciones en la sesión 2026-11-10). Este documento
resuelve las decisiones técnicas que la spec deja abiertas.

## R1. Módulo y fronteras

- **Decisión**: módulo vertical nuevo `order` (`com.mangateca.api.order`,
  `@ApplicationModule(displayName = "Orders", allowedDependencies = {"catalog", "inventory", "cart"})`).
  Usa solo APIs públicas:
  - `catalog.CatalogProducts.findSaleInfoById` + `ProductSaleInfo` + `ProductStatus` (existentes, sin
    cambios): título, precio y publicación vigentes.
  - `cart.CartCheckout` (**nueva**, clase concreta en el paquete raíz de `cart`): `drain(customerId)`
    bloquea el carrito (`FOR UPDATE`, mismo bloqueo que las escrituras de la 006), devuelve sus líneas
    como `CartCheckoutItem(productId, quantity)` en el orden de `position` y vacía el carrito.
  - `inventory.InventoryReservations` (**nueva**, clase concreta en el paquete raíz de `inventory`):
    `reserve(orderId, quantities)` y `release(orderId, quantities)`.
  Grafo resultante sin ciclos: `order → {catalog, inventory, cart}`, `cart → {catalog, inventory}`,
  `inventory → catalog`. Nadie depende de `order`.
- **Razón**: Constitución I (solo API pública entre módulos, verificado por `ModularityTests`) y VII
  (fachadas concretas, sin interfaces). Las dos fachadas nuevas exigen `Propagation.MANDATORY`: solo
  tienen sentido dentro de la transacción del checkout (FR-004 "en la misma operación").
- **Alternativas**:
  - Eventos de dominio (`OrderPlaced` → `inventory` descuenta): el descuento quedaría fuera de la
    transacción de creación y la orden podría existir sin stock (viola FR-004).
  - Que `order` lea y borre `cart_items` por SQL: viola I.

## R2. Rutas (Constitución IV)

| Operación | Ruta | Rol |
|-----------|------|-----|
| Crear orden | `POST /api/v1/orders` | CUSTOMER |
| Listar mis órdenes | `GET /api/v1/orders?status=&page=&size=` | CUSTOMER |
| Detalle propio | `GET /api/v1/orders/{orderId}` | CUSTOMER |
| Pagar | `POST /api/v1/orders/{orderId}/payments` | CUSTOMER |
| Cancelar | `PUT /api/v1/orders/{orderId}/status` con `{"status":"CANCELLED"}` | CUSTOMER |
| Listar todas | `GET /api/v1/admin/orders?status=&page=&size=` | ADMIN |
| Detalle cualquiera | `GET /api/v1/admin/orders/{orderId}` | ADMIN |
| Avanzar despacho | `PUT /api/v1/admin/orders/{orderId}/status` con `SHIPPED`/`DELIVERED` | ADMIN |

- **Razón**: colecciones en plural (`orders`, `payments`); pagar = crear un recurso en la colección de
  intentos de pago (cada intento queda registrado, FR-010); cancelar y despachar = cambiar la propiedad
  única `status` con `PUT`, igual que `PUT /api/v1/admin/products/{id}/status` (004). Ningún verbo.
  `GET /api/v1/orders` devuelve solo las del `sub` del token: no existe un listado global para CUSTOMER.
- **Alternativas**: `POST /orders/{id}/cancel` (verbo, prohibido por IV); `/orders/me` como en el
  carrito (innecesario: la colección ya se filtra por el token y el detalle usa el ID de la orden).

## R3. Autorización antes que validación (FR-024)

- **Decisión**: una línea en `platform/security/SecurityConfiguration`:
  `.requestMatchers("/api/v1/orders/**").hasRole("CUSTOMER")` (junto a la de `carts`); las rutas de
  administración ya están cubiertas por `/api/v1/admin/**` → `hasRole("ADMIN")`. Además
  `@PreAuthorize` en los servicios de aplicación (CUSTOMER / ADMIN).
- **Razón**: el filtro responde 401/403 antes de deserializar y validar el cuerpo, así ADMIN con cuerpo
  inválido recibe 403 (tabla "Rol equivocado" de US7). Mismo mecanismo que la 006 (R3).
- **Excepción**: `OrderExpirationService` no lleva `@PreAuthorize`: lo invoca el planificador sin
  autenticación y no es alcanzable desde HTTP.

## R4. Identidad y correo del cliente

- **Decisión**: `customerId = UUID(sub)` y `customerEmail = claim email` del access token, ambos
  copiados en la orden al crearla. `orders.customer_id` sin FK a `users`. Un `sub` no UUID o un token
  sin `email` → 401 (`OrderTokenException`, copia de `CartTokenException`).
- **Razón**: FR-020 pide el correo del cliente en la vista de administración; leerlo de `identity`
  crearía una dependencia nueva solo para eso. La 005 ya copia `admin_email` del token en cada
  movimiento con el mismo criterio. El correo no puede cambiar hoy (002).
- **Alternativas**: API pública en `identity` para resolver correos en lote (dependencia y consulta
  extra en cada listado de administración).

## R5. Creación de la orden: orden de los pasos y concurrencia (FR-001–FR-006)

Una transacción `READ COMMITTED` en `OrderCheckoutService.place`:

1. `orderId = UUID.randomUUID()`.
2. `cartCheckout.drain(customerId)` → bloquea el carrito y lo vacía. Lista vacía → 409 `cart-empty`.
3. `catalogProducts.findSaleInfoById(ids)` → productos no publicados o inexistentes = `UNAVAILABLE`.
4. `inventoryReservations.reserve(orderId, cantidades)` → bloquea los `stock_levels` de los productos
   con `SELECT … FOR UPDATE ORDER BY product_id` y:
   - si alguno no alcanza, devuelve `Shortage(outOfStock, insufficient)` **sin modificar nada**;
   - si todos alcanzan, descuenta, sube la versión y registra un movimiento `ORDER` por producto.
5. Si hay líneas `UNAVAILABLE` o `Shortage` → 409 `cart-not-purchasable` con todas las líneas
   afectadas.
6. Total con precios vigentes ≠ `expectedTotal` → 409 `order-total-changed`.
7. Crea `Order` (líneas congeladas, `PENDING_PAYMENT`, `paymentDeadline = now + 30 min`, primer
   cambio de estado) y la guarda.

- Cualquier rechazo lanza una excepción y **revierte toda la transacción**: el carrito vaciado en 2 y
  el stock descontado en 4 vuelven a su estado previo ("no se crea ninguna orden, el carrito no cambia
  y el stock no cambia").
- **Concurrencia**:
  - Doble clic: el segundo `drain` espera el bloqueo del carrito y lo encuentra vacío → `cart-empty`.
  - Dos clientes por la última unidad: el segundo `reserve` espera el bloqueo del stock, ve 0 →
    `OUT_OF_STOCK`. Nunca negativo (`CHECK quantity >= 0` como respaldo).
  - Carrito ↔ checkout: el `drain` usa el mismo `FOR UPDATE` que las escrituras de la 006; la orden ve
    el carrito antes o después del cambio.
  - Ajuste del administrador: usa bloqueo optimista (`@Version`, 005). La reserva sube la versión, así
    que un ajuste con versión anterior recibe `stale-stock-version` (FR-023); si coinciden en el tiempo,
    el `UPDATE … WHERE version = ?` del ajuste espera el bloqueo y luego falla como obsoleto.
  - Interbloqueos: orden de adquisición fijo — carrito → stocks por `product_id` ascendente. Pagar,
    cancelar y expirar bloquean orden → stocks por `product_id`. Ningún camino toma un carrito después
    de un stock ni una orden después de un stock.
- **Prioridad de conflictos**: `cart-empty` → `cart-not-purchasable` → `order-total-changed`. El total
  solo se compara cuando todas las líneas son comprables.
- **Alternativas**: `UPDATE stock_levels SET quantity = quantity - :q WHERE quantity >= :q` por línea
  (no distingue `OUT_OF_STOCK` de `INSUFFICIENT_STOCK`, no reporta todas las líneas y no registra el
  movimiento con su cantidad resultante sin otra lectura); contador de stock reservado (descartado en
  Clarify 1).

## R6. Pago, pasarela simulada y atomicidad (FR-008–FR-012, FR-014, FR-017)

- **Puerto**: `order.application.PaymentGateway` (interfaz, Constitución I y VII.2) con
  `PaymentResult charge(UUID orderId, BigDecimal amount, String paymentToken)`; `PaymentResult` es
  `sealed` (`Approved(reference)`, `Declined(reference)`). Falla de la pasarela →
  `PaymentGatewayUnavailableException`.
- **Simulación**: `order.payment.SimulatedPaymentGateway` aprueba todo `paymentToken` salvo
  `tok_declined`, que se rechaza siempre. Referencia `sim_<uuid>`. El token nunca se guarda ni se
  registra en logs (FR-010).
- **Flujo** (`OrderPaymentService.pay`, una transacción):
  1. Valida el cuerpo antes (Bean Validation).
  2. `SELECT … FOR UPDATE` de la orden por `id` **y** `customer_id`; ausente → 404 (FR-025).
  3. `PENDING_PAYMENT` con plazo vencido → expira (R7) y 409 `order-status-conflict`.
  4. Otro estado → 409 `order-status-conflict` **sin llamar a la pasarela** (FR-011).
  5. `charge(...)`: `Approved` → intento `APPROVED` + `PAID`; `Declined` → intento `DECLINED`, la
     orden sigue `PENDING_PAYMENT`, 409 `payment-declined`.
- **Commit con 409**: los pasos 3 y 5-rechazado deben persistir aunque la respuesta sea 409.
  `@Transactional(noRollbackFor = {PaymentDeclinedException.class, OrderStatusConflictException.class})`.
  Invariante documentada: estas dos excepciones solo se lanzan con el agregado en un estado final
  consistente. `PaymentGatewayUnavailableException` (503) sí revierte: no se registra intento y la orden
  queda pendiente (FR-012).
- **Pagos concurrentes**: el segundo espera el bloqueo de la orden, la ve `PAID` → 409 sin cobrar.
  Respaldo en BD: índice único parcial `payment_attempts (order_id) WHERE result = 'APPROVED'`.
- **Trade-off aceptado**: la llamada a la pasarela ocurre con la fila de la orden bloqueada. Con la
  simulación síncrona es inmediato; una pasarela real necesitaría estado intermedio y clave de
  idempotencia (fuera de alcance).
- **Alternativas**: `TransactionTemplate` que devuelve un resultado `sealed` y lanza fuera (más código
  para el mismo efecto); `@Version` en la orden (el segundo pago llamaría a la pasarela antes de fallar,
  viola FR-011).

## R7. Expiración (FR-014, FR-015)

- **Decisión**:
  - `OrderExpirationJob` con `@Scheduled(fixedDelay = 30 s)` invoca
    `OrderExpirationService.expireDue()`; `@EnableScheduling` vive en `order.config` y se activa con
    `mangateca.orders.expiration.enabled` (por defecto `true`, `false` en `application-test.yaml`).
  - `expireDue()` lee hasta 100 IDs con `status = 'PENDING_PAYMENT' AND payment_deadline <= now`
    (índice parcial) y expira cada uno en su propia transacción: bloquea la orden, re-verifica estado y
    plazo, `cancel(EXPIRED)` y `release`. Repite mientras el lote venga lleno.
  - Expiración perezosa: pagar o cancelar una orden pendiente con plazo vencido la expira en la misma
    operación y responde 409 (FR-014, segunda oración).
  - La consulta (`GET`) no expira: muestra `PENDING_PAYMENT` hasta que el job o una escritura la procese
    (≤ 1 min, SC-003).
- **Razón**: intervalo de 30 s cumple "a más tardar 1 minuto" con margen; el bloqueo + re-verificación
  hace que job, pago y cancelación compitan sin doble liberación (FR-015).
- **Tests**: `Clock` controlable (`MutableClock` `@Primary` en una `@TestConfiguration`, frontera de I/O
  permitida por VI) e invocación directa de `expireDue()`; el job no corre en tests.
- **Alternativas**: `pg_cron` o un trigger (lógica de dominio en BD, sin movimientos de stock);
  `ShedLock` (dependencia nueva; con bloqueo por fila no hace falta).

## R8. Reserva y liberación en `inventory` (FR-004, FR-015, FR-022, FR-023)

- **Decisión**:
  - `StockLevel.reserve(int quantity, UUID orderId, Clock)` y
    `StockLevel.release(int quantity, UUID orderId, Clock)` → `StockMovement` con motivo `ORDER`
    (delta negativo) o `RELEASE` (delta positivo), `orderId` y sin administrador. `reserve` lanza
    `InsufficientStockException` de dominio si quedaría bajo cero (la fachada lo evalúa antes para
    reportar todas las líneas).
  - `StockLevelRepository.findAllForUpdate(ids)`: `@Lock(PESSIMISTIC_WRITE)` +
    `ORDER BY productId` (PostgreSQL bloquea en el orden de salida). Producto sin fila de stock cuenta
    como 0 en `reserve`; en `release` no puede ocurrir (la fila existía al reservar y solo se borra en
    cascada con borradores).
  - La versión la sube Hibernate (`@Version`) al hacer flush; el movimiento lleva `stockVersion =
    version + 1`, igual que en `adjust` (único `(product_id, stock_version)` intacto).
  - Liberar suma aunque el producto ya no esté publicado (Edge Cases).
- **Enum de motivos**: `AdjustmentReason` (entrada del administrador) **no cambia**; se crea
  `MovementReason` (`RESTOCK`, `CORRECTION`, `LOSS`, `ORDER`, `RELEASE`) para `StockMovement` y para la
  respuesta del historial. Así el contrato de entrada de la 005 queda igual y el de salida cambia solo
  de forma aditiva (FR-027).
- **Nombres**: la spec usa ORDEN/LIBERACION; la API usa inglés como el resto de enums (`RESTOCK`,
  `AVAILABLE`…). Mapeo: ORDEN → `ORDER`, LIBERACION → `RELEASE`.
- **Alternativas**: añadir `ORDER`/`RELEASE` a `AdjustmentReason` (el `POST` de ajustes los aceptaría o
  habría que rechazarlos con una regla nueva; cambia el contrato de entrada).

## R9. Estados y transiciones (FR-016, FR-017)

- `OrderStatus` (`PENDING_PAYMENT`, `PAID`, `SHIPPED`, `DELIVERED`, `CANCELLED`) con
  `canTransitionTo(OrderStatus)` vía `switch`; `CancellationReason` (`CUSTOMER`, `EXPIRED`);
  `PaymentResult` de la API (`APPROVED`, `DECLINED`). Mapeo spec → API: PENDIENTE_PAGO →
  `PENDING_PAYMENT`, PAGADA → `PAID`, ENVIADA → `SHIPPED`, ENTREGADA → `DELIVERED`, CANCELADA →
  `CANCELLED`, CLIENTE → `CUSTOMER`, EXPIRADA → `EXPIRED`, APROBADO → `APPROVED`, RECHAZADO →
  `DECLINED`.
- Cada transición pasa por el agregado `Order` (`markPaid`, `cancel`, `ship`, `deliver`), que añade un
  `OrderStatusChange` inmutable. Una transición inválida lanza `OrderTransitionException` de dominio
  que el servicio traduce a 409.
- Atomicidad: toda escritura sobre una orden la bloquea antes (`FOR UPDATE`). Sin `@Version`.
- **Validación del destino**:
  - Cliente: cuerpo `{"status": ...}`; cualquier valor distinto de `CANCELLED` → 400 `errors[].field =
    status`.
  - Administrador: solo `SHIPPED` o `DELIVERED`; otro valor del enum (`CANCELLED`, `PAID`…) → 400
    `errors[].field = status` (US6 "Estado destino no permitido"). Desde el estado vigente no permitido
    → 409.
  - Ambos con `status` como `String` + `@NotNull @Pattern` (`CANCELLED`; `SHIPPED|DELIVERED`) en el
    record de entrada, antes de la capa de aplicación; el controlador lo convierte a `OrderStatus`.
    Un enum con `@AssertTrue` no sirve: el error saldría con el nombre del método y un valor
    desconocido fallaría al deserializar, sin `errors[].field = status`.

## R10. Dinero y totales (Constitución II)

- `BigDecimal` escala 0 (CLP) en dominio y BD (`NUMERIC(12,0)`, como `products.price`); `long` solo en
  los DTO, como la 006 (R9). `OrderLine.subtotal = unitPrice × quantity` calculado en el constructor;
  `Order.total = Σ subtotales` y `totalQuantity = Σ cantidades` calculados en la fábrica; `CHECK` en BD
  como respaldo.
- `expectedTotal`: `@NotNull @PositiveOrZero Long` en el DTO; se compara con `compareTo`.
- Pago por `order.total` congelado (SC-004); el monto del intento se guarda.

## R11. Errores (FR-026)

Excepciones `ErrorResponseException` en `order.application`, sin advice nuevo; `detail` constante, sin
stock ni motivos internos:

| Excepción | HTTP | `type` |
|-----------|------|--------|
| `CartEmptyException` | 409 | `urn:mangateca:problem:cart-empty` |
| `CartNotPurchasableException` | 409 | `urn:mangateca:problem:cart-not-purchasable` + extensión `lines: [{productId, status}]` |
| `OrderTotalChangedException` | 409 | `urn:mangateca:problem:order-total-changed` |
| `PaymentDeclinedException` | 409 | `urn:mangateca:problem:payment-declined` |
| `OrderStatusConflictException` | 409 | `urn:mangateca:problem:order-status-conflict` |
| `PaymentGatewayUnavailableException` | 503 | `urn:mangateca:problem:payment-gateway-unavailable` |
| `OrderNotFoundException` | 404 | cuerpo idéntico al 404 del catálogo (igual que `CartNotFoundException`) |
| `OrderTokenException` (web) | 401 | `about:blank` |

- `status` de `lines`: `UNAVAILABLE`, `OUT_OF_STOCK`, `INSUFFICIENT_STOCK` (mismos valores que la 006
  usa en el carrito; spec: NO_DISPONIBLE, AGOTADO, STOCK_INSUFICIENTE).
- 400 de Bean Validation, de UUID mal formado en la ruta y de enum desconocido en `status` (filtro o
  cuerpo): manejo existente del `GlobalExceptionHandler`, sin cambios.
- Prefijo `cart-` en los dos primeros: describen el estado del carrito, aunque los lance `order`; no
  chocan con los tipos de la 006.

## R12. Persistencia (`V7__create_orders.sql`)

- Tablas nuevas `orders`, `order_lines`, `order_status_changes`, `payment_attempts` (data-model §1–§4).
- `ALTER TABLE stock_movements` (data-model §5): `admin_id`/`admin_email` pasan a `NULL`, columna
  `order_id UUID NULL`, `CHECK` de `reason` ampliado con `ORDER`/`RELEASE`, y `CHECK` de coherencia
  (motivo de administrador ⇔ administrador presente y sin orden; motivo de orden ⇔ orden presente y sin
  administrador). V5 no se modifica.
- `order_lines.product_id` **sin FK** a `products`: la línea es una copia congelada (FR-003) y no debe
  bloquear ni cascadear borrados del catálogo. `orders.customer_id` sin FK (R4).
- `stock_movements.order_id` sin FK a `orders`: evita que `inventory` dependa del esquema de `order`.
- Lecturas sin N+1: listado = 1 consulta paginada + 1 `count` sobre `orders` (`total_quantity`
  almacenado); detalle = orden + 3 consultas por `order_id` (líneas, cambios, intentos), fijas,
  obtenidas al recorrer las colecciones `LAZY` del agregado dentro de la transacción `readOnly`
  (sin repositorios hijos). Sin `@EntityGraph` sobre varias colecciones
  (`MultipleBagFetchException`).
- Orden de listados: `created_at DESC, id DESC`. Los tests avanzan el `MutableClock` entre creaciones.
- Entidad `Order` con `@Entity(name = "CustomerOrder")` y `@Table(name = "orders")`: `Order` es palabra
  reservada en JPQL.

## R13. Dirección de envío (FR-007)

- VO `ShippingAddress` (`record` `@Embeddable`, Hibernate 7) con validación en el constructor compacto y
  `@Size`/`@NotBlank` en el DTO:

| Campo | Obligatorio | Máximo |
|-------|-------------|--------|
| `recipient` | sí | 100 |
| `street` (calle y número) | sí | 150 |
| `additionalInfo` (depto., referencias) | no | 150 |
| `commune` | sí | 80 |
| `region` | sí | 80 |
| `phone` | sí | 20 |

- Recorte de espacios externos; un opcional vacío queda nulo. Sin formato de teléfono ni catálogo de
  regiones/comunas (no pedidos; VII).

## R14. Tests (Constitución VI + petición explícita de la spec)

- **Obligatorios**: `ModularityTests` (con `order`); unitarios sin Spring de `Order`, `OrderStatus`,
  `OrderLine`, `ShippingAddress` y de `StockLevel.reserve/release`; seguridad (401, 403 con cuerpo
  válido e inválido, aislamiento entre clientes como 404); flujo feliz de cada endpoint.
- **Por petición de la spec**: un test por escenario de aceptación de US1–US7.
- **Concurrencia** (`OrderConcurrencyIT`, dos hilos + `CountDownLatch`): última unidad entre dos
  clientes, doble creación del mismo carrito, dos pagos, pago ↔ cancelación; invariante SC-002
  (`Σ unidades no canceladas + stock = stock previo`).
- **Pasarela caída**: `@MockitoBean PaymentGateway` que lanza `PaymentGatewayUnavailableException`
  (frontera de I/O).
- **Tests existentes que cambian** (SC-007): `FlywayMigrationIT` (lista de tablas) y los tests de la 005
  que fijen la lista cerrada de motivos o la obligatoriedad de `adminId`/`adminEmail`.
