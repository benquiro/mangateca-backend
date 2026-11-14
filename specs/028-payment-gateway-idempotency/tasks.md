---
description: "Task list for 028-payment-gateway-idempotency"
---

# Tasks: Payment Gateway Idempotency

**Input**: Design documents from `/specs/028-payment-gateway-idempotency/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/payments.yaml](contracts/payments.yaml),
[contracts/simulator.md](contracts/simulator.md), [quickstart.md](quickstart.md)

**Constitución**: v7.0.0 → **v8.0.0** (enmienda del principio V en T001, bloqueante para la ruta de notificaciones)

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan (R13):
  - Unitarios sin Spring: transiciones de `Order`/`PaymentAttempt`, `WebhookSignatureVerifier`, `PaymentFingerprints`,
    `SimulatedPaymentGateway`, `SimulatedNotificationDeliverer` (reintentos con `MockRestServiceServer`).
  - Un IT con PostgreSQL por historia que cubre cada escenario Given-When-Then de `spec.md`, más migración `V18`,
    concurrencia (`CountDownLatch` y dos hilos), arranque sin secreto y semilla V10.
  - Sin tests de DTO, mappers ni getters. Sin objetivo de cobertura.
  - `PaymentGatewayMigrationIT` y `PaymentFingerprintsTests` son tests opcionales según VI; se mantienen porque
    protegen invariantes de BD de dinero (un aprobado y un pendiente por orden) y la irreversibilidad de la huella
    (FR-017), como `AccountRecoveryMigrationIT` en la 012.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT`, `OpenApiContractIT` y `PublicContractTests` **ya existen**
  y MUST seguir en verde en cada checkpoint. Sin dependencias nuevas entre módulos: todo vive en `order`.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y deben fallar
  (o no compilar) hasta que exista.
- **IT con HTTP**: como los IT existentes de `order` (`OrderPaymentIT`): `@SpringBootTest` +
  `@AutoConfigureRestTestClient` + `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, …})` +
  `RestTestClient` con `OrderClient`; errores con `ProblemDetailsAssertions`; reloj con el `MutableClock` de
  `torder/support/` (plazos, ventana de 5 min y claves abandonadas **sin `Thread.sleep`**).
- **Notificaciones en tests (R3, FR-034)**: perfil `test` con `mangateca.payments.simulator.auto-deliver=false`. La prueba
  drena `SimulatedNotificationQueue` con `PaymentNotificationClient` (T016) y entrega cada notificación por
  `POST /api/v1/webhooks/payments` con las mismas cabeceras firmadas, cuando y cuantas veces quiera. Nunca una llamada
  interna al servicio ni una espera por tiempo.
- **Fallos de la pasarela en tests**: `@MockitoSpyBean PaymentGateway` (patrón existente en `OrderPaymentIT`) para forzar
  `PaymentGatewayUnavailableException` en `findPayment` o `refund`; `tok_timeout` para el cobro.
- **Nombres de la API** (contrato): `POST /api/v1/orders/{orderId}/payments` (`payOrder`, cabecera obligatoria
  `Idempotency-Key` de 1 a 64 caracteres `[\x21-\x7E]`, **202** `OrderDetailResponse`, réplica con
  `Idempotent-Replayed: true`); `POST /api/v1/webhooks/payments?data.id=<id>&type=payment` (`receivePaymentNotification`,
  cabeceras `x-signature: ts=<epoch ms>,v1=<hex>` y `x-request-id`, cuerpo
  `{"action":"payment.updated","type":"payment","data":{"id":"<id>"}}`).
- **ProblemDetail nuevos** (`urn:mangateca:problem:`): `invalid-idempotency-key` (400), `idempotency-key-reused` (422),
  `idempotency-key-in-progress` (409), `payment-in-progress` (409). `payment-declined` (409) deja de emitirse.
- **Sin secretos ni medio de pago (FR-017, FR-039)**: ningún log, respuesta guardada, columna ni métrica con
  `paymentToken`, firma, secreto o cuerpo crudo de la notificación. Métricas solo con tags de enums:
  `mangateca.payments{outcome=pending|approved|declined}` y
  `mangateca.payments.notifications{outcome=applied|duplicate|unknown|invalid_signature}`.
- **Archivos que no se modifican**: V1–V17, semilla V1–V9, `docs/api/published/1.0.0/`, `DevProfileIsolationValidator`.
- **Fuera de alcance** (spec): adaptador real de Mercado Pago, reembolso asíncrono, pagos parciales, cuotas, contracargos,
  conciliación, exponer las recepciones de notificaciones por la API, filtro genérico de idempotencia.
- **Datos semilla (feature 011)**: T035–T037 MUST completarse y `SeedDataIT` MUST pasar antes del commit final.
- **Revisión**: al cerrar cada fase, `spec-reviewer` revisa el código contra spec, plan y constitución.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una vez cumplidas sus
  dependencias. **Nunca** en tareas que tocan `Order`, `OrderPaymentService`, `OrderController`,
  `PaymentNotificationService`, `OrderClient` ni `SecurityConfiguration` (compartidos entre historias).
- **[USn]**: historia de `spec.md` (US1 pago asíncrono, US2 reenvío idempotente, US3 firma, US4 duplicados y
  desorden, US5 escenarios del simulador, US6 semilla).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (NNN)**» marca un archivo existente de la feature NNN.
- Abreviaturas de ruta: `order/`, `security/` = `src/main/java/com/mangateca/api/{order,platform/security}/`;
  `torder/`, `tpersistence/`, `tseed/` = `src/test/java/com/mangateca/api/{order,persistence,platform/seed}/`;
  `res/` = `src/main/resources/`.

---

## Phase 1: Setup (enmienda, ADR, configuración y migración V18)

**Purpose**: gobernanza, secreto y propiedades, y esquema.

