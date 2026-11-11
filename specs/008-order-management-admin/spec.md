# Feature Specification: Order Management (admin)

**Feature Branch**: `008-order-management-admin`

**Created**: 2026-11-11

**Status**: Draft

**Input**: User description: "008    Order Management (admin)    Listar y filtrar órdenes, cambiar estado, cancelar con devolución de stock"

## Contexto

La feature 007 (Checkout & Orders) ya entrega al administrador una gestión mínima de órdenes: listar todas las órdenes paginadas con un único filtro por estado, consultar el detalle de cualquiera y avanzar el despacho (PAGADA → ENVIADA → ENTREGADA). La feature 007 también define que toda cancelación devuelve el stock una sola vez (FR-015 de la feature 007), pero solo el cliente o la expiración pueden cancelar, y solo órdenes PENDIENTE_PAGO.

Con eso el administrador no puede operar la tienda en el día a día: no encuentra las órdenes de un cliente concreto ni las de un periodo, no puede anular una orden, ni pendiente ni pagada, que no se va a despachar (por ejemplo, un pedido fraudulento o un error de precio) y, cuando la anula, las unidades quedan fuera de la venta.

Esta feature amplía la gestión administrativa de órdenes: filtros combinables para encontrarlas, cancelación por el administrador con devolución de stock y trazabilidad de quién hizo cada cambio de estado y por qué. Reutiliza las reglas de estados, historial y devolución de stock de la feature 007.

**Actores**:

- **Administrador**: usuario con rol ADMIN; busca órdenes, avanza su despacho y las cancela.
- **Cliente**: usuario con rol CUSTOMER; ve en el detalle de su orden que fue cancelada por la tienda y el motivo.
- **Pasarela de pago simulada** (feature 007): ahora también reembolsa el pago de una orden pagada que se cancela.
- **Consumidor de la API**: el frontend React del panel de administración y de la tienda.

## Clarifications

### Session 2026-11-11

- Q: Además de PENDIENTE_PAGO, ¿qué estados puede cancelar el administrador, devolviendo el stock? → A: PENDIENTE_PAGO y PAGADA; al cancelar una orden PAGADA se reembolsa el total por la pasarela simulada y el reembolso queda registrado. ENVIADA, ENTREGADA y CANCELADA no se pueden cancelar. (Respuesta recomendada aceptada por el usuario.)
- Q: Cuando el administrador cancela una orden, ¿todo su stock vuelve siempre a la venta, aunque las unidades estén dañadas? → A: Sí, siempre se devuelve la cantidad completa de cada línea; las unidades dañadas se descuentan después con un ajuste manual de stock (feature 005). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿El cliente ve las notas que escribe el administrador en los cambios de estado? → A: Sí, todas las notas (despacho y cancelación) son visibles para el cliente dueño de la orden; nunca se le muestra qué administrador las escribió. No existen notas internas. (Respuesta recomendada aceptada por el usuario.)
- Q: Si el cliente paga una orden pendiente justo antes de que el administrador la cancele, ¿la cancelación debe reembolsar la orden ya pagada o fallar? → A: Debe fallar con conflicto de estado de orden. La cancelación indica el estado que el administrador vio (PENDIENTE_PAGO o PAGADA); si ya no es el estado vigente, se rechaza sin cambios. (Decisión del plan, research R3, aceptada por el usuario.)

## User Scenarios & Testing *(mandatory)*

> **Tests**: cada escenario de aceptación de esta sección MUST tener un test automatizado. Es la petición explícita que la Constitución VI exige para generar tests más allá de los obligatorios.

### User Story 1 - Cancelar una orden como administrador con devolución de stock (Priority: P1)

Como administrador, quiero cancelar una orden que no se va a despachar, indicando el motivo, para que sus unidades vuelvan a la venta y quede constancia de la decisión.

**Why this priority**: Es la capacidad nueva central de la feature. Sin ella, una orden que la tienda no puede cumplir queda bloqueada y su stock inmovilizado.

**Independent Test**: Cancelar como administrador órdenes en cada estado y comprobar el estado final, el motivo, el historial y el stock de cada producto.

**Acceptance Scenarios**:

```gherkin
Scenario Outline: Cancelar una orden cancelable
  Given una orden en estado <estado> con 2 unidades de P y 1 unidad de Q
  And el stock de P es 5 y el de Q es 3
  When el administrador la cancela con la nota "Pedido fraudulento"
  Then la orden pasa a estado CANCELADA con motivo ADMINISTRADOR
  And el stock de P es 7 y el de Q es 4
  And el historial de estados registra la cancelación con su fecha, el administrador autor y la nota
  And el historial de movimientos de P y de Q registra una LIBERACION con el identificador de la orden

  Examples:
    | estado         |
    | PENDIENTE_PAGO |
    | PAGADA         |

Scenario: Cancelar una orden pagada reembolsa el pago
  Given una orden en estado PAGADA con total 3000 y un pago aprobado
  When el administrador la cancela con una nota válida
  Then la orden pasa a estado CANCELADA con motivo ADMINISTRADOR
  And la orden registra un reembolso de 3000 asociado al pago aprobado, con su fecha y la referencia de la pasarela
  And el stock de cada línea se devuelve

Scenario: Cancelar una orden pendiente no genera reembolso
  Given una orden en estado PENDIENTE_PAGO sin pagos aprobados
  When el administrador la cancela con una nota válida
  Then la orden pasa a estado CANCELADA sin ningún reembolso

Scenario: La pasarela falla al reembolsar
  Given una orden en estado PAGADA
  And la pasarela simulada no responde
  When el administrador la cancela con una nota válida
  Then la solicitud responde un error de servicio no disponible
  And la orden sigue en estado PAGADA, sin reembolso y con su stock apartado

Scenario Outline: Cancelar una orden no cancelable
  Given una orden en estado <estado>
  When el administrador la cancela con una nota válida
  Then la solicitud es rechazada como conflicto de estado de orden
  And la orden y el stock no cambian

  Examples:
    | estado    |
    | ENVIADA   |
    | ENTREGADA |
    | CANCELADA |

Scenario: Cancelar sin nota
  Given una orden en estado PENDIENTE_PAGO
  When el administrador la cancela sin nota o con una nota en blanco
  Then la solicitud es rechazada con un error de validación que indica el campo nota
  And la orden y el stock no cambian

Scenario: Cancelación concurrente con un pago
  Given una orden en estado PENDIENTE_PAGO
  When el administrador la cancela y el cliente la paga al mismo tiempo
  Then la orden termina PAGADA sin liberar stock, o CANCELADA sin ningún pago aprobado
  And la operación que llegó segunda recibe un conflicto de estado de orden

Scenario: Doble cancelación simultánea
  Given una orden cancelable con 2 unidades de P
  When dos administradores la cancelan al mismo tiempo
  Then exactamente una cancelación tiene éxito
  And la otra recibe un conflicto de estado de orden
  And el stock de P aumenta en 2 una sola vez

Scenario: El cliente ve la cancelación de la tienda
  Given el administrador canceló la orden O del cliente A con la nota "Pedido fraudulento"
  When el cliente A consulta el detalle de O
  Then ve el estado CANCELADA con motivo ADMINISTRADOR y la nota
  And si la orden estaba pagada, ve el reembolso con su monto y fecha
  And no ve la identidad del administrador autor
```

---

### User Story 2 - Buscar órdenes con filtros combinables (Priority: P1)

Como administrador, quiero filtrar las órdenes por estado, cliente y periodo, para encontrar rápido las que tengo que atender.

**Why this priority**: Con un volumen real de órdenes, el filtro único por estado no basta para responder a un cliente ni para preparar los despachos del día.

**Independent Test**: Con órdenes de varios clientes, en distintos estados y fechas, listar con cada filtro por separado y combinados.

**Acceptance Scenarios**:

```gherkin
Scenario: Filtrar por varios estados
  Given hay órdenes PENDIENTE_PAGO, PAGADA, ENVIADA y CANCELADA
  When el administrador lista las órdenes con el filtro de estados PAGADA y ENVIADA
  Then recibe solo las órdenes PAGADA y ENVIADA, de la más reciente a la más antigua

Scenario: Filtrar por correo del cliente
  Given el cliente con correo "ana@example.com" tiene 2 órdenes y el cliente "bruno@example.com" tiene 1
  When el administrador lista las órdenes con el filtro de cliente "ANA@example"
  Then recibe solo las 2 órdenes de "ana@example.com"

Scenario: Filtrar por periodo de creación
  Given hay órdenes creadas el 2026-11-01, el 2026-11-05 y el 2026-11-10
  When el administrador lista las órdenes creadas desde el 2026-11-02 hasta el 2026-11-05
  Then recibe solo la orden del 2026-11-05

Scenario: Combinar filtros
  Given el cliente "ana@example.com" tiene una orden PAGADA del 2026-11-05 y una CANCELADA del 2026-11-05
  And el cliente "bruno@example.com" tiene una orden PAGADA del 2026-11-05
  When el administrador lista con estado PAGADA, cliente "ana@" y periodo 2026-11-05 a 2026-11-05
  Then recibe solo la orden PAGADA de "ana@example.com"

Scenario: Sin resultados
  Given ninguna orden cumple los filtros
  When el administrador lista con esos filtros
  Then recibe una página vacía con total 0

Scenario Outline: Filtro inválido
  When el administrador lista las órdenes con <filtro>
  Then la solicitud es rechazada con un error de validación que indica el campo <campo>

  Examples:
    | filtro                                       | campo   |
    | un estado desconocido                        | estado  |
    | una fecha con formato inválido               | desde   |
    | "desde" posterior a "hasta"                  | desde   |
    | un texto de cliente de más de 254 caracteres | cliente |
```

---

### User Story 3 - Cambiar el estado con trazabilidad (Priority: P2)

Como administrador, quiero que cada cambio de estado que hago quede asociado a mí y, si quiero, a una nota, para que el equipo sepa quién movió cada orden y por qué.

**Why this priority**: El avance del despacho ya funciona (feature 007); esta historia agrega trazabilidad y la vista consolidada del historial.

**Independent Test**: Avanzar órdenes con y sin nota y consultar su detalle como administrador y como cliente.

**Acceptance Scenarios**:

```gherkin
Scenario: Avanzar el despacho con nota
  Given una orden en estado PAGADA
  When el administrador cambia su estado a ENVIADA con la nota "Despachado por Chilexpress 123"
  Then la orden queda en estado ENVIADA
  And el historial de estados registra el cambio con su fecha, el administrador autor y la nota
  And el cliente dueño ve la nota en el detalle de su orden, sin el administrador autor

Scenario: Avanzar el despacho sin nota
  Given una orden en estado ENVIADA
  When el administrador cambia su estado a ENTREGADA sin nota
  Then la orden queda en estado ENTREGADA
  And el historial registra el cambio con su fecha y el administrador autor, sin nota

Scenario: Historial completo visto por el administrador
  Given una orden creada por el cliente, pagada, enviada por el administrador X y entregada por el administrador Y
  When el administrador consulta su detalle
  Then ve cada cambio de estado en orden cronológico con su fecha
  And los cambios hechos por administradores muestran el correo del autor
  And los cambios hechos por el cliente o el sistema no muestran autor administrador

Scenario: Nota demasiado larga
  Given una orden en estado PAGADA
  When el administrador cambia su estado a ENVIADA con una nota de 501 caracteres
  Then la solicitud es rechazada con un error de validación que indica el campo nota
  And la orden no cambia
```

---

### User Story 4 - Gestión de órdenes protegida (Priority: P1)

Como tienda, quiero que solo los administradores puedan buscar, cambiar y cancelar órdenes ajenas.

**Why this priority**: Requisito transversal de seguridad (Constitución V); la cancelación administrativa libera stock y anula ventas.

**Independent Test**: Invocar cada operación nueva sin token y con rol CUSTOMER.

**Acceptance Scenarios**:

```gherkin
Scenario Outline: Invitado intenta gestionar órdenes
  Given un visitante sin token
  When intenta <operación>
  Then recibe 401

  Examples:
    | operación                                   |
    | listar las órdenes con filtros              |
    | cancelar una orden como administrador       |

Scenario Outline: Cliente intenta gestionar órdenes
  Given un usuario autenticado con rol CUSTOMER dueño de la orden O
  When intenta <operación> con un cuerpo <cuerpo>
  Then recibe 403
  And la orden O no cambia

  Examples:
    | operación                                   | cuerpo   |
    | listar las órdenes con filtros              | ninguno  |
    | cancelar O como administrador               | válido   |
    | cancelar O como administrador               | inválido |
```

### Edge Cases

- Cancelación administrativa de una orden PENDIENTE_PAGO cuya fecha límite ya pasó pero que el proceso periódico aún no expiró: se trata como expirada (FR-014 de la feature 007) y la solicitud recibe conflicto de estado de orden; la orden queda CANCELADA con motivo EXPIRADA y el stock se devuelve una sola vez.
- Cancelación administrativa concurrente con un cambio de estado de otro administrador sobre la misma orden: exactamente uno gana; el otro recibe conflicto de estado de orden.
- Cancelación administrativa concurrente con un ajuste manual de stock (feature 005): ambos se aplican sobre el stock vigente; el ajuste basado en una versión obsoleta recibe conflicto de versión.
- El stock devuelto vuelve al inventario aunque el producto ya no esté publicado (igual que en la feature 007).
- Filtro de cliente que no coincide con ningún correo: página vacía, no error.
- Periodo con "desde" y "hasta" iguales: incluye todo ese día completo en America/Santiago, aunque ese día tenga 23 o 25 horas por cambio de horario.
- Solo "desde" o solo "hasta": el periodo queda abierto por el otro extremo.
- Filtros repetidos o vacíos (`estado` sin valor): se ignoran los vacíos; los repetidos cuentan una vez.
- Nota con espacios al inicio o al final: se recorta antes de validar y guardar.
- Cancelar o cambiar el estado de una orden inexistente: "no encontrado"; identificador con formato inválido: error de validación; cuerpo inválido sobre una orden inexistente: error de validación (el cuerpo se valida antes de buscar la orden).
- Órdenes creadas antes de esta feature: sus cambios de estado previos no tienen autor ni nota y se muestran así.
- Cuenta del administrador autor eliminada o deshabilitada: fuera de alcance (la feature 002 no lo permite hoy).

## Requirements *(mandatory)*

### Functional Requirements

**Cancelación por el administrador**

- **FR-001**: El administrador MUST poder cancelar cualquier orden en estado PENDIENTE_PAGO o PAGADA indicando una nota obligatoria y el estado de la orden que vio al decidir (PENDIENTE_PAGO o PAGADA). Si ese estado no es el vigente, la cancelación MUST responder conflicto de estado de orden sin cambiar la orden ni el stock. La orden MUST pasar a CANCELADA con un motivo nuevo, ADMINISTRADOR. Cancelar en cualquier otro estado MUST responder conflicto de estado de orden sin cambiar la orden ni el stock.
- **FR-002**: La cancelación por el administrador MUST devolver siempre la cantidad completa de cada línea según FR-015 y FR-022 de la feature 007: en la misma operación, una sola vez, con un movimiento LIBERACION por línea que referencia la orden.
- **FR-003**: La nota MUST tener entre 1 y 500 caracteres después de recortar los espacios al inicio y al final. Una nota ausente o en blanco en la cancelación MUST rechazarse con error de validación que indique el campo nota.
- **FR-004**: La cancelación por el administrador MUST seguir las reglas de atomicidad de FR-017 de la feature 007: ante operaciones concurrentes sobre la misma orden (pago, cancelación del cliente, expiración, otra cancelación o un cambio de estado), exactamente una gana y las demás reciben conflicto de estado de orden. Una orden cancelada MUST NOT tener un pago aprobado posterior.
- **FR-005**: Al cancelar una orden PAGADA, en la misma operación, MUST reembolsarse el total congelado de la orden a través de la pasarela simulada y MUST registrarse el reembolso con su monto, fecha, referencia de la pasarela y el pago aprobado al que corresponde. Una orden MUST tener como máximo un reembolso. La pasarela simulada MUST aprobar todo reembolso; si falla o no responde, la cancelación MUST responder un error de servicio no disponible y la orden MUST quedar PAGADA, sin reembolso y sin devolver stock. Cancelar una orden PENDIENTE_PAGO MUST NOT generar reembolso.
- **FR-006**: Una cancelación que llega después de la fecha límite de pago de una orden PENDIENTE_PAGO MUST tratarla como expirada (FR-014 de la feature 007).

