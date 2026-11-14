# Implementation Plan: Payment Gateway Idempotency

**Branch**: `028-payment-gateway-idempotency` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/028-payment-gateway-idempotency/spec.md`

**Constitución de referencia**: v8.0.0 (enmienda del principio V para la ruta de notificaciones,
FR-030, research R5; ADR-014).

## Summary

El pago de órdenes pasa de síncrono a asíncrono contra una pasarela simulada que imita el contrato
de Mercado Pago: el cobro responde 202 con un intento `PENDING`, y el resultado llega por una
notificación firmada que obliga a la API a consultar el estado del pago. La API acepta cada pago
una sola vez por clave del cliente, envía a la pasarela una clave de cobro estable, y procesa las
notificaciones de forma idempotente bajo el bloqueo de la orden. Todo vive en el módulo `order`.

Decisiones clave (detalle en [research.md](research.md)):

1. **Puerto** `PaymentGateway`: `charge(ChargeRequest)` → `ChargeAccepted`, `findPayment(id)`,
   `refund` sin cambios; desaparece `PaymentResult` (R1).
2. **Simulador** en memoria con escenarios por token y clave de cobro deduplicada (R2).
3. **Notificaciones** encoladas y firmadas; entrega HTTP con retraso y 3 reintentos en local, y
   drenada a mano con `RestTestClient` (sobre `MockMvc`, como los IT existentes) en pruebas, sin `sleep` (R3).
4. **Ruta** `POST /api/v1/webhooks/payments?data.id=…`, firma `ts=<ms>,v1=<hex>` sobre el
   manifiesto de Mercado Pago, ventana de 5 min, comparación en tiempo constante, sin filtro de
   autenticación (R4).
5. **Procesamiento**: consulta a la pasarela fuera de transacción, después bloqueo de la orden;
   intento final inmutable; aprobación tardía → reembolso `LATE_APPROVAL` (R6).
6. **Idempotencia cliente → API**: tabla `payment_idempotency_keys` (cliente, clave), `begin`
   con `INSERT … ON CONFLICT`, respuesta JSON exacta guardada, 400/503 liberan la clave, toma de
   claves abandonadas a los 30 s (R7).
7. **Huella** HMAC con clave derivada del secreto; **clave de cobro** UUID v3 determinista de
   (cliente, clave); `pay` reconoce su propio intento pendiente (R8).
8. **Modelo**: `PENDING` en `PaymentAttemptResult`, transiciones en `Order`, índice único de un
   pendiente por orden, `Refund.reason` (R9).
9. **Semilla** `V10__payment_gateway.sql`: pendiente, notificación duplicada y aprobación tardía (R14).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Security 7 `oauth2-resource-server`, Data JPA,
Validation, `TaskScheduler`), Spring Modulith 2.1.2, MapStruct, springdoc-openapi. `RestClient` y
`javax.crypto.Mac` ya disponibles. **Sin dependencias nuevas.**

**Storage**: PostgreSQL 18; migración `V18__payment_gateway_idempotency.sql` (amplía
`payment_attempts` y `refunds`; tablas `payment_idempotency_keys` y `payment_notifications`).
Semilla `db/seed/V10__payment_gateway.sql`. V1–V17 y semilla V1–V9 intactas.

**Testing**: JUnit 5 + AssertJ; unitarios sin Spring (transiciones de `Order`, verificador de
firma, huella, clave de cobro, simulador, reintentos con `MockRestServiceServer`);
`@SpringBootTest` + `RestTestClient` (sobre `MockMvc`, como los IT existentes) + Testcontainers PostgreSQL `@ServiceConnection` con la cola de
notificaciones drenada por la prueba; concurrencia con `CountDownLatch`; `ApplicationContextRunner`
para el arranque sin secreto.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-004 (respuesta del pago < 1 s: una inserción de clave, el bloqueo de la
orden y una llamada en memoria al simulador); SC-005 (orden pagada < 10 s en local: retraso de 2 s).

**Constraints**: nunca dos aprobados efectivos (SC-007); ni token, ni firma, ni secreto en logs,
respuestas o BD (FR-017, FR-039); sin costo externo ni internet (SC-008); pruebas deterministas
(SC-006).

**Scale/Scope**: 1 operación HTTP nueva y 1 modificada (incompatible, pedida), 2 tablas nuevas, 2
ampliadas, 1 puerto rediseñado, 0 módulos nuevos, 0 dependencias nuevas, 1 enmienda MAJOR, 1 ADR.

No quedan «NEEDS CLARIFICATION»: la spec tiene 4 clarificaciones y research.md (R1–R14) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Redactado contra v7.0.0; re-evaluado
contra v8.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Todo en el módulo `order` (`application`, `domain`, `payment`, `web`, `config`) | ✅ |
| I | Límites verificados con Modulith | Sin dependencias nuevas entre módulos; `ModularityTests` | ✅ |
| I | Terceros como puerto con simulación desacoplada | `PaymentGateway` sigue siendo el único acceso; el simulador notifica por HTTP, no por llamadas internas (FR-032, FR-037) | ✅ |
| II | Invariantes en el dominio | Transiciones del intento solo vía `Order`; un pendiente y un aprobado por orden también en índices; `Refund.of` exige motivo y total | ✅ |
| II | Dinero con `BigDecimal` | Sin cambios | ✅ |
| III | APIs estables; sin dependencias nuevas | `RestClient`, `Mac`, `MessageDigest.isEqual`, `TaskScheduler` nativos | ✅ |
| III | DTO, comandos, VO como `record` | `ChargeRequest`, `ChargeAccepted`, `GatewayPayment`, `PayOrderCommand`, `IdempotencyStart`, DTO de la notificación | ✅ |
| III | Lombok solo en entidades, sin `@Data` | Entidades nuevas con `@Getter` | ✅ |
| IV | Flyway versionado | `V18` nueva; ninguna aplicada se modifica | ✅ |
| IV | `ddl-auto=validate`, sin N+1 | Notificación busca intento por índice único y bloquea una orden; sin listados nuevos | ✅ |
| IV | `@Transactional` en aplicación | `OrderPaymentService`, `PaymentNotificationService`, `PaymentIdempotency` (transacción corta propia) | ✅ |
| IV | Rutas plurales bajo `/api/v1` | `/api/v1/webhooks/payments` (dos colecciones en plural, sin verbos) | ✅ |
| IV | `ProblemDetail` unificado | 4 tipos nuevos: `invalid-idempotency-key`, `idempotency-key-reused`, `idempotency-key-in-progress`, `payment-in-progress`; 401/400/503 de la notificación por el mismo advice | ✅ |
| IV | JSpecify | Paquetes existentes ya `@NullMarked` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | Pago sigue con `hasRole('CUSTOMER')`; identidad del `sub`; la clave tiene alcance por cliente (anti IDOR) | ✅ |
| V | Acceso sin token de usuario limitado a la lista cerrada | `POST /api/v1/webhooks/payments` autenticada solo con firma HMAC, secreto por entorno, tiempo constante, ventana de 5 min y arranque bloqueado sin secreto: excepción acotada de la **v8.0.0** (ADR-014) | ✅ |
| V | Sin filtros servlet manuales de autenticación | La firma se verifica en la capa web; la ruta es `permitAll` y no crea `Authentication` (R4) | ✅ |
| VI | Tests obligatorios | (1) Modulith + arranque; (2) unitarios de transiciones de pago y aprobación tardía; (3) 401 sin firma, pago sin rol, clave por cliente; (4) flujo feliz pagar → notificar → `PAID` | ✅ |
| VI | Testcontainers; mocks solo en I/O | PostgreSQL real; la pasarela simulada es la frontera; `Clock` fijo | ✅ |
| VI | Cero advertencias | Sin cambios en el compilador | ✅ |
| VII | Sin interfaces especulativas | Única interfaz: el puerto existente (excepción 2). `PaymentIdempotency`, verificador y simulador son clases concretas | ✅ |
| VII | Variantes cerradas con `sealed` + `switch` | `IdempotencyStart` sealed; enums de estado y resultado | ✅ |
| VII | Sin requisitos no pedidos | Sin filtro genérico de idempotencia, sin reembolso asíncrono, sin conciliación, sin exponer recepciones | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | Secretos por entorno | `MANGATECA_PAYMENTS_WEBHOOK_SECRET` obligatorio (≥ 32); solo valor local en `application-dev.yaml` | ✅ |
| Hig. | DTO con `@Valid` | `PayOrderRequest` existente; DTO de la notificación validado con el `Validator` de Bean Validation de forma programática tras la firma (V exige verificar la firma antes de procesar el cuerpo, así que no se usa `@Valid` sobre un `@RequestBody` tipado); cabecera validada antes de la capa de aplicación | ✅ |
| Hig. | Sin PII en logs; métricas finitas | Tags de enums; logs con `requestId`, `paymentId`, resultado (R12) | ✅ |
| DoD | OpenAPI | [contracts/payments.yaml](contracts/payments.yaml); `openapi/examples/orders.json`, `guide.md` y `docs/api` regenerados | ✅ |

**Resultado pre-Phase 0**: PASS condicionado contra v7.0.0. La única desviación (V, ruta sin token
de usuario) la prevé la spec (FR-030, Assumptions).

**Resultado tras la enmienda**: PASS contra v8.0.0. La desviación se resolvió con la enmienda MAJOR
y ADR-014, no reinterpretando la regla.

**Resultado post-Phase 1**: igual. El diseño no añade desviaciones. Cambios de contrato existente,
todos pedidos por la spec: pago 200 → 202, `Idempotency-Key` obligatoria, el 409
`payment-declined` deja de emitirse, `PaymentAttemptResponse.result` añade `PENDING`,
`RefundResponse` añade `reason`.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Cola de notificaciones + entregador | FR-032 (vía real) y FR-034 (determinismo) a la vez | Llamada interna (prohibida) o `sleep` en pruebas | 2 clases en `order.payment` |
| `PaymentIdempotency` con transacción propia | FR-014 (409 «en curso») y FR-015 (liberar en 503) sin transacción abierta durante el cobro | `FOR UPDATE` sobre la clave durante todo el pago; filtro servlet genérico | Orquestación en el controlador (begin/complete/release) |
| Respuesta JSON guardada | FR-012 exige el mismo cuerpo aunque la orden cambie | Reconstruir desde `OrderDetail` (devuelve el estado actual) | Columna `TEXT` por clave, 24 h |
| Toma de claves abandonadas | Una caída del proceso dejaría la clave bloqueada 24 h, contra FR-015 | Ignorarlo | 1 columna y 1 `UPDATE` condicional |
| Clave de cobro determinista + `pay` reconoce su intento | Sin cobro doble en cualquier orden de fallos (SC-001, FR-018) | UUID aleatorio por intento | 1 columna |
| Huella HMAC con clave derivada | FR-017 con tokens de baja entropía | SHA-256 simple (reversible por diccionario) | Derivación de 1 línea, sin secreto nuevo |
| Consulta a la pasarela fuera de transacción | No retener el bloqueo de la orden durante una llamada externa | Consultar con la orden bloqueada | La consulta puede quedar obsoleta un instante; el estado final es inmutable, así que no importa |
| Estado del simulador en memoria | Simulador de un proceso | Tabla `simulated_payments` | Pagos pendientes desconocidos tras reiniciar (expiran por plazo) |

## Project Structure

### Documentation (this feature)

```text
specs/028-payment-gateway-idempotency/
├── plan.md                 # Este archivo
├── research.md             # Phase 0 (R1–R14)
├── data-model.md           # Phase 1
├── quickstart.md           # Phase 1
├── contracts/
│   ├── payments.yaml       # pago (modificado) y notificaciones (nueva)
│   └── simulator.md        # escenarios, formato y entrega de la pasarela simulada
├── checklists/requirements.md
└── tasks.md                # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
.specify/memory/constitution.md                       # enmienda v8.0.0 (hecha)
docs/adr/ADR-014-payment-webhooks.md                  # hecho: firma HMAC, simulador, idempotencia
docs/seed-data.md                                     # + «Pagos asíncronos»
docs/api/                                             # regenerado (026)
src/main/resources/application.yaml                   # + mangateca.payments.*
src/main/resources/application-dev.yaml              # + webhook-secret local
src/main/resources/openapi/examples/orders.json       # 202, 422, 409 nuevos
src/main/resources/openapi/guide.md                   # pago asíncrono y tokens de prueba
src/main/resources/db/migration/V18__payment_gateway_idempotency.sql
src/main/resources/db/seed/V10__payment_gateway.sql