- [X] T001 [DOC] **Enmienda MAJOR v8.0.0** del principio V: añadir `POST /api/v1/webhooks/payments` a la lista cerrada
  de rutas sin token de usuario, autenticada solo con la firma HMAC de la pasarela y secreto por entorno; Sync Impact
  Report y fecha. Redactada en `/speckit-plan`; **PR dedicado, fusionado antes de T020** —
  `.specify/memory/constitution.md` — FR-030, R5
- [X] T002 [P] [DOC] ADR-014 «Payment webhooks»: firma HMAC sobre el manifiesto de Mercado Pago, simulador con cola y
  entrega HTTP, idempotencia cliente → API y API → pasarela, alternativas descartadas. Redactado en `/speckit-plan` —
  `docs/adr/ADR-014-payment-webhooks.md` — R3, R4, R7
- [X] T003 [CODE] `PaymentProperties` (`@ConfigurationProperties("mangateca.payments")`, `@Validated`):
  `webhookSecret` `@NotBlank @Size(min = 32)` sin valor por defecto; `simulator.autoDeliver` (`true`),
  `simulator.deliveryDelay` (`PT2S`), `simulator.webhookUrl` (opcional, sin valor por defecto),
  `simulator.maxRedeliveries` (`3`);
  `idempotency.retention` (`P1D`), `idempotency.inProgressTimeout` (`PT30S`), `idempotency.cleanupEnabled`
  (`true`), `idempotency.cleanupCron` (`0 30 3 * * *`). En `application.yaml`, `webhook-secret: ${MANGATECA_PAYMENTS_WEBHOOK_SECRET:}`; en
  `application-dev.yaml`, un valor local no secreto de ≥ 32 caracteres; en `application-test.yaml`, otro valor de test
  y `simulator.auto-deliver: false`. Sin secretos reales versionados — `order/config/PaymentProperties.java`,
  `res/application.yaml`, `res/application-dev.yaml`, `src/test/resources/application-test.yaml` — FR-029, R11
- [X] T004 [TEST] `PaymentGatewayMigrationIT` (estilo de `AccountRecoveryMigrationIT`): `payment_attempts.result` acepta
  `PENDING`; rechaza `PENDING` con `resolved_at` no nulo y final con `resolved_at` nulo; rechaza un segundo `PENDING` en
  la misma orden (`payment_attempts_one_pending_uk`) y `gateway_reference` duplicado
  (`payment_attempts_gateway_reference_uk`); filas previas rellenadas con `resolved_at = attempted_at`;
  `refunds.reason` NOT NULL e igual a `ADMIN_CANCELLATION` en filas previas; `payment_idempotency_keys`: PK
  `(customer_id, idempotency_key)`, `fingerprint` con `octet_length ≠ 32` rechazado, `COMPLETED` sin
  `response_status`/`response_body` rechazado; `payment_notifications`: `UNKNOWN` con `payment_attempt_id` rechazado y
  `APPLIED` sin él rechazado; **Modifica (001)** `FlywayMigrationIT` con las 2 tablas nuevas —
  `tpersistence/PaymentGatewayMigrationIT.java`, `tpersistence/FlywayMigrationIT.java` — data-model §1, §3–§5
- [X] T005 [MIGRATION] `V18__payment_gateway_idempotency.sql` según data-model: en `payment_attempts`, CHECK de `result`
  ampliado a `'PENDING','APPROVED','DECLINED'`, columnas `gateway_idempotency_key VARCHAR(64) NULL` y
  `resolved_at TIMESTAMPTZ NULL`, `UPDATE … SET resolved_at = attempted_at`, `CHECK ((result = 'PENDING') = (resolved_at IS NULL))`,
  índice único parcial `payment_attempts_one_pending_uk (order_id) WHERE result = 'PENDING'`, índice único
  `payment_attempts_gateway_reference_uk (gateway_reference)`; en `refunds`, `reason VARCHAR(20) NOT NULL` con valor
  `ADMIN_CANCELLATION` en filas existentes y CHECK `('ADMIN_CANCELLATION','LATE_APPROVAL')`; tabla
  `payment_idempotency_keys` (`customer_id UUID NOT NULL`, `idempotency_key VARCHAR(64) NOT NULL`, PK compuesta,
  `fingerprint BYTEA NOT NULL CHECK (octet_length(fingerprint) = 32)`, `status VARCHAR(12) NOT NULL` en
  `'IN_PROGRESS','COMPLETED'`, `response_status SMALLINT NULL`, `response_body TEXT NULL`,
  `CHECK ((status = 'COMPLETED') = (response_status IS NOT NULL AND response_body IS NOT NULL))`,
  `created_at`/`locked_at TIMESTAMPTZ NOT NULL`, índice `(created_at)`); tabla `payment_notifications` (`id UUID PK`,
  `request_id VARCHAR(64) NOT NULL`, `gateway_payment_id VARCHAR(64) NOT NULL`,
  `payment_attempt_id UUID NULL REFERENCES payment_attempts(id)`, `outcome VARCHAR(10) NOT NULL` en
  `'APPLIED','DUPLICATE','UNKNOWN'`, `received_at TIMESTAMPTZ NOT NULL`,
  `CHECK ((outcome = 'UNKNOWN') = (payment_attempt_id IS NULL))`, índice `(gateway_payment_id, received_at)`) —
  `res/db/migration/V18__payment_gateway_idempotency.sql` — FR-003, FR-004, FR-005, FR-016, FR-017, FR-028, R9

**Checkpoint**: T004 en verde; `SchemaDriftIT` en verde tras T007 (entidades alineadas con V18).

---

## Phase 2: Foundational (dominio, puerto, firma y simulador)

**Purpose**: piezas que comparten todas las historias.

