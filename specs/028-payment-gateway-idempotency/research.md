# Research: Payment Gateway Idempotency

Decisiones de diseño de la feature 028. Cada una cita los requisitos que resuelve. Referencia del
contrato imitado: documentación de notificaciones de Mercado Pago (cabeceras `x-signature` y
`x-request-id`, parámetro de consulta `data.id`, manifiesto `id:<data.id>;request-id:<x-request-id>;ts:<ts>;`,
HMAC-SHA256 en hexadecimal comparado en tiempo constante, 401 si no coincide).

## R1. Forma del puerto `PaymentGateway`

- **Decisión**: el puerto (en `order.application`) pasa a tres operaciones:
  - `ChargeAccepted charge(ChargeRequest request)`: `ChargeRequest(orderId, amount, paymentToken, idempotencyKey)`;
    devuelve el identificador del pago en la pasarela y su estado inicial (`PENDING`). Lanza
    `PaymentGatewayUnavailableException` si no responde.
  - `Optional<GatewayPayment> findPayment(String paymentId)`: estado actual (`PENDING`, `APPROVED`,
    `DECLINED`); vacío si la pasarela no lo conoce. Lanza `PaymentGatewayUnavailableException`.
  - `String refund(UUID orderId, String paymentReference, BigDecimal amount)`: sin cambios (FR-036).
- `PaymentResult` (sealed `Approved | Declined`) se elimina: el resultado ya no llega en el cobro.
  `GatewayPaymentStatus` es un enum cerrado de tres valores.
- **Rationale**: es la forma mínima de un contrato asíncrono real (crear pago → consultar pago →
  reembolsar). FR-023 obliga a consultar el estado; FR-018 obliga a pasar la clave al cobro. El
  dominio sigue dependiendo solo del puerto (FR-037).
- **Alternativas**: mantener `PaymentResult` con una variante `Pending` (deja dos fuentes del
  resultado y contradice FR-023); un método `charge` con la clave como parámetro suelto (cuatro
  argumentos posicionales del mismo tipo, fácil de invertir).

## R2. Pasarela simulada: estado, escenarios y clave de cobro

- **Decisión**: `SimulatedPaymentGateway` (en `order.payment`) guarda en memoria
  (`ConcurrentHashMap`) los pagos por id y por clave de cobro. Escenarios por token (FR-031):
  `tok_declined` → `DECLINED` notificado; `tok_timeout` → lanza `PaymentGatewayUnavailableException`
  sin registrar nada; `tok_pending` → `PENDING` sin notificación; `tok_duplicate_webhook` →
  `APPROVED` notificado dos veces con `x-request-id` distintos; cualquier otro → `APPROVED`
  notificado. Una clave de cobro repetida devuelve el pago existente sin volver a cobrar ni
  notificar (FR-019); un contador de cobros por clave permite verificar SC-001.
- El pago se crea `PENDING`; el estado final se fija al encolar la notificación, de modo que
  `findPayment` ya devuelve el resultado cuando la API lo consulta (como una pasarela real, donde
  la notificación sigue al cambio de estado).
- Identificador del pago: `sim_<uuid>` (≤ 64, cabe en `gateway_reference`).
- **Rationale**: estado en memoria basta para un simulador de un solo proceso y no añade tablas
  que el dominio no necesita. Tras reiniciar, un pago pendiente queda desconocido para la
  pasarela: una notificación sobre él responde «desconocido» (FR-025), y la orden expira por su
  plazo (FR-008). Es el mismo resultado que `tok_pending`, aceptable en local.
- **Alternativas**: tabla `simulated_payments` (persistencia de un simulador, más esquema sin
  valor de dominio); WireMock u otro servidor externo (dependencia nueva, contradice SC-008 en
  espíritu y III).

## R3. Entrega de notificaciones: misma vía HTTP, determinista en pruebas

