# Implementation Plan: Checkout & Orders

**Branch**: `007-checkout-orders` | **Date**: 2026-11-10 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/007-checkout-orders/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

Módulo Spring Modulith nuevo, `order`, que convierte el carrito del cliente en una orden con precios
congelados, descuenta el stock en la misma transacción (reserva), cobra con una pasarela simulada
detrás del puerto `PaymentGateway`, lleva la orden por sus estados, cancela sola las impagas a los 30
minutos y expone historial al cliente y despacho al administrador.

Decisiones clave (detalle en [research.md](research.md)):

1. **Fronteras**: `order → {catalog, inventory, cart}` solo por API pública. Dos fachadas concretas
   nuevas con `Propagation.MANDATORY`: `cart.CartCheckout.drain` e
   `inventory.InventoryReservations.reserve/release`. Nadie depende de `order` (R1).
2. **Rutas**: `/api/v1/orders[/{id}[/payments|/status]]` (CUSTOMER) y
   `/api/v1/admin/orders[/{id}[/status]]` (ADMIN). Pagar = `POST` a `payments`; cancelar y despachar =
   `PUT` de `status` (R2).
3. **Autorización antes que validación**: `/api/v1/orders/**` `hasRole("CUSTOMER")` en `platform` +
   `@PreAuthorize` en servicios (R3).
4. **Checkout en una transacción**: carrito `FOR UPDATE` → catálogo → stocks `FOR UPDATE` ordenados
   por `product_id` → orden. Cualquier rechazo revierte carrito y stock (R5).
5. **Pago**: orden `FOR UPDATE`, sin llamar a la pasarela si no está pendiente; rechazo y expiración
   perezosa se confirman aunque respondan 409 (`noRollbackFor`); pasarela caída revierte → 503 (R6).
6. **Expiración**: `@Scheduled` cada 30 s + expiración perezosa en pagar/cancelar; liberación de stock
   una sola vez bajo el bloqueo de la orden (R7).
7. **Inventario**: `StockLevel.reserve/release`, motivos nuevos `ORDER`/`RELEASE` en un enum de salida
   `MovementReason`; `AdjustmentReason` (entrada) no cambia. `stock_movements` gana `order_id` y
   admite administrador nulo (R8, R12).