**⚠️ Frontera de compilación**: T007 y T012 sustituyen `Order.recordPayment` y `PaymentResult`, de modo que `main` no
compila hasta cerrar T018 y `src/test` (que Maven compila entero) no compila hasta cerrar T021 (US1), porque
`OrderPaymentIT`, `OrderControllerTests`, `OrderTests`, etc. usan la API antigua. Phase 2 y US1 van en el mismo commit;
los unitarios de esta fase se escriben primero y se ejecutan al cerrar T021.

- [X] T006 [TEST] `OrderPaymentTests` (unitario sin Spring): `startPayment` solo en `PENDING_PAYMENT` y sin otro intento
  pendiente; `approvePayment` pasa el intento a `APPROVED` y la orden a `PAID` en la misma llamada; `declinePayment` deja
  la orden en `PENDING_PAYMENT` y permite un nuevo `startPayment`; `approveLatePayment` sobre `CANCELLED` (`EXPIRED`,
  cliente y administrador) aprueba el intento, crea `Refund` `LATE_APPROVAL` por el total y no cambia el estado; una
  transición sobre un intento final lanza `PaymentAttemptTransitionException` sin cambios; id de pago inexistente →
  `IllegalArgumentException`; expiración y cancelación no tocan el intento pendiente; nunca dos aprobados —
  `torder/domain/OrderPaymentTests.java` — FR-003, FR-004, FR-005, FR-008, FR-009, data-model §2
- [X] T007 [CODE] Dominio: `PaymentAttemptResult` + `PENDING`; `PaymentAttempt` con `gatewayIdempotencyKey`,
  `resolvedAt` y transiciones `PENDING` → `APPROVED | DECLINED` una sola vez (paquete-privadas, solo vía `Order`);
  `PaymentAttemptTransitionException`; `Order.startPayment`, `pendingPayment`, `approvePayment`, `declinePayment`,
  `approveLatePayment` en lugar de `recordPayment`; `RefundReason` (`ADMIN_CANCELLATION`, `LATE_APPROVAL`) y
  `Refund.of(order, attempt, amount, reference, reason, at)`; `Order.cancelByAdmin` pasa `ADMIN_CANCELLATION`.
  **Modifica (007, 008)** `OrderTests` y `RefundTests` a la API nueva — `order/domain/Order.java`,
  `order/domain/PaymentAttempt.java`, `order/domain/PaymentAttemptResult.java`,
  `order/domain/PaymentAttemptTransitionException.java`, `order/domain/Refund.java`, `order/domain/RefundReason.java`,
  `torder/domain/OrderTests.java`, `torder/domain/RefundTests.java` — FR-003, FR-004, FR-009, FR-036, R9
- [X] T008 [P] [TEST] `PaymentFingerprintsTests`: huella de 32 bytes, determinista, distinta si cambia la orden o el
  token, no contiene el token, distinta con otro secreto; clave de cobro de 36 caracteres, igual para el mismo
  `(customerId, idempotencyKey)` y distinta entre clientes con la misma clave — `torder/application/PaymentFingerprintsTests.java` — FR-011, FR-017, FR-018, R8
- [X] T009 [P] [CODE] `PaymentFingerprints`: `fingerprint(orderId, paymentToken)` =
  `HMAC-SHA256(kFingerprint, orderId || 0x00 || paymentToken)` con
  `kFingerprint = HMAC-SHA256(webhookSecret, "mangateca:payments:fingerprint")`;
  `chargeKey(customerId, idempotencyKey)` = `UUID.nameUUIDFromBytes(customerId + ":" + idempotencyKey)` —
  `order/application/PaymentFingerprints.java` — FR-017, FR-018, R8
- [X] T010 [P] [TEST] `WebhookSignatureVerifierTests`: firma válida aceptada; manifiesto exacto
  `id:<data.id>;request-id:<x-request-id>;ts:<ts>;`; `x-signature` ausente, sin `ts=` o `v1=`, hex inválido → rechazo;
  firma de otro secreto u otro `data.id`/`x-request-id` → rechazo; `ts` a 5 min exactos aceptado, a 5 min + 1 ms (pasado
  o futuro) rechazado; `WebhookSigner` y verificador coinciden — `torder/web/WebhookSignatureVerifierTests.java` — FR-021, FR-022, R4
- [X] T011 [P] [CODE] `WebhookSigner` (manifiesto y HMAC-SHA256 en hex, cabecera `ts=<ms>,v1=<hex>`) y
  `WebhookSignatureVerifier` (parseo, ventana simétrica de 5 min con `Clock`, `MessageDigest.isEqual` sobre bytes
  decodificados) — `order/payment/WebhookSigner.java`, `order/web/WebhookSignatureVerifier.java` — FR-021, FR-022, R4
- [X] T012 [CODE] Puerto rediseñado: `PaymentGateway` con `ChargeAccepted charge(ChargeRequest)`,
  `Optional<GatewayPayment> findPayment(String paymentId)` y `String refund(UUID, String, BigDecimal)` sin cambios;
  records `ChargeRequest(orderId, amount, paymentToken, idempotencyKey)` con `toString` sin token, `ChargeAccepted(paymentId)`,
  `GatewayPayment(paymentId, status)`; enum `GatewayPaymentStatus` (`PENDING`, `APPROVED`, `DECLINED`); eliminar
  `PaymentResult` — `order/application/PaymentGateway.java`, `order/application/ChargeRequest.java`,
  `order/application/ChargeAccepted.java`, `order/application/GatewayPayment.java`,
  `order/application/GatewayPaymentStatus.java`, `order/application/PaymentResult.java` — FR-018, FR-023, FR-037, R1
