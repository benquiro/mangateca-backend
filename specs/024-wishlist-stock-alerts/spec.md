# Feature Specification: Wishlist & Back-in-Stock Alerts

**Feature Branch**: `024-wishlist-stock-alerts`

**Created**: 2026-11-13

**Status**: Draft

**Input**: User description: "024 Wishlist: Lista de deseos y aviso cuando vuelve el stock"

## Contexto

El catálogo público (features 003 y 004) muestra los productos y su disponibilidad, y el carrito (feature 006) rechaza los productos agotados. Hoy un cliente que encuentra un manga que le interesa, pero que no quiere comprar ahora o que está agotado, no tiene dónde guardarlo y no se entera cuando vuelve a haber unidades: tiene que volver a buscarlo.

Esta feature da a cada cliente una **lista de deseos** donde guarda productos publicados, y le **avisa** cuando un producto de su lista que estaba agotado vuelve a tener stock.

**Reglas heredadas** que esta feature reutiliza sin cambiarlas:

- Estados de producto: BORRADOR, PUBLICADO y DESPUBLICADO; solo los PUBLICADOS son visibles en el catálogo público (feature 004).
- Cada producto tiene un stock de unidades disponibles, mayor o igual que 0; un producto con 0 unidades está agotado (feature 005).
- El stock sube por un ajuste del administrador (feature 005) o al liberarse las unidades de una orden cancelada o expirada (features 007 y 008), y baja al reservarse para una orden (feature 007).
- Un usuario no puede leer ni modificar recursos de otro (constitución, principio V).

## Clarifications

### Session 2026-11-13

- Q: ¿Por qué canal se entrega el aviso de reposición? → A: Solo dentro de la tienda: una lista de avisos que el cliente consulta, con recuento de no leídos; sin correo electrónico (FR-013). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Cómo sabe el frontend si un producto ya está en la lista de deseos del cliente? → A: Con una consulta propia del cliente que recibe varios productos y responde cuáles están en su lista; el catálogo público no cambia (FR-008). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Volver a publicar un producto que ya tiene stock genera aviso a quienes lo tienen en su lista? → A: No; el aviso solo lo genera el paso del stock de 0 a más de 0 con el producto PUBLICADO (FR-009, FR-010). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿El aviso es automático para todo producto de la lista o el cliente lo activa por producto? → A: Automático para todo producto de la lista; quien no lo quiera quita el producto (FR-009). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Los avisos se borran o caducan con el tiempo? → A: No en esta feature; se conservan y el cliente los marca como leídos (FR-016). (Respuesta recomendada aceptada por el usuario.)

## Actores

- **Cliente**: usuario con rol CUSTOMER; gestiona su propia lista de deseos y lee sus propios avisos.
- **Administrador**: usuario con rol ADMIN; no tiene lista de deseos ni recibe avisos. Sus ajustes de stock pueden provocar avisos.
- **Consumidor de la API**: el frontend React de la tienda.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Guardar productos en mi lista de deseos (Priority: P1)

Como cliente, quiero guardar en una lista los productos que me interesan, para encontrarlos después sin volver a buscarlos.

**Why this priority**: sin lista no hay nada que avisar; es el núcleo de la feature.

**Independent Test**: añadir dos productos publicados a la lista, consultarla y comprobar que aparecen; quitar uno y comprobar que desaparece.

**Acceptance Scenarios**:

1. **Given** un cliente y un producto PUBLICADO P, **When** añade P a su lista de deseos, **Then** P queda en la lista con la fecha en que lo añadió.
2. **Given** un cliente con P ya en su lista, **When** vuelve a añadir P, **Then** la petición tiene éxito, la lista no cambia y P conserva su fecha original.
3. **Given** un producto en BORRADOR o DESPUBLICADO, o un identificador inexistente, **When** el cliente intenta añadirlo, **Then** la petición responde "no encontrado".
4. **Given** un cliente con P en su lista, **When** quita P, **Then** P deja de estar en la lista; **When** vuelve a quitarlo, **Then** la petición también tiene éxito y nada cambia.
5. **Given** un cliente con 100 productos en su lista, **When** intenta añadir otro distinto, **Then** la petición se rechaza indicando que la lista está llena.
6. **Given** un visitante anónimo o un administrador, **When** intenta añadir, quitar o consultar una lista de deseos, **Then** la petición se rechaza como no autenticada o prohibida, respectivamente.

---

### User Story 2 - Consultar mi lista de deseos (Priority: P1)

Como cliente, quiero ver mi lista con el precio y la disponibilidad actual de cada producto, para decidir cuál compro.

**Why this priority**: es lo que el cliente ve cada vez que vuelve; sin esta vista la lista no sirve.

