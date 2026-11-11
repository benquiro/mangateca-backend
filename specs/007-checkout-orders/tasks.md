---
description: "Task list for 007-checkout-orders"
---

# Tasks: Checkout & Orders

**Input**: Design documents from `/specs/007-checkout-orders/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/openapi.yaml](contracts/openapi.yaml),
[contracts/inventory-movements-delta.yaml](contracts/inventory-movements-delta.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que la spec pide explícitamente («cada
  escenario de aceptación de esta sección MUST tener un test automatizado»):
  - Invariantes de dominio de `Order`, `OrderStatus`, `OrderLine`, `ShippingAddress` y
    `StockLevel.reserve/release` como tests unitarios sin Spring ni BD (VI.2).
  - Seguridad: 401 sin token, 403 con el rol equivocado (cuerpo válido e inválido), órdenes ajenas
    → 404 (VI.3).
  - Flujo feliz de cada endpoint (VI.4; checkout y pago son endpoints críticos).
  - Un test por cada escenario Given-When-Then de `spec.md` (tabla «Trazabilidad escenarios →
    tests»).
  - Lo que research R14 fija como test: migración V7, concurrencia (`OrderConcurrencyIT`) y
    pasarela caída.
  - Los casos borde de `spec.md` que no son escenarios se implementan en sus tareas; solo tienen
    test propio los que nombra la tabla de trazabilidad.
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests` (`ApplicationModules.verify()`), `ApiApplicationTests` y `SchemaDriftIT`
  **ya existen** y cubren `order` sin cambios: no se genera tarea; corren en cada checkpoint.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **Mocks**: solo la capa de aplicación de `order` en `@WebMvcTest`; en los IT, únicamente
  `PaymentGateway` (`@MockitoSpyBean` para afirmar que no se invoca, `@MockitoBean` para la
  pasarela caída). El tiempo se controla con `MutableClock` (T027), nunca con mocks de `Clock`.
- **Reloj por test**: `MutableClock` es un bean compartido por el contexto en caché; **todo IT que
  lo importe** llama a `mutableClock.set(Instant.now())` en su `@BeforeEach` para que el avance de
  un test (31 min, 2 h) no se filtre a los siguientes.
- **Órdenes de `OrderTestData`**: no descuentan stock. Una orden `PENDING_PAYMENT` creada así solo
  se usa donde no se afirma la invariante SC-002 ni el stock resultante, y sus productos MUST
  tener fila en `stock_levels` (la liberación la exige). Los escenarios que comprueban stock
  apartado o devuelto crean la orden por HTTP.
- **Precios en CLP enteros** (research R10): 1050, 300, 3000, 1000, 1200, 2000.
- **Datos de prueba** solo en `src/test`: productos y stock con
  `CartTestData.publishedProduct(catalog, inventory, title, price, stock)` (sin cambios), carritos
  con `CartTestData` (sin cambios) y órdenes con `OrderTestData` (T028). Cada IT llama, al
  empezar, a `OrderTestData.clear()`, `CartTestData.clear()` y `CatalogTestData.clear()` en ese
  orden. **Ningún `INSERT` de datos en V7.**
- **Tokens de cliente con correo**: crear una orden exige el claim `email`; los IT usan
  `TestTokens.token(subject, List.of("CUSTOMER"), email)` de
  `src/test/java/com/mangateca/api/TestSecurityConfiguration.java`. ADMIN:
  `token(subject, List.of("ADMIN"), email)`.
- **`@WebMvcTest`**: mismo `@Import` que
  `src/test/java/com/mangateca/api/cart/web/CartControllerTests.java` (cadena de seguridad de
  `platform` e `identity`, `ProblemDetails*`), más `OrderMapperImpl`; `MockMvcTester` y
  `jwt().jwt(j -> j.subject(<uuid>).claim("email", "c@example.com")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))`.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, OrderTestClockConfiguration.class})`
  + `RestTestClient`, como `src/test/java/com/mangateca/api/cart/CartAddIT.java`.
- **Nombres de la API**: spec → API/código (research R8, R9, R11): PENDIENTE_PAGO →
  `PENDING_PAYMENT`, PAGADA → `PAID`, ENVIADA → `SHIPPED`, ENTREGADA → `DELIVERED`, CANCELADA →
  `CANCELLED`; CLIENTE → `CUSTOMER`, EXPIRADA → `EXPIRED`; APROBADO → `APPROVED`, RECHAZADO →
  `DECLINED`; NO_DISPONIBLE → `UNAVAILABLE`, AGOTADO → `OUT_OF_STOCK`, STOCK_INSUFICIENTE →
  `INSUFFICIENT_STOCK`; ORDEN → `ORDER`, LIBERACION → `RELEASE`.
- **Archivos que no se modifican**: V1–V6, `GlobalExceptionHandler`, `CartService`,
  `CartQueryService`, `StockAdjustmentService`, `AdjustmentReason`, `CatalogProducts`,
  `CatalogTestData`, `InventoryTestData`, `CartTestData`, `pom.xml` y ningún test de 001–006 en sus
  aserciones. Excepciones (SC-007): `FlywayMigrationIT` (001, T004) y la aserción de motivo de
  `StockLevelTests` (005, T007), que pasa de `AdjustmentReason.RESTOCK` a `MovementReason.RESTOCK`.
- **Repositorios**: solo `OrderRepository`. Las colecciones `LAZY` del agregado `Order`,
  recorridas dentro de la transacción `readOnly`, dan las 4 sentencias fijas del detalle (plan
  «trade-offs», research R12).
- **Fuera de alcance** (spec): pasarela real, reembolsos, cancelar órdenes pagadas, compra parcial,
  invitados, libreta de direcciones, impuestos, envío, cupones, notificaciones, límite de órdenes.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias** («depende de …»). **Nunca** en tareas que tocan
  `V7__create_orders.sql`, `Order`, `OrderRepository`, `OrderController`, `OrderControllerTests`,
  `OrderConcurrencyIT`, `StockLevel`, `StockMovement` o `SecurityConfiguration`.
- **[USn]**: historia de `spec.md` (US1–US7).
- **Tipo**: `[TEST]`, `[CODE]`, `[CONFIG]`, `[MIGRATION]` o `[DOC]`.
- «**Modifica (00x)**» marca un archivo existente de las features 001–006.
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/order/`,
  `test/` = `src/test/java/com/mangateca/api/order/`,
  `cart/` = `src/main/java/com/mangateca/api/cart/`,
  `inventory/` = `src/main/java/com/mangateca/api/inventory/`,
  `inventoryTest/` = `src/test/java/com/mangateca/api/inventory/`. Las demás rutas son completas
  desde la raíz del repositorio.

---

## Phase 1: Setup

**Purpose**: esqueleto del módulo nuevo `order`.

- [X] T001 [CODE] Crear el módulo: `package-info.java` raíz con `@NullMarked @ApplicationModule(displayName = "Orders", allowedDependencies = {"catalog", "inventory", "cart"})` y `package-info.java` con `@NullMarked` en `domain`, `application`, `payment`, `config` y `web` (mismo formato que `cart/package-info.java`). Sin dependencias Maven nuevas ni ADR. — `main/package-info.java`, `main/domain/package-info.java`, `main/application/package-info.java`, `main/payment/package-info.java`, `main/config/package-info.java`, `main/web/package-info.java` — plan «Structure Decision»; research R1; Constitución I

**Checkpoint**: `./mvnw verify` en verde; `ModularityTests` detecta el módulo `Orders` sin
violaciones.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: esquema V7, reserva y liberación en `inventory`, vaciado del carrito desde `cart`,
agregado `Order`, errores, regla de seguridad, vistas de lectura, DTO de detalle y soporte de
tests.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V7 (test-first)

- [X] T002 [P] [TEST] Crear `OrderMigrationIT` con el patrón de `src/test/java/com/mangateca/api/persistence/CartMigrationIT.java` (`@JdbcTest` + `@AutoConfigureTestDatabase(replace = NONE)` + `@Import(TestcontainersConfiguration.class)`; `CREATE DATABASE` nueva, `DataSource` propio; `Flyway…target("6").migrate()`, inserta por JDBC una editorial, un producto, su `stock_levels` y un movimiento de administrador `RESTOCK`; luego `target("7").migrate()`). Afirma: (1) el movimiento previo sigue válido (cumple `stock_movements_origin_ck`); (2) en `pg_constraint` existen los `CHECK`, FK y únicos de data-model §1–§5 (`orders.status`, coherencia `(status = 'CANCELLED') = (cancellation_reason IS NOT NULL)`, `total > 0`, `total_quantity > 0`, `payment_deadline > created_at`; `order_lines` `position > 0`, `unit_price > 0`, `quantity BETWEEN 1 AND 10`, `subtotal = unit_price * quantity`, únicos `(order_id, position)` y `(order_id, product_id)`; `order_status_changes` único `(order_id, sequence)`; `payment_attempts` `result IN ('APPROVED','DECLINED')`, `amount > 0`; `stock_movements_reason_ck` y `stock_movements_origin_ck`); (3) en `pg_indexes` existen `orders_customer_created_idx`, `orders_status_created_idx`, `orders_created_idx`, `orders_pending_deadline_idx`, `payment_attempts_order_idx` y `payment_attempts_one_approved_uk`; (4) violaciones: orden `CANCELLED` sin motivo, `PAID` con motivo, línea con `subtotal` ≠ `unit_price * quantity`, línea con `quantity = 11`, dos intentos `APPROVED` de la misma orden (falla por `payment_attempts_one_approved_uk`), movimiento `ORDER` con `admin_id` o sin `order_id`, movimiento `RESTOCK` con `order_id` o sin `admin_id`; (5) un movimiento `ORDER` con `delta = -2`, `order_id` y administrador nulo se inserta; (6) `DELETE FROM orders` borra líneas, cambios e intentos (cascada). Debe fallar hasta T003. — `src/test/java/com/mangateca/api/persistence/OrderMigrationIT.java` — FR-010, FR-011, FR-016, FR-017, FR-022; data-model §1–§5; research R12
- [X] T003 [MIGRATION] Crear `V7__create_orders.sql` (V1–V6 intactas) con las tablas, restricciones e índices **literales** de data-model §1–§4 (`orders`, `order_lines`, `order_status_changes`, `payment_attempts`; FK `order_id` `ON DELETE CASCADE` hacia `orders(id)`; **sin FK** de `orders.customer_id`, `order_lines.product_id` ni `stock_movements.order_id`) y el `ALTER TABLE stock_movements` literal de data-model §5 (`admin_id` y `admin_email` `DROP NOT NULL`, `ADD COLUMN order_id UUID`, `stock_movements_reason_ck` ampliado con `'ORDER', 'RELEASE'`, `stock_movements_origin_ck` nuevo). Restricciones con nombre explícito (`<tabla>_<columna>_ck`, `_uk`, `_idx`) para que T002 las encuentre. Sin datos. — `src/main/resources/db/migration/V7__create_orders.sql` — FR-003, FR-006, FR-010, FR-011, FR-016, FR-017, FR-022, FR-027; data-model §1–§5; research R12; depende de T002
- [X] T004 [TEST] **Modifica (001)** `FlywayMigrationIT`: añadir `orders`, `order_lines`, `order_status_changes` y `payment_attempts` a la lista exacta de tablas (única aserción tocada, igual que en la 005 y la 006) y actualizar su `@DisplayName` para nombrar las órdenes (V7). — `src/test/java/com/mangateca/api/persistence/FlywayMigrationIT.java` — SC-007 (excepción documentada); depende de T003