- **Decisión**: el simulador no llama a la API en memoria. Cada notificación es un
  `SimulatedNotification(paymentId, requestId, ts, signature, body)` firmado con el mismo secreto
  y encolado en `SimulatedNotificationQueue` (en memoria). La entrega:
  - **Local y despliegue** (`mangateca.payments.simulator.auto-deliver=true`, por defecto):
    `SimulatedNotificationDeliverer` toma cada notificación tras `delivery-delay` (por defecto
    `PT2S`) con el `TaskScheduler` de Boot y la envía por HTTP con `RestClient` (de `spring-web`,
    sin dependencia nueva) a `mangateca.payments.simulator.webhook-url`. Sin valor configurado,
    el entregador arma la URL en el momento de enviar:
    `http://localhost:<local.server.port>/api/v1/webhooks/payments`, con `local.server.port` leído
    del `Environment` (así funciona también con `RANDOM_PORT`, cuyo puerto no se conoce al enlazar
    las propiedades). Si la respuesta no es 2xx o
    falla la conexión, reintenta hasta 3 veces con espera creciente (2 s, 4 s, 8 s) (FR-033, FR-035).
  - **Pruebas** (`auto-deliver=false` en el perfil `test`): la prueba drena la cola
    (`queue.drain()`) y entrega cada notificación con `RestTestClient` (sobre `MockMvc`, como los IT existentes) a la misma ruta y con las mismas
    cabeceras, cuando y cuantas veces quiera (duplicar, reordenar, retrasar). Sin `sleep`
    (FR-034, SC-006).
- **Rationale**: FR-032 exige la vía y la firma reales; la cola separa la producción de la
  notificación de su entrega, que es exactamente lo que cambia entre local y pruebas. La lógica de
  reintentos se prueba en unitario con un `RestClient` sobre `MockRestServiceServer` y un
  programador manual.
- **Alternativas**: evento de aplicación interno (atajo prohibido por FR-032); `@Async` con
  `Thread.sleep` (no determinista); `RANDOM_PORT` en todas las pruebas de pago (más lento, sin
  control del momento de entrega).

## R4. Ruta y verificación de la notificación

- **Decisión**: `POST /api/v1/webhooks/payments?data.id=<paymentId>&type=payment`, cuerpo
  `{"action":"payment.updated","type":"payment","data":{"id":"<paymentId>"}}`, cabeceras
  `x-signature: ts=<epoch ms>,v1=<hex>` y `x-request-id: <uuid>`. Como en Mercado Pago, el `data.id`
  firmado es el del parámetro de consulta; el del cuerpo MUST coincidir (si no, 400).
- Orden de comprobación en `PaymentWebhookController` + `WebhookSignatureVerifier`:
  1. Falta `x-signature`, `x-request-id` o `data.id`, o `x-signature` mal formada → 401.
  2. `|now − ts| > 5 min` (con el `Clock` del sistema) → 401 (FR-022).
  3. HMAC-SHA256 del manifiesto con `MessageDigest.isEqual` sobre los bytes decodificados → 401 si
     difiere (FR-021).
  4. Cuerpo malformado, `type` distinto de `payment` o `data.id` distinto del parámetro → 400 (FR-026).
     El controlador recibe el cuerpo como `String` (sin `@RequestBody` tipado) y solo tras verificar
     la firma lo interpreta con el `JsonMapper` de Boot y lo valida con el `Validator` de Bean
     Validation; así nada del contenido se procesa antes de la firma (constitución V) y una
     petición sin firma responde 401 aunque su cuerpo sea inválido.
  5. Procesamiento (R6).
- `ts` en milisegundos (formato actual de Mercado Pago); la ventana es simétrica para tolerar
  relojes adelantados.
- La verificación está en la capa web del módulo `order`, no en un filtro de autenticación: la
  ruta es `permitAll` en `SecurityConfiguration` y no crea ningún `Authentication`. Así no se
  añade un «filtro servlet manual de autenticación» (V) y la firma es la única credencial.
- **Rationale**: imitar el contrato real deja el adaptador futuro de Mercado Pago como un cambio de
  infraestructura. Verificar firma antes de leer el cuerpo evita trabajo para peticiones
  falsificadas.
- **Alternativas**: firmar el cuerpo completo (no es el contrato imitado); `AuthenticationProvider`
  propio (más piezas y roza la regla de V); `ts` en segundos (formato antiguo).

## R5. Enmienda de la Constitución (v8.0.0)

- **Decisión**: PR dedicado previo que modifique el principio V: añade a la lista cerrada de
  rutas sin token de usuario `POST /api/v1/webhooks/payments`, autenticada solo con la firma
  HMAC de la pasarela con un secreto inyectado por entorno; la ruta no concede ningún rol ni
  acceso a otro recurso. MAJOR por relajar una regla MUST (Governance). ADR-014 documenta el
  mecanismo (FR-030).