**Búsqueda**

- **FR-007**: El listado administrativo de órdenes MUST aceptar, además de la paginación y el orden de FR-020 de la feature 007, estos filtros opcionales y combinables (todos deben cumplirse):
  - **estado**: uno o más estados; la orden debe estar en alguno de ellos.
  - **cliente**: texto que debe estar contenido en el correo del cliente, sin distinguir mayúsculas de minúsculas.
  - **desde** y **hasta**: fechas de calendario que acotan la fecha de creación de la orden, ambas inclusivas e interpretadas en la zona horaria de la tienda, America/Santiago: "desde" empieza a las 00:00 y "hasta" termina a las 23:59:59.999 de ese día, también en los días de cambio de horario.
- **FR-008**: Un estado desconocido, una fecha con formato inválido, "desde" posterior a "hasta" o un texto de cliente de más de 254 caracteres MUST rechazarse con error de validación que indique el campo afectado.
- **FR-009**: La respuesta del listado MUST incluir, junto a cada página, el total de órdenes que cumplen los filtros.
- **FR-010**: El filtro único por estado de la feature 007 MUST seguir funcionando con el mismo resultado (un solo valor es un caso particular de FR-007).

**Trazabilidad de estados**

- **FR-011**: Cada cambio de estado hecho por un administrador (despacho de FR-021 de la feature 007 y cancelación de FR-001) MUST registrar en el historial de estados, además de la fecha, el administrador autor y, si la hay, la nota. En el cambio de despacho la nota MUST ser opcional y seguir los límites de FR-003.
- **FR-012**: El detalle de una orden visto por el administrador MUST mostrar el historial de estados completo en orden cronológico, con el correo del administrador autor y la nota cuando existan.
- **FR-013**: El detalle de una orden visto por su cliente y por el administrador MUST mostrar el reembolso (FR-005) cuando exista. El detalle visto por su cliente MUST mostrar el motivo ADMINISTRADOR de una cancelación administrativa y la nota de cada cambio de estado hecho por un administrador, y MUST NOT revelar la identidad de ningún administrador.
- **FR-014**: Los cambios de estado registrados antes de esta feature MUST conservarse y mostrarse sin autor ni nota.

**Transversales**

- **FR-015**: Listar con filtros y cancelar como administrador MUST requerir el rol ADMIN. Sin autenticación MUST responder 401 y con el rol equivocado 403, también cuando el cuerpo es inválido. La identidad del administrador autor MUST obtenerse siempre de la sesión.
- **FR-016**: Todos los errores MUST responder en formato ProblemDetail con los tipos de problema existentes de la feature 007 (validación 400, inexistente 404, conflicto de estado de orden 409, pasarela no disponible 503).
- **FR-017**: Los contratos de la feature 007 MUST cambiar solo de forma aditiva: el motivo ADMINISTRADOR, la nota y el autor en el historial de estados, la nota opcional en el cambio de estado, el destino CANCELADA con su nota y su estado esperado en el cambio de estado, los filtros nuevos del listado administrativo y el reembolso en el detalle de la orden. Los contratos de las features 003 a 006 MUST NOT cambiar.

### Key Entities *(include if feature involves data)*