### Reserva y liberación en `inventory` (test obligatorio VI.2, test-first)

- [X] T005 [P] [TEST] Crear `StockLevelReservationTests` (sin Spring; stock armado con `StockLevelFixtures` y `Clock.fixed`): `reserve(2, orderId, clock)` con stock 5 → cantidad 3, movimiento `MovementReason.ORDER`, `delta = -2`, `quantityAfter = 3`, `orderId` presente, `adminId` y `adminEmail` `null`, `stockVersion = version + 1`, `updatedAt = now`; `reserve` que dejaría el stock bajo cero (stock 1, pide 2) → `InsufficientStockException` sin cambiar cantidad ni `updatedAt`; `reserve(0, …)` → `IllegalArgumentException`; `release(2, orderId, clock)` con stock 3 → 5, movimiento `RELEASE`, `delta = +2`, `orderId`, administrador `null`; `release` que superaría `Integer.MAX_VALUE` → `IllegalArgumentException`; `release(0, …)` → `IllegalArgumentException`. Debe no compilar hasta T008. — `inventoryTest/domain/StockLevelReservationTests.java` — FR-004, FR-015, FR-022, FR-023; data-model §6; research R8
- [X] T006 [CODE] **Modifica (005)** `StockMovement` + enum nuevo `MovementReason { RESTOCK, CORRECTION, LOSS, ORDER, RELEASE }` en `inventory.domain` con `static MovementReason of(AdjustmentReason reason)` (`switch` exhaustivo): `reason` pasa a `MovementReason` (mismo `@Enumerated(STRING)`, `length = 10`); `adminId` y `adminEmail` pasan a `@Nullable` (`nullable = true`); campo nuevo `@Column(name = "order_id") @Nullable UUID orderId`; `record(...)` **conserva su firma** (`AdjustmentReason`) y convierte con `MovementReason.of`; fábrica nueva de paquete `static StockMovement forOrder(StockLevel stock, int delta, MovementReason reason, UUID orderId, Instant at, long stockVersion)` que exige `reason` ∈ {`ORDER`, `RELEASE`} (si no, `IllegalArgumentException`) y deja el administrador nulo. Actualizar el Javadoc de la clase (se crea desde `adjust`, `reserve` y `release`). `AdjustmentReason` no cambia. — `inventory/domain/MovementReason.java`, `inventory/domain/StockMovement.java` — FR-022, FR-027; data-model §5; research R8
- [X] T007 [TEST] **Modifica (005)** `StockLevelTests`: la aserción `assertThat(movement.getReason()).isEqualTo(AdjustmentReason.RESTOCK)` pasa a `MovementReason.RESTOCK` (único cambio; mismo significado). — `inventoryTest/domain/StockLevelTests.java` — SC-007 (excepción: lista cerrada de motivos); depende de T006
- [X] T008 [CODE] **Modifica (005)** `StockLevel`: `public StockMovement reserve(int quantity, UUID orderId, Clock clock)` y `public StockMovement release(int quantity, UUID orderId, Clock clock)` con las reglas de data-model §6 (`quantity > 0`; resultado ≥ 0 o `InsufficientStockException`; resultado ≤ `Integer.MAX_VALUE`; sin cambios si falla); ambos fijan `updatedAt = clock.instant()` y devuelven `StockMovement.forOrder(this, ±quantity, ORDER|RELEASE, orderId, updatedAt, version + 1)`. `adjust` no cambia. — `inventory/domain/StockLevel.java` — FR-004, FR-015, FR-022, FR-023; data-model §6; research R8; depende de T005, T006
- [X] T009 [CODE] **Modifica (005)** `StockLevelRepository`: `@Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select s from StockLevel s where s.productId in :ids order by s.productId") List<StockLevel> findAllForUpdate(@Param("ids") Collection<UUID> ids)` (orden fijo de bloqueo, research R5). Ninguna consulta existente cambia. — `inventory/domain/StockLevelRepository.java` — FR-004, FR-015; research R5, R8
- [X] T010 [CODE] **Modifica (005)** `StockMovementResponse` (cambio aditivo, `contracts/inventory-movements-delta.yaml`): `reason` pasa a `MovementReason`; `adminId` y `adminEmail` `@Nullable` con `@Schema(nullable = true, description = "null en movimientos ORDER y RELEASE.")`; componente nuevo `@Schema(nullable = true) @Nullable UUID orderId` antes de `createdAt`. `InventoryMapper` mapea los campos por nombre sin cambios de firma (ajustar solo si MapStruct lo exige). La entrada `StockAdjustmentRequest.reason` sigue siendo `AdjustmentReason`. — `inventory/web/StockMovementResponse.java`, `inventory/web/InventoryMapper.java` — FR-022, FR-027; contrato `inventory-movements-delta.yaml`; depende de T006
- [X] T011 [CODE] API pública nueva de `inventory` en su paquete raíz: `sealed interface ReservationResult permits Reserved, Shortage` con `record Reserved()` y `record Shortage(Set<UUID> outOfStock, Set<UUID> insufficient)` (`Set.copyOf`; sin cantidades); fachada `InventoryReservations` (clase concreta `@Service`, sin interfaz, `@Transactional(propagation = MANDATORY)`, `Clock` inyectado), Javadoc «API pública del módulo, consumida por `order`»:
  - `ReservationResult reserve(UUID orderId, Map<UUID, Integer> quantities)`: mapa vacío → `Reserved` sin consulta; si no, `findAllForUpdate(quantities.keySet())`; producto sin fila = stock 0. Stock 0 → `outOfStock`; 0 < stock < pedido → `insufficient`. Si alguno falla → `Shortage` **sin modificar nada**. Si no, por cada stock en orden de `productId`: `reserve(...)` y `StockMovementRepository.saveAll` de los movimientos.
  - `void release(UUID orderId, Map<UUID, Integer> quantities)`: `findAllForUpdate`; por cada uno `release(...)` + `saveAll`; libera aunque el producto ya no esté publicado (no consulta `catalog`); una fila ausente → `IllegalStateException` (inalcanzable, research R8).
  — `inventory/ReservationResult.java`, `inventory/InventoryReservations.java` — FR-002, FR-004, FR-015, FR-022, FR-023; Edge Cases (stock liberado de producto despublicado); data-model §7; research R1, R5, R8; depende de T008, T009

### API pública de `cart`

- [X] T012 [P] [CODE] API pública nueva de `cart` en su paquete raíz: `record CartCheckoutItem(UUID productId, int quantity)` y fachada `CartCheckout` (clase concreta `@Service`, sin interfaz, `@Transactional(propagation = MANDATORY)`, `Clock` inyectado), Javadoc «API pública del módulo, consumida por `order`»: `List<CartCheckoutItem> drain(UUID customerId)` — `CartRepository.findByCustomerId` (mismo `FOR UPDATE` que `CartService`); sin carrito o sin líneas → `List.of()` **sin crear la fila**; si no, copia las líneas en el orden de `position`, `cart.clear(clock.instant())` y devuelve la copia. `CartRepository`, `Cart`, `CartService` y `CartQueryService` no cambian. — `cart/CartCheckoutItem.java`, `cart/CartCheckout.java` — FR-001, FR-004; Edge Cases (doble clic, carrito concurrente); data-model §7; research R1, R5

### Agregado `Order` (tests obligatorios VI.2, test-first)