src/main/java/com/mangateca/api/order/
├── domain/
│   ├── Order.java                     # startPayment, approvePayment, declinePayment, approveLatePayment
│   ├── PaymentAttempt.java            # PENDING, gatewayIdempotencyKey, resolvedAt, transiciones
│   ├── PaymentAttemptResult.java      # + PENDING
│   ├── PaymentAttemptRepository.java  # nuevo: findByGatewayReference
│   ├── Refund.java, RefundReason.java # + motivo
│   ├── PaymentIdempotencyKey.java, PaymentIdempotencyKeyRepository.java   # nuevos
│   └── PaymentNotification.java, PaymentNotificationRepository.java       # nuevos
├── application/
│   ├── PaymentGateway.java            # puerto rediseñado
│   ├── ChargeRequest.java, ChargeAccepted.java, GatewayPayment.java, GatewayPaymentStatus.java
│   ├── PaymentResult.java, PaymentDeclinedException.java   # eliminados
│   ├── OrderPaymentService.java       # pay asíncrono, clave de cobro, pago en curso
│   ├── PayOrderCommand.java           # + idempotencyKey
│   ├── PaymentIdempotency.java, IdempotencyStart.java      # begin/complete/release
│   ├── PaymentFingerprints.java       # huella HMAC y clave de cobro
│   ├── PaymentNotificationService.java, NotificationOutcome.java
│   ├── PaymentInProgressException.java, IdempotencyKey*Exception.java   # 409/422/400
│   ├── PaymentIdempotencyCleanupService.java
│   └── OrderMetrics.java              # + notificaciones por resultado
├── payment/
│   ├── SimulatedPaymentGateway.java   # escenarios, estado en memoria
│   ├── SimulatedNotificationQueue.java, SimulatedNotification.java
│   ├── SimulatedNotificationDeliverer.java   # retraso + reintentos (auto-deliver)
│   └── WebhookSigner.java             # firma compartida con el verificador
├── config/
│   ├── PaymentProperties.java         # @Validated: secreto obligatorio, simulador, idempotencia
│   └── OrderSchedulingConfiguration.java    # + limpieza de claves
└── web/
    ├── OrderController.java           # Idempotency-Key, 202, replay
    ├── PaymentWebhookController.java, PaymentNotificationRequest.java   # nuevos
    ├── WebhookSignatureVerifier.java  # nuevo
    └── RefundResponse.java            # + reason