- [X] T013 [P] [TEST] `SimulatedPaymentGatewayTests` (cola real, reloj fijo): cada fila de la tabla de
  [contracts/simulator.md](contracts/simulator.md) (`tok_declined`, `tok_timeout`, `tok_pending`,
  `tok_duplicate_webhook` con 2 notificaciones y `x-request-id` distintos, otro token); clave de cobro repetida → mismo
  `paymentId`, sin cobro ni notificación nuevos, contador de cobros por clave = 1; `findPayment` desconocido → vacío;
  `refund` aprobado; identificador `sim_<uuid>`; notificación firmada verificable por `WebhookSignatureVerifier` —
  `torder/payment/SimulatedPaymentGatewayTests.java` — FR-019, FR-031, FR-032, R2
- [X] T014 [CODE] `SimulatedPaymentGateway` (`ConcurrentHashMap` por id y por clave de cobro, contador de cobros,
  estado final fijado al encolar), `SimulatedNotification(paymentId, requestId, ts, signature, body)` y
  `SimulatedNotificationQueue` (`enqueue`, `drain`) — `order/payment/SimulatedPaymentGateway.java`,
  `order/payment/SimulatedNotification.java`, `order/payment/SimulatedNotificationQueue.java` — FR-019, FR-031, FR-032, R2, R3

**Checkpoint**: unitarios T006, T008, T010, T013 en verde al cerrar T021.

---

## Phase 3: User Story 1 - Pagar una orden y recibir el resultado por notificación (Priority: P1) 🎯 MVP

**Goal**: el pago responde 202 con un intento `PENDING`; la notificación firmada lo resuelve consultando a la pasarela.

**Independent Test**: pagar con `tok_ok` → 202 y orden `PENDING_PAYMENT`; entregar la notificación → `PAID` con un único
`APPROVED`. Con `tok_declined` → intento `DECLINED`, orden pendiente y se puede volver a pagar.

- [X] T015 [US1] [TEST] `PaymentFlowIT`: US1-1 (202, orden `PENDING_PAYMENT`, un intento `PENDING`; sin aserción de tiempo: SC-004 se mide en T040);
  US1-2 (notificación → intento `APPROVED` y orden `PAID`, un cambio de estado); US1-3 (`tok_declined` → `DECLINED`,
  orden pendiente, nuevo pago con otra clave → 202); US1-4 (`GET /api/v1/orders/{id}` muestra `PENDING` sin datos del
  medio de pago); US1-5 (segundo pago con otra clave → 409 `payment-in-progress`, contador de cobros del simulador sin
  cambios); orden de comprobación FR-006 con cabecera válida (ajena → 404, plazo vencido → expira y 409, otro estado →
  409); `payment_notifications` con una fila `APPLIED` — `torder/PaymentFlowIT.java` — US1-1…5, FR-001…FR-006, FR-028
- [X] T016 [US1] [TEST] Soporte de pruebas: **Modifica (007)** `OrderClient.pay(orderId, token, idempotencyKey)` con la
  cabecera (y una variante sin ella); nuevo `PaymentNotificationClient` que drena `SimulatedNotificationQueue` y entrega
  cada notificación (o una copia alterada: firma, `ts`, cuerpo) por `POST /api/v1/webhooks/payments` con
  `RestTestClient` — `torder/support/OrderClient.java`, `torder/support/PaymentNotificationClient.java` — FR-034, R3
- [X] T017 [US1] [CODE] Pago asíncrono: `PayOrderCommand` + `idempotencyKey`; `PaymentInProgressException`;
  `OrderPaymentService.pay` con orden FR-006 → bloqueo `findForUpdate` → intento pendiente con la misma clave de cobro
  → 202 sin cobrar, con otra clave → `PaymentInProgressException` → `gateway.charge(ChargeRequest)` →
  `Order.startPayment` con `gatewayReference` y `gatewayIdempotencyKey`; pasarela caída → `PaymentGatewayUnavailableException`
  sin intento (FR-007); métrica `pending`; eliminar `PaymentDeclinedException` — `order/application/PayOrderCommand.java`,
  `order/application/PaymentInProgressException.java`, `order/application/OrderPaymentService.java`,
  `order/application/OrderMetrics.java`, `order/application/PaymentDeclinedException.java` — FR-001, FR-002, FR-005…FR-007, FR-018, R8
- [X] T018 [US1] [CODE] Procesamiento de notificaciones según R6 (pasos 1–7): `PaymentAttemptRepository.findByGatewayReference`;
  entidad `PaymentNotification` + repositorio; `NotificationOutcome` (`APPLIED`, `DUPLICATE`, `UNKNOWN`);
  `PaymentNotificationService.process(paymentId, requestId)` con `findPayment` **fuera** de transacción, después
  bloqueo de la orden; final o `PENDING` → `DUPLICATE`; `APPROVED` con `PENDING_PAYMENT` → `approvePayment`; `APPROVED`
  con orden cancelada → `gateway.refund` + `approveLatePayment`; `DECLINED` → `declinePayment`; registro de la recepción
  en la misma transacción; `OrderMetrics` cuenta `mangateca.payments.notifications{outcome}` y `approved`/`declined` tras
  el commit — `order/domain/PaymentAttemptRepository.java`, `order/domain/PaymentNotification.java`,
  `order/domain/PaymentNotificationRepository.java`, `order/application/NotificationOutcome.java`,
  `order/application/PaymentNotificationService.java`, `order/application/OrderMetrics.java` — FR-004, FR-009, FR-023…FR-025, FR-027, FR-028, FR-038, R6