- [X] T013 [P] [TEST] Crear `OrderStatusTests` (sin Spring), tabla parametrizada completa 5 × 5 de `OrderStatus.canTransitionTo`: solo `PENDING_PAYMENT → PAID`, `PENDING_PAYMENT → CANCELLED`, `PAID → SHIPPED` y `SHIPPED → DELIVERED` son `true`; `DELIVERED` y `CANCELLED` no transicionan a nada; ningún estado transiciona a sí mismo. Debe no compilar hasta T017. — `test/domain/OrderStatusTests.java` — FR-016; data-model §1 «Transiciones»; research R9
- [X] T014 [P] [TEST] Crear `OrderLineTests` (sin Spring): `OrderLine.of(productId, "Título", 1050, 2)` → `subtotal = 2100` (`BigDecimal`, escala 0); `quantity` 0 y 11 → `IllegalArgumentException` (`CHECK (quantity BETWEEN 1 AND 10)`); `unitPrice` 0 o negativo → `IllegalArgumentException` (`CHECK (unit_price > 0)`); título en blanco o de más de 300 caracteres → `IllegalArgumentException` (`VARCHAR(300) NOT NULL`); 10 × 9 999 999 sin pérdida de precisión. Debe no compilar hasta T020. — `test/domain/OrderLineTests.java` — FR-003; data-model §2; research R10
- [X] T015 [P] [TEST] Crear `ShippingAddressTests` (sin Spring): campos válidos se conservan recortando espacios externos; `additionalInfo` `null`, vacío o en blanco → `null`; cada obligatorio (`recipient`, `street`, `commune`, `region`, `phone`) `null`, vacío o en blanco → `IllegalArgumentException`; máximos tras recortar «`recipient` 100, `street` 150, `additionalInfo` 150, `commune` 80, `region` 80, `phone` 20»: el máximo exacto se acepta y uno más se rechaza. Debe no compilar hasta T018. — `test/domain/ShippingAddressTests.java` — FR-007; research R13
- [X] T016 [P] [TEST] Crear `OrderTests` (sin Spring, `Instant` fijo `NOW`):
  - `Order.place(id, customerId, email, address, lines, NOW)`: líneas P1 1050 × 2 y P2 300 × 3 → `total = 3000`, `totalQuantity = 5`, `PENDING_PAYMENT`, `cancellationReason = null`, `createdAt = updatedAt = NOW`, `paymentDeadline = NOW + 30 min` (`Order.PAYMENT_WINDOW`), `position` 1 y 2 en el orden recibido, historial con un único cambio `sequence = 1, PENDING_PAYMENT, NOW`; lista vacía o producto repetido → `IllegalArgumentException`.
  - `isPaymentOverdue(now)`: falso a `NOW + 29 min`, verdadero exactamente en `NOW + 30 min` y después; siempre falso fuera de `PENDING_PAYMENT`.
  - Transiciones: `markPaid`, `cancel(CUSTOMER|EXPIRED)`, `ship`, `deliver` válidas actualizan `status`, `updatedAt` y añaden un cambio con `sequence` siguiente (y `cancellationReason` solo en `CANCELLED`); toda transición no permitida por `OrderStatus.canTransitionTo` → `OrderTransitionException` sin cambiar estado, `updatedAt` ni historial.
  - `recordPayment(attempt)`: `DECLINED` en `PENDING_PAYMENT` se añade y el estado no cambia; `APPROVED` pasa a `PAID` en la misma llamada; cualquier intento fuera de `PENDING_PAYMENT` → `OrderTransitionException`; nunca dos `APPROVED`.
  - `quantitiesByProduct()` → `{P1: 2, P2: 3}`.
  Debe no compilar hasta T020. — `test/domain/OrderTests.java` — FR-003, FR-006, FR-009, FR-011, FR-013, FR-014, FR-016, FR-017; data-model §1; research R9
- [X] T017 [P] [CODE] Enums de dominio: `OrderStatus { PENDING_PAYMENT, PAID, SHIPPED, DELIVERED, CANCELLED }` con `boolean canTransitionTo(OrderStatus target)` (`switch` exhaustivo, FR-016); `CancellationReason { CUSTOMER, EXPIRED }`; `PaymentAttemptResult { APPROVED, DECLINED }`. — `main/domain/OrderStatus.java`, `main/domain/CancellationReason.java`, `main/domain/PaymentAttemptResult.java` — FR-010, FR-016; research R9; depende de T013
- [X] T018 [P] [CODE] VO `ShippingAddress` (`@Embeddable record`, Hibernate 7) con componentes `recipient`, `street`, `@Nullable additionalInfo`, `commune`, `region`, `phone` mapeados a `ship_recipient`, `ship_street`, `ship_additional_info`, `ship_commune`, `ship_region`, `ship_phone`; constantes `MAX_RECIPIENT = 100`, `MAX_STREET = 150`, `MAX_ADDITIONAL_INFO = 150`, `MAX_COMMUNE = 80`, `MAX_REGION = 80`, `MAX_PHONE = 20`; constructor compacto que recorta, normaliza el opcional vacío a `null` y lanza `IllegalArgumentException` según T015 (mensajes constantes, sin el valor recibido). Sin formato de teléfono ni catálogo de regiones (VII). — `main/domain/ShippingAddress.java` — FR-007; data-model §1; research R13; depende de T015
- [X] T019 [P] [CODE] `OrderTransitionException extends RuntimeException` de dominio, sin HTTP, mensaje constante. — `main/domain/OrderTransitionException.java` — FR-016; research R9
- [X] T020 [CODE] Entidades JPA (Lombok `@Getter`, sin `@Data` ni setters públicos; constructores `protected` para JPA; ID `UUID` asignado; `Persistable<UUID>` con `isNew` transitorio como `inventory/domain/StockMovement.java` para evitar el `SELECT` de `merge`):
  - `OrderLine` (`order_lines`: `id`, `order` `@ManyToOne(fetch = LAZY, optional = false)`, `position`, `productId`, `title`, `unitPrice`, `quantity`, `subtotal`); fábrica `OrderLine.of(UUID productId, String title, BigDecimal unitPrice, int quantity)` que valida y calcula `subtotal`; asignación de `order` y `position` de paquete.
  - `OrderStatusChange` (`order_status_changes`: `id`, `order`, `sequence`, `status`, `@Nullable cancellationReason`, `changedAt`), inmutable.
  - `PaymentAttempt` (`payment_attempts`: `id`, `order`, `result`, `amount`, `gatewayReference` máx. 64, `attemptedAt`), inmutable; fábrica `PaymentAttempt.of(PaymentAttemptResult, BigDecimal amount, String reference, Instant at)`. Sin campo del medio de pago (FR-010).
  - `Order` (`@Entity(name = "CustomerOrder") @Table(name = "orders")`; columnas de data-model §1; `@Embedded ShippingAddress`; `lines` `@OrderBy("position")`, `statusHistory` `@OrderBy("sequence")` y `paymentAttempts` `@OrderBy("attemptedAt")`, todas `@OneToMany(mappedBy = "order", cascade = ALL, fetch = LAZY)` expuestas como listas no modificables; `Duration PAYMENT_WINDOW = Duration.ofMinutes(30)`; `place`, `isPaymentOverdue`, `markPaid`, `cancel`, `ship`, `deliver`, `recordPayment`, `quantitiesByProduct` con las reglas de data-model §1 y T016).
  — `main/domain/OrderLine.java`, `main/domain/OrderStatusChange.java`, `main/domain/PaymentAttempt.java`, `main/domain/Order.java` — FR-003, FR-006, FR-009, FR-010, FR-011, FR-013–FR-017; data-model §1–§4; research R9, R10, R12; depende de T003, T014, T016, T017, T018, T019
- [X] T021 [CODE] `OrderRepository extends JpaRepository<Order, UUID>`:
  - `@Lock(PESSIMISTIC_WRITE) @Query("select o from CustomerOrder o where o.id = :id and o.customerId = :customerId") Optional<Order> findCustomerOrderForUpdate(UUID id, UUID customerId)`;
  - `@Lock(PESSIMISTIC_WRITE) @Query("select o from CustomerOrder o where o.id = :id") Optional<Order> findForUpdate(UUID id)`;
  - `@Query("select o from CustomerOrder o where o.id = :id and o.customerId = :customerId") Optional<Order> findCustomerOrder(UUID id, UUID customerId)`;
  - páginas con `Pageable` (el servicio pasa `Sort.by(DESC, "createdAt", "id")`): `Page<Order> findByCustomerId(UUID, Pageable)`, `findByCustomerIdAndStatus(UUID, OrderStatus, Pageable)`, `findByStatus(OrderStatus, Pageable)` y el `findAll(Pageable)` heredado (1 consulta + 1 `count`, sin colecciones);
  - `@Query("select o.id from CustomerOrder o where o.status = com.mangateca.api.order.domain.OrderStatus.PENDING_PAYMENT and o.paymentDeadline <= :now order by o.paymentDeadline") List<UUID> findExpiredIds(@Param("now") Instant now, Limit limit)`.
  — `main/domain/OrderRepository.java` — FR-011, FR-013, FR-014, FR-017, FR-018, FR-020, FR-025; research R6, R7, R12; depende de T020

### Errores HTTP (patrón de `cart/application/CartNotFoundException.java`)

- [X] T022 [P] [CODE] `ErrorResponseException` de `order`, `detail` constantes sin stock, valores enviados ni motivos de la pasarela (research R11):
  - `OrderNotFoundException` — 404, `about:blank`, cuerpo idéntico al de `CartNotFoundException` (`detail = "Recurso no encontrado."`);
  - `CartEmptyException` — 409, `urn:mangateca:problem:cart-empty`, `detail = "El carrito está vacío."`;
  - `CartNotPurchasableException(List<UnpurchasableLine> lines)` — 409, `urn:mangateca:problem:cart-not-purchasable`, `detail = "El carrito tiene productos que no se pueden comprar."`, propiedad `lines` = `[{productId, status}]` en el orden del carrito;
  - `OrderTotalChangedException` — 409, `urn:mangateca:problem:order-total-changed`, `detail = "El total del carrito cambió."`;
  - `PaymentDeclinedException` — 409, `urn:mangateca:problem:payment-declined`, `detail = "El pago fue rechazado."`;
  - `OrderStatusConflictException` — 409, `urn:mangateca:problem:order-status-conflict`, `detail = "La orden no admite esta operación en su estado actual."`;
  - `PaymentGatewayUnavailableException` — 503, `urn:mangateca:problem:payment-gateway-unavailable`, `detail = "La pasarela de pago no está disponible."`.
  Más `record UnpurchasableLine(UUID productId, LineStatus status)` con `enum LineStatus { UNAVAILABLE, OUT_OF_STOCK, INSUFFICIENT_STOCK }`. — `main/application/OrderNotFoundException.java`, `main/application/CartEmptyException.java`, `main/application/CartNotPurchasableException.java`, `main/application/OrderTotalChangedException.java`, `main/application/PaymentDeclinedException.java`, `main/application/OrderStatusConflictException.java`, `main/application/PaymentGatewayUnavailableException.java`, `main/application/UnpurchasableLine.java` — FR-002, FR-005, FR-009, FR-011, FR-012, FR-025, FR-026; research R11
- [X] T023 [P] [CODE] `OrderTokenException` — copia de `cart/web/CartTokenException.java` (401, `about:blank`; `GlobalExceptionHandler` normaliza el `detail` de todo 4xx `about:blank` a «Se requiere autenticación válida.», igual que con `CartTokenException`) para un `sub` ausente o que no es UUID, o un claim `email` ausente o en blanco al crear la orden, sin importar internos de `cart`. — `main/web/OrderTokenException.java` — FR-024; research R4

### Autorización antes que validación

- [X] T024 [CONFIG] **Modifica (001)** `SecurityConfiguration`: `.requestMatchers("/api/v1/orders/**").hasRole("CUSTOMER")` junto a la regla de `/api/v1/carts/**` y antes de `anyRequest()`. `/api/v1/admin/orders/**` ya queda cubierta por `/api/v1/admin/**` → ADMIN. Ninguna otra regla cambia. — `src/main/java/com/mangateca/api/platform/security/SecurityConfiguration.java` — FR-024; research R3