**Independent Test**: con una lista que contiene un producto con stock, uno agotado y uno despublicado, consultarla y comprobar los datos de cada elemento.

**Acceptance Scenarios**:

1. **Given** un cliente con P1 (con stock) y P2 (agotado) en su lista, **When** consulta su lista, **Then** recibe una lista paginada, del añadido más reciente al más antiguo, donde cada elemento tiene identificador, título, portada, precio actual, si está disponible y la fecha en que lo añadió.
2. **Given** un producto P3 de la lista que el administrador despublicó, **When** el cliente consulta su lista, **Then** P3 sigue en la lista marcado como no disponible para la compra, sin precio, y el cliente puede quitarlo.
3. **Given** que P3 se vuelve a publicar, **When** el cliente consulta su lista, **Then** P3 aparece de nuevo con sus datos actuales.
4. **Given** un cliente con P1 y P2 en su lista, **When** pregunta cuáles de P1, P4 (que no está en su lista) y un identificador inexistente están en su lista, **Then** recibe solo P1, sin error por los demás.
5. **Given** un cliente con la lista vacía, **When** la consulta, **Then** recibe una lista vacía.
6. **Given** un cliente, **When** pregunta por más de 100 productos o por ninguno, **Then** la petición se rechaza indicando el campo inválido.

---

### User Story 3 - Recibir un aviso cuando vuelve el stock (Priority: P1)

Como cliente, quiero que me avisen cuando un producto agotado de mi lista vuelve a tener unidades, para comprarlo antes de que se agote de nuevo.

**Why this priority**: es la segunda mitad de lo pedido y la razón principal para usar la lista con productos agotados.

**Independent Test**: con dos clientes que tienen el producto agotado P en su lista, reponer stock de P y comprobar que ambos reciben un aviso; un cliente sin P en su lista no recibe nada.

**Acceptance Scenarios**:

1. **Given** el producto PUBLICADO P con 0 unidades en la lista de los clientes A y B, **When** el administrador repone 5 unidades de P, **Then** A y B reciben cada uno un aviso de que P volvió a estar disponible, con identificador, título, portada y fecha del aviso.
2. **Given** P agotado en la lista de A, **When** se cancela o expira una orden que tenía unidades de P y estas vuelven al stock, **Then** A recibe el aviso igual que en el escenario 1.
3. **Given** P con 3 unidades en la lista de A, **When** el administrador repone más unidades, **Then** A no recibe aviso, porque P no estaba agotado.
4. **Given** que A ya recibió un aviso de P, **When** P se agota y vuelve a reponerse, **Then** A recibe un aviso nuevo por esa segunda reposición.
5. **Given** que A ya recibió un aviso de P y P sigue con stock, **When** el administrador repone más unidades, **Then** A no recibe otro aviso.
6. **Given** P agotado y DESPUBLICADO en la lista de A, **When** se repone stock de P, **Then** A no recibe aviso.
7. **Given** un cliente C sin P en su lista, **When** se repone P, **Then** C no recibe aviso.
8. **Given** P agotado en la lista de A, **When** A quita P de su lista y después se repone P, **Then** A no recibe aviso.

---

### User Story 4 - Leer mis avisos (Priority: P2)

Como cliente, quiero ver mis avisos y saber cuáles no he leído, para no perderme ninguno.

**Why this priority**: el aviso existe desde la historia 3; esta historia permite gestionarlos, pero el cliente ya ve la disponibilidad en su lista (historia 2).

**Independent Test**: con un cliente que tiene avisos leídos y sin leer, consultarlos, contar los no leídos, marcar uno como leído y comprobar el recuento.

**Acceptance Scenarios**:

1. **Given** un cliente con avisos, **When** los consulta, **Then** recibe una lista paginada, del más reciente al más antiguo, cada uno con producto (identificador, título y portada), fecha y si está leído.
2. **Given** un cliente con 3 avisos sin leer, **When** pide su recuento de avisos sin leer, **Then** recibe 3.
3. **Given** un aviso propio sin leer, **When** el cliente lo marca como leído, **Then** queda leído y el recuento baja en 1; **When** lo vuelve a marcar, **Then** la petición tiene éxito y nada cambia.
4. **Given** un cliente con avisos sin leer, **When** marca todos como leídos, **Then** el recuento queda en 0.
5. **Given** un aviso de otro cliente, **When** un cliente intenta marcarlo como leído, **Then** la petición responde "no encontrado", sin revelar que existe.
6. **Given** un aviso cuyo producto fue despublicado después, **When** el cliente consulta sus avisos, **Then** el aviso sigue en la lista, indicando que el producto ya no está disponible.

---

### Edge Cases

