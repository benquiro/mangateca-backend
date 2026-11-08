# Feature Specification: Inventory

**Feature Branch**: `005-inventory`

**Created**: 2026-11-07

**Status**: Draft

**Input**: User description: "005 - Inventory: registrar cuántas unidades hay de cada producto, permitir al administrador ajustarlas con trazabilidad (motivo, nota, autor y fecha), detectar el stock bajo y mostrar al público si un producto está disponible o agotado, sin revelar cantidades."

## Contexto

La plataforma base (feature 001), la identidad con roles CUSTOMER y ADMIN (feature 002), el catálogo público (feature 003) y su administración con borradores, publicación y eliminación de borradores (feature 004) ya existen. Hoy no existe el concepto de stock: un producto publicado parece siempre vendible.

Sin stock, la tienda vendería productos que no tiene. El administrador necesita reponer y corregir existencias sabiendo quién cambió qué y por qué, y detectar a tiempo los productos por agotarse. El cliente necesita saber si puede comprar antes de llegar al carrito.

**Actores**:

- **Administrador**: consulta y ajusta el stock, revisa el historial de movimientos y el stock bajo.
- **Invitado, Cliente y Administrador**: consultan si un producto publicado está disponible o agotado, sin ver cantidades.
- **Consumidor de la API**: el frontend React (catálogo público y panel de administración).

## Clarifications

### Session 2026-11-07

- Q: ¿La versión del stock es independiente de la versión del producto (feature 004) o comparten una sola? → A: Independientes: ajustar el stock no cambia la versión del producto, editar o cambiar de estado el producto no cambia la del stock, y eliminar un borrador exige solo la versión del producto.
- Q: ¿Qué datos del administrador guarda cada movimiento? → A: Identificador y correo, copiados al momento del ajuste; no se actualizan si el correo cambia después.
- Q: Si un ajuste trae una versión obsoleta y además dejaría el stock bajo cero, ¿qué conflicto se responde? → A: El de versión obsoleta; la versión se comprueba antes que el stock suficiente.
- Q: ¿Hay un límite de unidades por ajuste? → A: Sí; el valor absoluto de la cantidad MUST ser como máximo 100 000, o es un error de validación.
- Q: En la disponibilidad pública, ¿el máximo de 100 identificadores se cuenta antes o después de quitar repetidos? → A: Antes: sobre la lista tal como se envía.

## User Scenarios & Testing *(mandatory)*

> **Tests**: cada escenario de aceptación de esta sección MUST tener un test automatizado. Es la petición explícita que la Constitución VI exige para generar tests más allá de los obligatorios.

### User Story 1 - Consultar el stock de un producto (Priority: P1)

Como administrador, quiero ver cuántas unidades hay de un producto, para saber si puedo venderlo.

**Why this priority**: Es la base de toda la feature: sin un stock por producto no hay ajustes, historial, stock bajo ni disponibilidad.

**Independent Test**: Crear un producto como administrador y consultar su stock; consultar el stock de un identificador inexistente.

**Acceptance Scenarios**:

```gherkin
Scenario: Un producto recién creado tiene stock 0 y stock bajo
  Given el umbral de stock bajo es 5
  When el administrador crea un producto
  And consulta el stock de ese producto
  Then la cantidad es 0
  And el producto figura con stock bajo
  And la respuesta incluye la versión del stock y su fecha de última modificación

Scenario: Consultar el stock de un producto inexistente
  When el administrador consulta el stock de un producto que no existe
  Then la solicitud responde "no encontrado"
```

---

### User Story 2 - Ajustar el stock (Priority: P1)

Como administrador, quiero sumar o restar unidades indicando el motivo, para reflejar reposiciones, correcciones y pérdidas.

**Why this priority**: Sin ajustes, todo producto queda en stock 0 y agotado para siempre.

**Independent Test**: Aplicar ajustes válidos e inválidos sobre un producto y comprobar la cantidad resultante, la versión y que los rechazos no cambian nada.

**Acceptance Scenarios**:

```gherkin
Scenario: Reponer unidades a un producto sin stock
  Given un producto con stock 0 y umbral de stock bajo 5
  When el administrador registra una REPOSICION de 10 unidades con la versión vigente
  Then el stock queda en 10
  And el producto ya no figura con stock bajo
  And la respuesta incluye una versión distinta de la anterior
  And el historial registra el movimiento con el administrador y el motivo REPOSICION

Scenario: Pérdida mayor que el stock disponible
  Given un producto con stock 2
  When el administrador registra una PERDIDA de 3 unidades con la versión vigente
  Then la solicitud es rechazada como conflicto de stock insuficiente
  And el stock sigue en 2
  And no se registra ningún movimiento

Scenario Outline: Signo incompatible con el motivo
  Given un producto con stock 10
  When el administrador registra un ajuste <motivo> de <cantidad> unidades con la versión vigente
  Then la solicitud es rechazada con un error de validación que indica el campo cantidad
  And el stock sigue en 10

  Examples:
    | motivo     | cantidad |
    | REPOSICION | -3       |
    | PERDIDA    | 3        |

Scenario: Ajuste con cantidad cero
  When el administrador registra un ajuste CORRECCION de 0 unidades
  Then la solicitud es rechazada con un error de validación que indica el campo cantidad

Scenario Outline: Corrección en ambos sentidos
  Given un producto con stock 10
  When el administrador registra una CORRECCION de <cantidad> unidades con la versión vigente
  Then el stock queda en <resultado>

  Examples:
    | cantidad | resultado |
    | 4        | 14        |
    | -4       | 6         |

Scenario: Ajuste concurrente con versión obsoleta
  Given dos administradores leen el stock de un producto en la versión 3
  When el primero registra un ajuste con la versión 3
  And el segundo registra un ajuste con la versión 3
  Then el ajuste del segundo es rechazado como conflicto de versión obsoleta
  And el stock conserva el ajuste del primero
  And el historial contiene solo el movimiento del primero

Scenario: Versión obsoleta y stock insuficiente a la vez
  Given un producto con stock 2 cuya versión cambió después de que el administrador lo leyó
  When el administrador registra una PERDIDA de 3 unidades con la versión que leyó
  Then la solicitud es rechazada como conflicto de versión obsoleta
  And el stock no cambia

Scenario: Ajustar el stock de un borrador
  Given un producto en BORRADOR
  When el administrador registra una REPOSICION de 5 unidades con la versión vigente
  Then el ajuste se acepta y el stock queda en 5

Scenario: Ajustar el stock de un producto inexistente
  When el administrador registra un ajuste válido sobre un producto que no existe
  Then la solicitud responde "no encontrado"
```

---

### User Story 3 - Historial de movimientos (Priority: P2)

Como administrador, quiero ver el historial de ajustes de un producto, para saber quién cambió el stock, cuándo y por qué.

**Why this priority**: Da trazabilidad a los ajustes; la tienda puede operar sin consultarlo, pero los movimientos MUST registrarse desde el primer ajuste (US2).

**Independent Test**: Registrar varios ajustes sobre un producto, consultar su historial paginado y eliminar un borrador con historial.

**Acceptance Scenarios**:

```gherkin
Scenario: Historial del más reciente al más antiguo, paginado
  Given un producto con 3 ajustes registrados en orden A, B y C
  When el administrador consulta su historial con tamaño de página 2
  Then la primera página contiene C y B, en ese orden
  And la segunda página contiene A
  And la respuesta incluye los metadatos de paginación

Scenario: Contenido de un movimiento
  Given el administrador registró una PERDIDA de 2 unidades con la nota "Caja dañada" sobre un stock de 7
  When consulta el historial del producto
  Then el movimiento indica cantidad -2, stock resultante 5, motivo PERDIDA, nota "Caja dañada"
  And indica el administrador que lo hizo y la fecha

Scenario: Eliminar un borrador con stock e historial
  Given un producto en BORRADOR con stock 5 y dos movimientos
  When el administrador elimina el borrador con la versión vigente del producto
  Then consultar el stock del producto responde "no encontrado"
  And consultar su historial responde "no encontrado"
  And el producto no aparece en el listado de stocks
```

---

### User Story 4 - Stock bajo (Priority: P2)

Como administrador, quiero ver qué productos están por agotarse, para reponerlos a tiempo.