- [X] T019 [US1] [CODE] `OrderController.pay`: cabecera `Idempotency-Key` obligatoria con patrón `[\x21-\x7E]{1,64}`
  (ausente, vacía o > 64 → 400 `invalid-idempotency-key` sin llamar al servicio), responde **202** con
  `OrderDetailResponse`; `InvalidIdempotencyKeyException` (400 `invalid-idempotency-key`) y `PaymentInProgressException` (409
  `payment-in-progress`) extienden `ErrorResponseException` con su `type`, título y detalle en el constructor, igual que
  `PaymentDeclinedException` hoy (sin handler propio);
  `PaymentAttemptResponse.result` admite `PENDING` — `order/web/OrderController.java`,
  `order/application/InvalidIdempotencyKeyException.java`, `order/web/PaymentAttemptResponse.java` — FR-002, FR-010, R10
- [X] T020 [US1] [CODE] `PaymentWebhookController` (`POST /api/v1/webhooks/payments`, orden de comprobación R4: cabeceras y
  `data.id` → ventana → HMAC → 401; el cuerpo llega como `String` (sin `@RequestBody` tipado) y solo tras verificar la
  firma se interpreta con el `JsonMapper` de Boot a `PaymentNotificationRequest` y se valida con el `Validator` de Bean
  Validation; JSON inválido, violaciones, `type ≠ payment` o `data.id` del cuerpo ≠ parámetro → 400; `PaymentGatewayUnavailableException` → 503; resto → 200) y
  `PaymentNotificationRequest`; **Modifica (002)** `SecurityConfiguration`: `permitAll` solo para
  `POST /api/v1/webhooks/payments`, sin crear `Authentication` (requiere T001 fusionado) —
  `order/web/PaymentWebhookController.java`, `order/web/PaymentNotificationRequest.java`,
  `security/SecurityConfiguration.java` — FR-020…FR-022, FR-026, FR-027, R4
- [X] T021 [US1] [TEST] Ajustar las pruebas existentes al pago asíncrono (cabecera, 202, drenar la cola; sin duplicar
  escenarios de `PaymentFlowIT`): **Modifica (007)** `OrderPaymentIT` (quitar el 409 `payment-declined` síncrono),
  `OrderPaymentGatewayUnavailableIT` (503 sin intento), `OrderControllerTests`, `OrderSecurityIT`, `OrderMetricsTests`;
  **Modifica (008)** `AdminOrderRefundIT` (pagar → drenar → cancelar con reembolso `ADMIN_CANCELLATION`, FR-036);
  **Modifica** `BusinessMetricsIT` y cualquier otro uso de `OrderClient.pay` en `src/test/java` —
  `torder/*.java`, `torder/web/OrderControllerTests.java`, `torder/application/OrderMetricsTests.java`,
  `src/test/java/com/mangateca/api/platform/observability/BusinessMetricsIT.java` — FR-007, FR-036

**Checkpoint**: `./mvnw verify` compila; T006, T008, T010, T013, T015, T021 en verde; `ModularityTests` en verde.

---

## Phase 4: User Story 2 - Reenviar el mismo pago sin cobrar dos veces (Priority: P1)

**Goal**: la misma clave del mismo cliente devuelve la primera respuesta definitiva; nunca hay un segundo cobro.

**Independent Test**: dos pagos idénticos con la misma clave → respuestas idénticas, un intento, un cobro; misma clave con
otro cuerpo → 422.

- [X] T022 [US2] [TEST] `PaymentIdempotencyIT`: US2-1 (reenvío → mismo código y cuerpo byte a byte,
  `Idempotent-Replayed: true`, un intento); US2-2 (otro token → 422 `idempotency-key-reused`); US2-3 (dos peticiones
  simultáneas con la misma clave, `CountDownLatch` y `@MockitoSpyBean` que retiene `charge` → una 202 y una 409
  `idempotency-key-in-progress`); US2-4 (sin clave → 400, sin fila en `payment_idempotency_keys`); US2-5 (misma clave en
  dos clientes → dos 202 independientes); US2-6 (`tok_timeout` → 503 y fila liberada; reintento con la misma clave y la
  pasarela disponible → 202 con la misma clave de cobro); réplica de 404 y 409 de estado fijadas; SC-001 (100 reenvíos →
  1 intento y contador de cobros = 1); clave abandonada (`IN_PROGRESS` con `locked_at` > 30 s según `MutableClock`) →
  se toma y responde 202 sin cobrar otra vez; ninguna columna ni `response_body` contiene el token; la limpieza borra
  filas con más de `P1D`; clave caducada (fila borrada por la limpieza) reenviada con el mismo cuerpo → se trata como
  nueva y responde 202 sin segundo intento ni segundo cobro (misma clave de cobro); 409 `payment-in-progress` no se
  fija: tras resolver el pendiente como `DECLINED`, la misma clave → 202 — `torder/PaymentIdempotencyIT.java` — US2-1…6, FR-010…FR-019, SC-001, R7, edge «clave caducada»
- [X] T023 [US2] [CODE] Entidad mínima de lectura `PaymentIdempotencyKey` y `PaymentIdempotencyKeyRepository` con SQL
  nativo `@Modifying`: `INSERT … ON CONFLICT DO NOTHING`, toma con `UPDATE … WHERE locked_at = :visto`, `complete`,
  `delete`, borrado por `created_at` — `order/domain/PaymentIdempotencyKey.java`,
  `order/domain/PaymentIdempotencyKeyRepository.java` — FR-011, FR-016, R7
- [X] T024 [US2] [CODE] `IdempotencyStart` sealed (`Proceed`, `Replay(int status, String body)`, `InProgress`,
  `Mismatch`) y `PaymentIdempotency` (transacciones cortas propias): `begin` compara la huella antes que el estado,
  `complete` solo para 202, 404 y 409 `order-status-conflict`, `release` para 400, 503, 409 `payment-in-progress` y
  cualquier error no definitivo; `IdempotencyKeyReusedException` (422) e `IdempotencyKeyInProgressException` (409), ambas
  `ErrorResponseException` con su `type` —
  `order/application/IdempotencyStart.java`, `order/application/PaymentIdempotency.java`,
  `order/application/IdempotencyKeyReusedException.java`, `order/application/IdempotencyKeyInProgressException.java` — FR-012…FR-015, R7
