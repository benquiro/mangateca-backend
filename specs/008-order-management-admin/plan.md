# Implementation Plan: Order Management (admin)

**Branch**: `008-order-management-admin` | **Date**: 2026-11-11 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/008-order-management-admin/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

Amplía el módulo `order` de la feature 007, sin módulos ni rutas nuevas: el administrador cancela
órdenes `PENDING_PAYMENT` o `PAID` con nota obligatoria (reembolso simulado si estaba pagada y
devolución completa del stock), filtra el listado por varios estados, correo del cliente y periodo, y
cada cambio de estado que hace queda con su autor y su nota.

Decisiones clave (detalle en [research.md](research.md)):

1. **Ruta**: la cancelación usa `PUT /api/v1/admin/orders/{id}/status` con `status = CANCELLED`; el
   cuerpo gana `note` y `expectedStatus` (R1).
2. **Dominio**: `Order.cancelByAdmin` admite `PENDING_PAYMENT` y `PAID` y exige reembolso si está
   pagada; `OrderStatus.canTransitionTo` no cambia (R2).
3. **Carrera cancelación ↔ pago**: `expectedStatus` es una precondición verificada bajo el bloqueo
   `FOR UPDATE`; si el pago ganó, la cancelación recibe 409 (R3; recogido en FR-001 y FR-017).
4. **Reembolso**: `PaymentGateway.refund` antes de mutar; caída → la transacción revierte → 503 (R4).
   Entidad `Refund` como colección perezosa del agregado para no provocar N+1 (R5).
5. **Trazabilidad**: `order_status_changes` + `admin_id`, `admin_email`, `note`; VOs `AdminActor` y
   `StatusNote` (R6). El cliente ve la nota, nunca al autor (R13).
6. **Filtros**: `JpaSpecificationExecutor` + `OrderSpecifications`; periodo en America/Santiago con
   límite superior exclusivo del día siguiente (R8, R9). Sin índices nuevos; SC-007 se mide (R10).
7. **Validación**: una restricción de clase por DTO para los errores condicionales con el campo
   exacto (`note`, `expectedStatus`, `from`); `GlobalExceptionHandler` sin cambios (R7, R8).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA con Specifications, Hibernate 7,