- Dos peticiones simultáneas del mismo cliente añaden el mismo producto: el producto queda una sola vez en la lista.
- Dos reposiciones casi simultáneas del mismo producto agotado: cada cliente con ese producto en su lista recibe un solo aviso.
- Un producto vuelve a tener stock por un ajuste que lo deja en 1 unidad y otro cliente la compra enseguida: el aviso ya enviado se conserva; la lista muestra la disponibilidad real.
- Un producto agotado se despublica, se repone mientras está despublicado y luego se vuelve a publicar con stock: no se avisa, porque la reposición ocurrió con el producto oculto (ver Assumptions).
- Una cuenta bloqueada (feature 010) conserva su lista y sus avisos; no los consulta mientras esté bloqueada.
- La lista llena (100) no impide quitar productos ni recibir avisos.
- Añadir a la lista un producto que ya está en el carrito, o al revés: ambas cosas son independientes.
- Un producto sale de la lista sola cuando el cliente lo quita; comprarlo no lo quita.

## Requirements *(mandatory)*

### Functional Requirements

**Lista de deseos**

- **FR-001**: Solo un cliente (rol CUSTOMER) MUST poder tener lista de deseos y avisos. Una petición sin autenticar MUST rechazarse como no autenticada y una de un administrador como prohibida.
- **FR-002**: El cliente MUST poder añadir a su lista un producto PUBLICADO. Para un producto no publicado o inexistente MUST responder "no encontrado".
- **FR-003**: Un producto MUST aparecer como máximo una vez en la lista de cada cliente, también ante peticiones simultáneas. Añadir un producto que ya está MUST tener éxito sin cambiar la lista ni su fecha de añadido.
- **FR-004**: La lista MUST tener como máximo 100 productos. Añadir uno nuevo con la lista llena MUST rechazarse indicando que la lista está llena.
- **FR-005**: El cliente MUST poder quitar un producto de su lista, en cualquier estado del producto. Quitar un producto que no está MUST tener éxito sin cambiar nada.
- **FR-006**: El cliente MUST poder consultar su lista, paginada y del añadido más reciente al más antiguo. Cada elemento MUST incluir identificador, título y portada del producto, fecha de añadido y si está disponible para la compra (PUBLICADO y con al menos 1 unidad). Para un producto PUBLICADO MUST incluir además su precio actual; para uno no publicado MUST indicarlo como no disponible y MUST NOT incluir precio.
- **FR-007**: La lista MUST NOT mostrar la cantidad de unidades en stock, solo si está disponible.
- **FR-008**: El cliente MUST poder preguntar, para un conjunto de 1 a 100 identificadores de producto, cuáles están en su lista. La respuesta MUST contener solo los identificadores pedidos que están en su lista, sea cual sea el estado del producto; los que no están o no existen MUST omitirse sin error. Un conjunto vacío o de más de 100 MUST rechazarse indicando el campo inválido. Las respuestas del catálogo público MUST NOT cambiar.

**Avisos de reposición**

- **FR-009**: Cuando el stock de un producto PUBLICADO pasa de 0 a 1 o más unidades, por cualquier causa, el sistema MUST generar un aviso para cada cliente que tiene ese producto en su lista en ese momento.
- **FR-010**: MUST NOT generarse aviso si el producto no estaba agotado antes del cambio, si no está PUBLICADO en el momento del cambio, o para clientes que no lo tienen en su lista.
- **FR-011**: Cada paso de agotado a disponible MUST generar como máximo un aviso por cliente y producto, también ante reposiciones simultáneas. Un nuevo paso de agotado a disponible MUST generar un aviso nuevo.
- **FR-012**: Generar avisos MUST NOT impedir ni retrasar visiblemente el cambio de stock que lo provoca: si la generación falla, el cambio de stock MUST mantenerse.
- **FR-013**: Los avisos MUST entregarse al cliente solo dentro de la tienda, como una lista de avisos que el cliente consulta (FR-015) con su recuento de no leídos. MUST NOT enviarse por correo electrónico ni por ningún otro canal externo. *(Reemplazada parcialmente por la feature 012, FR-026: el aviso de reposición también se envía por correo, con preferencia por cliente y como máximo un correo por producto cada 24 h. El resto de canales externos sigue prohibido.)*
- **FR-014**: Un aviso MUST incluir el producto (identificador, título y portada), la fecha en que se generó y si está leído. Un aviso nace sin leer.

**Lectura de avisos**

- **FR-015**: El cliente MUST poder consultar sus avisos, paginados y del más reciente al más antiguo, y su recuento de avisos sin leer. Si el producto del aviso ya no está PUBLICADO, el aviso MUST indicarlo como no disponible.
- **FR-016**: El cliente MUST poder marcar un aviso propio como leído y marcar todos sus avisos como leídos. Marcar uno ya leído MUST tener éxito sin cambiar nada. Para un aviso de otro cliente o inexistente MUST responder "no encontrado".