src/main/java/com/mangateca/api/platform/security/SecurityConfiguration.java   # permitAll POST /api/v1/webhooks/payments

src/test/java/com/mangateca/api/order/
├── domain/OrderPaymentTests.java      # transiciones, aprobación tardía, final inmutable
├── web/WebhookSignatureVerifierTests.java
├── application/PaymentFingerprintsTests.java
├── payment/SimulatedPaymentGatewayTests.java, SimulatedNotificationDelivererTests.java
├── PaymentFlowIT.java                 # US1: 202 → notificación → PAID / DECLINED; pago en curso
├── PaymentIdempotencyIT.java          # US2, SC-001, concurrencia misma clave, 503 reintentable
├── PaymentWebhookSecurityIT.java      # US3, SC-002: firma, ventana, sin identidad, sin secretos en logs
├── PaymentWebhookIT.java              # US4, SC-003, aprobación tardía, notificación vs expiración
├── PaymentScenariosIT.java            # US5: cada token, sin sleep
├── PaymentAutoDeliveryIT.java         # US5-6: entrega automática por HTTP real (RANDOM_PORT)
└── PaymentStartupTests.java           # sin secreto no arranca
src/test/java/com/mangateca/api/platform/seed/SeedDataIT.java   # + escenarios V10
```

Los clientes de prueba existentes que pagan órdenes (`OrderClient`, `OrderControllerTests`,
`OrderSecurityIT`, `SeedDataIT`) pasan a enviar `Idempotency-Key` y drenar la cola; se ajustan, no
se duplican. La simulación de carga `CatalogAndPurchaseSimulation` (ADR-010) envía una clave por
pago y acepta 202.

**Structure Decision**: monolito modular existente; cambios localizados en el módulo `order` y una
línea en `platform/security`.

## Escenarios semilla (feature 011)

- Añade `V10__payment_gateway.sql` con tres órdenes nuevas: pendiente con intento `PENDING`;
  pagada con dos recepciones de su notificación (`APPLIED`, `DUPLICATE`); expirada con aprobación
  tardía y reembolso `LATE_APPROVAL`.
- Reemplaza `seed.assert_invariants()` (`order-payment`, `order-refund`, nueva
  `payment-notification`; research R14).
- `docs/seed-data.md`: sección «Pagos asíncronos» con las tres órdenes, sus cuentas y los tokens de
  prueba; se corrige la nota de la orden 6 (el pago ya no deja la orden `PAID` al instante).
- La verificación que carga la semilla completa (`SeedDataIT`), `ApiExamplesSeedIT` y
  `WalkthroughsIT` MUST pasar antes del commit.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| Ruta sin token de usuario fuera de la lista cerrada de V v7.0.0 (`POST /api/v1/webhooks/payments`) — **resuelta en v8.0.0** | Una pasarela no tiene cuenta de usuario; su credencial es la firma del secreto compartido (FR-020, FR-030) | Exigir JWT a la pasarela (ningún proveedor lo admite) o IP permitida (frágil). Resuelta con la enmienda MAJOR v8.0.0 y ADR-014, no como excepción local |