### Vistas de lectura y DTO de detalle (compartidos por todas las escrituras)

- [X] T025 [CODE] Records de aplicación (data-model §8): `OrderSummary(UUID id, Instant createdAt, OrderStatus status, BigDecimal total, int totalQuantity, UUID customerId, String customerEmail)` con `static of(Order)`; `OrderDetail(OrderSummary summary, @Nullable CancellationReason cancellationReason, Instant paymentDeadline, ShippingAddress shippingAddress, List<Line> lines, List<StatusChange> statusHistory, List<Attempt> paymentAttempts)` con records anidados `Line(productId, title, unitPrice, quantity, subtotal)`, `StatusChange(status, @Nullable cancellationReason, changedAt)`, `Attempt(result, amount, gatewayReference, attemptedAt)` y `static of(Order)` que recorre las colecciones del agregado (debe llamarse dentro de una transacción). `List.copyOf` en todas las listas. — `main/application/OrderSummary.java`, `main/application/OrderDetail.java` — FR-003, FR-010, FR-017, FR-018, FR-019, FR-020; data-model §8; research R12; depende de T020
- [X] T026 [CODE] DTO de respuesta y mapper según `contracts/openapi.yaml`: `ShippingAddressResponse`, `OrderLineResponse`, `StatusChangeResponse`, `PaymentAttemptResponse` (sin datos del medio de pago), `OrderDetailResponse(id, createdAt, status, @Nullable cancellationReason, total, totalQuantity, paymentDeadline, shippingAddress, lines, statusHistory, paymentAttempts)` — `cancellationReason` serializado como `null` (no ausente), dinero como `long` con `longValueExact()`; `OrderMapper` (MapStruct, `componentModel = "spring"`) `OrderDetail → OrderDetailResponse`. `@Schema` con los nombres de esquema del contrato. — `main/web/ShippingAddressResponse.java`, `main/web/OrderLineResponse.java`, `main/web/StatusChangeResponse.java`, `main/web/PaymentAttemptResponse.java`, `main/web/OrderDetailResponse.java`, `main/web/OrderMapper.java` — FR-019, FR-026; research R10; depende de T025

### Soporte de tests

- [X] T027 [P] [TEST] `MutableClock extends Clock` (instante atómico, `ZoneOffset.UTC`, `advance(Duration)`, `set(Instant)`; arranca en `Instant.now()` truncado a milisegundos) y `@TestConfiguration OrderTestClockConfiguration` con `@Bean @Primary MutableClock mutableClock()`. Los IT de órdenes lo importan, lo reinician con `set(Instant.now())` en su `@BeforeEach` (ver «Reglas») y avanzan el reloj 1 s entre creaciones para fijar el orden de los listados (research R12). — `test/support/MutableClock.java`, `test/support/OrderTestClockConfiguration.java` — research R7, R12; Constitución VI (frontera de I/O)
- [X] T028 [P] [TEST] `OrderTestData` (`@Component` de test con `JdbcClient`, como `src/test/java/com/mangateca/api/cart/support/CartTestData.java`): `clear()` (`DELETE FROM orders`); `UUID order(UUID customerId, String email, OrderStatus status, Instant createdAt, Map<UUID, Integer> quantities, Map<UUID, Long> unitPrices)` que inserta la orden, sus líneas y su historial coherente con `status` (`CANCELLED` con motivo `CUSTOMER`; `PAID`/`SHIPPED`/`DELIVERED` con un intento `APPROVED`) **sin tocar el stock**; Javadoc con la restricción de «Reglas» (productos con fila de stock; sin afirmar SC-002 sobre estas órdenes); `String status(UUID orderId)`; `@Nullable String cancellationReason(UUID orderId)`; `List<Map<String, Object>> attempts(UUID orderId)`; `long countOrders()`; `List<Map<String, Object>> movements(UUID productId, String reason)` (lee `stock_movements`). Más `OrderClient` (mismo paquete, como `src/test/java/com/mangateca/api/cart/support/CartClient.java`) con `place(expectedTotal, address, token)`, `list(query, token)`, `get(id, token)`, `pay(id, paymentToken, token)`, `cancel(id, token)`, `adminList(query, token)`, `adminGet(id, token)`, `adminChangeStatus(id, status, token)`, `exchange(...)`, `validAddress()` y `json(...)`. — `test/support/OrderTestData.java`, `test/support/OrderClient.java` — research R14; depende de T003, T017

**Checkpoint**: `./mvnw verify` en verde: `OrderMigrationIT`, `StockLevelReservationTests`,
`OrderStatusTests`, `OrderLineTests`, `ShippingAddressTests`, `OrderTests`, `ModularityTests`
(`order → catalog, inventory, cart` solo por API pública; nadie importa `order`), `SchemaDriftIT`
(tablas nuevas) y los tests de la 005 (con T007) pasan; ningún otro test de 001–006 cambia.

---

## Phase 3: User Story 1 - Crear la orden desde el carrito (Priority: P1) 🎯 MVP

**Goal**: el cliente convierte su carrito comprable en una orden `PENDING_PAYMENT` con precios
congelados; el stock se descuenta y el carrito se vacía en la misma transacción; carritos vacíos,
no comprables o con total cambiado se rechazan sin cambios.

**Independent Test**: como cliente, `POST /api/v1/orders` con carritos comprables, vacíos, con
líneas no comprables y con precio cambiado; comprobar respuesta, carrito, stock y movimientos.

### Tests for User Story 1

- [X] T029 [P] [US1] [TEST] Crear `OrderControllerTests` (`@WebMvcTest(OrderController.class)`, servicios mockeados, ver «Reglas»): `POST /api/v1/orders` (1) outline «Datos de la orden inválidos» × 4: sin `expectedTotal` → 400 `errors[].field = "expectedTotal"`; `expectedTotal: -1` → `expectedTotal`; sin `shippingAddress` → `shippingAddress`; dirección sin `recipient` → `shippingAddress.recipient`; en los 4 el servicio no se invoca; (2) un campo de dirección más largo que su máximo → 400 con el campo; (3) flujo feliz → 201 con `Location: /api/v1/orders/{id}` y el JSON de `OrderDetailResponse`; el servicio recibe `customerId = sub`, `customerEmail = email` y el comando; (4) `sub` que no es UUID o token sin `email` → 401 `OrderTokenException`; (5) el servicio lanza `CartEmptyException`, `CartNotPurchasableException` (con `lines`), `OrderTotalChangedException` → 409 con su `type`; la de no comprable incluye `lines[].productId` y `lines[].status`. Debe no compilar hasta T033. — `test/web/OrderControllerTests.java` — FR-001, FR-002, FR-005, FR-007, FR-024, FR-026; US1 «Datos de la orden inválidos»
- [X] T030 [P] [US1] [TEST] Crear `OrderPlaceIT` (IT con HTTP, token CUSTOMER con correo), un test por escenario: «Crear una orden desde un carrito comprable» (P1 1050 stock 5 × 2, P2 300 stock 5 × 3, `expectedTotal` 3000 → 201, `PENDING_PAYMENT`, `total` 3000, líneas con `productId`, `title`, `unitPrice`, `quantity`, `subtotal`; stock 3 y 2 en `stock_levels`; carrito vacío; `paymentDeadline = createdAt + 30 min`); «Crear una orden con el carrito vacío» (409 `cart-empty`, `countOrders() = 0`, sin fila de carrito creada); outline «Crear una orden con líneas no comprables» × 3 (Q disponible × 1, P × 2; P despublicado → `UNAVAILABLE`, stock 0 → `OUT_OF_STOCK`, stock 1 → `INSUFFICIENT_STOCK`; 409 `cart-not-purchasable` con `lines` = solo P y su estado; el cuerpo no contiene cantidades de stock; sin orden; carrito igual (`CartTestData.lines`); stock de Q sin cambios y sin movimientos nuevos); «El total cambió» (P 1000 × 2, precio cambiado a 1200 por `UPDATE` de `products.price`, `expectedTotal` 2000 → 409 `order-total-changed`, sin orden, carrito sin cambios, stock sin cambios). Casos borde con test: varias líneas no comprables a la vez → todas en `lines` en el orden del carrito; el detalle de los 409 no contiene valores enviados. Debe fallar hasta T034. — `test/OrderPlaceIT.java` — FR-001–FR-007, FR-026; US1 (escenarios 1, 3, 4, 5); SC-002
- [X] T031 [US1] [TEST] Crear `OrderConcurrencyIT` (IT con HTTP, dos hilos + `CountDownLatch`, cada caso repetido 20 veces): (1) «Dos clientes compran la última unidad a la vez» (P stock 1, A y B con 1 × P → exactamente un 201 `PENDING_PAYMENT` y un 409 `cart-not-purchasable` con P `OUT_OF_STOCK`; stock 0; ningún 500); (2) doble envío del mismo carrito (Edge Cases) → un 201 y un 409 `cart-empty`, una sola orden; (3) Edge Cases «Creación de orden concurrente con un cambio del carrito»: crear la orden ↔ `DELETE /api/v1/carts/me/items` del mismo cliente → o 201 con todas las líneas del carrito previo y carrito vacío, o 409 `cart-empty`; nunca una orden con parte de las líneas ni un 500; (4) Edge Cases «Creación de orden concurrente con un ajuste de stock del administrador»: crear la orden de 2 × P (stock 5) ↔ ajuste `CORRECTION -1` con la versión leída antes → la orden siempre se crea; el ajuste responde 201 (stock final 2) o 409 `stale-stock-version` (stock final 3); nunca negativo; (5) invariante SC-002 tras cada ronda de (1), (2) y (4): `Σ cantidades de órdenes no canceladas + stock = stock previo (+ ajustes aplicados)`, stock nunca negativo. Debe fallar hasta T034. — `test/OrderConcurrencyIT.java` — FR-004, FR-023; US1 «Dos clientes compran la última unidad»; Edge Cases (doble clic, carrito concurrente, ajuste concurrente); SC-002; research R5

### Implementation for User Story 1