**Consistencia y privacidad**

- **FR-017**: Toda alta o baja en la lista y todo aviso nuevo o marcado como leído MUST reflejarse de inmediato en las consultas del cliente.
- **FR-018**: Ninguna respuesta MUST revelar la lista de deseos ni los avisos de otro cliente, ni cuántos clientes desean un producto.

**Datos semilla**

- **FR-019**: La semilla local MUST incluir: un cliente con una lista que contenga un producto con stock, uno agotado y uno DESPUBLICADO; un producto agotado deseado por al menos dos clientes, listo para probar la reposición; un cliente con avisos leídos y sin leer; y un cliente con la lista vacía.

### Key Entities

- **Elemento de lista de deseos**: cliente, producto y fecha de añadido. Único por cliente y producto; máximo 100 por cliente.
- **Aviso de reposición**: cliente destinatario, producto, fecha de generación y estado de lectura (leído o no). Pertenece a un único cliente.

Lee, sin modificarlos:

- **Producto**: estado de publicación, título, portada y precio.
- **Stock**: unidades disponibles y sus cambios (de 0 a más de 0).
- **Cuenta**: rol.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un cliente añade un producto a su lista con una sola acción desde el catálogo y lo ve en su lista al instante.
- **SC-002**: El 100 % de los clientes que tienen un producto agotado en su lista reciben exactamente un aviso cuando ese producto vuelve a tener stock, en menos de 1 minuto.
- **SC-003**: Ningún cliente recibe un aviso de un producto que no estaba agotado, que no está publicado o que no tiene en su lista.
- **SC-004**: Reponer el stock de un producto deseado por 10.000 clientes no tarda, para el administrador, más que reponer uno sin clientes interesados.
- **SC-005**: La consulta de la lista y de los avisos de un cliente responde en menos de 1 segundo con 1.000.000 de elementos de lista y 1.000.000 de avisos en total.
- **SC-006**: Ninguna respuesta revela la lista o los avisos de otro cliente.

## Assumptions

- **Solo productos publicados entran en la lista**; un producto que se despublica después se queda en ella, marcado como no disponible, para que el cliente no lo pierda si vuelve a publicarse.
- **El aviso es automático** (confirmado en Clarifications) para todo producto de la lista: el cliente no tiene que activarlo por producto. Quien no quiera avisos de un producto lo quita de la lista.
- **Disparador** (confirmado en Clarifications): el paso del stock de 0 a más de 0 con el producto PUBLICADO. Volver a publicar un producto que ya tenía stock no genera aviso; tampoco una reposición hecha mientras estaba despublicado. Así el disparador depende solo del stock y la regla es simple de explicar. «En el momento del cambio» se evalúa al procesar la reposición, inmediatamente después de confirmarse el cambio de stock; si ese procesamiento se reintenta más tarde (p. ej. tras un reinicio del servidor), se usa el estado de publicación del momento del reintento (riesgo aceptado, research R4).
- **El aviso no reserva unidades**: avisa de disponibilidad, no garantiza la compra.
- Comprar un producto no lo quita de la lista; el cliente lo quita cuando quiera.
- La lista de deseos es privada: no se comparte ni se hace pública.
- Límite de 100 productos por lista, el doble del máximo de líneas del carrito (feature 006), para acotar el tamaño sin limitar el uso normal.
- Los avisos no se borran ni caducan en esta feature (confirmado en Clarifications); el cliente los marca como leídos. Cada cliente acumula como máximo un aviso por producto y reposición, así que el volumen crece despacio.
- Paginación: mismo tamaño por defecto (20) y máximo (100) que el resto de listados.
- **Canal del aviso** (confirmado en Clarifications): solo dentro de la tienda. El backend no envía correo hoy, y añadir un canal externo exigiría un puerto nuevo con su implementación simulada sin que el frontend lo necesite.
- Fuera de alcance: avisos por correo electrónico o notificaciones push, listas múltiples o con nombre, compartir listas, avisos de bajada de precio, avisos de stock bajo, informes para el administrador sobre productos deseados, mover elementos de la lista al carrito en una sola acción y límite de tasa de peticiones.
- **Pertenencia a la lista** (confirmada en Clarifications): el frontend la consulta aparte (FR-008); el catálogo público sigue siendo anónimo e igual para todos, y la misma consulta sirve para el detalle y para el listado.
- Datos semilla: la feature añade las entidades Elemento de lista de deseos y Aviso de reposición, por lo que la semilla y el catálogo de escenarios semilla (`docs/seed-data.md`) MUST actualizarse según FR-019.
