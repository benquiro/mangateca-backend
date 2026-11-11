# Feature Specification: Checkout & Orders

**Feature Branch**: `007-checkout-orders`

**Created**: 2026-11-10

**Status**: Draft

**Input**: User description: "Checkout & Orders    Crear la orden desde el carrito, pago simulado, estados, historial del cliente. Aquí se reserva y descuenta el stock"

## Contexto

La plataforma base (feature 001), la identidad con roles CUSTOMER y ADMIN (feature 002), el catálogo (features 003 y 004), el inventario (feature 005) y el carrito persistente (feature 006) ya existen. Hoy el cliente arma un carrito, pero no puede comprarlo: el carrito solo valida contra el stock actual y no reserva (feature 006, FR-006), y la feature 006 delegó en esta feature decidir quién obtiene la última unidad.

Esta feature convierte el carrito en una orden con precios congelados, aparta las unidades en ese momento, cobra con una pasarela de pago simulada y lleva la orden por sus estados. El cliente consulta el historial de sus órdenes; el administrador las ve y avanza su despacho.

**Actores**:

- **Cliente**: usuario autenticado con rol CUSTOMER; compra su carrito y consulta y cancela sus propias órdenes.
- **Administrador**: usuario con rol ADMIN; consulta todas las órdenes y avanza su despacho.
- **Pasarela de pago simulada**: aprueba o rechaza cada cobro; reemplaza a una pasarela real que no existe todavía.
- **Sistema**: cancela las órdenes que no se pagan a tiempo.
- **Consumidor de la API**: el frontend React de la tienda.

## Clarifications

### Session 2026-11-10