- [X] T032 [P] [US1] [CODE] `PlaceOrderCommand(UUID customerId, String customerEmail, BigDecimal expectedTotal, ShippingAddress address)`; `ShippingAddressRequest` (`@NotBlank @Size(max = 100) recipient`, `@NotBlank @Size(max = 150) street`, `@Size(max = 150) @Nullable additionalInfo`, `@NotBlank @Size(max = 80) commune`, `@NotBlank @Size(max = 80) region`, `@NotBlank @Size(max = 20) phone`; `toAddress()` → `ShippingAddress`); `PlaceOrderRequest(@NotNull @PositiveOrZero Long expectedTotal, @NotNull @Valid ShippingAddressRequest shippingAddress)`. — `main/application/PlaceOrderCommand.java`, `main/web/ShippingAddressRequest.java`, `main/web/PlaceOrderRequest.java` — FR-001, FR-007; contrato `PlaceOrderRequest`, `ShippingAddress`; research R10, R13
- [X] T033 [US1] [CODE] `OrderController` (`@RestController @RequestMapping("/api/v1/orders")`): helpers privados `customerId(Jwt)` y `customerEmail(Jwt)` → `OrderTokenException` si faltan o el `sub` no es UUID; `@PostMapping ResponseEntity<OrderDetailResponse> place(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PlaceOrderRequest request)` → 201 + `Location`. `@Operation(operationId = "placeOrder")` y `@ApiResponse` del contrato. — `main/web/OrderController.java` — FR-001, FR-024; research R2, R4; depende de T023, T026, T032
- [X] T034 [US1] [CODE] `OrderCheckoutService` (`@Service`, `@PreAuthorize("hasRole('CUSTOMER')")` en la clase, `Clock` inyectado), `@Transactional OrderDetail place(PlaceOrderCommand command)` en el orden de research R5: (1) `orderId = UUID.randomUUID()`; (2) `cartCheckout.drain(customerId)`; vacía → `CartEmptyException`; (3) **una** llamada a `catalogProducts.findSaleInfoById(ids)`; ausente o no `PUBLISHED` → `UNAVAILABLE`; (4) `inventoryReservations.reserve(orderId, cantidades de las líneas publicadas)`; `Shortage` → `OUT_OF_STOCK`/`INSUFFICIENT_STOCK`; (5) alguna línea no comprable → `CartNotPurchasableException` con todas las afectadas en el orden del carrito; (6) `Σ precio vigente × cantidad` distinto (`compareTo`) de `expectedTotal` → `OrderTotalChangedException`; (7) `Order.place(...)` con líneas `OrderLine.of(productId, título vigente, precio vigente, cantidad)` en el orden del carrito, `save` y `OrderDetail.of(order)`. Todo rechazo revierte la transacción completa (carrito y stock intactos). Nunca registra el correo ni la dirección en logs. **Modifica (001)** `application.yaml`: `spring.jpa.properties.hibernate.jdbc.batch_size: 50` y `spring.jpa.properties.hibernate.order_inserts: true`, para que las líneas, el cambio de estado y los movimientos de una orden de 50 líneas se inserten en lotes (plan «Performance Goals»); los IDs son UUID asignados, así que el lote no requiere secuencias. — `main/application/OrderCheckoutService.java`, `src/main/resources/application.yaml` — FR-001–FR-006, FR-022, FR-023; plan «Performance Goals»; research R5; depende de T011, T012, T021, T022, T025, T032

**Checkpoint**: `OrderControllerTests`, `OrderPlaceIT` y `OrderConcurrencyIT` en verde; quickstart
§2 pasos 1–3.

---

## Phase 4: User Story 2 - Pagar la orden con la pasarela simulada (Priority: P1)

**Goal**: el cliente paga su orden pendiente; aprobado → `PAID`; rechazado → 409 con intento
registrado; plazo vencido → la orden expira; pasarela caída → 503; nunca dos pagos aprobados.

**Independent Test**: sobre órdenes de `OrderTestData` (y una creada por HTTP), pagar con
`tok_visa`, `tok_declined`, fuera de plazo y en estados no pendientes.

### Tests for User Story 2

- [X] T035 [US2] [TEST] Ampliar `OrderControllerTests`: `POST /api/v1/orders/{orderId}/payments` sin `paymentToken`, en blanco o de 101 caracteres → 400 `errors[].field = "paymentToken"` y el servicio no se invoca; `orderId` mal formado → 400; flujo feliz → 200 `OrderDetailResponse`; el servicio lanza `PaymentDeclinedException`, `OrderStatusConflictException` → 409 con su `type`; `PaymentGatewayUnavailableException` → 503 con su `type`; `OrderNotFoundException` → 404. La respuesta nunca contiene `paymentToken`. Debe fallar hasta T043. — `test/web/OrderControllerTests.java` — FR-008, FR-010, FR-012, FR-026; VI.4
- [X] T036 [P] [US2] [TEST] Crear `OrderPaymentIT` (IT con HTTP, `@MockitoSpyBean PaymentGateway`), un test por escenario: «Pago aprobado» (orden de 3000 → 200 `PAID`, un intento `APPROVED` por 3000 con `gatewayReference` que empieza con `sim_`; `stock_levels` y movimientos sin cambios); «Pago rechazado» (`tok_declined` → 409 `payment-declined`, sigue `PENDING_PAYMENT`, intento `DECLINED` registrado en BD, stock apartado); «Reintentar después de un rechazo» (`tok_declined` y luego `tok_visa` antes del plazo → `PAID`, 2 intentos); outline «Pagar una orden que ya no está pendiente» × 3 (`PAID`, `CANCELLED`, `SHIPPED` → 409 `order-status-conflict`; `verify(gateway, never()).charge(...)`); «Pagar después de la fecha límite» (`MutableClock` + 30 min → 409 `order-status-conflict`; `CANCELLED` con motivo `EXPIRED`; stock devuelto; movimiento `RELEASE`; pasarela no invocada). Casos borde con test: orden inexistente → 404; el detalle del 409 de rechazo no revela el motivo interno; ningún intento guarda el token (columnas de `payment_attempts`). Debe fallar hasta T042. — `test/OrderPaymentIT.java` — FR-008–FR-011, FR-014, FR-015; US2 (escenarios 1–5); SC-004
- [X] T037 [P] [US2] [TEST] Crear `OrderPaymentGatewayUnavailableIT` (IT con HTTP, `@MockitoBean PaymentGateway` que lanza `PaymentGatewayUnavailableException`): pagar una orden pendiente → 503 `payment-gateway-unavailable`; la orden sigue `PENDING_PAYMENT` sin intentos registrados (Edge Cases «La pasarela simulada no responde o falla»). Debe fallar hasta T042. — `test/OrderPaymentGatewayUnavailableIT.java` — FR-012; research R6, R14
- [X] T038 [US2] [TEST] Ampliar `OrderConcurrencyIT`: (4) «Dos pagos simultáneos de la misma orden» → un 200 `PAID` y un 409 `order-status-conflict`; exactamente un intento `APPROVED`; la pasarela cobra una sola vez. Debe fallar hasta T042. — `test/OrderConcurrencyIT.java` — FR-011, FR-017; US2 «Dos pagos simultáneos»; research R6

### Implementation for User Story 2

- [X] T039 [P] [US2] [CODE] Puerto `PaymentGateway` (única interfaz nueva, Constitución I y VII.2): `PaymentResult charge(UUID orderId, BigDecimal amount, String paymentToken)`; puede lanzar `PaymentGatewayUnavailableException`. `sealed interface PaymentResult permits Approved, Declined` con `record Approved(String reference)` y `record Declined(String reference)`. — `main/application/PaymentGateway.java`, `main/application/PaymentResult.java` — FR-008, FR-009; data-model §8; research R6
- [X] T040 [P] [US2] [CODE] `SimulatedPaymentGateway implements PaymentGateway` (`@Component`): `DECLINED_TOKEN = "tok_declined"` → `Declined`; cualquier otro → `Approved`; referencia `"sim_" + UUID.randomUUID()`; nunca registra ni guarda el token. — `main/payment/SimulatedPaymentGateway.java` — FR-009, FR-010; research R6; depende de T039
- [X] T041 [P] [US2] [CODE] `PayOrderCommand(UUID customerId, UUID orderId, String paymentToken)` y `PayOrderRequest(@NotBlank @Size(max = 100) String paymentToken)` con `@Schema(description = "… tok_declined se rechaza siempre. Nunca se almacena ni se devuelve.")`; `toString()` del record sobrescrito para no exponer el token. — `main/application/PayOrderCommand.java`, `main/web/PayOrderRequest.java` — FR-008, FR-010; contrato `PayOrderRequest`
- [X] T042 [US2] [CODE] `OrderPaymentService` (`@Service`, `@PreAuthorize("hasRole('CUSTOMER')")`, `Clock` inyectado), `@Transactional(noRollbackFor = {PaymentDeclinedException.class, OrderStatusConflictException.class}) OrderDetail pay(PayOrderCommand command)` en el orden de research R6: (1) `findCustomerOrderForUpdate` → ausente `OrderNotFoundException`; (2) `isPaymentOverdue(now)` → `order.cancel(EXPIRED, now)` + `inventoryReservations.release(order.getId(), order.quantitiesByProduct())` y `OrderStatusConflictException`; (3) estado ≠ `PENDING_PAYMENT` → `OrderStatusConflictException` **sin llamar a la pasarela**; (4) `gateway.charge(orderId, order.getTotal(), token)`; `Approved` → `recordPayment(APPROVED)` (pasa a `PAID`) y `OrderDetail.of(order)`; `Declined` → `recordPayment(DECLINED)` y `PaymentDeclinedException`. `PaymentGatewayUnavailableException` revierte (sin intento). `OrderTransitionException` → `OrderStatusConflictException`. Invariante documentada en el Javadoc: las dos excepciones de `noRollbackFor` solo se lanzan con el agregado consistente. — `main/application/OrderPaymentService.java` — FR-008–FR-012, FR-014, FR-015, FR-017, FR-025; research R6, R7; depende de T021, T022, T025, T039, T041
- [X] T043 [US2] [CODE] `OrderController`: `@PostMapping("/{orderId}/payments") OrderDetailResponse pay(jwt, @PathVariable UUID orderId, @Valid @RequestBody PayOrderRequest request)` → 200; `operationId = payOrder`. — `main/web/OrderController.java` — FR-008, FR-024; research R2; depende de T033, T042

**Checkpoint**: `OrderPaymentIT`, `OrderPaymentGatewayUnavailableIT`, `OrderConcurrencyIT` y
`OrderControllerTests` en verde; US1 sigue en verde; quickstart §2 pasos 4–5.