**Why this priority**: Permite anticiparse a los quiebres de stock; no bloquea la venta.

**Independent Test**: Con productos en distintos estados y cantidades, consultar el listado de stocks con y sin filtros.

**Acceptance Scenarios**:

```gherkin
Scenario: Filtro de stock bajo incluye el umbral
  Given el umbral de stock bajo es 5
  And productos con stock 0, 5 y 6
  When el administrador lista los stocks filtrando por stock bajo
  Then el listado incluye los productos con 0 y 5 unidades
  And excluye el producto con 6 unidades

Scenario: Listado ordenado por cantidad ascendente
  Given productos con stock 8, 0 y 3
  When el administrador lista los stocks sin filtros
  Then los productos aparecen en el orden 0, 3 y 8
  And cada elemento incluye el título y el estado del producto, la cantidad y si tiene stock bajo
  And la respuesta incluye los metadatos de paginación

Scenario: Filtrar por estado de publicación
  Given productos en BORRADOR, PUBLICADO y DESPUBLICADO
  When el administrador lista los stocks filtrando por estado PUBLICADO
  Then solo recibe los stocks de productos PUBLICADOS

Scenario: Combinar filtros
  Given el umbral de stock bajo es 5
  And un borrador con stock 2 y un producto publicado con stock 2
  When el administrador lista los stocks filtrando por stock bajo y estado BORRADOR
  Then solo recibe el borrador
```

---

### User Story 5 - Disponibilidad pública (Priority: P1)

Como visitante, quiero saber si un producto está disponible o agotado, para no intentar comprar algo que no hay.

**Why this priority**: Es el valor que la feature entrega al cliente y la condición para que el carrito (feature 006) no ofrezca productos sin stock.

**Independent Test**: Sin autenticarse, consultar la disponibilidad de una mezcla de productos publicados, borradores, despublicados e identificadores inexistentes.

**Acceptance Scenarios**:

```gherkin
Scenario: Disponibilidad de una mezcla de productos
  Given un producto publicado P1 con stock 4
  And un producto publicado P2 con stock 0
  And un producto en BORRADOR B con stock 10
  And un identificador X que no corresponde a ningún producto
  When un invitado consulta la disponibilidad de P1, P2, B y X
  Then recibe "disponible" para P1 y "agotado" para P2
  And la respuesta no contiene B ni X

Scenario: La disponibilidad nunca revela cantidades
  Given un producto publicado con stock 4
  When un invitado consulta su disponibilidad
  Then la respuesta contiene solo el identificador del producto y su disponibilidad
  And no contiene cantidades, versión, umbral ni indicador de stock bajo

Scenario Outline: Lista de identificadores inválida
  When un invitado consulta la disponibilidad con <lista>
  Then la solicitud es rechazada con un error de validación

  Examples:
    | lista                                   |
    | 101 identificadores                     |
    | un identificador con formato inválido   |
    | una lista vacía                         |

Scenario: Identificadores repetidos
  Given un producto publicado con stock 4
  When un invitado consulta la disponibilidad enviando su identificador dos veces
  Then la respuesta contiene ese producto una sola vez

Scenario: Despublicar un producto lo retira de la disponibilidad
  Given un producto publicado con stock 4
  When el administrador lo despublica
  And un invitado consulta su disponibilidad
  Then la respuesta no contiene el producto

Scenario: Un ajuste se refleja en la siguiente consulta
  Given un producto publicado con stock 0
  When el administrador registra una REPOSICION de 3 unidades
  And un invitado consulta su disponibilidad
  Then recibe "disponible" para ese producto
```

---

### User Story 6 - Acceso restringido al administrador (Priority: P1)

Como responsable de la tienda, quiero que solo los administradores puedan ver cantidades y ajustar el stock.

**Why this priority**: Es un requisito transversal de seguridad (Constitución V).

**Independent Test**: Invocar las operaciones administrativas sin token, con un cliente y con un administrador.

**Acceptance Scenarios**:

```gherkin
Scenario: Invitado intenta ajustar stock
  Given un visitante sin token
  When intenta ajustar el stock de un producto
  Then recibe 401

Scenario Outline: Cliente intenta ajustar stock
  Given un usuario autenticado con rol CUSTOMER
  When intenta ajustar el stock de un producto con un cuerpo <cuerpo>
  Then recibe 403

  Examples:
    | cuerpo   |
    | válido   |
    | inválido |

Scenario Outline: Cliente intenta leer datos administrativos de stock
  Given un usuario autenticado con rol CUSTOMER
  When intenta <operación>
  Then recibe 403

  Examples:
    | operación                                  |
    | consultar el stock de un producto          |
    | consultar el historial de un producto      |
    | listar los stocks                          |
```

### Edge Cases

- Productos que ya existen al desplegar esta feature: reciben stock 0, sin movimientos, y figuran como agotados en la disponibilidad pública hasta que el administrador los reponga.
- Ajuste sin versión, sin motivo, con un motivo desconocido o sin cantidad: error de validación.
- Nota de más de 500 caracteres: error de validación. Una nota vacía o solo con espacios se trata como ausente; los espacios externos se recortan.
- Cuerpo de ajuste inválido sobre un producto inexistente: error de validación (el cuerpo se valida antes de buscar el producto, igual que en la feature 004).
- Una CORRECCION negativa que deja el stock exactamente en 0: se acepta; el producto queda agotado y con stock bajo.
- Una CORRECCION negativa o PERDIDA que dejaría el stock bajo cero: conflicto de stock insuficiente, aunque la versión sea la vigente.
- Ajuste con versión obsoleta que además dejaría el stock bajo cero: se rechaza como conflicto de versión obsoleta (la versión se comprueba primero, porque el stock leído por el cliente ya no es el actual).
- Cantidad de ajuste con valor absoluto mayor que 100 000: error de validación (evita desbordes y errores de tipeo).
- Ajustes concurrentes con la misma versión: exactamente uno se acepta; los demás reciben conflicto de versión obsoleta, nunca un error interno ni un ajuste perdido.
- Ajuste concurrente con la eliminación del borrador: o el ajuste se aplica antes y se elimina junto con el borrador, o responde "no encontrado"; nunca queda un stock o movimiento huérfano.
- Historial de un producto sin ajustes: página vacía con metadatos, no error.
- Historial de un producto inexistente: "no encontrado".
- Página de historial o de listado de stocks fuera de rango: página vacía con metadatos, no error.
- Filtro de estado con un valor desconocido en el listado de stocks: error de validación.
- Productos con la misma cantidad en el listado de stocks: orden estable por identificador de producto.
- Movimientos con la misma fecha: orden estable, el registrado después aparece primero.
- Despublicar o volver a publicar un producto no cambia su stock, su versión de stock ni su historial; el administrador sigue viendo y ajustando su stock.
- Republicar un producto despublicado: vuelve a aparecer en la disponibilidad con su stock actual.
- Disponibilidad con exactamente 100 identificadores distintos: se acepta.
- Disponibilidad con identificadores repetidos que suman más de 100 en total: error de validación (el límite se cuenta sobre la lista tal como se envía).
- Disponibilidad donde ningún identificador corresponde a un producto publicado: respuesta vacía, no error.
- Un administrador autenticado consulta la disponibilidad: recibe la misma respuesta que un invitado, sin cantidades.

## Requirements *(mandatory)*

### Functional Requirements

**Stock de un producto**

- **FR-001**: Todo producto del catálogo, en cualquier estado, MUST tener un stock: un número entero de unidades mayor o igual que cero. Un producto recién creado MUST empezar con stock 0. Un stock MUST NOT poder quedar negativo bajo ninguna operación.
- **FR-002**: El administrador MUST poder consultar el stock de un producto: cantidad, si tiene stock bajo (FR-013), versión del stock y fecha de última modificación. Para un stock que nunca se ajustó, la fecha de última modificación es la de creación del producto.
- **FR-003**: Consultar el stock de un producto inexistente MUST responder "no encontrado".

**Ajustes**