8. **Errores**: 5 tipos 409 distintos + 503, sin advice nuevo (R11).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7, MVC,
scheduling de Spring Framework), Spring Modulith 2.1.2, MapStruct, springdoc-openapi, Lombok (solo
entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V7__create_orders.sql` (4 tablas nuevas + `ALTER` aditivo
de `stock_movements`; V1–V6 intactas).

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring; `@WebMvcTest` con la capa de
aplicación mockeada; `@SpringBootTest` + Testcontainers `@ServiceConnection` para seguridad,
escenarios, expiración y concurrencia; `MutableClock` de test; `@MockitoBean PaymentGateway` solo para
la pasarela caída.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: crear una orden de 50 líneas con un número fijo de sentencias (bloqueo de
carrito, carga de líneas, catálogo en lote, stocks en lote `FOR UPDATE`, inserciones en lote con
`hibernate.jdbc.batch_size = 50` y `order_inserts`);
listado = 1 consulta + 1 `count`; detalle = 4 consultas fijas.

**Constraints**: sin pasarela real, reembolsos, impuestos, envío ni cupones (Out of Scope);
contratos de 003, 004 y 006 inmutables y 005 solo aditivo (FR-027); expiración ≤ 1 min tras el plazo
(FR-014); CORS ya admite `POST` y `PUT`.

**Scale/Scope**: ~10 000 productos; ≤ 50 líneas por orden; 8 operaciones en 6 rutas; 4 tablas nuevas;
1 módulo nuevo; 2 fachadas públicas nuevas.

No quedan «NEEDS CLARIFICATION»: la spec tiene 5 clarificaciones y research.md resuelve el resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Módulo vertical `order/{domain,application,payment,web,config}` (R1) | ✅ |
| I | Límites verificados con Modulith | `ModularityTests`; `allowedDependencies = {"catalog", "inventory", "cart"}`; ningún módulo importa `order` | ✅ |
| I | Solo API pública o eventos entre módulos | `CatalogProducts` (existente), `CartCheckout` e `InventoryReservations` (nuevas, paquete raíz). Sin FK de `order` hacia tablas de otros módulos (R12) | ✅ |
| I | Terceros como puerto con simulación desacoplada | `PaymentGateway` (puerto) + `SimulatedPaymentGateway` en `order.payment` (R6) | ✅ |
| II | Invariantes en el dominio | `Order` (transiciones, total, plazo, un solo pago aprobado), `OrderLine` (subtotal), `ShippingAddress`, `StockLevel.reserve/release`; respaldo con `CHECK` y únicos en V7 | ✅ |
| II | Dinero `BigDecimal`/`Money` | `BigDecimal` escala 0 en dominio, `NUMERIC(12,0)` en BD, `long` solo en DTO (R10) | ✅ |
| II | Identificadores como VO | IDs `UUID` como 004–006; `ShippingAddress` es VO `record` | ✅ |
| III | Java 25, Boot 4.1.x, APIs estables | `@Lock(PESSIMISTIC_WRITE)`, `@Scheduled`, `@EnableScheduling`, `@Embeddable` record, `noRollbackFor`: APIs estables | ✅ |
| III | Sin dependencias nuevas sin ADR | Ninguna (sin ShedLock, R7) | ✅ |
| III | DTO, comandos, eventos y VO como `record` | Comandos, `PaymentResult`, `ReservationResult`, `CartCheckoutItem`, `ShippingAddress`, DTO | ✅ |
| III | Lombok solo en entidades, sin `@Data` | `@Getter` en `Order`, `OrderLine`, `OrderStatusChange`, `PaymentAttempt` | ✅ |
| IV | Flyway versionado; migración aplicada inmutable | `V7__create_orders.sql` nueva; el cambio a `stock_movements` es un `ALTER` en V7, V5 intacta | ✅ |
| IV | `ddl-auto=validate`, OSIV off | Sin cambios; `SchemaDriftIT` valida las tablas nuevas | ✅ |
| IV | Sin N+1 | Listado 1+1, detalle 4 fijas, checkout en lotes (R12) | ✅ |
| IV | `@Transactional` en aplicación; `readOnly` en consultas | `OrderQueryService` y las lecturas de `AdminOrderService` `readOnly`; escrituras `@Transactional`; fachadas `MANDATORY` | ✅ |
| IV | Entidades no expuestas; DTO + MapStruct | `OrderMapper` (MapStruct) de `OrderSummary`/`OrderDetail` a DTO | ✅ |
| IV | `/api/v1`, colecciones en plural, sin verbos | `orders`, `payments`; `status` como sub-recurso singular manipulado con `PUT`; `/admin/` para ADMIN (R2) | ✅ |
| IV | Un único `@RestControllerAdvice`, `ProblemDetail` | 7 `ErrorResponseException` + 1 de 401; `GlobalExceptionHandler` sin cambios (R11) | ✅ |
| IV | Todo listado paginado con máximo | Ambos listados: tamaño 20 por defecto, máximo 100 (FR-018) | ✅ |
| IV | JSpecify; `Optional`; colecciones nunca `null` | `@NullMarked` en paquetes nuevos; `cancellationReason`, `additionalInfo`, `orderId`, `adminId` `@Nullable`; repos con `Optional` | ✅ |
| V | JWT nativo | Sin cambios de mecanismo; `sub` y `email` del token (R4) | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/orders/**` CUSTOMER y `/api/v1/admin/**` ADMIN en el filtro + `@PreAuthorize` en servicios. `OrderExpirationService` sin `@PreAuthorize` y sin ruta HTTP (R3) | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva | ✅ |
| V | Anti IDOR/BOLA; identidad del token | Toda consulta/escritura del cliente filtra por `id` **y** `customer_id = sub`; ajena = 404 (FR-025) | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests`; (2) `OrderTests`, `OrderStatusTests`, `OrderLineTests`, `ShippingAddressTests`, `StockLevelReservationTests` sin Spring; (3) 401/403/404 ajeno; (4) flujo feliz de cada endpoint. Más un test por escenario de la spec (R14) | ✅ |
| VI | Testcontainers; sin H2 | `TestcontainersConfiguration` existente | ✅ |
| VI | Mocks solo en I/O y aplicación en `@WebMvcTest` | `Clock` (MutableClock) y `PaymentGateway` (solo caída); servicios mockeados en `@WebMvcTest`; dominio real | ✅ |
| VI | Cero advertencias | Toolchain sin cambios | ✅ |
| VII | Sin interfaces especulativas | Única interfaz nueva: `PaymentGateway` (puerto, VII.2). Fachadas y servicios concretos | ✅ |
| VII | Sin patrones GoF por defecto | `sealed` + `switch` para `PaymentResult`, `ReservationResult` y transiciones | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| VII | Sin requisitos no pedidos | Sin reembolsos, libreta de direcciones, notificaciones, límite de órdenes ni formato de teléfono | ✅ |
| Hig. | DTO de entrada con `@Valid` | `PlaceOrderRequest` (y su `ShippingAddressRequest` anidado), `PayOrderRequest`, `CustomerOrderStatusRequest`, `AdminOrderStatusRequest` | ✅ |
| Hig. | CORS explícito; sin PII en logs | CORS sin cambios; nunca se registran `paymentToken`, correo ni dirección | ✅ |
| DoD | spec/plan/tasks aprobados; OpenAPI | [contracts/openapi.yaml](contracts/openapi.yaml) y [contracts/inventory-movements-delta.yaml](contracts/inventory-movements-delta.yaml) a contrastar con `/v3/api-docs`; `tasks.md` pendiente (`/speckit-tasks`) | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade un módulo, dos
fachadas públicas concretas, un puerto con su simulación, una línea de autorización en `platform` y
un cambio aditivo en `inventory`; ninguna dependencia, ningún advice, ninguna ruta anónima.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Puerto `PaymentGateway` + `SimulatedPaymentGateway` | Exigido por I para terceros no implementados; permite simular la caída en tests | Lógica de aprobación dentro del servicio (viola I) | 1 interfaz + 1 clase + 1 `sealed` |
| Fachada `CartCheckout.drain` | `order` necesita leer y vaciar el carrito con su bloqueo, sin tocar internos de `cart` (I) | Evento `OrderPlaced` → `cart` se vacía (fuera de la transacción: carrito y orden divergen) | 1 clase + 1 record |
| Fachada `InventoryReservations` + `ReservationResult` | Descontar/devolver stock con bloqueo y movimiento en la misma transacción (FR-004, FR-015, FR-022) | Evento a `inventory` (no atómico); `UPDATE … WHERE quantity >= q` (no distingue estados ni reporta todas las líneas) | 1 clase + 1 `sealed` |
| `FOR UPDATE` en carrito, stocks y orden | Última unidad, doble clic, pago ↔ cancelación ↔ expiración: exactamente uno gana (FR-004, FR-011, FR-017) | `@Version` (el segundo pago llamaría a la pasarela; reintentos) | Escrituras serializadas por recurso; orden de bloqueo fijo contra interbloqueos (R5) |
| `noRollbackFor` en pagar/cancelar | Registrar el intento rechazado y la expiración perezosa aunque la respuesta sea 409 | `TransactionTemplate` + resultado `sealed` (más código, mismo efecto) | Invariante: esas excepciones solo se lanzan con el agregado consistente (R6) |
| `MovementReason` separado de `AdjustmentReason` | Motivos nuevos en la salida sin que el `POST` de ajustes los acepte (FR-027) | Ampliar `AdjustmentReason` (cambia el contrato de entrada de la 005) | 1 enum + mapeo trivial |
| Job `@Scheduled` + expiración perezosa | ≤ 1 min tras el plazo (FR-014) y pagos/cancelaciones tardías coherentes | Solo perezosa (el stock queda apartado si nadie toca la orden); `pg_cron` (lógica en BD) | 1 clase de job + 1 servicio sin `@PreAuthorize` + 1 propiedad para desactivarlo en tests |
| `customer_email` copiado del token | Vista de administración con correo (FR-020) sin depender de `identity` | API pública en `identity` (dependencia + consulta por listado) | 1 columna; el correo es el del momento de la compra |
| Servicios `OrderCheckoutService`, `OrderPaymentService`, `OrderCancellationService`, `OrderQueryService`, `AdminOrderService`, `OrderExpirationService` | Políticas transaccionales y de autorización distintas (CUSTOMER escritura, `noRollbackFor`, `readOnly`, ADMIN, sin auth) | Un `OrderService` con anotaciones por método mezcladas | 6 clases cohesivas por caso de uso |
| `OrderTransitionException` de dominio + traducción | El dominio no conoce HTTP | Que `Order` lance `ErrorResponseException` | 1 excepción + `catch` en servicios |
| `OrderTokenException` copiada de `CartTokenException` | 401 limpio sin importar internos de `cart` | Importar la de `cart.web` | ~20 líneas duplicadas |
| Colecciones `LAZY` en `Order` en vez de repositorios hijos | El detalle necesita líneas, cambios e intentos; el agregado ya los tiene para escribir | `OrderLineRepository`, `OrderStatusChangeRepository`, `PaymentAttemptRepository` (3 interfaces para la misma lectura) | Recorrer las colecciones dentro de la transacción `readOnly`: mismas 4 sentencias fijas |
| `status` de entrada como `String` + `@Pattern` | Un valor desconocido y uno no permitido deben responder ambos 400 con `errors[].field = status` (US6) | Enum + `@AssertTrue` (el campo del error sería el del método, y un valor desconocido falla al deserializar sin `errors`) | Conversión a `OrderStatus` en el controlador |

## Project Structure

### Documentation (this feature)

```text
specs/007-checkout-orders/
├── plan.md              # Este archivo
├── research.md          # Phase 0 (R1–R14)
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   ├── openapi.yaml                    # Phase 1: 6 rutas, 8 operaciones
│   └── inventory-movements-delta.yaml  # Phase 1: cambio aditivo al historial de la 005
├── checklists/
│   └── requirements.md  # /speckit-specify
└── tasks.md             # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V7__create_orders.sql  # nuevo
src/main/resources/application.yaml                    # modificado: mangateca.orders.expiration.enabled
src/test/resources/application-test.yaml               # modificado: expiración desactivada

src/main/java/com/mangateca/api/
├── platform/security/SecurityConfiguration.java       # modificado: /api/v1/orders/** hasRole CUSTOMER
├── cart/
│   ├── CartCheckout.java                              # nuevo (API pública)
│   └── CartCheckoutItem.java                          # nuevo (API pública)
├── inventory/
│   ├── InventoryReservations.java                     # nuevo (API pública)
│   ├── ReservationResult.java                         # nuevo (API pública, sealed)
│   ├── domain/StockLevel.java                         # modificado: reserve, release
│   ├── domain/StockMovement.java                      # modificado: MovementReason, orderId, admin nullable, forOrder
│   ├── domain/MovementReason.java                     # nuevo
│   ├── domain/StockLevelRepository.java               # modificado: findAllForUpdate
│   ├── web/StockMovementResponse.java                 # modificado: reason MovementReason, orderId, admin nullable
│   └── web/InventoryMapper.java                       # modificado si el mapeo lo requiere
└── order/
    ├── package-info.java                              # @ApplicationModule(allowedDependencies = {"catalog","inventory","cart"})
    ├── domain/
    │   ├── Order.java, OrderLine.java, OrderStatusChange.java, PaymentAttempt.java
    │   ├── OrderStatus.java, CancellationReason.java, PaymentAttemptResult.java
    │   ├── ShippingAddress.java                       # @Embeddable record
    │   ├── OrderTransitionException.java
    │   ├── OrderRepository.java                       # findForUpdate(id[, customerId]), páginas, findExpiredIds
    │   └── package-info.java                          # sin repositorios hijos: colecciones LAZY del agregado
    ├── application/
    │   ├── OrderCheckoutService.java, OrderPaymentService.java, OrderCancellationService.java
    │   ├── OrderQueryService.java, AdminOrderService.java, OrderExpirationService.java
    │   ├── PaymentGateway.java, PaymentResult.java    # puerto + sealed
    │   ├── PlaceOrderCommand.java, PayOrderCommand.java
    │   ├── OrderSummary.java, OrderDetail.java, UnpurchasableLine.java
    │   ├── CartEmptyException.java, CartNotPurchasableException.java, OrderTotalChangedException.java,
    │   │   PaymentDeclinedException.java, OrderStatusConflictException.java,
    │   │   PaymentGatewayUnavailableException.java, OrderNotFoundException.java
    │   └── package-info.java
    ├── payment/
    │   ├── SimulatedPaymentGateway.java
    │   └── package-info.java
    ├── config/
    │   ├── OrderSchedulingConfiguration.java          # @EnableScheduling condicional
    │   ├── OrderExpirationJob.java                    # @Scheduled(fixedDelay = 30 s)
    │   └── package-info.java
    └── web/
        ├── OrderController.java                       # /api/v1/orders/**
        ├── AdminOrderController.java                  # /api/v1/admin/orders/**
        ├── PlaceOrderRequest.java, ShippingAddressRequest.java, PayOrderRequest.java,
        │   CustomerOrderStatusRequest.java, AdminOrderStatusRequest.java
        ├── OrderSummaryResponse.java, AdminOrderSummaryResponse.java,
        │   OrderDetailResponse.java, AdminOrderDetailResponse.java, (líneas, cambios, intentos)
        ├── OrderMapper.java, PageParams.java, PageResponse.java, OrderTokenException.java
        └── package-info.java

src/test/java/com/mangateca/api/
├── support/MutableClock.java                          # nuevo (o en order/support)
├── persistence/OrderMigrationIT.java                  # nuevo
├── inventory/domain/StockLevelReservationTests.java   # nuevo
└── order/
    ├── support/OrderTestData.java                     # productos publicados con precio y stock, carritos
    ├── domain/   (OrderTests, OrderStatusTests, OrderLineTests, ShippingAddressTests)
    ├── web/      (OrderControllerTests, AdminOrderControllerTests)
    └── *IT       (OrderSecurityIT, OrderPlaceIT, OrderPaymentIT, OrderHistoryIT, OrderCancelIT,
                   OrderExpirationIT, AdminOrderIT, OrderInventoryIT, OrderConcurrencyIT)
```

**Structure Decision**: módulo vertical con la organización de `inventory`, más `payment/` para el
adaptador simulado (fuera de `application`, que solo conoce el puerto) y `config/` para el
planificador.

### Archivos existentes de 001–006 que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `platform/security/SecurityConfiguration.java` | 001 | `.requestMatchers("/api/v1/orders/**").hasRole("CUSTOMER")` | No (rutas nuevas) |
| `inventory/domain/StockLevel.java` | 005 | `reserve`, `release` | No |
| `inventory/domain/StockMovement.java` | 005 | `MovementReason`, `orderId`, admin `@Nullable`, fábrica `forOrder` | No (persistencia) |
| `inventory/domain/StockLevelRepository.java` | 005 | `findAllForUpdate` | No |
| `inventory/web/StockMovementResponse.java` | 005 | `reason` con 2 valores nuevos, `orderId`, `adminId`/`adminEmail` nulos en movimientos de órdenes | Sí, aditivo (FR-027) |
| `src/main/resources/application.yaml` | 001 | `mangateca.orders.expiration.enabled: true`; `hibernate.jdbc.batch_size: 50` y `order_inserts: true` | No |
| `src/test/resources/application-test.yaml` | 001 | `mangateca.orders.expiration.enabled: false` | No |
| `src/test/.../persistence/FlywayMigrationIT.java` | 001 | Añade las 4 tablas nuevas a la lista exacta | No (excepción de SC-007) |
| `src/test/.../inventory/domain/StockLevelTests.java` | 005 | La aserción de motivo pasa a `MovementReason.RESTOCK` (cambio de tipo, mismo significado) | No (excepción de SC-007) |

No cambian: `GlobalExceptionHandler`, `CartService`/`CartQueryService` (la fachada reutiliza
`CartRepository.findByCustomerId` y `Cart.clear`), `StockAdjustmentService`, `AdjustmentReason`,
`CatalogProducts`, V1–V6 y ningún otro test de 001–006 en sus aserciones (SC-007).

## Complexity Tracking

Sin violaciones de la Constitución que justificar. El puerto de pago, las dos fachadas públicas, el
bloqueo pesimista, `noRollbackFor` y el planificador están en la tabla de trade-offs y en research
(R1, R5–R8).
