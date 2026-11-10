# Feature Specification: Shopping Cart

**Feature Branch**: `006-shopping-cart`

**Created**: 2026-11-10

**Status**: Draft

**Input**: User description: "puedes agregar la funcionalidad de Shopping Cart"

## Contexto

La plataforma base (feature 001), la identidad con roles CUSTOMER y ADMIN (feature 002), el catálogo público (feature 003), su administración (feature 004) y el inventario con disponibilidad pública (feature 005) ya existen. Hoy un cliente puede ver qué productos hay y si están disponibles, pero no puede reunir los que quiere comprar.

El carrito es el paso previo a la compra (feature 007, checkout y órdenes): el cliente junta productos y cantidades, ve cuánto pagaría y corrige su selección. El carrito debe ser persistente (feature 002: "carrito persistente"), es decir, debe seguir ahí al volver a iniciar sesión o al cambiar de dispositivo, y debe advertir con honestidad cuándo algo ya no se puede comprar.

**Actores**:

- **Cliente**: usuario autenticado con rol CUSTOMER; gestiona su propio carrito.
- **Invitado y Administrador**: no tienen carrito (ver Assumptions).
- **Consumidor de la API**: el frontend React de la tienda.

## Clarifications

### Session 2026-11-10

- Q: ¿El carrito solo valida contra el stock actual sin apartarlo, o reserva unidades mientras están en el carrito? → A: Solo valida, sin reservar; el stock no cambia. Si dos clientes tienen la última unidad en su carrito, la compra (feature 007) decide quién la obtiene.
- Q: ¿Cuál es el máximo de unidades de un mismo producto por línea? → A: 10.
- Q: Cuando el mismo cliente modifica su carrito desde dos dispositivos a la vez, ¿cada cambio exige la versión del carrito leída o basta con operaciones atómicas en el servidor? → A: Sin versión: cada operación es atómica; agregar suma sobre la cantidad actual y fijar o quitar aplican el último cambio que llega.
- Q: Cuando un producto del carrito fue despublicado (línea NO_DISPONIBLE), ¿qué datos del producto muestra esa línea? → A: Identificador, título, portada, cantidad y estado; sin precio ni subtotal.
- Q: Si una línea está AGOTADO y el cliente fija una cantidad mayor que la actual, ¿qué conflicto se responde? → A: Conflicto de producto agotado (el mismo que al agregar un producto con stock 0). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Las líneas no comprables cuentan para el máximo de 50 líneas distintas? → A: Sí; toda línea cuenta hasta que el cliente la quite. (Respuesta recomendada aceptada por el usuario.)

## User Scenarios & Testing *(mandatory)*

> **Tests**: cada escenario de aceptación de esta sección MUST tener un test automatizado. Es la petición explícita que la Constitución VI exige para generar tests más allá de los obligatorios.

### User Story 1 - Agregar un producto al carrito (Priority: P1)

Como cliente, quiero agregar un producto con una cantidad a mi carrito, para comprarlo después.

**Why this priority**: Sin agregar productos no existe carrito; es la base de toda la feature y de la compra.

**Independent Test**: Como cliente, agregar productos publicados con stock, productos agotados, no publicados e inexistentes, y comprobar el contenido del carrito.

**Acceptance Scenarios**:

```gherkin
Scenario: Agregar un producto disponible a un carrito vacío
  Given un cliente sin productos en su carrito
  And un producto publicado P con stock 5
  When el cliente agrega 2 unidades de P
  Then su carrito contiene una línea de P con cantidad 2
  And la respuesta incluye el carrito completo con su total

Scenario: Agregar un producto que ya está en el carrito suma la cantidad
  Given un carrito con una línea de P con cantidad 2
  And P está publicado con stock 5
  When el cliente agrega 1 unidad de P
  Then el carrito sigue teniendo una sola línea de P, ahora con cantidad 3

Scenario: Agregar un producto agotado
  Given un producto publicado P con stock 0
  When el cliente agrega 1 unidad de P
  Then la solicitud es rechazada como conflicto de producto agotado
  And el carrito no cambia

Scenario: Agregar más unidades de las disponibles
  Given un producto publicado P con stock 3
  And un carrito con una línea de P con cantidad 2
  When el cliente agrega 2 unidades de P
  Then la solicitud es rechazada como conflicto de stock insuficiente
  And la línea de P sigue con cantidad 2

Scenario Outline: Agregar un producto que no se puede vender
  When el cliente agrega 1 unidad de <producto>
  Then la solicitud responde "no encontrado"
  And el carrito no cambia

  Examples:
    | producto                         |
    | un producto en BORRADOR          |
    | un producto DESPUBLICADO         |
    | un identificador inexistente     |

Scenario Outline: Cantidad inválida
  When el cliente agrega <cantidad> unidades de un producto publicado con stock
  Then la solicitud es rechazada con un error de validación que indica el campo cantidad

  Examples:
    | cantidad                                   |
    | 0                                          |
    | -1                                         |
    | 11                                         |
```

---

### User Story 2 - Ver el carrito (Priority: P1)

Como cliente, quiero ver mi carrito con precios, subtotales y total, para saber cuánto pagaría y si todo se puede comprar.

**Why this priority**: Es lo que el cliente consulta antes de decidir la compra; sin verlo no puede corregir su selección.

**Independent Test**: Armar un carrito con productos en distintas situaciones (disponibles, agotados, despublicados, con precio cambiado) y consultarlo.

**Acceptance Scenarios**:

```gherkin
Scenario: Un cliente sin carrito ve un carrito vacío
  Given un cliente que nunca agregó productos
  When consulta su carrito
  Then recibe un carrito sin líneas, con total 0 y cantidad total de unidades 0

Scenario: Contenido de un carrito
  Given un producto publicado P1 con precio 1050 y stock 5
  And un producto publicado P2 con precio 300 y stock 5
  And un carrito con 2 unidades de P1 y 3 unidades de P2
  When el cliente consulta su carrito
  Then cada línea incluye el identificador, título, portada, precio unitario, cantidad, subtotal y estado de la línea
  And el subtotal de P1 es 2100 y el de P2 es 900
  And el total es 3000 y la cantidad total de unidades es 5

Scenario: Las líneas aparecen en el orden en que se agregaron
  Given el cliente agregó P2, luego P1 y luego otra unidad de P2
  When consulta su carrito
  Then las líneas aparecen en el orden P2, P1

Scenario: El carrito muestra el precio vigente del producto
  Given un carrito con 2 unidades de P, agregado cuando P costaba 1000
  And el administrador cambió el precio de P a 1200
  When el cliente consulta su carrito
  Then el precio unitario de P es 1200 y su subtotal es 2400

Scenario Outline: Líneas que no se pueden comprar
  Given un carrito con 2 unidades de P y 1 unidad de un producto disponible Q con precio 500
  And <situación>
  When el cliente consulta su carrito
  Then la línea de P conserva su cantidad y tiene estado <estado>
  And la línea de P no suma al total
  And el total es 500

  Examples:
    | situación                       | estado              |
    | P fue despublicado              | NO_DISPONIBLE       |
    | el stock de P quedó en 0        | AGOTADO             |
    | el stock de P quedó en 1        | STOCK_INSUFICIENTE  |

Scenario: Datos de una línea no disponible
  Given un carrito con 2 unidades de P
  And P fue despublicado
  When el cliente consulta su carrito
  Then la línea de P incluye identificador, título, portada, cantidad 2 y estado NO_DISPONIBLE
  And no incluye precio unitario ni subtotal

Scenario: Una línea vuelve a ser comprable
  Given un carrito con una línea de P en estado AGOTADO
  When el administrador repone stock de P
  And el cliente consulta su carrito
  Then la línea de P tiene estado DISPONIBLE y suma al total
```

---

### User Story 3 - Modificar y vaciar el carrito (Priority: P1)