- **FR-004**: Un ajuste MUST indicar una cantidad entera distinta de cero (positiva para sumar, negativa para restar) con valor absoluto de hasta 100 000, un motivo, la versión actual del stock y, opcionalmente, una nota de hasta 500 caracteres.
- **FR-005**: Los motivos MUST ser REPOSICION (solo suma), CORRECCION (suma o resta) y PERDIDA (solo resta). Un signo incompatible con el motivo MUST rechazarse con error de validación que indique el campo cantidad.
- **FR-006**: Un ajuste que dejaría el stock bajo cero MUST rechazarse como conflicto de stock insuficiente y MUST NOT aplicar ningún cambio ni registrar movimiento. La versión (FR-007) MUST comprobarse antes: si además es obsoleta, el conflicto es de versión obsoleta.
- **FR-007**: Un ajuste enviado con una versión distinta de la actual MUST rechazarse como conflicto de versión obsoleta y MUST NOT aplicar ningún cambio ni registrar movimiento. Cada ajuste aceptado MUST cambiar la versión del stock. Ningún ajuste concurrente MUST perderse en silencio. La versión del stock MUST ser independiente de la versión del producto: un ajuste MUST NOT cambiar la versión del producto, y una edición o cambio de estado del producto MUST NOT cambiar la versión del stock.
- **FR-008**: El administrador MUST poder ajustar el stock de un producto en cualquier estado, incluido BORRADOR.
- **FR-009**: Ajustar el stock de un producto inexistente MUST responder "no encontrado". La respuesta de un ajuste aceptado MUST incluir el stock resultante con los mismos datos que FR-002.

**Historial**

- **FR-010**: Cada ajuste aceptado MUST registrarse, en la misma operación que cambia el stock, como un movimiento con: cantidad ajustada, stock resultante, motivo, nota (si existe), identificador y correo del administrador que lo hizo (tomados de su sesión) y fecha. Los movimientos MUST NOT editarse ni eliminarse, salvo por FR-012.
- **FR-011**: El historial de un producto MUST ser paginado (tamaño por defecto 20, máximo 100) y estar ordenado del movimiento más reciente al más antiguo. Consultar el historial de un producto inexistente MUST responder "no encontrado".
- **FR-012**: Al eliminar un borrador (FR-020 de la feature 004), MUST eliminarse también su stock y su historial, en la misma operación.

**Stock bajo**

- **FR-013**: Un producto MUST tener stock bajo cuando su cantidad es menor o igual que un umbral global configurable por despliegue, entero y no negativo, con valor por defecto 5. Un producto con stock 0 siempre tiene stock bajo.
- **FR-014**: El administrador MUST poder listar los stocks de todos los productos, paginados (tamaño por defecto 20, máximo 100), ordenados por cantidad ascendente y, a igual cantidad, por identificador de producto. Cada elemento MUST incluir el identificador, el título y el estado del producto, la cantidad, si tiene stock bajo y la versión del stock. El listado MUST admitir un filtro opcional para ver solo los de stock bajo y otro filtro opcional por estado de publicación del producto, combinables.

**Disponibilidad pública**

- **FR-015**: Cualquier visitante, sin autenticarse, MUST poder consultar en una sola petición la disponibilidad de hasta 100 productos. Para cada producto informado, la respuesta MUST contener solo su identificador y si está disponible (stock mayor que cero) o agotado (stock 0). La respuesta MUST NOT revelar cantidades, versiones, el umbral ni el indicador de stock bajo.
- **FR-016**: Solo MUST informarse la disponibilidad de productos PUBLICADOS. Los productos inexistentes, en BORRADOR o DESPUBLICADOS MUST NOT aparecer en la respuesta, y su ausencia MUST ser indistinguible entre esos casos.
- **FR-017**: Una lista con más de 100 identificadores (contados tal como se envían), con algún identificador de formato inválido o vacía MUST rechazarse con error de validación. Los identificadores repetidos MUST tratarse como uno solo. Los elementos de la respuesta MUST seguir el orden de la petición (primera aparición de cada identificador).
- **FR-018**: Un ajuste de stock, una publicación o una despublicación MUST reflejarse en la siguiente consulta de disponibilidad.

**Transversales**