---

## Phase 5: User Story 3 - Historial de órdenes del cliente (Priority: P1)

**Goal**: el cliente lista sus órdenes (paginadas, de la más reciente a la más antigua, con filtro
por estado) y consulta el detalle con líneas, dirección, historial e intentos.

**Independent Test**: con órdenes de dos clientes armadas con `OrderTestData`, `GET
/api/v1/orders` y `GET /api/v1/orders/{id}` como cada cliente.

### Tests for User Story 3

- [X] T044 [US3] [TEST] Ampliar `OrderControllerTests`: `GET /api/v1/orders` flujo feliz → 200 `{content, page}` y el servicio recibe `customerId = sub`, el filtro y la página (por defecto `page = 0`, `size = 20`); `status=FOO` → 400; `size=101` y `page=-1` → 400 con su campo; `GET /api/v1/orders/{orderId}` flujo feliz → 200; `orderId` mal formado → 400; `OrderNotFoundException` → 404. Debe fallar hasta T048. — `test/web/OrderControllerTests.java` — FR-018, FR-019, FR-026; Edge Cases (filtro desconocido, ID inválido); VI.4
- [X] T045 [P] [US3] [TEST] Crear `OrderHistoryIT` (IT con HTTP), un test por escenario: «Listar mis órdenes» (A, B, C creadas con 1 s de diferencia; `size=2` → `content` = C, B; cada elemento con `id`, `createdAt`, `status`, `total`, `totalQuantity`; `page.totalElements = 3`); «Un cliente sin órdenes» → `content` vacío, `totalElements = 0`; «Detalle de una orden» (orden pagada por HTTP: líneas con `productId`, `title`, `unitPrice`, `quantity`, `subtotal`; `total`, `shippingAddress`, `status`, `paymentDeadline`; `statusHistory` = `PENDING_PAYMENT`, `PAID` con `changedAt`; `paymentAttempts` con `result`, `amount`, `gatewayReference`, `attemptedAt` y sin clave `paymentToken`); «Filtrar mis órdenes por estado» (`PAID` y `CANCELLED`, `status=PAID` → solo la `PAID`); US1 «Los precios de la orden no cambian después de crearla» (orden de 2 × P a 1000 creada por HTTP, `UPDATE` del precio a 1200 → el detalle mantiene `unitPrice` 1000 y `total` 2000). Caso borde con test: una orden inexistente → 404. Debe fallar hasta T048. — `test/OrderHistoryIT.java` — FR-003, FR-018, FR-019; US3 (todos los escenarios); US1 escenario 2; SC-001

### Implementation for User Story 3

- [X] T046 [P] [US3] [CODE] `PageParams` y `PageResponse<T>` copiados de `inventory/web/PageParams.java` y `inventory/web/PageResponse.java` (mismos límites y mensajes: `page` 0..1 000 000, `size` 1..100, por defecto 20; sin importar internos de `inventory`); `OrderSummaryResponse(UUID id, Instant createdAt, OrderStatus status, long total, int totalQuantity)` y el método `OrderSummary → OrderSummaryResponse` en `OrderMapper`. — `main/web/PageParams.java`, `main/web/PageResponse.java`, `main/web/OrderSummaryResponse.java`, `main/web/OrderMapper.java` — FR-018; contrato `OrderSummaryPage`; depende de T026
- [X] T047 [US3] [CODE] `OrderQueryService` (`@Service`, `@PreAuthorize("hasRole('CUSTOMER')")`, `@Transactional(readOnly = true)`): `Page<OrderSummary> list(UUID customerId, @Nullable OrderStatus status, int page, int size)` con `PageRequest.of(page, size, Sort.by(DESC, "createdAt", "id"))` y `findByCustomerId`/`findByCustomerIdAndStatus` (1 consulta + 1 `count`); `OrderDetail get(UUID customerId, UUID orderId)` con `findCustomerOrder` → ausente u otro cliente `OrderNotFoundException`; `OrderDetail.of(order)` (4 sentencias fijas). La consulta no expira órdenes (research R7). — `main/application/OrderQueryService.java` — FR-018, FR-019, FR-025; research R7, R12; depende de T021, T022, T025
- [X] T048 [US3] [CODE] `OrderController`: `@GetMapping PageResponse<OrderSummaryResponse> list(jwt, @RequestParam(required = false) @Nullable OrderStatus status, @Valid PageParams pageParams)` (`operationId = listMyOrders`) y `@GetMapping("/{orderId}") OrderDetailResponse get(jwt, @PathVariable UUID orderId)` (`getMyOrder`). — `main/web/OrderController.java` — FR-018, FR-019, FR-024; research R2; depende de T043, T046, T047

**Checkpoint**: `OrderHistoryIT` y `OrderControllerTests` en verde; US1 y US2 siguen en verde;
quickstart §2 paso 6.

---

## Phase 6: User Story 5 - Expiración de órdenes impagas (Priority: P1)

**Goal**: el sistema cancela con motivo `EXPIRED` las órdenes impagas cuya fecha límite pasó y
devuelve su stock una sola vez, a más tardar 1 minuto después del plazo.

**Independent Test**: crear órdenes, avanzar `MutableClock` y llamar a
`OrderExpirationService.expireDue()`; el job no corre en tests.

Va antes de US4 (P2) porque es P1; US7 va al final porque prueba las rutas de US4 y US6.

### Tests for User Story 5

- [X] T049 [P] [US5] [TEST] Crear `OrderExpirationIT` (`@SpringBootTest` + Testcontainers + `OrderTestClockConfiguration`; órdenes creadas por HTTP para que el stock esté apartado), un test por escenario: «Una orden impaga expira» (2 × P, stock queda 0; reloj + 31 min; `expireDue()` → `CANCELLED`/`EXPIRED`, stock 2, un movimiento `RELEASE` con `orderId`, historial con el cambio y su fecha); «Una orden dentro de plazo no expira» (+ 29 min → sigue `PENDING_PAYMENT`, stock sin cambios); «Una orden pagada no expira» (pagada, + 2 h → sigue `PAID`). Casos borde con test: llamar `expireDue()` dos veces libera el stock una sola vez (un solo `RELEASE`); 101 órdenes `PENDING_PAYMENT` creadas con `OrderTestData` (productos con fila de stock) y vencidas se expiran todas en una llamada (lotes; se afirma solo estado y motivo, no el stock); con `mangateca.orders.expiration.enabled=false` no existe el bean `OrderExpirationJob`. Debe fallar hasta T051. — `test/OrderExpirationIT.java` — FR-014, FR-015, FR-017, FR-022; US5 (todos los escenarios); SC-003; research R7

### Implementation for User Story 5

- [X] T050 [US5] [CODE] `OrderExpirationService` (`@Service`, **sin** `@PreAuthorize` y sin ruta HTTP, research R3; `TransactionTemplate` construido con el `PlatformTransactionManager` como `inventory/application/StockAdjustmentService.java`; `Clock` inyectado): `int expireDue()` — repite mientras el lote venga lleno: `findExpiredIds(now, Limit.of(100))` y, por cada ID, en **su propia** transacción: `findForUpdate(id)`, re-verifica `isPaymentOverdue(now)` (si ya no lo está, no hace nada), `order.cancel(EXPIRED, now)` y `inventoryReservations.release(order.getId(), order.quantitiesByProduct())`. Devuelve cuántas expiró. Un error en una orden se registra (solo el ID) y no detiene el lote. — `main/application/OrderExpirationService.java` — FR-014, FR-015, FR-017; research R7; depende de T011, T021
- [X] T051 [US5] [CONFIG] `OrderSchedulingConfiguration` (`@Configuration @EnableScheduling @ConditionalOnBooleanProperty(name = "mangateca.orders.expiration.enabled", havingValue = true, matchIfMissing = true)`) con `@Bean OrderExpirationJob orderExpirationJob(OrderExpirationService service)`; `OrderExpirationJob` es una clase **sin** `@Component` (si no, el escaneo la registraría aunque la propiedad sea `false`) con `@Scheduled(fixedDelayString = "PT30S")` → `expireDue()`. **Modifica (001)** `application.yaml`: `mangateca.orders.expiration.enabled: true`; **modifica (001)** `application-test.yaml`: `mangateca.orders.expiration.enabled: false`. — `main/config/OrderSchedulingConfiguration.java`, `main/config/OrderExpirationJob.java`, `src/main/resources/application.yaml`, `src/test/resources/application-test.yaml` — FR-014; SC-003; research R7; depende de T050

**Checkpoint**: `OrderExpirationIT` en verde; US1–US3 siguen en verde.

---

## Phase 7: User Story 4 - Cancelar una orden pendiente (Priority: P2)

**Goal**: el cliente cancela su orden `PENDING_PAYMENT` y el stock vuelve; en otro estado → 409.

**Independent Test**: `PUT /api/v1/orders/{id}/status` `{"status":"CANCELLED"}` sobre órdenes en
cada estado; comprobar estado y stock.

### Tests for User Story 4

- [X] T052 [US4] [TEST] Ampliar `OrderControllerTests`: `PUT /api/v1/orders/{orderId}/status` con `{"status":"PAID"}`, `{"status":"FOO"}` y sin `status` → 400 `errors[].field = "status"` y el servicio no se invoca; flujo feliz con `CANCELLED` → 200 `OrderDetailResponse`; `OrderStatusConflictException` → 409; `OrderNotFoundException` → 404. Debe fallar hasta T057. — `test/web/OrderControllerTests.java` — FR-013, FR-026; VI.4
- [X] T053 [P] [US4] [TEST] Crear `OrderCancelIT` (IT con HTTP), un test por escenario: «Cancelar una orden pendiente» (orden por HTTP de 2 × P; stock 3 → `CANCELLED`/`CUSTOMER`, stock 5, un movimiento `RELEASE` con `orderId`, historial con el cambio); outline «Cancelar una orden que no está pendiente» × 3 (`PAID`, `SHIPPED`, `CANCELLED` de `OrderTestData` → 409 `order-status-conflict`, stock y movimientos sin cambios). Casos borde con test: cancelar después de la fecha límite → 409 y la orden queda `CANCELLED`/`EXPIRED` con su stock devuelto (FR-014); el stock se devuelve aunque P esté despublicado. Debe fallar hasta T056. — `test/OrderCancelIT.java` — FR-013, FR-014, FR-015, FR-022; US4 (escenarios 1–2); SC-003; Edge Cases (liberación de producto despublicado)
- [X] T054 [US4] [TEST] Ampliar `OrderConcurrencyIT`: (5) «Cancelación y pago simultáneos» → la orden termina `PAID` sin movimientos `RELEASE`, o `CANCELLED` sin intentos `APPROVED`; la operación perdedora recibe 409 `order-status-conflict`; (6) Edge Cases «Expiración concurrente con un pago»: reloj pasado el plazo, `expireDue()` ↔ pago → nunca una orden `CANCELLED` con pago `APPROVED`; exactamente un movimiento `RELEASE`. Repetir 20 veces; invariante SC-002 al final. Debe fallar hasta T056. — `test/OrderConcurrencyIT.java` — FR-011, FR-015, FR-017; US4 «Cancelación y pago simultáneos»; SC-002, SC-003; research R6, R7