- **Alternativas**: exigir JWT a la pasarela (ninguna pasarela real lo hace); IP permitida
  (frágil y no imita el contrato).

## R6. Procesamiento idempotente de la notificación

- **Decisión**: `PaymentNotificationService.process(paymentId, requestId)`:
  1. Fuera de transacción: `gateway.findPayment(paymentId)`. Pasarela caída → 503 sin cambios
     (FR-027). Vacío → resultado `UNKNOWN`.
  2. En una transacción: busca el intento por `gateway_reference` y bloquea su orden
     (`findForUpdate`, el mismo bloqueo que pago, expiración y cancelación). Sin intento →
     `UNKNOWN`.
  3. Si el intento ya es final, o el estado de la pasarela es `PENDING` → `DUPLICATE` (sin cambios).
  4. `APPROVED` con la orden `PENDING_PAYMENT` → `Order.approvePayment` (intento aprobado y orden
     pagada en la misma operación, FR-004) → `APPLIED`.
  5. `APPROVED` con la orden en otro estado (expirada o cancelada) → `gateway.refund(...)` y
     `Order.approveLatePayment` (intento aprobado, reembolso `LATE_APPROVAL` por el total, la
     orden no cambia de estado) → `APPLIED` (FR-009, SC-007).
  6. `DECLINED` → `Order.declinePayment` → `APPLIED`.
  7. Registra la recepción (`payment_notifications`) con el resultado en la misma transacción
     (FR-028) y cuenta la métrica tras el commit.
- Duplicados, desordenados y simultáneos (FR-024): el bloqueo de la orden serializa; un intento
  final nunca cambia; el resultado se toma de la pasarela, no del orden de llegada.
- Pasarela caída en el reembolso de una aprobación tardía → la transacción se revierte y la
  notificación responde 503; la pasarela la reenvía (mismo patrón que FR-027).
- **Alternativas**: deduplicar por `x-request-id` (Mercado Pago reenvía con ids distintos y no
  cubre el desorden); tomar el resultado del cuerpo (lo prohíbe FR-023).

## R7. Idempotencia cliente → API

- **Decisión**: tabla `payment_idempotency_keys` con PK `(customer_id, idempotency_key)` (FR-011)
  y una clase concreta `PaymentIdempotency` en `order.application`:
  - `begin(customerId, key, fingerprint, now)` en su propia transacción corta:
    `INSERT … ON CONFLICT DO NOTHING` de una fila `IN_PROGRESS`. Si ya existía:
    - `COMPLETED` con la misma huella → `Replay(status, body)` (FR-012);
    - huella distinta → 422 (FR-013), se compruebe antes que el estado;
    - `IN_PROGRESS` reciente → 409 `idempotency-key-in-progress` (FR-014);
    - `IN_PROGRESS` con más de `in-progress-timeout` (por defecto `PT30S`) → se toma con un
      `UPDATE … WHERE locked_at = :visto` (petición abandonada por caída del proceso).
  - `complete(customerId, key, status, body)` tras una respuesta definitiva: 202, 404 y 409 de
    estado de la orden (FR-015). El 409 `payment-in-progress` no es definitivo (el intento
    pendiente se resolverá) y libera la clave, igual que 400 y 503.
  - `release(customerId, key)` tras 503, 400 o cualquier error no definitivo: borra la fila
    para que el cliente reintente con la misma clave (FR-015).
- Orquesta `OrderController.pay`: valida cabecera y cuerpo (400 sin tocar la tabla) → `begin` →
  `OrderPaymentService.pay` → serializa la respuesta (o el `ProblemDetail`) con el `JsonMapper`
  de Boot y llama a `complete`/`release`. La respuesta guardada es el JSON exacto devuelto, así un
  reenvío es idéntico aunque la orden haya cambiado (FR-012).
- Si el proceso cae entre el commit del pago y `complete`, el reintento toma la clave abandonada
  y vuelve a `pay`; `pay` reconoce el intento pendiente con la misma clave de cobro y devuelve 202
  sin cobrar (R8). No hay cobro doble en ningún orden de fallos.