Como cliente, quiero cambiar la cantidad de un producto, quitarlo o vaciar el carrito, para ajustar lo que voy a comprar.

**Why this priority**: Sin corregir el carrito, las líneas no comprables (US2) quedarían atrapadas y el cliente no podría ajustar su compra.

**Independent Test**: Sobre un carrito con varias líneas, fijar cantidades válidas e inválidas, quitar líneas y vaciarlo.

**Acceptance Scenarios**:

```gherkin
Scenario: Fijar la cantidad de una línea
  Given un carrito con 2 unidades de P
  And P está publicado con stock 5
  When el cliente fija la cantidad de P en 4
  Then la línea de P tiene cantidad 4

Scenario: Fijar una cantidad mayor que el stock disponible
  Given un carrito con 2 unidades de P
  And P está publicado con stock 3
  When el cliente fija la cantidad de P en 5
  Then la solicitud es rechazada como conflicto de stock insuficiente
  And la línea de P sigue con cantidad 2

Scenario: Reducir la cantidad de una línea con stock insuficiente
  Given un carrito con 4 unidades de P en estado STOCK_INSUFICIENTE
  And P está publicado con stock 2
  When el cliente fija la cantidad de P en 2
  Then la línea de P tiene cantidad 2 y estado DISPONIBLE

Scenario: Aumentar la cantidad de una línea agotada
  Given un carrito con 1 unidad de P en estado AGOTADO
  When el cliente fija la cantidad de P en 2
  Then la solicitud es rechazada como conflicto de producto agotado
  And la línea de P sigue con cantidad 1

Scenario: Fijar la cantidad de un producto que no está en el carrito
  Given un carrito sin el producto P
  When el cliente fija la cantidad de P en 1
  Then la solicitud responde "no encontrado"

Scenario: Quitar una línea
  Given un carrito con líneas de P y Q
  When el cliente quita P
  Then el carrito contiene solo la línea de Q

Scenario: Quitar una línea no comprable
  Given un carrito con una línea de P en estado NO_DISPONIBLE
  When el cliente quita P
  Then el carrito ya no contiene P

Scenario: Quitar un producto que no está en el carrito
  Given un carrito sin el producto P
  When el cliente quita P
  Then la solicitud responde "no encontrado"

Scenario: Vaciar el carrito
  Given un carrito con líneas de P y Q
  When el cliente vacía su carrito
  Then el carrito no tiene líneas y su total es 0

Scenario: Vaciar un carrito vacío
  Given un carrito sin líneas
  When el cliente vacía su carrito
  Then la solicitud se acepta y el carrito sigue vacío
```

---

### User Story 4 - Carrito persistente y privado (Priority: P1)

Como cliente, quiero que mi carrito se conserve entre sesiones y que nadie más pueda verlo ni cambiarlo.

**Why this priority**: Es un requisito transversal de seguridad (Constitución V, anti IDOR/BOLA) y la promesa de "carrito persistente" de la feature 002.

**Independent Test**: Armar un carrito, cerrar sesión, volver a iniciarla y consultarlo; invocar las operaciones sin token, como administrador y como otro cliente.

**Acceptance Scenarios**:

```gherkin
Scenario: El carrito sobrevive al cierre de sesión
  Given un cliente con 2 unidades de P en su carrito
  When cierra sesión y vuelve a iniciarla
  And consulta su carrito
  Then el carrito contiene 2 unidades de P

Scenario: Cada cliente ve solo su carrito
  Given el cliente A tiene P en su carrito
  And el cliente B tiene Q en su carrito
  When el cliente B consulta su carrito
  Then recibe solo la línea de Q

Scenario: Un cliente no puede modificar el carrito de otro
  Given el cliente A tiene P en su carrito
  When el cliente B quita P de su propio carrito
  Then la solicitud responde "no encontrado"
  And el carrito de A sigue conteniendo P

Scenario Outline: Invitado intenta usar el carrito
  Given un visitante sin token
  When intenta <operación>
  Then recibe 401

  Examples:
    | operación                    |
    | consultar el carrito         |
    | agregar un producto          |
    | fijar la cantidad de una línea |
    | quitar una línea             |
    | vaciar el carrito            |

Scenario Outline: Administrador intenta usar el carrito
  Given un usuario autenticado con rol ADMIN
  When intenta <operación> con un cuerpo <cuerpo>
  Then recibe 403

  Examples:
    | operación            | cuerpo   |
    | consultar el carrito | ninguno  |
    | agregar un producto  | válido   |
    | agregar un producto  | inválido |
```