### Implementation for User Story 4

- [X] T055 [P] [US4] [CODE] `CustomerOrderStatusRequest(@NotNull @Pattern(regexp = "CANCELLED", message = "el único estado admitido es CANCELLED") String status)` con `@Schema(allowableValues = "CANCELLED")` (String para que un valor desconocido también responda en `errors[].field = "status"`, research R9). — `main/web/CustomerOrderStatusRequest.java` — FR-013; contrato `CustomerOrderStatusRequest`; research R9
- [X] T056 [US4] [CODE] `OrderCancellationService` (`@Service`, `@PreAuthorize("hasRole('CUSTOMER')")`, `Clock` inyectado), `@Transactional(noRollbackFor = OrderStatusConflictException.class) OrderDetail cancel(UUID customerId, UUID orderId)`: `findCustomerOrderForUpdate` → ausente `OrderNotFoundException`; `isPaymentOverdue(now)` → `cancel(EXPIRED)` + `release` y `OrderStatusConflictException`; estado ≠ `PENDING_PAYMENT` → `OrderStatusConflictException`; si no, `cancel(CUSTOMER, now)` + `inventoryReservations.release(...)` y `OrderDetail.of(order)`. — `main/application/OrderCancellationService.java` — FR-013, FR-014, FR-015, FR-017, FR-025; research R6, R7; depende de T011, T021, T022, T025
- [X] T057 [US4] [CODE] `OrderController`: `@PutMapping("/{orderId}/status") OrderDetailResponse cancel(jwt, @PathVariable UUID orderId, @Valid @RequestBody CustomerOrderStatusRequest request)` → 200; `operationId = cancelMyOrder`. — `main/web/OrderController.java` — FR-013, FR-024; research R2; depende de T048, T055, T056

**Checkpoint**: `OrderCancelIT`, `OrderConcurrencyIT` y `OrderControllerTests` en verde; US1–US3 y
US5 siguen en verde; quickstart §2 paso 8.

---

## Phase 8: User Story 6 - Gestión de órdenes por el administrador (Priority: P2)

**Goal**: el administrador lista todas las órdenes (con cliente), consulta cualquiera y avanza el
despacho `PAID → SHIPPED → DELIVERED`.

**Independent Test**: con órdenes de varios clientes, `GET /api/v1/admin/orders`, `GET
/api/v1/admin/orders/{id}` y `PUT /api/v1/admin/orders/{id}/status`.

### Tests for User Story 6

- [X] T058 [P] [US6] [TEST] Crear `AdminOrderControllerTests` (`@WebMvcTest(AdminOrderController.class)`, token ADMIN): outline «Estado destino no permitido» → `{"status":"CANCELLED"}`, `"PAID"`, `"FOO"` y sin `status` → 400 `errors[].field = "status"` y el servicio no se invoca; flujo feliz de `GET` listado (con `customerId` y `customerEmail`), `GET` detalle y `PUT` status → 200; `status=FOO` en el listado → 400; `OrderStatusConflictException` → 409; `OrderNotFoundException` → 404. Debe no compilar hasta T062. — `test/web/AdminOrderControllerTests.java` — FR-020, FR-021, FR-026; US6 «Estado destino no permitido»; VI.4
- [X] T059 [P] [US6] [TEST] Crear `AdminOrderIT` (IT con HTTP, token ADMIN), un test por escenario: «Listar todas las órdenes» (órdenes de A y B → todas, de la más reciente a la más antigua, con `customerId` y `customerEmail`); «Filtrar órdenes por estado» (`PAID`, `SHIPPED`, `CANCELLED`; `status=PAID` → solo `PAID`); outline «Avanzar el despacho» × 2 (`PAID → SHIPPED`, `SHIPPED → DELIVERED` → estado nuevo y `statusHistory` con el cambio y su `changedAt`); outline «Transición de estado inválida» × 4 (`PENDING_PAYMENT → SHIPPED`, `PAID → DELIVERED`, `DELIVERED → SHIPPED`, `CANCELLED → SHIPPED` → 409 `order-status-conflict`; estado e historial sin cambios en BD). Casos borde con test: detalle de cualquier orden con `customerId` y `customerEmail`; orden inexistente → 404. Debe fallar hasta T062. — `test/AdminOrderIT.java` — FR-016, FR-017, FR-020, FR-021; US6 (escenarios 1–4)

### Implementation for User Story 6

- [X] T060 [P] [US6] [CODE] `AdminOrderStatusRequest(@NotNull @Pattern(regexp = "SHIPPED|DELIVERED", message = "solo se admite SHIPPED o DELIVERED") String status)` con `@Schema(allowableValues = {"SHIPPED", "DELIVERED"})`; `AdminOrderSummaryResponse` (campos de `OrderSummaryResponse` + `UUID customerId`, `String customerEmail`) y `AdminOrderDetailResponse` (campos de `OrderDetailResponse` + `customerId`, `customerEmail`), records planos según el `allOf` del contrato; métodos nuevos en `OrderMapper`. — `main/web/AdminOrderStatusRequest.java`, `main/web/AdminOrderSummaryResponse.java`, `main/web/AdminOrderDetailResponse.java`, `main/web/OrderMapper.java` — FR-020, FR-021; contrato `AdminOrder*`; research R9; depende de T046
- [X] T061 [US6] [CODE] `AdminOrderService` (`@Service`, `@PreAuthorize("hasRole('ADMIN')")`, `Clock` inyectado): `@Transactional(readOnly = true) Page<OrderSummary> list(@Nullable OrderStatus status, int page, int size)` (`findByStatus`/`findAll` con el mismo `Sort` que T047); `@Transactional(readOnly = true) OrderDetail get(UUID orderId)` (`findById` → `OrderNotFoundException`); `@Transactional OrderDetail changeStatus(UUID orderId, OrderStatus target)`: `findForUpdate` → 404; `SHIPPED` → `order.ship(now)`, `DELIVERED` → `order.deliver(now)`; `OrderTransitionException` → `OrderStatusConflictException` (revierte; nada que persistir). — `main/application/AdminOrderService.java` — FR-016, FR-017, FR-020, FR-021; research R9; depende de T021, T022, T025
- [X] T062 [US6] [CODE] `AdminOrderController` (`@RestController @RequestMapping("/api/v1/admin/orders")`): `@GetMapping` listado (`adminListOrders`), `@GetMapping("/{orderId}")` detalle (`adminGetOrder`), `@PutMapping("/{orderId}/status")` con `@Valid AdminOrderStatusRequest` (`adminChangeOrderStatus`) → 200 `AdminOrderDetailResponse`. — `main/web/AdminOrderController.java` — FR-020, FR-021, FR-024; research R2; depende de T060, T061

**Checkpoint**: `AdminOrderIT` y `AdminOrderControllerTests` en verde; US1–US5 siguen en verde;
quickstart §2 paso 7.

---

## Phase 9: User Story 7 - Órdenes privadas y protegidas (Priority: P1)

**Goal**: nadie más ve ni toca las órdenes de un cliente; invitados → 401; rol equivocado → 403,
también con cuerpo inválido.

**Independent Test**: invocar cada operación sin token, con el rol equivocado y sobre órdenes de
otro cliente.

Esta historia no tiene código propio: verifica T024, T033, T042, T047, T056, T061 y T062 (regla de
URL, `@PreAuthorize`, filtro por `customer_id = sub`).

### Tests for User Story 7

- [X] T063 [P] [US7] [TEST] Crear `OrderSecurityIT` (IT con HTTP): outline «Un cliente no accede a órdenes de otro» × 3 (B consulta, paga y cancela la orden de A → 404 con cuerpo idéntico al de una orden inexistente; la orden de A no cambia en BD y la pasarela no se invoca); «El listado de un cliente no incluye órdenes de otro»; outline «Invitado» × 4 (`POST /orders`, `GET /orders`, `POST /orders/{id}/payments`, `GET /admin/orders` sin token → 401 `ProblemDetail`); outline «Rol equivocado» × 5 (ADMIN `POST /orders` cuerpo válido y `{}`, ADMIN `POST …/payments` cuerpo válido, CUSTOMER `GET /admin/orders`, CUSTOMER `PUT /admin/orders/{id}/status` con `{}` → 403, nunca 400). Más, por FR-024, los 403 restantes: ADMIN en `GET /orders`, `GET /orders/{id}`, `PUT /orders/{id}/status` y CUSTOMER en `GET /admin/orders/{id}`. — `test/OrderSecurityIT.java` — FR-024, FR-025; US7 (todos los escenarios); SC-005; Constitución V

**Checkpoint**: `OrderSecurityIT` en verde; quickstart §3.

---

## Phase 10: Polish & Cross-Cutting Concerns

