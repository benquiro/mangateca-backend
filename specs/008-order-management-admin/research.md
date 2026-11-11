# Research: Order Management (admin)

**Feature**: `008-order-management-admin` | **Fecha**: 2026-11-11 | **Constitución**: v5.0.0

Base: el módulo `order` de la feature 007 (`AdminOrderService`, `OrderCancellationService`,
`OrderPaymentService`, `Order`, `OrderStatusChange`, `PaymentGateway`, V7). Cada decisión indica qué se
reutiliza y qué cambia.

---

## R1. Ruta de la cancelación administrativa

- **Decision**: la cancelación administrativa usa la ruta existente
  `PUT /api/v1/admin/orders/{orderId}/status` con `status = CANCELLED`. El cuerpo
  `AdminOrderStatusRequest` gana `note` (opcional en general, obligatoria con `CANCELLED`) y
  `expectedStatus` (obligatorio con `CANCELLED`, ver R3).
- **Rationale**: la Constitución IV prohíbe modelar acciones como sub-recurso (`/cancel`); `status` ya es
  el sub-recurso singular que el cliente usa para cancelar (`PUT /api/v1/orders/{id}/status`) y el
  administrador para despachar. Ampliar `allowableValues` con `CANCELLED` es un cambio aditivo (FR-017).
- **Alternatives considered**: `POST /api/v1/admin/orders/{id}/cancellations` (colección artificial de
  una sola entrada por orden; segunda forma de cambiar el estado); `DELETE` de la orden (las órdenes no se
  eliminan, Assumptions).

## R2. Reglas de transición de la cancelación administrativa

- **Decision**: `OrderStatus.canTransitionTo` **no cambia** (sigue describiendo las transiciones del
  cliente, del sistema y del despacho). El agregado gana `Order.cancelByAdmin(...)`, que admite
  `PENDING_PAYMENT` y `PAID` y nada más; en cualquier otro estado lanza `OrderTransitionException`.
  `Order.cancel(CUSTOMER|EXPIRED)` sigue rechazando `PAID`.
- **Rationale**: la cancelación de una orden pagada es exclusiva del administrador y siempre exige
  reembolso (FR-005). Si `canTransitionTo` admitiera `PAID → CANCELLED`, la regla de quién puede hacerlo
  quedaría solo en los servicios y el dominio permitiría cancelar una orden pagada sin reembolso
  (Constitución II). Mantenerla intacta conserva `OrderStatusTests` sin cambios (SC-006).
- **Alternatives considered**: tabla de transiciones por actor (`canTransitionTo(target, actor)`):
  cambia la firma usada por 007 y sus tests para un único caso nuevo (VII, OCP por evidencia).

## R3. Carrera entre la cancelación administrativa y el pago

- **Decision**: la cancelación exige `expectedStatus` (`PENDING_PAYMENT` o `PAID`): el estado que el
  administrador vio al decidir. Bajo el bloqueo `FOR UPDATE` de la orden, si el estado vigente no es
  `expectedStatus` la solicitud responde 409 `order-status-conflict` sin cambios.