- Retención (FR-016): job diario que borra filas con más de `retention` (por defecto `P1D`).
- **Alternativas**: filtro servlet genérico de idempotencia (captura de respuestas, alcance
  mayor que la única operación que lo pide, VII); guardar `OrderDetail` en vez del JSON (el
  reenvío mostraría el estado actual, no la primera respuesta); `SELECT … FOR UPDATE` sobre la
  clave durante todo el pago (mantiene una transacción abierta durante la llamada a la pasarela
  y no permite responder 409 «en curso»).

## R8. Huella del contenido y clave de cobro

- **Decisión**:
  - Huella (FR-017): `HMAC-SHA256(kFingerprint, orderId || 0x00 || paymentToken)` en 32 bytes
    (`bytea`). `kFingerprint = HMAC-SHA256(webhookSecret, "mangateca:payments:fingerprint")`:
    separación de dominio sin un segundo secreto. Con SHA-256 simple, tokens de prueba de baja
    entropía (`tok_x`) serían recuperables por diccionario.
  - Clave de cobro (FR-018): `UUID.nameUUIDFromBytes(customerId || ":" || idempotencyKey)` en
    texto (36 caracteres). Determinista: el mismo cliente y la misma clave siempre producen la
    misma clave de cobro, también tras caducar la fila de idempotencia. Se guarda en
    `payment_attempts.gateway_idempotency_key`.
  - `pay` comprueba, tras el bloqueo y las reglas de FR-006: si la orden tiene un intento
    pendiente con la misma clave de cobro → devuelve 202 con el detalle (sin cobrar); si tiene un
    intento pendiente con otra clave → 409 `payment-in-progress` (FR-005).
- **Alternativas**: UUID aleatorio por intento (rompe FR-018 en reintentos tras 503); la clave
  del cliente tal cual (podría colisionar entre clientes en la pasarela).

## R9. Modelo de intentos y orden

- **Decisión**: `PaymentAttemptResult` añade `PENDING` (enum de estado del intento; la columna
  `result` se conserva para no renombrar). `PaymentAttempt` deja de ser inmutable: `PENDING` →
  `APPROVED | DECLINED` una sola vez, con `resolved_at`. Las transiciones viven en `Order`
  (agregado):
  - `startPayment(attempt)`: solo `PENDING_PAYMENT` y sin otro intento pendiente.
  - `approvePayment(paymentId, now)`: intento pendiente → aprobado y orden → `PAID`.
  - `declinePayment(paymentId, now)`: intento pendiente → rechazado; orden sin cambios.
  - `approveLatePayment(paymentId, refundReference, now)`: orden `CANCELLED`; intento →
    aprobado y `Refund` `LATE_APPROVAL` por el total.
- Respaldo en BD: índice único parcial `(order_id) WHERE result = 'PENDING'` (FR-005) junto al
  existente de un solo aprobado (FR-004); índice único sobre `gateway_reference` para la búsqueda
  de la notificación (la semilla ya usa referencias únicas `sim_<uuid de semilla>`).
- `Refund` añade `reason` (`ADMIN_CANCELLATION`, `LATE_APPROVAL`); la respuesta administrativa lo
  expone (FR-042). `OrderDetail` del cliente ya lista intentos con su resultado; `PENDING` aparece
  sin datos del medio de pago (US1-4).
- **Alternativas**: entidad separada `PendingPayment` (dos sitios para un mismo cobro); estado
  en la orden (`PAYMENT_PROCESSING`) — cambia la máquina de estados de 007/008, la expiración y
  los filtros administrativos sin que la spec lo pida.

## R10. Contrato HTTP del pago

- `POST /api/v1/orders/{orderId}/payments` (ruta existente, spec Assumptions): cabecera
  obligatoria `Idempotency-Key` (1–64 caracteres imprimibles ASCII, `[\x21-\x7E]`), cuerpo
  `PayOrderRequest` sin cambios.
- Respuestas: **202** `OrderDetailResponse` con el intento `PENDING`; **400** cabecera o cuerpo
  inválidos (`invalid-idempotency-key` o validación existente); **404** orden; **409**
  `order-status-conflict` (existente), `payment-in-progress` (nuevo) o
  `idempotency-key-in-progress` (nuevo); **422** `idempotency-key-reused` (nuevo); **503**
  `payment-gateway-unavailable` (existente). El 409 `payment-declined` deja de emitirse.