- [X] T064 [TEST] Crear `OrderInventoryIT` (IT con HTTP, tokens CUSTOMER y ADMIN): (1) crear una orden de 2 × P → `GET /api/v1/admin/products/{id}/stock-movements` muestra un movimiento `ORDER` con `delta = -2`, `quantityAfter`, `orderId` de la orden, `adminId` y `adminEmail` `null`; (2) cancelarla → movimiento `RELEASE` con `delta = +2` y el mismo `orderId`; (3) FR-023: un ajuste del administrador con la versión leída antes de crear la orden → 409 `stale-stock-version`; con la versión nueva → 200; (4) los movimientos de ajuste siguen mostrando `adminId`/`adminEmail` y `orderId` `null`; (5) Edge Cases: tras crear la orden, la disponibilidad pública (`StockAvailabilityController`) y el carrito de otro cliente ven el stock descontado. — `test/OrderInventoryIT.java` — FR-022, FR-023, FR-027; SC-006; Edge Cases (stock apartado visible, ajuste concurrente); contrato `inventory-movements-delta.yaml`
- [X] T065 [DOC] Contrastar `GET /v3/api-docs` (perfil `dev`) con `contracts/openapi.yaml` (8 operaciones con sus `operationId`, esquemas y códigos) y el historial de movimientos con `contracts/inventory-movements-delta.yaml`; ajustar `@Schema`/`@ApiResponse` ante divergencias no aceptadas (cabecera del contrato) y verificar que las rutas de 003, 004 y 006 no cambian y la de la 005 solo de forma aditiva. — `main/web/*.java`, `inventory/web/StockMovementResponse.java`, `specs/007-checkout-orders/contracts/openapi.yaml` — FR-026, FR-027; plan «DoD»
- [X] T066 [DOC] Ejecutar `./mvnw verify` completo (cero advertencias con `-Xlint:all`, 001–006 en verde con las únicas excepciones T004 y T007, SC-007) y el escenario manual de `quickstart.md` §2–§4, incluido el paso 9 con la aplicación real (job activo): una orden impaga aparece `CANCELLED`/`EXPIRED` entre 30 y 31 minutos después de crearse, lo que verifica el «a más tardar 1 minuto» de SC-003 que los IT no cubren (el job está desactivado en tests); registrar el resultado en el mensaje del último commit. — `specs/007-checkout-orders/quickstart.md` — SC-001…SC-007

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 (Setup) ──► Phase 2 (Foundational) ──► US1 (3) ──► US2 (4) ──► US3 (5) ──► US5 (6) ──► US4 (7) ──► US6 (8) ──► US7 (9) ──► Polish (10)
```

- **US1 → US2 → US3 → US4** son secuenciales porque comparten `OrderController`,
  `OrderControllerTests` y `OrderConcurrencyIT`; funcionalmente US2–US4 solo necesitan
  Foundational (las órdenes se arman con `OrderTestData`) y US1 para los escenarios que
  necesitan stock apartado de verdad.
- **US5** necesita US1 (stock apartado) y no toca archivos de US2–US4: puede ir en paralelo con
  US3 una vez cerrada US2.
- **US6** solo necesita Foundational y `PageParams`/`OrderMapper` de US3 (T046).
- **US7** necesita las 8 operaciones (US1–US4, US6).
- **Polish** necesita todas las historias.

### Dentro de cada fase

- `[TEST]` antes de su implementación (falla o no compila hasta entonces).
- Foundational: T002 → T003 → T004; T005 + T006 → T008; T006 → T007, T010; T008 + T009 → T011;
  T013 → T017; T015 → T018; T003 + T014 + T016 + T017 + T018 + T019 → T020 → T021;
  T020 → T025 → T026; T003 + T017 → T028.
- US1: T032 → T033; T011 + T012 + T021 + T022 + T025 + T032 → T034.
- US2: T039 → T040; T039 + T041 → T042 → T043.
- US3: T046 + T047 → T048.
- US5: T050 → T051.
- US4: T055 + T056 → T057.
- US6: T060 + T061 → T062.

## Parallel Opportunities (por fase)

| Fase | En paralelo |
|------|-------------|
| Foundational | T002, T005, T012, T013, T014, T015, T016, T019, T022, T023, T027 desde el inicio; T017, T018, T028 tras sus dependencias |
| US1 | T029, T030, T032 |
| US2 | T036, T037, T039, T041 (T040 tras T039) |
| US3 | T045, T046 junto con T044 |
| US5 | T049 |
| US4 | T053, T055 junto con T052 |
| US6 | T058, T059, T060 |
| US7 | T063 |

### Parallel Example: Foundational

```text
Task: "T002 OrderMigrationIT en src/test/java/com/mangateca/api/persistence/OrderMigrationIT.java"
Task: "T005 StockLevelReservationTests en inventoryTest/domain/StockLevelReservationTests.java"
Task: "T012 CartCheckout y CartCheckoutItem en cart/"
Task: "T013 OrderStatusTests en test/domain/OrderStatusTests.java"
Task: "T016 OrderTests en test/domain/OrderTests.java"
Task: "T022 Excepciones HTTP en main/application/"
Task: "T027 MutableClock en test/support/"
```

### Parallel Example: User Story 2

```text
Task: "T036 OrderPaymentIT en test/OrderPaymentIT.java"
Task: "T037 OrderPaymentGatewayUnavailableIT en test/OrderPaymentGatewayUnavailableIT.java"
Task: "T039 PaymentGateway y PaymentResult en main/application/"
Task: "T041 PayOrderCommand y PayOrderRequest"
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T012, T032–T034 | T029, T030 |
| FR-002 | T011, T022, T034 | T029, T030 |
| FR-003 | T003, T020, T025, T034 | T014, T016, T045 |
| FR-004 | T008, T011, T012, T034 | T005, T030, T031 |
| FR-005 | T022, T034 | T029, T030 |
| FR-006 | T003, T020, T034 | T016, T030 |
| FR-007 | T018, T032 | T015, T029 |
| FR-008 | T039–T043 | T035, T036 |
| FR-009 | T020, T040, T042 | T016, T036 |
| FR-010 | T003, T020, T040, T041 | T002, T035, T036, T045 |
| FR-011 | T003, T020, T042 | T002, T016, T036, T038 |
| FR-012 | T022, T042 | T035, T037 |
| FR-013 | T020, T055–T057 | T016, T052, T053 |
| FR-014 | T042, T050, T051, T056 | T016, T036, T049, T053 |
| FR-015 | T008, T011, T042, T050, T056 | T005, T049, T053, T054 |
| FR-016 | T017, T020, T061 | T013, T016, T059 |
| FR-017 | T003, T020, T021 | T016, T038, T054, T059 |
| FR-018 | T021, T046–T048 | T044, T045 |
| FR-019 | T025, T026, T047, T048 | T044, T045 |
| FR-020 | T060–T062 | T058, T059 |
| FR-021 | T060–T062 | T058, T059 |
| FR-022 | T003, T006, T008, T011 | T002, T005, T049, T053, T064 |
| FR-023 | T008, T011 | T005, T064 |
| FR-024 | T023, T024, T033, T042, T047, T056, T061 | T029, T063 |
| FR-025 | T021, T042, T047, T056 | T063 |
| FR-026 | T022, T023, T026 | T029, T035, T044, T052, T058 |
| FR-027 | T006, T010 | T064, T065 |

## Trazabilidad escenarios → tests

| Historia | Escenarios | Test |
|----------|-----------|------|
| US1 | «comprable», «carrito vacío», outline «no comprables» × 3, «total cambió» | `OrderPlaceIT` (T030) |
| US1 | «Los precios no cambian» | `OrderHistoryIT` (T045) |
| US1 | «Dos clientes compran la última unidad» | `OrderConcurrencyIT` (T031) |
| US1 | outline «Datos de la orden inválidos» × 4 | `OrderControllerTests` (T029) |
| US2 | «aprobado», «rechazado», «reintentar», outline «ya no pendiente» × 3, «después de la fecha límite» | `OrderPaymentIT` (T036) |
| US2 | «Dos pagos simultáneos» | `OrderConcurrencyIT` (T038) |
| US3 | 4 escenarios | `OrderHistoryIT` (T045) |
| US4 | «Cancelar una orden pendiente», outline «no está pendiente» × 3 | `OrderCancelIT` (T053) |
| US4 | «Cancelación y pago simultáneos» | `OrderConcurrencyIT` (T054) |
| US5 | 3 escenarios | `OrderExpirationIT` (T049) |
| US6 | «Listar», «Filtrar», outline «Avanzar» × 2, outline «inválida» × 4 | `AdminOrderIT` (T059) |
| US6 | «Estado destino no permitido» | `AdminOrderControllerTests` (T058) |
| US7 | outline ajenas × 3, listado aislado, outline invitado × 4, outline rol × 5 | `OrderSecurityIT` (T063) |
| Edge Cases | doble clic; orden ↔ cambio del carrito; orden ↔ ajuste del administrador | `OrderConcurrencyIT` (T031) |
| Edge Cases | expiración ↔ pago | `OrderConcurrencyIT` (T054) |
| Edge Cases | pasarela caída | `OrderPaymentGatewayUnavailableIT` (T037) |
| Edge Cases | stock liberado de producto despublicado; cancelar fuera de plazo | `OrderCancelIT` (T053) |
| Edge Cases | ajuste del administrador con versión obsoleta (secuencial); stock apartado visible para otros | `OrderInventoryIT` (T064) |
| Edge Cases | filtro desconocido, ID mal formado | `OrderControllerTests` (T044) |

## Implementation Strategy

### MVP (Foundational + US1)

Setup → Foundational → US1: el cliente ya convierte su carrito en una orden con el stock
apartado. Validar con `OrderPlaceIT`, `OrderConcurrencyIT` y quickstart §2 pasos 1–3.

**Riesgo del MVP solo**: sin US5 el stock queda apartado indefinidamente. No desplegar US1 sin US2
y US5.

### Entrega incremental

1. US2: pago simulado (la compra se confirma).
2. US3: historial del cliente.
3. US5: expiración (libera el stock apartado; mínimo para desplegar).
4. US4: cancelación por el cliente.
5. US6: despacho por el administrador.
6. US7: verificación de seguridad (sin código nuevo).
7. Polish: inventario, contraste de OpenAPI y verificación final.

## Notes

- Commits agrupados por fase (Conventional Commits con IDs de tarea, sin trailers):
  1. `feat(order): add orders schema, stock reservations, cart drain and order aggregate (T001–T028)`
  2. `feat(order): place and pay orders with simulated gateway (T029–T043)`
  3. `feat(order): add order history, expiration and customer cancellation (T044–T057)`
  4. `feat(order): add admin order management, security and inventory coverage (T058–T066)`
- Al cerrar cada fase: `spec-reviewer` contra spec, plan y Constitución antes del commit.
- `[P]` = archivos distintos y sin dependencias pendientes; nunca dos `[P]` sobre el mismo archivo.
- Riesgo: el commit 1 cambia el contrato de salida de la 005 (aditivo) y su esquema; el commit 2
  contiene la lógica de concurrencia y transacciones. Ambos merecen revisión aislada.