Security 7, MVC, Bean Validation), Spring Modulith 2.1.2, MapStruct, springdoc-openapi, Lombok (solo
entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V8__order_admin_management.sql` (1 tabla nueva, 3
columnas y 2 `CHECK` reemplazados; V1–V7 intactas).

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring; `@WebMvcTest` de
`AdminOrderController` con `AdminOrderService` mockeado; `@SpringBootTest` + Testcontainers
`@ServiceConnection` para escenarios, seguridad y concurrencia; `MutableClock` de la 007;
`@MockitoBean PaymentGateway` solo para la pasarela caída.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: listado filtrado = 1 consulta + 1 `count`; detalle = 5 consultas fijas (orden,
líneas, historial, intentos, reembolso); primera página de cualquier combinación de filtros < 1 s con
100 000 órdenes (SC-007).

**Constraints**: cambios de contrato de la 007 solo aditivos; contratos de 003–006 sin cambios
(FR-017); stock devuelto una sola vez (FR-002); reembolso solo total y síncrono (Assumptions).

**Scale/Scope**: decenas de miles de órdenes (100 000 como referencia); 0 rutas nuevas, 3 operaciones
ampliadas (listado, detalle admin, cambio de estado) y 1 respuesta ampliada (detalle del cliente);
1 tabla nueva; 0 módulos nuevos.

No quedan «NEEDS CLARIFICATION»: la spec tiene 3 clarificaciones y research.md (R1–R14) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Todo dentro de `order/{domain,application,payment,web}` | ✅ |
| I | Límites verificados con Modulith | `allowedDependencies` de `order` sin cambios (`catalog`, `inventory`, `cart`); `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | Devolución de stock por `InventoryReservations.release` (fachada existente); el correo del autor sale del token, sin `identity` (R6) | ✅ |
| I | Terceros como puerto con simulación | `PaymentGateway.refund` + `SimulatedPaymentGateway.refund` (R4) | ✅ |
| II | Invariantes en el dominio | `Order.cancelByAdmin` (estados admitidos, reembolso obligatorio si `PAID`, como máximo uno), `StatusNote` (1–500 tras recortar), `AdminActor`, `Refund`; respaldo con `CHECK` y únicos en V8 | ✅ |
| II | Dinero `BigDecimal` | `Refund.amount` `BigDecimal` escala 0, `NUMERIC(12,0)`; `long` solo en DTO | ✅ |
| III | APIs estables; sin dependencias nuevas | `JpaSpecificationExecutor`, restricciones de clase de Bean Validation, `ZoneId`: estables y nativas | ✅ |
| III | DTO, comandos y VO como `record` | `AdminActor`, `StatusNote`, `OrderSearchCriteria`, `AdminStatusChangeCommand` (`sealed`), `AdminOrderSearchParams`, `RefundResponse`, `AdminStatusChangeResponse` | ✅ |
| III | Lombok solo en entidades | `@Getter` en `Refund` | ✅ |
| IV | Flyway versionado | `V8__order_admin_management.sql` nueva; V7 intacta | ✅ |
| IV | Sin N+1 | Reembolso como colección `LAZY` (no `@OneToOne` inverso, R5); listado sin colecciones | ✅ |
| IV | `@Transactional` en aplicación | `list`/`get` `readOnly`; `changeStatus` `@Transactional(noRollbackFor = OrderStatusConflictException.class)` (R12) | ✅ |
| IV | DTO + MapStruct | `OrderMapper` ampliado (`toAdminResponse` del historial, `RefundResponse`) | ✅ |
| IV | Rutas: plural, sin verbos; sub-recurso singular por propiedad | Sin rutas nuevas; cancelar = `PUT .../status`, no `/cancel` (R1) | ✅ |
| IV | Un único advice; `ProblemDetail` | Tipos existentes de la 007; `GlobalExceptionHandler` sin cambios (FR-016) | ✅ |
| IV | Listados paginados con máximo | `PageParams` de la 007 (20 por defecto, máximo 100) | ✅ |
| IV | JSpecify | `note`, `adminEmail`, `refund`, filtros `@Nullable`; `getRefund()` `Optional` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/admin/**` ADMIN en la cadena de filtros (401/403 antes de validar) + `@PreAuthorize` de `AdminOrderService` (R11) | ✅ |
| V | Identidad del token | Autor (`sub`, `email`) solo del `Jwt`; ningún parámetro de identidad (FR-015) | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta nueva | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests`; (2) unitarios de `Order.cancelByAdmin`, `ship/deliver` con autor, `StatusNote`, `Refund`, periodo DST; (3) 401/403 de listar y cancelar (incl. cuerpo inválido); (4) flujo feliz de cancelar y filtrar. Más un test por escenario (R14) | ✅ |
| VI | Testcontainers; mocks solo en I/O | `PaymentGateway` mockeado solo para la caída; servicio mockeado solo en `@WebMvcTest` | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz nueva; `PaymentGateway` gana un método (puerto existente, VII.2) | ✅ |
| VII | `sealed` antes que patrones | `AdminStatusChangeCommand` `sealed` (`Advance`/`Cancel`) con `switch` | ✅ |
| VII | Sin requisitos no pedidos | Sin reembolsos parciales, notas internas, acciones masivas, exportación ni índices especulativos | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO de entrada con `@Valid` | `AdminOrderStatusRequest`, `AdminOrderSearchParams` | ✅ |
| Hig. | Sin PII en logs | Nunca se registran la nota, el correo del cliente ni el del administrador | ✅ |
| DoD | OpenAPI | [contracts/orders-admin-delta.yaml](contracts/orders-admin-delta.yaml) a contrastar con `/v3/api-docs` | ✅ |

**Spec alineada**: `expectedStatus` (research R3) quedó recogido en la spec (Clarifications, FR-001 y
FR-017); no hay desviaciones respecto de la spec ni de la Constitución.

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade una entidad, dos VO,
un método al puerto existente, dos restricciones de validación de clase y un helper de claims; ninguna
dependencia, ruta, módulo ni advice nuevo.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| `Order.cancelByAdmin` separado de `cancel` | Solo el administrador cancela `PAID`, y siempre con reembolso (FR-001, FR-005) | Ampliar `canTransitionTo` con `PAID → CANCELLED` (el dominio permitiría cancelar pagadas sin reembolso) | 1 método más en el agregado |
| `expectedStatus` | Pago y cancelación concurrentes: la segunda recibe 409 (escenario de US1) | Sin precondición (la cancelación tras el pago reembolsa y "gana" también) | 1 campo de entrada + 1 comparación bajo el bloqueo |
| `Refund` como `@OneToMany` con un elemento | Evitar N+1 en el listado (`@OneToOne` inverso no es perezoso) | `@OneToOne(mappedBy)` | `getRefund()` envuelve la lista; único en BD |
| VOs `AdminActor` y `StatusNote` | Autor y nota válidos en todo cambio (II); recorte en un solo lugar | `String`/`UUID` sueltos validados en el servicio | 2 records |
| `AdminStatusChangeCommand` `sealed` | Despacho y cancelación comparten ruta pero tienen datos y reglas distintos | Un comando con campos opcionales y `if` por destino | 1 `sealed` + 2 records |
| Restricciones de clase `@ValidAdminStatusChange` y `@ValidPeriod` | Errores condicionales y cruzados con `errors[].field` exacto (`note`, `expectedStatus`, `from`) | `@AssertTrue` (campo = nombre del método); validación manual en el controlador (segunda vía de 400) | 2 anotaciones + 2 validadores |
| `OrderSpecifications` + `JpaSpecificationExecutor` | 4 filtros opcionales combinables en una consulta + `count` | Métodos derivados por combinación; JPQL con `:x is null` (falla con colecciones) | 1 clase de predicados |
| `TokenClaims` en `order.web` | `sub` y `email` del `Jwt` en dos controladores con el mismo 401 | Duplicar la extracción | 1 clase package-private |
| `AdminStatusChangeResponse` separado de `StatusChangeResponse` | El cliente nunca ve al autor (FR-013) | `@JsonView` por rol (fuga por configuración) | 1 record + 1 método de mapeo |

## Project Structure

### Documentation (this feature)

```text
specs/008-order-management-admin/
├── plan.md              # Este archivo
├── research.md          # Phase 0 (R1–R14)
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── orders-admin-delta.yaml   # Phase 1: cambio aditivo sobre el contrato de la 007
├── checklists/
│   └── requirements.md  # /speckit-specify
└── tasks.md             # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V8__order_admin_management.sql   # nuevo

src/main/java/com/mangateca/api/order/
├── domain/
│   ├── Order.java                       # modificado: refunds, ship/deliver con actor y nota, cancelByAdmin, approvedPayment
│   ├── OrderStatusChange.java           # modificado: adminId, adminEmail, note
│   ├── CancellationReason.java          # modificado: ADMIN
│   ├── Refund.java                      # nuevo (entidad)
│   ├── AdminActor.java, StatusNote.java # nuevos (VO record)
│   ├── OrderSpecifications.java         # nuevo (predicados de búsqueda)
│   └── OrderRepository.java             # modificado: extends JpaSpecificationExecutor<Order>
├── application/
│   ├── AdminOrderService.java           # modificado: list(criteria), changeStatus(command), cancelación con reembolso
│   ├── AdminStatusChangeCommand.java    # nuevo (sealed: Advance, Cancel)
│   ├── OrderSearchCriteria.java         # nuevo
│   ├── OrderDetail.java                 # modificado: StatusChange.note/adminEmail, refund
│   └── PaymentGateway.java              # modificado: refund
├── payment/SimulatedPaymentGateway.java # modificado: refund siempre aprobado
└── web/
    ├── AdminOrderController.java        # modificado: filtros, Jwt, comando
    ├── AdminOrderSearchParams.java      # nuevo (@ParameterObject + @ValidPeriod)
    ├── AdminOrderStatusRequest.java     # modificado: CANCELLED, note, expectedStatus, @ValidAdminStatusChange
    ├── ValidPeriod.java, ValidAdminStatusChange.java (+ validadores)   # nuevos
    ├── TokenClaims.java                 # nuevo (extraído de OrderController)
    ├── OrderController.java             # modificado: usa TokenClaims (sin cambio de contrato)
    ├── StatusChangeResponse.java        # modificado: note
    ├── AdminStatusChangeResponse.java   # nuevo
    ├── RefundResponse.java              # nuevo
    ├── OrderDetailResponse.java, AdminOrderDetailResponse.java   # modificados: refund; historial admin
    └── OrderMapper.java                 # modificado

src/test/java/com/mangateca/api/
├── persistence/
│   ├── FlywayMigrationIT.java           # modificado: tabla refunds (excepción SC-006)
│   └── OrderMigrationIT.java            # modificado: CHECK con ADMIN y columnas nuevas (excepción SC-006)
└── order/
    ├── domain/   (OrderTests ampliado, StatusNoteTests, AdminActorTests, RefundTests, OrderSearchPeriodTests)
    ├── web/      (AdminOrderControllerTests ampliado)
    └── *IT       (AdminOrderCancelIT, AdminOrderRefundIT, AdminOrderSearchIT, AdminOrderTraceIT,
                   AdminOrderSecurityIT, AdminOrderConcurrencyIT; AdminOrderIT y OrderHistoryIT de la 007
                   no cambian: solo afirman tamaño, status y changedAt del historial)
```

**Structure Decision**: sin estructura nueva; se amplía el módulo vertical `order` de la 007 en sus
paquetes existentes.

### Archivos existentes de 001–007 que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `order/domain/Order.java`, `OrderStatusChange.java`, `CancellationReason.java`, `OrderRepository.java` | 007 | Ver estructura | No (persistencia/dominio) |
| `order/application/AdminOrderService.java`, `OrderDetail.java`, `PaymentGateway.java` | 007 | Ver estructura | No |
| `order/payment/SimulatedPaymentGateway.java` | 007 | `refund` | No |
| `order/web/AdminOrderController.java`, `AdminOrderStatusRequest.java` | 007 | Filtros, `CANCELLED`, `note`, `expectedStatus` | Sí, aditivo |
| `order/web/StatusChangeResponse.java`, `OrderDetailResponse.java`, `AdminOrderDetailResponse.java`, `OrderMapper.java` | 007 | `note`, `adminEmail` (admin), `refund` | Sí, aditivo |
| `order/web/OrderController.java` | 007 | Usa `TokenClaims` | No |
| `persistence/FlywayMigrationIT.java`, `OrderMigrationIT.java` | 001, 007 | Tabla y `CHECK` nuevos | No (excepciones de SC-006) |

No cambian: `SecurityConfiguration`, `GlobalExceptionHandler`, `OrderStatus`, `OrderCancellationService`,
`OrderPaymentService`, `OrderExpirationService`, `InventoryReservations`, V1–V7 ni los contratos de
003–006.

## Complexity Tracking

Sin violaciones de la Constitución que justificar ni desviaciones de la spec.