### Edge Cases

- Dos agregados simultáneos del mismo producto por el mismo cliente: las cantidades se suman (o uno se rechaza por stock insuficiente o por superar el máximo); nunca se pierde un agregado en silencio ni se crean dos líneas del mismo producto.
- Dos cambios simultáneos de cantidad sobre la misma línea (p. ej., desde dos dispositivos): queda el último que llega; ninguno responde conflicto de versión.
- Agregado simultáneo con el vaciado del carrito: o el producto se agrega después del vaciado y queda en el carrito, o se agrega antes y el vaciado lo quita; nunca un error interno.
- Varios clientes con las mismas unidades en su carrito: todos los agregados se aceptan mientras cada línea no supere el stock actual; el carrito no reserva (FR-006).
- Un agregado que haría que la línea supere 10 unidades (p. ej., 8 en el carrito + 3): error de validación que indica el campo cantidad, aunque haya stock suficiente.
- Un agregado que haría que el carrito supere el máximo de líneas distintas: conflicto de carrito lleno; agregar más unidades de un producto que ya está en el carrito no cuenta como línea nueva. Las líneas AGOTADO, STOCK_INSUFICIENTE y NO_DISPONIBLE también cuentan; para liberar espacio el cliente debe quitarlas.
- Agregar o fijar la cantidad de un producto cuya línea está en estado NO_DISPONIBLE: "no encontrado" (el producto ya no se vende); la línea solo puede quitarse.
- Producto en el carrito que pasa a BORRADOR o se elimina: no puede ocurrir, porque solo se agregan productos publicados y la feature 004 solo elimina borradores; si pasara a BORRADOR, la línea se muestra como NO_DISPONIBLE; si se eliminara, la línea desaparece con él.
- Producto despublicado y luego republicado: la línea vuelve a su estado según el stock actual, con la cantidad que tenía.
- Disponibilidad y precio: se evalúan en cada consulta del carrito, nunca se congelan.
- Identificador de producto con formato inválido: error de validación.
- Cuerpo inválido sobre un producto inexistente: error de validación (el cuerpo se valida antes de buscar el producto, igual que en las features 004 y 005).
- Las respuestas de "stock insuficiente" y "agotado" no revelan la cantidad de stock disponible.
- Total del carrito con muchas líneas: se calcula sin pérdida de precisión decimal.
- Cuenta de cliente eliminada o deshabilitada: fuera de alcance (la feature 002 no lo permite hoy).

## Requirements *(mandatory)*

### Functional Requirements

**Carrito**

- **FR-001**: Cada cliente (rol CUSTOMER) MUST tener como máximo un carrito, asociado a su cuenta e identificado desde su sesión. Un cliente sin carrito MUST verlo como un carrito vacío; el carrito se crea con el primer producto agregado.
- **FR-002**: El carrito MUST conservarse entre sesiones y dispositivos hasta que el cliente lo modifique o lo vacíe, o hasta que una compra lo consuma (feature 007).
- **FR-003**: Un carrito MUST contener líneas, cada una con un producto distinto y una cantidad entera entre 1 y el máximo por línea (FR-007). No MUST existir dos líneas del mismo producto.

**Agregar**