- **FR-019**: Toda operación administrativa de esta feature (consultar stock, ajustar, historial y listado de stocks) MUST requerir el rol ADMIN. Sin autenticación MUST responder 401 y con rol CUSTOMER MUST responder 403, también cuando el cuerpo de la petición es inválido (la autorización se evalúa antes que la validación). La consulta de disponibilidad MUST ser pública, como lectura del catálogo.
- **FR-020**: Todos los errores MUST responder en formato ProblemDetail: validación 400 (con el detalle de cada campo afectado), inexistente 404 y conflictos 409. El conflicto de stock insuficiente y el de versión obsoleta MUST tener tipos de problema distintos. Las respuestas MUST NOT revelar los valores enviados, el stock actual ni detalles internos.
- **FR-021**: Los contratos existentes del catálogo público (feature 003) y de su administración (feature 004) MUST NOT cambiar: mismos endpoints, parámetros y campos de respuesta. La disponibilidad MUST NOT añadirse a esas respuestas.

### Key Entities *(include if feature involves data)*

- **Stock**: unidades disponibles de un producto. Uno por producto, creado junto con él. Tiene cantidad (entero ≥ 0), versión (cambia con cada ajuste) y fecha de última modificación. El indicador de stock bajo se deriva de la cantidad y el umbral global; no se almacena.
- **Movimiento de stock**: registro inmutable de un ajuste aceptado. Tiene cantidad ajustada (≠ 0), stock resultante, motivo (REPOSICION, CORRECCION o PERDIDA), nota opcional, administrador que lo hizo y fecha. Pertenece a un producto y se elimina solo junto con su borrador.
- **Producto**: ítem del catálogo (features 003 y 004). Esta feature no cambia sus datos; usa su identificador, título y estado.
- **Umbral de stock bajo**: valor global de configuración, no un dato por producto.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un administrador repone un producto publicado y el catálogo público lo muestra disponible en la siguiente consulta de disponibilidad.
- **SC-002**: Ningún ajuste deja un stock negativo: el 100 % de los ajustes que lo harían se rechaza sin cambiar el stock.
- **SC-003**: Ningún ajuste concurrente se pierde en silencio: el 100 % de los ajustes enviados con una versión obsoleta se rechaza sin cambiar el stock, y cada ajuste aceptado tiene exactamente un movimiento en el historial.
- **SC-004**: El frontend obtiene la disponibilidad de una página completa del catálogo (hasta 100 productos) en una sola petición.
- **SC-005**: Ninguna respuesta accesible a invitados o clientes contiene cantidades de stock.
- **SC-006**: El 100 % de las operaciones administrativas de esta feature rechaza a invitados (401) y clientes (403).
- **SC-007**: Todos los tests de las features 001 a 004 siguen pasando sin cambiar sus aserciones.

## Assumptions

- La versión del stock viaja en el cuerpo de las peticiones y respuestas, nunca en cabeceras HTTP. Es independiente de la versión del producto (FR-007, confirmado).
- La eliminación de un borrador sigue exigiendo solo la versión del producto (feature 004); no exige la versión del stock (confirmado).
- El administrador que hace un ajuste se identifica desde su token (Constitución V); el cliente no envía su identidad. El correo se guarda tal como era al momento del ajuste (confirmado).
- La disponibilidad pública es una lectura del catálogo y entra en el acceso anónimo que permite la Constitución V; no requiere enmienda.
- El umbral de stock bajo se define en la configuración del despliegue; no se cambia desde la API.
- Los productos existentes al desplegar esta feature reciben stock 0 sin movimientos; hoy no hay datos reales (los de ejemplo llegan con la feature 012).
- Crear el stock inicial de un producto no registra un movimiento; el historial solo contiene ajustes.
- El formato de los identificadores de producto en la consulta de disponibilidad es el mismo que usa el catálogo público.

## Out of Scope

- Reservar, liberar o descontar stock por carritos u órdenes (features 006 y 007).
- Umbrales de stock bajo por producto.
- Notificaciones por correo u otros canales cuando un producto queda con stock bajo.
- Múltiples bodegas o ubicaciones.
- Mostrar la disponibilidad dentro de las respuestas existentes del catálogo público (FR-021).
- Importación masiva de stock (feature 012).
- Aviso al cliente cuando vuelve el stock (feature 014).
- Cambiar el umbral de stock bajo desde la API.
- Fijar el stock a un valor absoluto: todo cambio es un ajuste relativo con motivo.