- [X] T025 [US2] [CODE] `OrderController.pay` orquesta: validar cabecera y cuerpo (400 sin tocar la tabla) → huella →
  `begin` → `Replay` devuelve el cuerpo guardado con `Idempotent-Replayed: true` → `pay` → serializa la respuesta o el
  `ProblemDetail` con el `JsonMapper` de Boot → `complete` o `release`; traducción de 422 y 409 nuevos —
  `order/web/OrderController.java` — FR-012…FR-015, R7, R10
- [X] T026 [US2] [CODE] `PaymentIdempotencyCleanupService` (borra filas con `created_at` anterior a `now − retention`) y
  job en **Modifica (007)** `OrderSchedulingConfiguration` con `cleanup-cron`, desactivable con `cleanup-enabled` —
  `order/application/PaymentIdempotencyCleanupService.java`, `order/config/OrderSchedulingConfiguration.java` — FR-016

**Checkpoint**: T022 en verde; T015 y T021 siguen en verde.

---

## Phase 5: User Story 3 - Rechazar notificaciones falsificadas (Priority: P1)

**Goal**: solo se procesan notificaciones firmadas con el secreto compartido y recientes; el resultado sale de la pasarela.

**Independent Test**: aprobación sin firma, con firma incorrecta y con `ts` antiguo → 401 y orden sin cambios; la misma bien
firmada → procesada.

- [X] T027 [US3] [TEST] `PaymentWebhookSecurityIT`: US3-1 (sin `x-signature` → 401), US3-2 (firma de otro secreto, otro
  `data.id` u otro `x-request-id` → 401), US3-3 (`ts` de hace 5 min + 1 s → 401; también futuro), US3-4 (firmada y
  reciente → 200 y aplicada), US3-5 (cuerpo que dice aprobado con la pasarela en `PENDING` → `DUPLICATE`, orden sin
  cambios); faltan `x-request-id` o `data.id` → 401; sin firma y con cuerpo JSON inválido → 401 (no 400: nada del
  contenido se procesa antes de la firma, constitución V); con firma válida no se crea identidad autenticada
  (`@MockitoSpyBean PaymentGateway` captura en `findPayment` `SecurityContextHolder.getContext().getAuthentication()`:
  nula o `AnonymousAuthenticationToken`); la ruta responde sin JWT y no concede acceso a otras rutas (siguen
  en 401); ninguna fila en `payment_notifications` para las rechazadas; métrica `invalid_signature`; en la salida
  capturada (`CapturedOutput`) no aparecen firma, secreto, token ni cuerpo crudo — `torder/PaymentWebhookSecurityIT.java` — US3-1…5, FR-021…FR-023, FR-038, FR-039, SC-002
- [X] T028 [US3] [CODE] En `PaymentWebhookController`: métrica `mangateca.payments.notifications{outcome=invalid_signature}`
  y un `WARN` sin cabeceras al rechazar la firma; log `payment notification` con `requestId`, `paymentId` y `outcome`
  al procesar — `order/web/PaymentWebhookController.java`, `order/application/OrderMetrics.java` — FR-038, FR-039, R12
- [X] T029 [P] [US3] [TEST] `PaymentStartupTests` (`ApplicationContextRunner` con `PaymentProperties`): sin
  `mangateca.payments.webhook-secret` o con < 32 caracteres el contexto no arranca; con 32 arranca —
  `torder/PaymentStartupTests.java` — FR-029, edge «secreto no configurado»

**Checkpoint**: T027 y T029 en verde.

---

## Phase 6: User Story 4 - Ignorar notificaciones duplicadas o desordenadas (Priority: P2)

**Goal**: recibir la misma notificación varias veces o fuera de orden deja la orden como si llegara una vez.

**Independent Test**: la misma aprobación dos veces → un `APPROVED` y un cambio a `PAID`; una notificación posterior con la
pasarela en `PENDING` no hace retroceder la orden.

- [X] T030 [US4] [TEST] `PaymentWebhookIT`: US4-1 (misma notificación otra vez → 200, `DUPLICATE`, sin segundo intento ni
  cambio de estado); US4-2 (cualquier notificación sobre un intento final no lo cambia, `APPROVED` y `DECLINED`); US4-3
  (pago desconocido → 200, fila `UNKNOWN`); US4-4 (`tok_duplicate_webhook` → 2 entregas, `APPLIED` + `DUPLICATE`, `PAID`
  una vez); SC-003 (5 entregas → un `APPROVED`, un cambio a `PAID`); cuerpo malformado con firma válida → 400 sin cambios
  (FR-026); `findPayment` caído → 503 sin cambios ni fila (FR-027); aprobación tardía tras expirar, cancelar el cliente y
  cancelar un administrador → intento `APPROVED`, `Refund` `LATE_APPROVAL` por el total, estado sin cambios (FR-009,
  SC-007); `refund` caído en la aprobación tardía → 503 y rollback completo; notificación y expiración simultáneas
  (`CountDownLatch`, dos hilos) → `PAID` o expirada con reembolso tardío, stock liberado una sola vez; dos notificaciones
  simultáneas → una `APPLIED`; el detalle administrativo muestra el intento `PENDING` y el reembolso con `reason`
  (FR-042) — `torder/PaymentWebhookIT.java` — US4-1…4, FR-008, FR-009, FR-024…FR-027, FR-042, SC-003, SC-007, edge cases
- [X] T031 [US4] [CODE] **Modifica (008)** `RefundResponse` + `reason` y su mapeo; el detalle administrativo lista los
  intentos con su estado, incluido `PENDING` — `order/web/RefundResponse.java`, `order/web/OrderMapper.java`,
  `order/web/AdminOrderDetailResponse.java` — FR-042, R9