- Las respuestas reproducidas llevan la cabecera `Idempotent-Replayed: true` (convención de
  pasarelas; ayuda al frontend y a las pruebas sin cambiar código ni cuerpo).
- Cambio incompatible y pedido por la spec (200 → 202, cabecera obligatoria, rechazo diferido).

## R11. Configuración y secretos

- `mangateca.payments.webhook-secret` ← `MANGATECA_PAYMENTS_WEBHOOK_SECRET`, sin valor por defecto en
  `application.yaml`; `@Validated` `@NotBlank` `@Size(min = 32)`: sin él la app no arranca
  (FR-029). `application-dev.yaml` y el perfil de pruebas fijan un valor local no secreto (mismo
  criterio que `mangateca.mail` en la 012).
- `mangateca.payments.simulator.*`: `auto-deliver`, `delivery-delay`, `webhook-url`,
  `max-redeliveries` (3). `mangateca.payments.idempotency.*`: `retention` (`P1D`),
  `in-progress-timeout` (`PT30S`), `cleanup-enabled` (`true`), `cleanup-cron` (`0 30 3 * * *`).
- `DevProfileIsolationValidator` (existente) no cambia: el secreto de dev solo vive en el perfil dev.

## R12. Observabilidad

- Métricas (FR-038): `mangateca.payments{outcome=pending|approved|declined}` (el enum ampliado
  registra `pending` automáticamente); nuevo `mangateca.payments.notifications{outcome=applied|duplicate|unknown|invalid_signature}`.
  Tags solo de enums; contadores tras el commit (patrón de `OrderMetrics`).
- Logs (FR-039): `payment notification` con `requestId`, `paymentId`, `outcome`; nunca firma,
  secreto, token ni cuerpo crudo. Firma inválida: un `WARN` sin cabeceras.
- Las recepciones no se exponen por la API (FR-042).

## R13. Pruebas

- Unitarias sin Spring: transiciones de `Order`/`PaymentAttempt` (pendiente, aprobación,
  rechazo, aprobación tardía, final inmutable); `WebhookSignatureVerifier` (manifiesto, ventana,
  tiempo constante); huella y clave de cobro; `SimulatedPaymentGateway` (escenarios y clave
  repetida); reintentos del entregador.
- IT con Testcontainers (`@SpringBootTest` + `RestTestClient` (sobre `MockMvc`, como los IT existentes), `Clock` fijo de pruebas): US1–US5 con la
  cola drenada a mano; SC-001 (100 reenvíos), SC-003 (5 entregas), concurrencia
  (dos peticiones con la misma clave; notificación y expiración simultáneas) con
  `CountDownLatch` y dos hilos, sin `sleep`; seguridad: ruta de notificaciones sin JWT pero 401
  sin firma, pago sin `CUSTOMER` → 401/403; arranque sin secreto falla
  (`ApplicationContextRunner`).
- `ModularityTests`, `SeedDataIT`, `ApiExamplesSeedIT` siguen pasando.

## R14. Semilla

- `db/seed/V10__payment_gateway.sql` (la semilla aplicada V1–V9 no se edita):
  - orden pendiente con un intento `PENDING` (vence 30 min tras la carga);
  - orden pagada con un intento aprobado y dos recepciones de notificación (`APPLIED` y `DUPLICATE`);
  - orden expirada con aprobación tardía: intento aprobado posterior a la expiración y reembolso
    `LATE_APPROVAL` (flujo nuevo, regla de la 011).
- `seed.assert_invariants()` se reemplaza: `order-payment` admite intentos `PENDING` (como máximo
  uno, solo en `PENDING_PAYMENT` o en una orden ya terminada) y aprobados tardíos con reembolso
  `LATE_APPROVAL`; `order-refund` admite `LATE_APPROVAL` en órdenes `CANCELLED` sin `PAID` en su
  historial; nueva `payment-notification` (cada recepción apunta a un intento existente o es
  `UNKNOWN`).
- `docs/seed-data.md`, `SeedDataIT`, `openapi/examples/orders.json` y `openapi/guide.md` se
  alinean (la guía describe hoy el pago síncrono).