- **Rationale**: el escenario "Cancelación concurrente con un pago" exige que la orden termine
  `PAID` sin liberar stock **o** `CANCELLED` sin pago aprobado, y que la segunda operación reciba 409.
  El bloqueo serializa las dos, pero si el pago gana, la orden queda `PAID`, que también es cancelable
  (FR-001): sin precondición, la cancelación llegada segunda tendría éxito y reembolsaría, lo que
  contradice el escenario. `expectedStatus` convierte la intención del administrador ("anulo esta orden
  pendiente") en una precondición verificada bajo el bloqueo, con el error que la spec ya define (409).
  Con `expectedStatus = PAID` el administrador declara que sabe que reembolsa.
- **Alternatives considered**: `If-Match` con ETag de versión (estándar HTTP, pero añade 412/428 fuera
  de FR-016 y exige ETag en las respuestas del detalle); permitir la cancelación de una orden recién
  pagada con reembolso (cumple SC-005 pero viola el escenario explícito); prohibir cancelar `PAID` (viola
  FR-001).
- **Impacto en la spec**: aceptado por el usuario el 2026-11-11 y recogido en la spec (Clarifications,
  FR-001 y FR-017).

## R4. Reembolso por la pasarela simulada

- **Decision**: el puerto `PaymentGateway` gana `String refund(UUID orderId, String paymentReference,
  BigDecimal amount)`, que devuelve la referencia del reembolso o lanza
  `PaymentGatewayUnavailableException`. `SimulatedPaymentGateway.refund` aprueba siempre y devuelve
  `sim_<uuid>`. El servicio llama a la pasarela **antes** de mutar el agregado; si lanza, la transacción
  revierte (excepción no incluida en `noRollbackFor`) y la orden sigue `PAID`, sin reembolso ni stock
  devuelto → 503.
- **Rationale**: FR-005 (la pasarela aprueba todo reembolso; caída → 503 sin cambios), igual que el
  cobro de la 007 (R6 de la 007). Un `sealed` de resultado no aporta nada si el único resultado es
  "aprobado" (VII: nativo y mínimo).
- **Riesgo aceptado**: si la pasarela aprueba el reembolso y luego el `commit` falla, la orden queda
  `PAID` con el reembolso emitido en la pasarela. Con la pasarela simulada no hay dinero real; una
  pasarela real exigiría idempotencia por `orderId` y reconciliación (fuera de alcance, spec
  Assumptions).
- **Alternatives considered**: `RefundResult` sellado con `Approved`/`Declined` (rechazo de reembolso no
  existe en la spec); reembolso asíncrono por evento (la spec exige que ocurra en la misma operación).

## R5. Persistencia del reembolso

- **Decision**: entidad `Refund` en `order.domain`, tabla `refunds` (V8) con `order_id` único,
  `payment_attempt_id` único con FK a `payment_attempts`, `amount`, `gateway_reference`, `refunded_at`.
  En `Order` se mapea como `@OneToMany(mappedBy = "order", LAZY)` y se expone como
  `Optional<Refund> getRefund()`.
- **Rationale**: un `@OneToOne(mappedBy)` en el lado inverso no puede ser perezoso en Hibernate: cada
  `Order` cargada (incluidas las páginas del listado) dispararía una consulta extra → N+1
  (Constitución IV). La colección perezosa solo se recorre en el detalle (1 consulta fija más, 5 en
  total). El máximo de uno lo garantizan el dominio y el único de `order_id`.
- **Alternatives considered**: columnas `refund_*` en `orders` (mezcla un hecho inmutable con el
  agregado mutable y requiere `CHECK` de nulidad conjunta); `RefundRepository` aparte (otra interfaz para
  la misma lectura, mismo criterio que la 007 en R12).

## R6. Trazabilidad: autor y nota en el historial

- **Decision**: `order_status_changes` gana `admin_id`, `admin_email` (nulos juntos) y `note`
  (solo con administrador). Un VO `AdminActor(UUID id, String email)` y un VO `StatusNote(String value)`
  (recorta y valida 1–500) en `order.domain`. `Order.ship/deliver/cancelByAdmin` reciben el actor y la
  nota opcional. Las filas existentes quedan con los tres campos nulos (FR-014). El correo se copia del
  token en el momento del cambio, como `stock_movements.admin_email` en la 005.
- **Rationale**: FR-011–FR-014. Copiar el correo evita depender de `identity` (mismo criterio que
  `orders.customer_email` en la 007, R4). La invariante "nota solo con autor administrador" vive en el
  dominio y se respalda con `CHECK`.
- **Alternatives considered**: tabla de auditoría separada (dos lugares para el mismo historial); FK a
  `users` (acopla `order` con `identity`, Constitución I).

## R7. Validación de la nota y del cuerpo

- **Decision**: `AdminOrderStatusRequest` recorta `note` en su constructor compacto (`strip`).
  `@Size(min = 1, max = 500)` sobre la nota recortada: una nota en blanco en el despacho también es 400
  (FR-011 aplica los límites de FR-003). La obligatoriedad condicional (`note` y `expectedStatus` con
  `CANCELLED`) y la coherencia `expectedStatus ∈ {PENDING_PAYMENT, PAID}` se validan con **una**
  restricción de clase Bean Validation (`@ValidAdminStatusChange`) cuyo validador asigna el error al
  nodo `note` o `expectedStatus` (`addPropertyNode`), así `errors[].field` nombra el campo afectado.
  `status` y `expectedStatus` siguen siendo `String` + `@Pattern` (criterio R9 de la 007).
- **Rationale**: FR-003 (campo `note` en el error), validación antes de la capa de aplicación
  (Higiene) y antes de buscar la orden (Edge Cases). `GlobalExceptionHandler` ya convierte los
  `FieldError` en `errors[]`: no cambia.
- **Alternatives considered**: `@AssertTrue` (el campo del error sería el nombre del método);
  validación manual en el controlador lanzando una excepción propia (segunda vía de errores 400).

## R8. Filtros del listado administrativo

- **Decision**: `AdminOrderSearchParams` (`@ParameterObject`, `@Valid @ModelAttribute`):
  `List<@Nullable OrderStatus> status`, `@Size(max = 254) String customer`,
  `@DateTimeFormat(iso = DATE) LocalDate from`, `LocalDate to`, más `@ValidPeriod` de clase (nodo
  `from`) para "desde posterior a hasta". Un estado desconocido o una fecha mal formada fallan en el
  enlace de datos → `FieldError` de tipo `typeMismatch` en `status`/`from`/`to` → 400 con el campo.
  Los valores vacíos (`status=`) se convierten en `null` y se descartan; los repetidos se deduplican en
  un `EnumSet`. Nombres de parámetros en inglés (`status`, `customer`, `from`, `to`), como el resto del
  contrato; `status` es el mismo parámetro de la 007, ahora repetible (FR-010).
- **Consulta**: `OrderRepository` extiende `JpaSpecificationExecutor<Order>`; `OrderSpecifications`
  (domain) combina con `and` los predicados presentes: `status in (...)`,
  `lower(customerEmail) like %fragmento%` con `escape '\'` (se escapan `\`, `%` y `_` del texto),
  `createdAt >= inicio` y `createdAt < finExclusivo`. `findAll(spec, pageable)` emite 1 consulta + 1
  `count` (FR-009 ya lo cumple `PageResponse.totalElements`). Orden `createdAt DESC, id DESC`, como hoy.
- **Rationale**: Specifications es la API nativa de Spring Data para filtros opcionales combinables;
  JPQL con `(:x is null or ...)` falla con colecciones nulas en Hibernate y degrada el plan de consulta.
- **Alternatives considered**: un método derivado por combinación (2⁴ métodos); Querydsl (dependencia
  nueva con ADR, Constitución III); búsqueda por nombre (Out of Scope).

## R9. Periodo en America/Santiago

- **Decision**: `ZoneId STORE_ZONE = America/Santiago` en `AdminOrderService`.
  `from.atStartOfDay(STORE_ZONE).toInstant()` (inclusivo) y
  `to.plusDays(1).atStartOfDay(STORE_ZONE).toInstant()` (exclusivo). `atStartOfDay` resuelve los días
  con hueco de horario (inicio a la 01:00 local), así un día de 23 o 25 horas queda completo.
- **Rationale**: FR-007. El límite superior exclusivo del día siguiente equivale a "hasta las
  23:59:59.999 inclusive" y además cubre los micro/nanosegundos que guarda `TIMESTAMPTZ`.
- **Alternatives considered**: `to.atTime(LocalTime.MAX)` inclusivo (más frágil con la precisión);
  zona configurable (una sola zona, Assumptions; YAGNI).

## R10. Rendimiento con 100 000 órdenes (SC-007)

- **Decision**: sin índices nuevos. Los índices de V7 (`orders_created_idx`,
  `orders_status_created_idx`) sirven la paginación por fecha y estado; el filtro de correo por
  contenido se evalúa como filtro sobre esos recorridos o un recorrido secuencial. Se valida con el
  escenario de carga de [quickstart.md](quickstart.md) (100 000 filas con `generate_series` y
  `EXPLAIN ANALYZE` de la consulta y del `count`) y se anota el resultado en `tasks.md`.
- **Rationale**: un recorrido secuencial de 100 000 filas angostas con `ILIKE` toma decenas de
  milisegundos en PostgreSQL 18, lejos de 1 s. Un índice trigram exige la extensión `pg_trgm` (cambio de
  infraestructura sin necesidad demostrada; VII).
- **Alternatives considered**: índice GIN `pg_trgm` sobre `lower(customer_email)` (solo si la
  medición lo exige, en una migración posterior); búsqueda por prefijo (no cumple "contenido",
  FR-007).

## R11. Seguridad y autorización

- **Decision**: sin cambios en `SecurityConfiguration`: `/api/v1/admin/**` ya exige `ADMIN` en la
  cadena de filtros (401/403 antes de validar el cuerpo, FR-015) y `AdminOrderService` mantiene
  `@PreAuthorize("hasRole('ADMIN')")`. El controlador obtiene `sub` y `email` del `Jwt`
  (`@AuthenticationPrincipal`); la extracción que hoy hace `OrderController` se mueve a un helper
  package-private `TokenClaims` en `order.web`, usado por los dos controladores.
- **Rationale**: Constitución V; la identidad del autor nunca viene del cliente. El helper se extrae
  porque ya hay dos usos reales (VII, OCP por evidencia).
- **Alternatives considered**: duplicar la extracción (dos copias con el mismo mensaje de 401).

## R12. Concurrencia de la cancelación administrativa

- **Decision**: `AdminOrderService.changeStatus` bloquea la orden con `findForUpdate` antes de
  comprobarla, como pagar, cancelar y expirar en la 007. Orden de comprobación: cuerpo (400, en web) →
  orden (404) → plazo vencido (expira con motivo `EXPIRED`, libera stock, 409) → `expectedStatus`
  distinto del vigente o estado no cancelable (409) → reembolso si `PAID` (503 revierte) →
  `cancelByAdmin` → `InventoryReservations.release` (FR-002). `@Transactional(noRollbackFor =
  OrderStatusConflictException.class)` por la expiración perezosa, con la misma invariante que la 007.
- **Rationale**: FR-004, FR-006 y los escenarios de doble cancelación, cancelación ↔ pago y
  cancelación ↔ despacho: todos se serializan sobre la misma fila. La liberación de stock bloquea los
  `stock_levels` ordenados por `product_id` (fachada de la 007), así un ajuste manual concurrente se
  serializa y el que use una versión obsoleta recibe su conflicto de versión (Edge Cases).
- **Alternatives considered**: `@Version` en `Order` (el segundo llamaría a la pasarela antes de
  fallar).

## R13. Vistas del detalle

- **Decision**: `OrderDetail.StatusChange` gana `note` y `adminEmail` (`@Nullable`); `OrderDetail`
  gana `@Nullable Refund refund`. `StatusChangeResponse` (cliente) añade solo `note`;
  `AdminStatusChangeResponse` (nuevo, administrador) añade `note` y `adminEmail`. Ambos detalles añaden
  `refund` (`RefundResponse`: `amount`, `gatewayReference`, `paymentGatewayReference`, `refundedAt`),
  `null` si no existe (siempre presente en el JSON, como `cancellationReason`).
- **Rationale**: FR-012, FR-013 (el cliente nunca ve la identidad del administrador: el campo no existe
  en su DTO) y FR-017 (solo propiedades nuevas). `adminId` no se publica: la vista administrativa
  identifica al autor por su correo (Key Entities).
- **Alternatives considered**: un solo DTO con `adminEmail` filtrado por rol con `@JsonView` (riesgo de
  fuga por configuración; dos records es más simple de verificar).

## R14. Tests

- **Decision**: un test automatizado por escenario de aceptación (petición explícita de la spec), más
  los obligatorios de la Constitución VI: unitarios sin Spring de `Order.cancelByAdmin`,
  `Order.ship/deliver` con actor y nota, `StatusNote`, `Refund` y del periodo en America/Santiago
  (días de 23 y 25 horas); `@WebMvcTest` de `AdminOrderController` (400 por campo, cuerpo antes de
  buscar); ITs con Testcontainers para cancelación, reembolso, filtros, trazabilidad, seguridad y
  concurrencia (cancelación ↔ pago, doble cancelación); `@MockitoBean PaymentGateway` solo para la
  pasarela caída. Tests de la 007 que se ajustan (excepciones de SC-006): `FlywayMigrationIT` (tabla
  `refunds`), `OrderMigrationIT` (valores de los `CHECK` de motivo) y los que fijen el contrato exacto del
  historial de estados.