- **FR-004**: El cliente MUST poder agregar un producto indicando su identificador y una cantidad. Si el producto ya está en el carrito, la cantidad MUST sumarse a la de su línea; si no, MUST crearse una línea nueva al final.
- **FR-005**: Solo MUST poder agregarse productos PUBLICADOS. Agregar un producto inexistente, en BORRADOR o DESPUBLICADO MUST responder "no encontrado", sin distinguir entre esos casos.
- **FR-006**: Agregar MUST rechazarse sin cambiar el carrito cuando el producto está agotado (conflicto de producto agotado) o cuando la cantidad resultante de la línea supera el stock actual del producto (conflicto de stock insuficiente). El carrito solo valida contra el stock actual: MUST NOT reservar, apartar ni descontar unidades. Varios clientes MAY tener en su carrito las mismas unidades disponibles.
- **FR-007**: La cantidad resultante de una línea MUST ser como máximo 10; superarla MUST rechazarse con error de validación que indique el campo cantidad. Un carrito MUST tener como máximo 50 líneas distintas, contando las líneas en cualquier estado; superarlo MUST rechazarse como conflicto de carrito lleno.

**Consultar**

- **FR-008**: El cliente MUST poder consultar su carrito. Cada línea MUST incluir identificador, título y portada del producto, precio unitario vigente, cantidad, subtotal (precio unitario × cantidad) y estado. El carrito MUST incluir el total y la cantidad total de unidades. Las líneas MUST aparecer en el orden en que se agregó cada producto por primera vez.
- **FR-009**: El estado de cada línea MUST evaluarse al consultar: DISPONIBLE (publicado y stock ≥ cantidad), STOCK_INSUFICIENTE (publicado y 0 < stock < cantidad), AGOTADO (publicado y stock 0) o NO_DISPONIBLE (no publicado o inexistente). La respuesta MUST NOT revelar la cantidad de stock.
- **FR-010**: El precio unitario MUST ser el precio vigente del producto al consultar, nunca el del momento en que se agregó. El total y la cantidad total MUST sumar solo las líneas en estado DISPONIBLE. Una línea NO_DISPONIBLE MUST mostrar solo identificador, título, portada, cantidad y estado, y MUST NOT incluir precio ni subtotal.
- **FR-011**: Las líneas no comprables MUST conservarse con su cantidad hasta que el cliente las corrija o las quite; el sistema MUST NOT quitarlas ni reducirlas por su cuenta.

**Modificar**

- **FR-012**: El cliente MUST poder fijar la cantidad de una línea existente con un valor absoluto entre 1 y el máximo por línea. Fijar una cantidad mayor que la actual sobre un producto con stock 0 MUST rechazarse como conflicto de producto agotado; fijar una cantidad mayor que el stock actual MUST rechazarse como conflicto de stock insuficiente, salvo que la nueva cantidad sea menor que la actual (reducir siempre se acepta si el producto está publicado). Fijar la cantidad de un producto que no está en el carrito o cuya línea está NO_DISPONIBLE MUST responder "no encontrado".
- **FR-013**: El cliente MUST poder quitar una línea, cualquiera sea su estado. Quitar un producto que no está en el carrito MUST responder "no encontrado".
- **FR-014**: El cliente MUST poder vaciar su carrito; vaciar un carrito vacío MUST aceptarse.
- **FR-015**: Toda operación que modifique el carrito MUST responder con el carrito completo resultante (mismos datos que FR-008). Las operaciones MUST NOT exigir una versión del carrito: cada una MUST aplicarse de forma atómica sobre el estado actual. Ante operaciones concurrentes de un mismo cliente, los agregados MUST sumarse sobre la cantidad vigente (ninguno se pierde ni crea líneas duplicadas) y fijar o quitar MUST aplicar el último cambio recibido. Los límites (FR-006, FR-007) MUST evaluarse sobre el estado vigente al aplicar cada operación.

**Transversales**