**Checkpoint**: T030 en verde; `AdminOrderIT` y `AdminOrderRefundIT` siguen en verde.

---

## Phase 7: User Story 5 - Provocar cada escenario de la pasarela en local y en pruebas (Priority: P2)

**Goal**: cada token reproduce su comportamiento; en local la notificación llega sola con retraso y reintentos.

**Independent Test**: pagar con cada token y comprobar su comportamiento documentado sin esperas por tiempo.

- [X] T032 [P] [US5] [TEST] `SimulatedNotificationDelivererTests` (`RestClient` sobre `MockRestServiceServer`, programador
  manual): entrega tras `delivery-delay`; 2xx → entregada; 5xx o error de red → hasta 3 reenvíos con esperas 2 s, 4 s y
  8 s; cada reenvío conserva `x-request-id` y firma con `ts` nuevo; agotados → un `WARN` con `paymentId` y `requestId`
  sin firma — `torder/payment/SimulatedNotificationDelivererTests.java` — FR-033, FR-035, R3
- [X] T033 [US5] [CODE] `SimulatedNotificationDeliverer` (`@ConditionalOnProperty` `simulator.auto-deliver=true`,
  `TaskScheduler` de Boot, `RestClient` a `webhook-url` o, sin valor, a
  `http://localhost:<local.server.port>/api/v1/webhooks/payments` leído del `Environment` al enviar; reintentos con espera
  creciente hasta `max-redeliveries`; un método de entrega por notificación que retorna tras la respuesta 2xx) —
  `order/payment/SimulatedNotificationDeliverer.java` — FR-032, FR-033, FR-035, R3
- [X] T034 [US5] [TEST] `PaymentScenariosIT`: US5-1 `tok_declined` → `DECLINED`; US5-2 `tok_timeout` → 503, sin intento,
  orden pendiente; US5-3 `tok_pending` → intento `PENDING`, cola vacía, al avanzar `MutableClock` y ejecutar la expiración
  la orden expira y el stock vuelve al inventario; US5-4 `tok_duplicate_webhook` → 2 notificaciones; US5-5 otro token →
  `APPROVED`; ningún `Thread.sleep`. Además `PaymentAutoDeliveryIT` (`RANDOM_PORT`, `simulator.auto-deliver=true`,
  `delivery-delay=PT0.1S`, sin `webhook-url`: la URL sale de `local.server.port`): pagar con `tok_ok` y esperar con un
  `CountDownLatch` descontado cuando la entrega termina con 2xx, es decir, tras el commit de la notificación
  (`@MockitoSpyBean SimulatedNotificationDeliverer`, frontera de la pasarela simulada; `await` con tope de 5 s, sin
  dependencias nuevas) → orden `PAID` sin entrega manual — `torder/PaymentScenariosIT.java`, `torder/PaymentAutoDeliveryIT.java` — US5-1…6, FR-008, FR-031,
  FR-033, FR-034, SC-005, SC-006

**Checkpoint**: T032 y T034 en verde. SC-005 (< 10 s con el retraso por defecto) se confirma además en quickstart (T040).

---

## Phase 8: User Story 6 - Ver pagos pendientes y notificaciones duplicadas en los datos semilla (Priority: P3)

**Goal**: la semilla muestra los estados nuevos.

**Independent Test**: cargar la semilla y encontrar cada orden nueva con su estado y el catálogo que la describe.

- [X] T035 [US6] [SEED] `V10__payment_gateway.sql` con IDs según `docs/seed-data.md` y números de orden siguientes al
  último usado: orden `PENDING_PAYMENT` (vence 30 min tras la carga) con un intento `PENDING`; orden `PAID` con un
  `APPROVED` y 2 filas en `payment_notifications` (`APPLIED`, `DUPLICATE`); orden `CANCELLED` `EXPIRED` con `APPROVED`
  resuelto tras la expiración, `Refund` `LATE_APPROVAL` por el total y una notificación `APPLIED`; `CREATE OR REPLACE`
  de `seed.assert_invariants()` con `order-payment` (como máximo un `PENDING`, solo en `PENDING_PAYMENT` o en una orden
  terminada; aprobado tardío con reembolso `LATE_APPROVAL`), `order-refund` (`LATE_APPROVAL` en `CANCELLED` sin `PAID`
  en su historial) y nueva `payment-notification` (cada recepción apunta a un intento existente o es `UNKNOWN`) —
  `res/db/seed/V10__payment_gateway.sql` — FR-041, R14, plan «Escenarios semilla»
- [X] T036 [US6] [TEST] **Modifica (011)** `SeedDataIT`: escenarios V10 (US6-1, US6-2, aprobación tardía) e invariantes —
  `tseed/SeedDataIT.java` — US6-1, US6-2, FR-041
- [X] T037 [P] [US6] [DOC] **Modifica (011)** sección «Pagos asíncronos»: las tres órdenes, sus cuentas y los tokens de
  prueba; corregir la nota de la orden 6 (el pago ya no deja la orden `PAID` al instante) — `docs/seed-data.md` — US6-3, FR-041

**Checkpoint**: T036 en verde; `ApiExamplesSeedIT` y `WalkthroughsIT` en verde.

---

## Phase 9: Polish & Cross-Cutting (contrato, documentación, carga, validación)