- Q: ¿Cómo debe tratar el stock cuando el cliente crea la orden y cuando la paga? → A: Al crear la orden se descuenta el stock (esa es la reserva); pagar no lo toca; cancelar o expirar lo devuelve. No existe un contador de stock reservado aparte.
- Q: Si al crear la orden alguna línea del carrito ya no se puede comprar, ¿qué debe pasar? → A: Se rechaza toda la compra como conflicto de carrito no comprable, indicando cada producto afectado y su estado; el cliente corrige el carrito y reintenta.
- Q: ¿Se puede cancelar una orden ya pagada? → A: No en esta feature, ni el cliente ni el administrador: requeriría reembolsos, que quedan fuera de alcance. Solo se cancela una orden PENDIENTE_PAGO. (Respuesta recomendada aceptada por el usuario.)
- Q: ¿El cliente debe enviar el total que vio al crear la orden? → A: Sí; si difiere del total con precios vigentes, la creación se rechaza como conflicto de total cambiado. (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Cuánto tiempo tiene el cliente para pagar antes de que la orden expire? → A: 30 minutos. (Respuesta recomendada aceptada por el usuario.)

## User Scenarios & Testing *(mandatory)*

> **Tests**: cada escenario de aceptación de esta sección MUST tener un test automatizado. Es la petición explícita que la Constitución VI exige para generar tests más allá de los obligatorios.

### User Story 1 - Crear la orden desde el carrito (Priority: P1)

Como cliente, quiero convertir mi carrito en una orden, para asegurar las unidades y el precio antes de pagar.

**Why this priority**: Es el paso que transforma la intención de compra en una venta; sin orden no hay pago ni historial.

**Independent Test**: Con carritos en distintas situaciones (comprable, con líneas no comprables, vacío, con precio cambiado), crear la orden y comprobar la orden, el carrito y el stock.

**Acceptance Scenarios**:

```gherkin
Scenario: Crear una orden desde un carrito comprable
  Given un producto publicado P1 con precio 1050 y stock 5
  And un producto publicado P2 con precio 300 y stock 5
  And un carrito con 2 unidades de P1 y 3 unidades de P2
  When el cliente crea la orden con el total esperado 3000 y una dirección de envío válida
  Then se crea una orden en estado PENDIENTE_PAGO con total 3000
  And la orden contiene las líneas de P1 y P2 con título, precio unitario, cantidad y subtotal
  And el stock de P1 queda en 3 y el de P2 en 2
  And el carrito del cliente queda vacío
  And la orden indica la fecha límite de pago

Scenario: Los precios de la orden no cambian después de crearla
  Given una orden con 2 unidades de P creada cuando P costaba 1000
  When el administrador cambia el precio de P a 1200
  And el cliente consulta la orden
  Then el precio unitario de P en la orden es 1000 y su total no cambia

Scenario: Crear una orden con el carrito vacío
  Given un cliente con el carrito vacío
  When crea la orden
  Then la solicitud es rechazada como conflicto de carrito vacío
  And no se crea ninguna orden

Scenario Outline: Crear una orden con líneas no comprables
  Given un carrito con 1 unidad de un producto disponible Q y 2 unidades de P
  And <situación>
  When el cliente crea la orden
  Then la solicitud es rechazada como conflicto de carrito no comprable
  And la respuesta identifica a P con estado <estado>, sin revelar el stock
  And no se crea ninguna orden, el carrito no cambia y el stock de Q no cambia

  Examples:
    | situación                  | estado             |
    | P fue despublicado         | NO_DISPONIBLE      |
    | el stock de P quedó en 0   | AGOTADO            |
    | el stock de P quedó en 1   | STOCK_INSUFICIENTE |

Scenario: El total cambió desde que el cliente vio el carrito
  Given un carrito con 2 unidades de P con precio 1000
  And el administrador cambió el precio de P a 1200
  When el cliente crea la orden con el total esperado 2000
  Then la solicitud es rechazada como conflicto de total cambiado
  And no se crea ninguna orden y el carrito no cambia

Scenario: Dos clientes compran la última unidad a la vez
  Given un producto publicado P con stock 1
  And los clientes A y B tienen 1 unidad de P en su carrito
  When ambos crean su orden al mismo tiempo
  Then exactamente uno obtiene una orden en estado PENDIENTE_PAGO
  And el otro recibe un conflicto de carrito no comprable con P en estado AGOTADO
  And el stock de P queda en 0

Scenario Outline: Datos de la orden inválidos
  When el cliente crea la orden con <dato inválido>
  Then la solicitud es rechazada con un error de validación que indica el campo afectado

  Examples:
    | dato inválido                       |
    | sin total esperado                  |
    | un total esperado negativo          |
    | sin dirección de envío              |
    | una dirección sin destinatario      |
```

---

### User Story 2 - Pagar la orden con la pasarela simulada (Priority: P1)

Como cliente, quiero pagar mi orden pendiente, para que la compra quede confirmada.

**Why this priority**: Sin pago la orden nunca se confirma y el stock apartado nunca se vende.

**Independent Test**: Sobre órdenes pendientes, pagar con un medio aprobado, con el medio de prueba que se rechaza, después de la fecha límite y sobre órdenes ya pagadas o canceladas.

**Acceptance Scenarios**:

```gherkin
Scenario: Pago aprobado
  Given una orden en estado PENDIENTE_PAGO con total 3000
  When el cliente la paga con un medio de pago válido
  Then la orden pasa a estado PAGADA
  And la orden registra un pago aprobado por 3000 con su referencia de la pasarela
  And el stock no cambia

Scenario: Pago rechazado
  Given una orden en estado PENDIENTE_PAGO
  When el cliente la paga con el medio de prueba que la pasarela rechaza
  Then la solicitud es rechazada como conflicto de pago rechazado
  And la orden sigue en estado PENDIENTE_PAGO con su stock apartado
  And la orden registra el intento rechazado

Scenario: Reintentar después de un rechazo
  Given una orden en estado PENDIENTE_PAGO con un intento rechazado
  When el cliente la paga con un medio de pago válido antes de la fecha límite
  Then la orden pasa a estado PAGADA

Scenario Outline: Pagar una orden que ya no está pendiente
  Given una orden en estado <estado>
  When el cliente la paga
  Then la solicitud es rechazada como conflicto de estado de orden
  And la pasarela no recibe ningún cobro

  Examples:
    | estado    |
    | PAGADA    |
    | CANCELADA |
    | ENVIADA   |

Scenario: Pagar después de la fecha límite
  Given una orden en estado PENDIENTE_PAGO cuya fecha límite ya pasó
  When el cliente la paga
  Then la solicitud es rechazada como conflicto de estado de orden
  And la orden queda en estado CANCELADA con motivo EXPIRADA
  And su stock vuelve al inventario

Scenario: Dos pagos simultáneos de la misma orden
  Given una orden en estado PENDIENTE_PAGO
  When el cliente envía dos pagos válidos al mismo tiempo
  Then la orden queda PAGADA con un solo pago aprobado
  And la otra solicitud recibe un conflicto de estado de orden
```

---

### User Story 3 - Historial de órdenes del cliente (Priority: P1)

Como cliente, quiero ver mis órdenes y el detalle de cada una, para seguir mis compras.

**Why this priority**: Es la única forma que tiene el cliente de saber qué compró y en qué estado está.

**Independent Test**: Con varias órdenes de dos clientes en distintos estados, listar y consultar el detalle como cada cliente.

**Acceptance Scenarios**:

```gherkin
Scenario: Listar mis órdenes
  Given el cliente tiene 3 órdenes creadas en orden A, B y C
  When consulta sus órdenes con tamaño de página 2
  Then la primera página contiene C y B, en ese orden
  And cada orden incluye identificador, fecha de creación, estado, total y cantidad total de unidades

Scenario: Un cliente sin órdenes
  Given un cliente que nunca creó una orden
  When consulta sus órdenes
  Then recibe una página vacía

Scenario: Detalle de una orden
  Given una orden pagada del cliente
  When consulta su detalle
  Then ve sus líneas con identificador y título del producto, precio unitario, cantidad y subtotal
  And ve el total, la dirección de envío, el estado y la fecha límite de pago
  And ve el historial de estados con la fecha de cada cambio
  And ve los intentos de pago con su resultado y fecha, sin datos del medio de pago

Scenario: Filtrar mis órdenes por estado
  Given el cliente tiene una orden PAGADA y una CANCELADA
  When consulta sus órdenes con el filtro de estado PAGADA
  Then recibe solo la orden PAGADA
```

---

### User Story 4 - Cancelar una orden pendiente (Priority: P2)

Como cliente, quiero cancelar una orden que todavía no pagué, para liberar lo que ya no voy a comprar.

**Why this priority**: Sin cancelar, el stock queda apartado hasta la fecha límite; la expiración (US5) cubre el caso mínimo.

**Independent Test**: Cancelar órdenes en cada estado y comprobar estado y stock.

**Acceptance Scenarios**:

```gherkin
Scenario: Cancelar una orden pendiente
  Given una orden en estado PENDIENTE_PAGO con 2 unidades de P
  And el stock de P es 3
  When el cliente la cancela
  Then la orden pasa a estado CANCELADA con motivo CLIENTE
  And el stock de P queda en 5

Scenario Outline: Cancelar una orden que no está pendiente
  Given una orden en estado <estado>
  When el cliente la cancela
  Then la solicitud es rechazada como conflicto de estado de orden
  And el stock no cambia

  Examples:
    | estado    |
    | PAGADA    |
    | ENVIADA   |
    | CANCELADA |

Scenario: Cancelación y pago simultáneos
  Given una orden en estado PENDIENTE_PAGO
  When el cliente la cancela y la paga al mismo tiempo
  Then la orden termina PAGADA sin liberar stock, o CANCELADA sin ningún pago aprobado
  And la operación que llegó segunda recibe un conflicto de estado de orden
```

---

### User Story 5 - Expiración de órdenes impagas (Priority: P1)

Como tienda, quiero que las órdenes que no se pagan a tiempo se cancelen solas, para que el stock apartado vuelva a la venta.

**Why this priority**: Sin expiración, cualquier cliente podría apartar todo el stock creando órdenes y no pagándolas.

**Independent Test**: Crear órdenes, avanzar el tiempo más allá de la fecha límite y comprobar estado y stock.

**Acceptance Scenarios**:

```gherkin
Scenario: Una orden impaga expira
  Given una orden en estado PENDIENTE_PAGO con 2 unidades de P creada hace 31 minutos
  And el stock de P es 0
  When el sistema procesa las órdenes vencidas
  Then la orden queda en estado CANCELADA con motivo EXPIRADA
  And el stock de P queda en 2

Scenario: Una orden dentro de plazo no expira
  Given una orden en estado PENDIENTE_PAGO creada hace 29 minutos
  When el sistema procesa las órdenes vencidas
  Then la orden sigue en estado PENDIENTE_PAGO

Scenario: Una orden pagada no expira
  Given una orden en estado PAGADA creada hace 2 horas
  When el sistema procesa las órdenes vencidas
  Then la orden sigue en estado PAGADA
```

---

### User Story 6 - Gestión de órdenes por el administrador (Priority: P2)

Como administrador, quiero ver todas las órdenes y marcar su despacho, para operar los envíos.

**Why this priority**: Completa el ciclo de vida de la orden; la compra funciona sin ella, pero las órdenes pagadas quedarían detenidas en PAGADA.

**Independent Test**: Con órdenes de varios clientes, listarlas, filtrarlas y avanzar sus estados válidos e inválidos.

**Acceptance Scenarios**:

```gherkin
Scenario: Listar todas las órdenes
  Given los clientes A y B tienen órdenes
  When el administrador lista las órdenes
  Then recibe las órdenes de ambos, de la más reciente a la más antigua
  And cada orden incluye además el identificador y el correo del cliente

Scenario: Filtrar órdenes por estado
  Given hay órdenes PAGADA, ENVIADA y CANCELADA
  When el administrador lista las órdenes con el filtro de estado PAGADA
  Then recibe solo las órdenes PAGADA

Scenario Outline: Avanzar el despacho
  Given una orden en estado <desde>
  When el administrador cambia su estado a <hasta>
  Then la orden queda en estado <hasta>
  And el historial de estados registra el cambio con su fecha

  Examples:
    | desde   | hasta     |
    | PAGADA  | ENVIADA   |
    | ENVIADA | ENTREGADA |

Scenario Outline: Transición de estado inválida
  Given una orden en estado <desde>
  When el administrador cambia su estado a <hasta>
  Then la solicitud es rechazada como conflicto de estado de orden
  And la orden no cambia

  Examples:
    | desde          | hasta     |
    | PENDIENTE_PAGO | ENVIADA   |
    | PAGADA         | ENTREGADA |
    | ENTREGADA      | ENVIADA   |
    | CANCELADA      | ENVIADA   |

Scenario: Estado destino no permitido para el administrador
  Given una orden en estado PAGADA
  When el administrador cambia su estado a CANCELADA
  Then la solicitud es rechazada con un error de validación que indica el campo estado
```

---

### User Story 7 - Órdenes privadas y protegidas (Priority: P1)

Como cliente, quiero que nadie más vea ni toque mis órdenes.

**Why this priority**: Requisito transversal de seguridad (Constitución V, anti IDOR/BOLA).

**Independent Test**: Invocar cada operación sin token, con el rol equivocado y sobre órdenes de otro cliente.

**Acceptance Scenarios**:

```gherkin
Scenario Outline: Un cliente no accede a órdenes de otro
  Given el cliente A tiene una orden O
  When el cliente B intenta <operación> O
  Then la solicitud responde "no encontrado"
  And la orden O no cambia

  Examples:
    | operación         |
    | consultar         |
    | pagar             |
    | cancelar          |

Scenario: El listado de un cliente no incluye órdenes de otro
  Given los clientes A y B tienen órdenes
  When el cliente B consulta sus órdenes
  Then recibe solo las suyas

Scenario Outline: Invitado intenta operar órdenes
  Given un visitante sin token
  When intenta <operación>
  Then recibe 401

  Examples:
    | operación                           |
    | crear una orden                     |
    | listar sus órdenes                  |
    | pagar una orden                     |
    | listar las órdenes como administrador |

Scenario Outline: Rol equivocado
  Given un usuario autenticado con rol <rol>
  When intenta <operación> con un cuerpo <cuerpo>
  Then recibe 403

  Examples:
    | rol      | operación                          | cuerpo   |
    | ADMIN    | crear una orden                    | válido   |
    | ADMIN    | crear una orden                    | inválido |
    | ADMIN    | pagar una orden                    | válido   |
    | CUSTOMER | listar las órdenes como administrador | ninguno  |
    | CUSTOMER | cambiar el estado de una orden     | inválido |
```

### Edge Cases

- Doble envío de "crear orden" (doble clic): la primera consume el carrito; la segunda recibe conflicto de carrito vacío. Nunca se crean dos órdenes del mismo carrito.
- Creación de orden concurrente con un cambio del carrito (agregar, fijar o vaciar): la orden refleja el carrito antes o después del cambio, nunca una mezcla; el total esperado (FR-005) protege al cliente de pagar algo distinto a lo que vio.
- Creación de orden concurrente con un ajuste de stock del administrador: ambos se aplican sobre el stock vigente; si el ajuste del administrador usa una versión obsoleta, recibe el conflicto de versión de la feature 005. El stock nunca queda negativo.
- Producto despublicado o con precio cambiado después de crear la orden: la orden no cambia y puede pagarse; los precios y títulos quedaron congelados al crearla.
- Expiración concurrente con un pago: o el pago llega antes de la fecha límite y la orden queda PAGADA, o la orden expira y el pago recibe conflicto de estado. Nunca una orden cancelada tiene un pago aprobado.
- La pasarela simulada no responde o falla: el pago responde un error de servicio no disponible; la orden sigue PENDIENTE_PAGO y puede reintentarse hasta la fecha límite.
- Mientras una orden está PENDIENTE_PAGO, sus unidades no están disponibles para otros clientes: la disponibilidad pública y el carrito de otros clientes ven el stock ya descontado.
- El stock que se libera al cancelar o expirar vuelve al inventario aunque el producto ya no esté publicado.
- Identificador de orden con formato inválido: error de validación. Orden inexistente: "no encontrado".
- Cuerpo inválido sobre una orden inexistente: error de validación (el cuerpo se valida antes de buscar la orden, igual que en las features 004 a 006).
- Filtro de estado desconocido en los listados: error de validación.
- Los conflictos de stock no revelan cantidades; los de pago rechazado no revelan el motivo interno de la pasarela.
- Cuenta del cliente eliminada o deshabilitada: fuera de alcance (la feature 002 no lo permite hoy).

## Requirements *(mandatory)*

### Functional Requirements

**Crear la orden**

- **FR-001**: El cliente (rol CUSTOMER) MUST poder crear una orden a partir de su carrito, enviando el total esperado y una dirección de envío. La orden MUST contener todas las líneas del carrito.
- **FR-002**: Crear la orden MUST rechazarse sin crear nada ni cambiar el carrito ni el stock cuando el carrito está vacío (conflicto de carrito vacío) o cuando alguna línea no está DISPONIBLE según FR-009 de la feature 006 (conflicto de carrito no comprable). La respuesta del conflicto de carrito no comprable MUST identificar cada producto afectado con su estado (NO_DISPONIBLE, AGOTADO o STOCK_INSUFICIENTE) y MUST NOT revelar cantidades de stock.
- **FR-003**: Al crear la orden, MUST congelarse por cada línea el identificador del producto, su título, su precio unitario vigente, la cantidad y el subtotal; y en la orden, el total, la cantidad total de unidades y la dirección de envío. Cambios posteriores en el catálogo MUST NOT modificar la orden.
- **FR-004**: Al crear la orden, en la misma operación, MUST descontarse del stock la cantidad de cada línea (reserva) y MUST vaciarse el carrito. Si algún descuento dejaría un stock bajo cero, MUST NOT aplicarse ningún cambio y MUST responder conflicto de carrito no comprable (FR-002). Ante creaciones concurrentes que compiten por las mismas unidades, el stock MUST NOT quedar negativo ni venderse dos veces.
- **FR-005**: Si el total esperado enviado por el cliente difiere del total calculado con los precios vigentes, la creación MUST rechazarse sin cambios como conflicto de total cambiado.
- **FR-006**: La orden nueva MUST quedar en estado PENDIENTE_PAGO con una fecha límite de pago 30 minutos después de su creación.
- **FR-007**: La dirección de envío MUST incluir destinatario, calle y número, comuna, región y teléfono de contacto, y MAY incluir datos adicionales (departamento, referencias). Cada campo MUST tener una longitud máxima; los obligatorios MUST NOT estar vacíos.

**Pagar**

- **FR-008**: El cliente MUST poder pagar una orden propia en estado PENDIENTE_PAGO antes de su fecha límite, indicando un medio de pago. El cobro MUST hacerse por el total congelado de la orden a través de la pasarela de pago, que en esta feature es simulada.
- **FR-009**: La pasarela simulada MUST aprobar todo medio de pago salvo un medio de prueba documentado que siempre se rechaza. Un pago aprobado MUST pasar la orden a PAGADA; el stock MUST NOT cambiar (ya se descontó en FR-004). Un pago rechazado MUST responder conflicto de pago rechazado y MUST dejar la orden en PENDIENTE_PAGO, reintentable hasta la fecha límite.
- **FR-010**: Cada intento de pago MUST registrarse con su resultado (APROBADO o RECHAZADO), monto, fecha y referencia de la pasarela. Los datos del medio de pago MUST NOT almacenarse ni devolverse.
- **FR-011**: Pagar una orden que no está en PENDIENTE_PAGO MUST responder conflicto de estado de orden sin invocar a la pasarela. Una orden MUST tener como máximo un pago aprobado, también ante pagos concurrentes.
- **FR-012**: Si la pasarela falla o no responde, el pago MUST responder un error de servicio no disponible y la orden MUST quedar en PENDIENTE_PAGO.

**Cancelar y expirar**

- **FR-013**: El cliente MUST poder cancelar una orden propia en estado PENDIENTE_PAGO; la orden MUST pasar a CANCELADA con motivo CLIENTE. Cancelar en cualquier otro estado MUST responder conflicto de estado de orden.
- **FR-014**: El sistema MUST cancelar con motivo EXPIRADA toda orden en PENDIENTE_PAGO cuya fecha límite pasó, a más tardar 1 minuto después de esa fecha. Un pago o una cancelación que llega después de la fecha límite MUST tratar la orden como expirada (FR-011, FR-013) aunque el proceso periódico aún no la haya cancelado.
- **FR-015**: Al pasar a CANCELADA, por cualquier motivo, MUST devolverse al stock la cantidad de cada línea, en la misma operación. Una orden MUST liberar su stock como máximo una vez.

**Estados**

- **FR-016**: Los estados de una orden MUST ser PENDIENTE_PAGO, PAGADA, ENVIADA, ENTREGADA y CANCELADA. Las únicas transiciones válidas MUST ser: PENDIENTE_PAGO → PAGADA (pago aprobado), PENDIENTE_PAGO → CANCELADA (cliente o expiración), PAGADA → ENVIADA (administrador) y ENVIADA → ENTREGADA (administrador). ENTREGADA y CANCELADA son finales.
- **FR-017**: Cada cambio de estado MUST registrarse en el historial de estados de la orden con el estado nuevo, la fecha y, para CANCELADA, el motivo. Las transiciones MUST aplicarse de forma atómica sobre el estado vigente: ante operaciones concurrentes sobre la misma orden, exactamente una gana y las demás reciben conflicto de estado de orden.

**Consultar**

- **FR-018**: El cliente MUST poder listar sus órdenes, paginadas (tamaño por defecto 20, máximo 100) y ordenadas de la más reciente a la más antigua, con un filtro opcional por estado. Cada elemento MUST incluir identificador, fecha de creación, estado, total y cantidad total de unidades.
- **FR-019**: El cliente MUST poder consultar el detalle de una orden propia: líneas (FR-003), total, cantidad total, dirección de envío, estado, fecha límite de pago, historial de estados (FR-017) e intentos de pago (FR-010).

**Administración**

- **FR-020**: El administrador MUST poder listar todas las órdenes con la misma paginación, orden y filtro de FR-018, y consultar el detalle de cualquiera. Cada elemento y cada detalle MUST incluir además el identificador y el correo del cliente.
- **FR-021**: El administrador MUST poder cambiar el estado de una orden solo a ENVIADA o ENTREGADA, siguiendo FR-016. Cualquier otro estado destino MUST rechazarse con error de validación que indique el campo estado; una transición no permitida desde el estado vigente MUST responder conflicto de estado de orden.

**Inventario**

- **FR-022**: Cada descuento (FR-004) y cada devolución (FR-015) de stock MUST registrarse en el historial de movimientos de la feature 005, en la misma operación, con la cantidad, el stock resultante, la fecha, el identificador de la orden y un motivo nuevo: ORDEN (resta) o LIBERACION (suma). Estos movimientos no tienen administrador autor.
- **FR-023**: Cada descuento y cada devolución MUST cambiar la versión del stock (FR-007 de la feature 005), de modo que un ajuste del administrador basado en una versión anterior reciba conflicto de versión obsoleta. Las órdenes MUST NOT exigir una versión del stock.

**Transversales**

- **FR-024**: Crear, listar las propias, consultar, pagar y cancelar órdenes MUST requerir el rol CUSTOMER; listar todas, consultar cualquiera y cambiar su estado MUST requerir el rol ADMIN. Sin autenticación MUST responder 401 y con el rol equivocado 403, también cuando el cuerpo es inválido. La identidad del cliente MUST obtenerse siempre de la sesión.
- **FR-025**: Una orden de otro cliente MUST responder "no encontrado" al cliente que no es su dueño, sin distinguirla de una orden inexistente.
- **FR-026**: Todos los errores MUST responder en formato ProblemDetail: validación 400 (con el detalle de cada campo afectado), inexistente 404, conflictos 409 y pasarela no disponible 503. Los conflictos de carrito vacío, carrito no comprable, total cambiado, pago rechazado y estado de orden MUST tener tipos de problema distintos. Las respuestas MUST NOT revelar el stock, el motivo interno de un rechazo de la pasarela ni detalles internos.
- **FR-027**: Los contratos existentes de las features 003, 004 y 006 MUST NOT cambiar. El contrato del historial de movimientos de la feature 005 MUST cambiar solo de forma aditiva: los motivos nuevos de FR-022, un identificador de orden opcional, y el administrador autor ausente en los movimientos de órdenes.

### Key Entities *(include if feature involves data)*

- **Orden**: pertenece a un único cliente. Tiene estado, total, cantidad total de unidades, dirección de envío, fecha de creación, fecha límite de pago y fecha de última modificación. Sus valores se congelan al crearla.
- **Línea de orden**: copia congelada de una línea del carrito: identificador y título del producto, precio unitario, cantidad y subtotal.
- **Dirección de envío**: destinatario, calle y número, datos adicionales opcionales, comuna, región y teléfono. Se copia en la orden; no es una libreta de direcciones.
- **Cambio de estado**: estado nuevo, fecha y, si es una cancelación, motivo (CLIENTE o EXPIRADA). Inmutable.
- **Intento de pago**: resultado, monto, fecha y referencia de la pasarela. No guarda datos del medio de pago. Inmutable.
- **Movimiento de stock** (feature 005): se amplía con los motivos ORDEN y LIBERACION y una referencia opcional a la orden.
- **Carrito** (feature 006): se vacía al crear la orden.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un cliente con un carrito comprable crea la orden y la paga en 2 solicitudes, y ve la orden PAGADA en su historial.
- **SC-002**: Ninguna unidad se vende dos veces: en el 100 % de las compras concurrentes por las mismas unidades, el stock final nunca es negativo y la suma de unidades en órdenes no canceladas más el stock coincide con el stock previo.
- **SC-003**: El 100 % de las órdenes canceladas o expiradas devuelve exactamente su stock una sola vez, y el 100 % de las órdenes impagas pasa a CANCELADA a más tardar 1 minuto después de su fecha límite.
- **SC-004**: El total cobrado coincide al centavo con el total que el cliente vio al crear la orden en el 100 % de los pagos aprobados.
- **SC-005**: Ningún cliente puede leer, pagar ni cancelar órdenes de otro: el 100 % de los intentos fracasa como "no encontrado".
- **SC-006**: Todo cambio de stock causado por una orden aparece en el historial de movimientos del producto con la orden que lo causó.
- **SC-007**: Todos los tests de las features 001 a 006 siguen pasando sin cambiar sus aserciones. Excepciones: `FlywayMigrationIT` (feature 001), que fija la lista exacta de tablas y debe incluir las tablas nuevas, y los tests de la feature 005 que fijen el tipo o la lista cerrada de motivos de los movimientos (`StockLevelTests`).

## Assumptions

- La tienda opera en una sola moneda (CLP, sin decimales) y no aplica impuestos, costos de envío, descuentos ni cupones: el total de la orden es la suma de sus subtotales.
- "Reservar" significa descontar del stock al crear la orden; el pago confirma la venta sin volver a tocar el stock, y la cancelación o la expiración devuelven las unidades. No existe un contador de stock reservado aparte (confirmado).
- La fecha límite de pago es de 30 minutos, suficiente para pagar con una pasarela real y corta para no inmovilizar stock (confirmado).
- La pasarela es simulada y síncrona: aprueba o rechaza en la misma solicitud. El medio de prueba que se rechaza se documenta en el contrato de la API. Integrar una pasarela real queda fuera de alcance.
- La dirección de envío se escribe en cada compra; una libreta de direcciones guardada pertenece a la feature 009 y podrá prellenarla.
- Solo los clientes compran; los administradores operan la tienda (igual que en la feature 006).
- La orden se crea siempre con el carrito completo; el cliente que no quiere una línea la quita del carrito antes (feature 006).
- El total esperado protege al cliente de pagar un monto distinto del que vio; el frontend lo toma de la última consulta del carrito.

## Out of Scope

- Pasarela de pago real, reembolsos y devoluciones de productos.
- Cancelar una orden ya pagada (por el cliente o por el administrador; confirmado).
- Compra parcial del carrito o compra directa sin carrito.
- Compra como invitado.
- Libreta de direcciones (feature 009).
- Impuestos, costos de envío, descuentos, promociones y cupones (feature 015).
- Notificaciones por correo de la orden o del despacho.
- Seguimiento del envío con transportistas, facturación y boletas.
- Límite de órdenes pendientes por cliente (la expiración acota el stock apartado).