- **FR-016**: Toda operación del carrito MUST requerir el rol CUSTOMER. Sin autenticación MUST responder 401 y con rol ADMIN MUST responder 403, también cuando el cuerpo es inválido (la autorización se evalúa antes que la validación). El carrito MUST identificarse siempre desde la sesión; ninguna operación MUST aceptar un identificador de carrito o de usuario enviado por el cliente.
- **FR-017**: Todos los errores MUST responder en formato ProblemDetail: validación 400 (con el detalle de cada campo afectado), inexistente 404 y conflictos 409. Los conflictos de producto agotado, stock insuficiente y carrito lleno MUST tener tipos de problema distintos. Las respuestas MUST NOT revelar el stock actual ni detalles internos.
- **FR-018**: Los contratos existentes de las features 003, 004 y 005 MUST NOT cambiar. El carrito MUST NOT modificar el stock, su versión ni su historial de movimientos (FR-006).

### Key Entities *(include if feature involves data)*

- **Carrito**: pertenece a un único cliente. Tiene líneas y fechas de creación y última modificación. El total, la cantidad total y el estado de las líneas se derivan al consultar; no se almacenan.
- **Línea de carrito**: un producto y una cantidad (entero entre 1 y el máximo por línea). Guarda el momento y el orden en que se agregó por primera vez, para ordenar. No guarda precio ni título: se leen del catálogo al consultar.
- **Producto**: ítem del catálogo (features 003 y 004). Esta feature usa su identificador, título, portada, precio y estado, sin cambiarlos.
- **Disponibilidad / stock**: del inventario (feature 005). El carrito lo consulta para validar y para calcular el estado de cada línea.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un cliente agrega un producto, cierra sesión, vuelve a iniciarla desde otro dispositivo y encuentra su carrito igual.
- **SC-002**: El total del carrito coincide al centavo con la suma de precio vigente × cantidad de sus líneas comprables, en el 100 % de las consultas.
- **SC-003**: Ningún cliente puede leer ni modificar el carrito de otro: el 100 % de los intentos fracasa.
- **SC-004**: El 100 % de las operaciones del carrito rechaza a invitados (401) y administradores (403).
- **SC-005**: Ningún agregado deja una línea con más unidades que el stock del producto en ese momento.
- **SC-006**: El cliente ve en una sola consulta qué líneas no puede comprar y por qué, sin que el carrito revele cantidades de stock.
- **SC-007**: Todos los tests de las features 001 a 005 siguen pasando sin cambiar sus aserciones. Única excepción: `FlywayMigrationIT` (feature 001), que fija la lista exacta de tablas del esquema y debe incluir las tablas nuevas del carrito (igual que en la feature 005).

## Assumptions

- Solo el rol CUSTOMER tiene carrito; los administradores operan la tienda, no compran con su cuenta de administrador. Un invitado no tiene carrito: el acceso anónimo está limitado por la Constitución V a la lectura de catálogo y a la autenticación, y un carrito de invitado requeriría una enmienda.
- El frontend guarda, si lo desea, una selección local antes del inicio de sesión; fusionar esa selección con el carrito del servidor es responsabilidad del frontend, usando las operaciones de agregar.
- La tienda opera en una sola moneda (la del precio del catálogo: pesos chilenos, CLP, sin decimales); el carrito no convierte monedas.
- El carrito no aplica impuestos, envíos, descuentos ni cupones; el total es la suma de subtotales.
- El máximo de 50 líneas distintas por carrito evita abusos y carritos que no se pueden mostrar; no se pagina el carrito.
- El precio y la disponibilidad se leen del catálogo y del inventario en cada consulta (FR-010), por lo que el total puede cambiar entre dos consultas sin que el cliente haga nada.
- El carrito no caduca por inactividad.

## Out of Scope

- Checkout, órdenes, pagos y descuento de stock al comprar (feature 007).
- Reservar o apartar stock mientras un producto está en el carrito (confirmado).
- Carrito de invitado y fusión de carritos en el servidor.
- Lista de deseos o "guardar para después".
- Impuestos, costos de envío, descuentos y cupones.
- Expiración automática de carritos inactivos.
- Vista administrativa de los carritos de los clientes.
- Avisos al cliente cuando cambia el precio o la disponibilidad de algo en su carrito (feature 014 cubre el aviso de vuelta de stock).