- [X] T038 [DOC] Anotaciones OpenAPI de `payOrder` (cabecera `Idempotency-Key`, 202/400/404/409/422/503) y
  `receivePaymentNotification` (sin `security`, cabeceras de firma, 200/400/401/503; el cuerpo es un `String` en el
  controlador, así que el esquema `PaymentNotification` se declara con
  `@io.swagger.v3.oas.annotations.parameters.RequestBody`) según
  [contracts/payments.yaml](contracts/payments.yaml); ejemplos en `res/openapi/examples/orders.json` (quitar
  `payment-declined`); sección de pago asíncrono, idempotencia y tokens de prueba en `res/openapi/guide.md`; regenerar
  con `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true` y `docs/api/`. No editar
  `docs/api/published/1.0.0/`: si `PublicContractTests` marca el cambio incompatible (pedido por la spec), aplicar la
  política de versionado de la 026 — controladores de T019, T020, T025, `res/openapi/`, `docs/api/` — FR-040, DoD
- [X] T039 [P] [CODE] **Modifica** `CatalogAndPurchaseSimulation`: una `Idempotency-Key` nueva por pago y 202 como éxito —
  `src/test/java/com/mangateca/api/loadtest/CatalogAndPurchaseSimulation.java` — plan «Project Structure»
- [X] T040 Validación final: `./mvnw verify` sin advertencias; `grep -rn "Thread.sleep" torder/` sin resultados en las
  pruebas de pagos (SC-006); quickstart §1–§11 en local con perfil `dev` (incluye US5-6, SC-004 y SC-005);
  SC-008: `./mvnw verify` pasa sin credenciales de terceros y la configuración no contiene hosts externos de pago
  (`grep -rn "mercadopago\|https://api" src/main/resources` sin resultados) —
  `specs/028-payment-gateway-idempotency/quickstart.md` — SC-004…SC-008

---

## Dependencies & Execution Order

- **Phase 1**: T001 es un PR aparte; solo bloquea T020 (ruta `permitAll`). T003; T004 (RED) → T005 (GREEN).
- **Phase 2** depende de T005. T007 → T006 pasa; T012 → T014; T011 lo usan T014 y T020. `main` compila al cerrar T018 y los tests al cerrar T021.
- **US1 (Phase 3)** depende de Phase 2 y bloquea el resto de historias. Dentro: T016 → T015; T017 → T018 → T019 → T020 → T021.
- **US2** depende de US1 (T019). **US3** depende de US1 (T020). **US4** depende de US1 (T018, T020). **US5** depende de
  Phase 2 (T014) y de US1 para T034. **US6** depende de T005 y de US4 (forma de `Refund.reason`).
- **Phase 9**: T038 tras T025, T020 y T031; T039 tras US2; T040 al final.

```text
T001 (PR enmienda) ───────────────┐
Setup ─▶ Foundational ─▶ US1 ─────┴─▶ US2 ─┐
                                ├─▶ US3 ───┤
                                ├─▶ US4 ─▶ US6 ─┤
                                └─▶ US5 ───┴─▶ Polish
```

## Parallel Opportunities

- Phase 1: T002 en paralelo con T003.
- Phase 2: T008/T009, T010/T011 y T013 en paralelo entre sí y con T006/T007.
- Tras US1: US3 (T027–T029) y US5 (T032–T033) en paralelo con US2 (archivos disjuntos salvo `OrderMetrics`: T028 se
  integra al final de US2 si coinciden).
- Phase 8–9: T037 y T039 en paralelo con cualquiera.

```text
# Phase 2, unitarios en paralelo
T006 OrderPaymentTests | T008 PaymentFingerprintsTests | T010 WebhookSignatureVerifierTests | T013 SimulatedPaymentGatewayTests
# Tras US1
T022–T026 (US2 idempotencia) | T027–T029 (US3 firma) | T032–T033 (US5 entregador)
```

## Implementation Strategy

- **MVP**: Phase 1 + Phase 2 + US1 + US3. US3 es P1 y la ruta pública sin firma no se puede publicar: van juntas.
  US2 (P1) completa la garantía central de la feature y conviene entregarla en el mismo PR.
- Después US4, US5, US6 y Phase 9.
- **Commits sugeridos** (agrupados por fase, Conventional Commits con IDs de tarea):
  1. `docs(constitution): allow signed payment webhook route (T001-T002)` — PR propio.
  2. `feat(order): async simulated payment gateway with signed webhooks (T003-T021, T027-T029)`.
  3. `feat(order): idempotent payments and duplicate-safe notifications (T022-T026, T030-T034)`.
  4. `chore(seed): async payment seed scenarios and api docs (T035-T040)`.

## Trazabilidad escenarios → tests

| Escenarios | Test |
|-----------|------|
| US1-1…5, FR-001…FR-006 | T015 `PaymentFlowIT` |
| US2-1…6, SC-001, FR-010…FR-019 | T022 `PaymentIdempotencyIT` |
| US3-1…5, SC-002, FR-039 | T027 `PaymentWebhookSecurityIT` |
| FR-029, edge «secreto no configurado» | T029 `PaymentStartupTests` |
| US4-1…4, SC-003, SC-007, FR-009, FR-026, FR-027, FR-042, edge cases | T030 `PaymentWebhookIT` |
| US5-1…5, SC-006 | T034 `PaymentScenariosIT` |
| US5-6, SC-005, FR-033, FR-035 | T032 `SimulatedNotificationDelivererTests`, T034 `PaymentAutoDeliveryIT` + quickstart (T040) |
| SC-004, SC-008 | T040 (quickstart y validación final) |
| FR-003, FR-004, FR-008 (dominio) | T006 `OrderPaymentTests` |
| FR-017, FR-018 | T008 `PaymentFingerprintsTests` |
| FR-021, FR-022 | T010 `WebhookSignatureVerifierTests` |
| FR-019, FR-031 | T013 `SimulatedPaymentGatewayTests` |
| FR-007, FR-036 | T021 (`OrderPaymentGatewayUnavailableIT`, `AdminOrderRefundIT`) |
| US6-1…3, FR-041 | T036 `SeedDataIT` + T037 |
| Migración V18 | T004 `PaymentGatewayMigrationIT` |