- **Orden** (feature 007): sin cambios en sus datos; puede terminar CANCELADA con motivo ADMINISTRADOR.
- **Cambio de estado** (feature 007): se amplía con el administrador autor opcional, la nota opcional y el motivo ADMINISTRADOR para las cancelaciones. Sigue siendo inmutable.
- **Reembolso**: devolución simulada del total de una orden PAGADA que se cancela. Tiene monto, fecha, referencia de la pasarela y el pago aprobado al que corresponde. Como máximo uno por orden. Inmutable.
- **Movimiento de stock** (feature 005, ampliado en 007): las cancelaciones administrativas generan movimientos LIBERACION que referencian la orden; no se agregan motivos nuevos.
- **Administrador** (feature 002): autor de los cambios de estado que hace; se identifica por su correo en las vistas administrativas.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un administrador encuentra todas las órdenes de un cliente en un periodo dado con una sola consulta.
- **SC-002**: El 100 % de las órdenes canceladas por un administrador devuelve exactamente su stock una sola vez, también ante cancelaciones, pagos y expiraciones concurrentes.
- **SC-003**: El 100 % de los cambios de estado hechos por administradores después de esta feature identifica a su autor en el historial.
- **SC-004**: Ningún cliente ni visitante puede listar órdenes ajenas ni cancelar como administrador: el 100 % de los intentos recibe 401 o 403 sin cambios.
- **SC-005**: Ninguna orden cancelada queda con dinero cobrado sin devolver: el 100 % de las órdenes canceladas por un administrador o no tiene pago aprobado, o tiene exactamente un reembolso por el total cobrado; en el 100 % de las carreras entre cancelación administrativa y pago, solo una operación gana.
- **SC-006**: Todos los tests de las features 001 a 007 siguen pasando sin cambiar sus aserciones. Excepciones: `FlywayMigrationIT` (feature 001), si fija la lista exacta de columnas o tablas, y los tests de la feature 007 que fijen la lista cerrada de motivos de cancelación, la lista cerrada de estados destino del cambio de estado administrativo (CANCELLED pasa a ser admitido, FR-001) o el contrato exacto del historial de estados.
- **SC-007**: Con al menos 100.000 órdenes registradas, el administrador recibe la primera página de cualquier combinación de filtros en menos de 1 segundo.

## Assumptions

- La gestión administrativa de órdenes de la feature 007 (listado, filtro por estado, detalle y avance del despacho) existe y se amplía, no se reemplaza.
- La tienda opera en una sola zona horaria, America/Santiago, para interpretar las fechas de los filtros (FR-007).
- El volumen esperado de órdenes es de decenas de miles; 100.000 órdenes es la referencia para medir SC-007.
- La nota es texto libre de hasta 500 caracteres; no hay catálogo de motivos predefinidos para la cancelación administrativa. Toda nota es visible para el cliente dueño de la orden, así que el administrador no debe escribir en ella información interna (confirmado).
- Si las unidades de una orden cancelada están dañadas, el administrador las descuenta después con un ajuste manual de stock de la feature 005 (confirmado).
- El filtro por cliente busca por correo (texto contenido, sin distinguir mayúsculas), suficiente para el volumen de la tienda; no se busca por nombre ni por dirección.
- El orden del listado sigue siendo de la más reciente a la más antigua; ordenar por otros campos queda fuera de alcance.
- Las órdenes no se eliminan; cancelar es la única forma de anularlas.
- El reembolso es siempre por el total de la orden; no hay reembolsos parciales. La pasarela simulada lo aprueba de forma síncrona en la misma solicitud. Riesgo aceptado: si la pasarela aprueba el reembolso y después la transacción de la cancelación no se confirma, la orden queda PAGADA con el reembolso ya emitido; con la pasarela simulada no hay dinero real en juego y la reconciliación queda fuera de alcance (research R4).
- Una orden PAGADA todavía está en bodega, así que devolver su stock es correcto; una ENVIADA ya salió y no se cancela (confirmado).

## Out of Scope

- Reembolsos reales, parciales o integración con una pasarela de pago real.
- Cancelar órdenes ENVIADA o ENTREGADA (confirmado).
- Devoluciones de productos ya entregados.
- Edición de las líneas, cantidades, precios o dirección de una orden existente.
- Retroceder estados (por ejemplo, ENVIADA → PAGADA) o reabrir una orden CANCELADA.
- Notificaciones por correo al cliente por cambios de estado o cancelación.
- Exportación de órdenes (CSV, Excel) y reportes o métricas de ventas.
- Acciones masivas sobre varias órdenes a la vez.
- Notas internas solo visibles para administradores.
- Devolver al stock solo una parte de las unidades al cancelar.
- Búsqueda por nombre del cliente, por producto o por rango de montos.
