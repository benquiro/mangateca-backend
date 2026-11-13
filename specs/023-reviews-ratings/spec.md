# Feature Specification: Reviews & Ratings

**Feature Branch**: `023-reviews-ratings`

**Created**: 2026-11-12

**Status**: Draft

**Input**: User description: "023 Reviews & Ratings: Reseñas de clientes que compraron el producto"

## Contexto

El catálogo público (features 003 y 004) muestra cada producto con sus datos editoriales y su precio, pero ningún visitante sabe qué opinan quienes ya lo compraron. Los clientes compran y reciben productos (features 007 y 008), y esa experiencia se pierde.

Esta feature permite que un cliente que **recibió** un producto lo califique con estrellas y, si quiere, deje un comentario. Las reseñas se publican de inmediato junto al producto, con una calificación promedio y su distribución. El administrador puede ocultar una reseña inapropiada y volver a mostrarla.

Como solo puede reseñar quien compró y recibió el producto, toda reseña publicada es de **compra verificada**.

**Reglas heredadas** que esta feature reutiliza sin cambiarlas:

- Estados de producto: BORRADOR, PUBLICADO y DESPUBLICADO; solo los PUBLICADOS son visibles en el catálogo público (feature 004).
- Estados de orden: PENDIENTE_PAGO, PAGADA, ENVIADA, ENTREGADA y CANCELADA (feature 007). Una orden ENTREGADA no se puede cancelar (feature 008).
- Las líneas de orden identifican el producto comprado (feature 007).
- Cada cuenta tiene un nombre visible de 1 a 100 caracteres que su dueño puede cambiar (features 002 y 009).
- Un usuario no puede leer ni modificar recursos de otro (constitución, principio V).

## Clarifications

### Session 2026-11-12

- Q: ¿Qué estado de orden habilita a un cliente para reseñar un producto comprado? → A: Solo ENTREGADA; una orden PAGADA o ENVIADA no habilita (FR-002). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Las reseñas se publican de inmediato o esperan aprobación del administrador? → A: Se publican de inmediato; el administrador las oculta o vuelve a mostrar con un motivo, sin editarlas ni borrarlas (FR-006, FR-019 a FR-022). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Cuántas reseñas puede tener un cliente por producto y puede cambiarla? → A: Una por producto aunque lo compre varias veces; el autor la edita (salvo si está oculta) o la borra definitivamente (FR-003, FR-008, FR-009). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿El listado del catálogo muestra la calificación de cada producto o solo su detalle? → A: Ambos; el listado muestra promedio y cantidad y el detalle añade la distribución (FR-014, FR-015). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Ocultar o mostrar una reseña se registra en el registro de auditoría de la feature 019? → A: No; queda registrado en la propia reseña (motivo, administrador y fecha de la ocultación vigente) y el alcance de la feature 019 no cambia (FR-019, FR-020). (Respuesta recomendada aceptada por el usuario.)

## Actores

- **Cliente**: usuario con rol CUSTOMER; escribe, edita y borra sus propias reseñas.
- **Visitante** (anónimo, cliente o administrador): lee las reseñas visibles y el resumen de calificaciones de un producto publicado.
- **Administrador**: usuario con rol ADMIN; consulta todas las reseñas, las oculta y las vuelve a mostrar. No escribe reseñas.
- **Consumidor de la API**: el frontend React de la tienda y su panel de administración.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Calificar un producto recibido (Priority: P1)

Como cliente, quiero calificar con estrellas y comentar un producto que compré y recibí, para compartir mi opinión con otros compradores.

**Why this priority**: sin reseñas no hay nada que mostrar; es el núcleo de la feature.

**Independent Test**: con un cliente que tiene una orden ENTREGADA de un producto, crear una reseña y comprobar que existe; con otro cliente sin esa compra, comprobar que se rechaza.

**Acceptance Scenarios**:

1. **Given** un cliente con una orden ENTREGADA que contiene el producto P, **When** crea una reseña de P con 4 estrellas y el comentario "Muy buena edición", **Then** la reseña queda creada y visible, con 4 estrellas, ese comentario, su fecha de creación y la marca de compra verificada.
2. **Given** el mismo cliente, **When** crea una reseña de P con 5 estrellas y sin comentario, **Then** la reseña queda creada solo con la calificación.
3. **Given** un cliente cuya única orden con P está en PENDIENTE_PAGO, PAGADA, ENVIADA o CANCELADA, **When** intenta reseñar P, **Then** la petición se rechaza indicando que no ha recibido el producto.
4. **Given** un cliente que ya reseñó P, **When** intenta crear otra reseña de P, **Then** la petición se rechaza como conflicto, aunque haya recibido P en varias órdenes.
5. **Given** una calificación fuera de 1..5 o un comentario de más de 2000 caracteres, **When** el cliente crea la reseña, **Then** la petición se rechaza indicando el campo inválido.
6. **Given** un producto P recibido por el cliente y luego DESPUBLICADO, **When** el cliente intenta reseñarlo, **Then** la petición se rechaza como producto no disponible.
7. **Given** un visitante anónimo o un administrador, **When** intenta crear una reseña, **Then** la petición se rechaza como no autenticada o prohibida, respectivamente.

---

### User Story 2 - Ver las reseñas y la calificación de un producto (Priority: P1)

Como visitante, quiero ver la calificación promedio de un producto, cuántas reseñas tiene y leerlas, para decidir si lo compro.

**Why this priority**: es el valor que perciben todos los compradores; sin esta vista las reseñas no sirven.

**Independent Test**: con un producto que tiene reseñas visibles y ocultas, consultar su resumen y su lista de reseñas y comparar contra el cálculo manual.

**Acceptance Scenarios**:

1. **Given** un producto PUBLICADO con reseñas visibles de 5, 4 y 4 estrellas y una reseña oculta de 1 estrella, **When** un visitante consulta el detalle del producto, **Then** ve una calificación promedio de 4.3, 3 reseñas y la distribución 5★: 1, 4★: 2, 3★: 0, 2★: 0, 1★: 0.
2. **Given** el mismo producto, **When** un visitante consulta el listado del catálogo, **Then** la tarjeta del producto muestra la calificación promedio 4.3 y 3 reseñas.
3. **Given** un producto PUBLICADO sin reseñas visibles, **When** un visitante lo consulta, **Then** ve 0 reseñas, sin calificación promedio y con la distribución en 0.
4. **Given** el mismo producto con reseñas, **When** un visitante pide sus reseñas, **Then** recibe una lista paginada solo con las visibles, de la más reciente a la más antigua, cada una con calificación, comentario, nombre visible actual del autor, fecha de creación, fecha de última edición si la hubo y la marca de compra verificada, sin el correo ni el identificador de cuenta del autor.
5. **Given** el mismo producto, **When** un visitante pide sus reseñas ordenadas por calificación mayor o menor, **Then** las recibe en ese orden y, a igual calificación, de la más reciente a la más antigua.
6. **Given** un producto en BORRADOR o DESPUBLICADO, o un identificador inexistente, **When** un visitante pide sus reseñas, **Then** recibe "no encontrado".

---

### User Story 3 - Editar o borrar mi reseña (Priority: P2)

Como cliente, quiero corregir o retirar mi reseña, porque mi opinión puede cambiar o puedo haberme equivocado.

**Why this priority**: necesario para que el cliente controle lo que publicó, pero la feature ya entrega valor sin ello.

**Independent Test**: editar la calificación de una reseña propia y comprobar que el promedio del producto cambia; borrarla y comprobar que desaparece.

**Acceptance Scenarios**:

1. **Given** una reseña visible propia de 3 estrellas, **When** el cliente la cambia a 5 estrellas con un comentario nuevo, **Then** la reseña muestra 5 estrellas, el comentario nuevo y la fecha de edición, conserva su fecha de creación y el resumen del producto se recalcula.
2. **Given** una reseña propia, **When** el cliente la borra, **Then** deja de existir, desaparece del resumen del producto y el cliente puede volver a crear una reseña de ese producto.
3. **Given** una reseña de otro cliente, **When** un cliente intenta editarla o borrarla, **Then** la petición responde "no encontrado", sin revelar que existe.
4. **Given** una reseña propia oculta por el administrador, **When** el cliente intenta editarla, **Then** la petición se rechaza como conflicto de estado; **When** la borra, **Then** se borra.
5. **Given** una reseña propia de un producto DESPUBLICADO, **When** el cliente intenta editarla, **Then** se rechaza como producto no disponible; **When** la borra, **Then** se borra.
6. **Given** un cliente con reseñas, **When** consulta sus reseñas, **Then** recibe una lista paginada de todas las suyas, de la más reciente a la más antigua, con producto, calificación, comentario, fechas y estado (visible u oculta); las ocultas incluyen el motivo indicado por el administrador.

---

### User Story 4 - Moderar reseñas (Priority: P2)

Como administrador, quiero ocultar una reseña ofensiva o fuera de lugar, y volver a mostrarla si me equivoqué, para mantener la tienda limpia sin borrar la opinión del cliente.

**Why this priority**: con publicación inmediata, la tienda necesita un mecanismo para retirar contenido inapropiado.

**Independent Test**: ocultar una reseña visible con motivo, comprobar que desaparece del público y del promedio; volver a mostrarla y comprobar que reaparece.

**Acceptance Scenarios**:

1. **Given** una reseña visible, **When** el administrador la oculta con el motivo "Lenguaje ofensivo", **Then** la reseña queda oculta con ese motivo, el administrador que la ocultó y la fecha; deja de aparecer en la lista pública y en el resumen del producto.
2. **Given** una reseña oculta, **When** el administrador la vuelve a mostrar, **Then** queda visible, reaparece en la lista pública y en el resumen, y el motivo de ocultación deja de mostrarse al autor.
3. **Given** una reseña ya oculta, **When** el administrador intenta ocultarla otra vez, **Then** la petición se rechaza como conflicto de estado; lo mismo al mostrar una reseña ya visible.
4. **Given** un motivo vacío o de más de 500 caracteres, **When** el administrador oculta una reseña, **Then** la petición se rechaza indicando el campo inválido.
5. **Given** reseñas de varios productos, calificaciones y estados, **When** el administrador lista las reseñas filtrando por producto, estado o calificación, **Then** recibe una lista paginada de las que cumplen todos los filtros, de la más reciente a la más antigua, incluidas las de productos no publicados, con el autor (identificador y nombre visible) y, si está oculta, el motivo, quién la ocultó y cuándo.
6. **Given** un cliente o un visitante anónimo, **When** intenta listar, ocultar o mostrar reseñas como administrador, **Then** la petición se rechaza como prohibida o no autenticada.

---

### User Story 5 - Saber qué productos puedo reseñar (Priority: P3)

Como cliente, quiero ver los productos que recibí y aún no he reseñado, para dejar mi opinión sin buscarlos uno a uno.

**Why this priority**: mejora la participación, pero el cliente ya puede reseñar desde el detalle del producto.

**Independent Test**: con un cliente que recibió tres productos y reseñó uno, pedir la lista y comprobar que contiene los otros dos.

**Acceptance Scenarios**:

1. **Given** un cliente que recibió los productos A, B y C y ya reseñó A, **When** pide sus productos por reseñar, **Then** recibe una lista paginada con B y C, cada uno con su identificador, título, portada y la fecha de la entrega más reciente, de la entrega más reciente a la más antigua.
2. **Given** que B está DESPUBLICADO, **When** el cliente pide la lista, **Then** B no aparece.
3. **Given** un cliente cuyas órdenes con D están PAGADA o ENVIADA, **When** pide la lista, **Then** D no aparece.

---

### Edge Cases

- El cliente recibió el mismo producto en varias órdenes: puede escribir una sola reseña de ese producto.
- El cliente cambia su nombre visible: todas sus reseñas muestran el nombre nuevo.
- Una cuenta bloqueada (feature 010): sus reseñas visibles siguen visibles; el administrador puede ocultarlas una a una.
- Un producto se despublica y luego se vuelve a publicar: sus reseñas no se pierden y reaparecen con su resumen.
- Dos peticiones simultáneas del mismo cliente crean una reseña del mismo producto: solo una se crea y la otra se rechaza como conflicto.
- Un comentario solo con espacios equivale a no dejar comentario; el comentario se guarda sin espacios al inicio ni al final.
- El autor borra una reseña oculta: se borra; si luego crea una nueva, esta nace visible.
- El autor edita y luego el administrador la oculta: el estado oculto prevalece hasta que el administrador la vuelva a mostrar.

## Requirements *(mandatory)*

### Functional Requirements

**Elegibilidad y creación**

- **FR-001**: Solo un cliente (rol CUSTOMER) MUST poder crear reseñas. Una petición sin autenticar MUST rechazarse como no autenticada y una de un administrador como prohibida.
- **FR-002**: Un cliente MUST poder reseñar un producto solo si tiene al menos una orden propia en estado ENTREGADA que contiene ese producto. En otro caso, la creación MUST rechazarse indicando que no ha recibido el producto.
- **FR-003**: Un cliente MUST tener como máximo una reseña por producto, también ante peticiones simultáneas. Una segunda creación MUST rechazarse como conflicto.
- **FR-004**: Crear y editar una reseña MUST exigir que el producto esté PUBLICADO; en otro caso, la petición MUST rechazarse como producto no disponible.
- **FR-005**: Una reseña MUST tener una calificación entera de 1 a 5 (obligatoria) y un comentario opcional de hasta 2000 caracteres tras recortar espacios. Un comentario vacío tras recortar MUST tratarse como ausente. Los valores inválidos MUST rechazarse indicando el campo.
- **FR-006**: Una reseña nueva MUST quedar visible de inmediato, con su fecha de creación.

**Edición y borrado por el autor**

- **FR-007**: Solo el autor MUST poder editar o borrar su reseña. Para cualquier otro usuario, la reseña MUST responder "no encontrado".
- **FR-008**: Editar MUST reemplazar la calificación y el comentario, conservar la fecha de creación y registrar la fecha de la última edición. Una reseña oculta MUST NOT poder editarse: la petición MUST rechazarse como conflicto de estado.
- **FR-009**: Borrar MUST eliminar la reseña de forma definitiva, esté visible u oculta y sea cual sea el estado del producto. Tras borrarla, el cliente MUST poder crear una nueva reseña del mismo producto si sigue cumpliendo FR-002.
- **FR-010**: El cliente MUST poder listar sus propias reseñas, paginadas y de la más reciente a la más antigua, con producto (identificador y título), calificación, comentario, fecha de creación, fecha de edición, estado (visible u oculta) y, si está oculta, el motivo.

**Lectura pública**

- **FR-011**: Cualquier visitante, autenticado o no, MUST poder listar las reseñas visibles de un producto PUBLICADO, paginadas. Para un producto no publicado o inexistente MUST responder "no encontrado".
- **FR-012**: El orden por defecto MUST ser de la más reciente a la más antigua por fecha de creación. MUST poder ordenarse por calificación mayor o menor; a igual calificación, de la más reciente a la más antigua.
- **FR-013**: Cada reseña pública MUST mostrar calificación, comentario, nombre visible actual del autor, fecha de creación, fecha de última edición si la hubo y la marca de compra verificada. MUST NOT exponer el correo ni el identificador de cuenta del autor.
- **FR-014**: El detalle de un producto PUBLICADO MUST incluir su resumen de calificaciones: cantidad de reseñas visibles, calificación promedio redondeada a un decimal (mitad hacia arriba) y cantidad de reseñas visibles por cada valor de 1 a 5. Sin reseñas visibles, la cantidad MUST ser 0, el promedio MUST estar ausente y la distribución MUST ser 0 en todos los valores.
- **FR-015**: Cada elemento del listado público del catálogo MUST incluir la calificación promedio y la cantidad de reseñas visibles del producto, con la misma regla que FR-014.
- **FR-016**: Las reseñas ocultas MUST NOT aparecer en ninguna lectura pública ni contar en ningún resumen.

**Moderación**

- **FR-017**: Solo un administrador MUST poder listar todas las reseñas y ocultarlas o mostrarlas. Un cliente MUST recibir prohibido y un visitante anónimo no autenticado.
- **FR-018**: El administrador MUST poder listar todas las reseñas, paginadas y de la más reciente a la más antigua, filtrando por producto, estado (visible u oculta) y calificación, combinables. Cada elemento MUST incluir producto (identificador y título), autor (identificador y nombre visible), calificación, comentario, fechas, estado y, si está oculta, motivo, administrador que la ocultó y fecha de ocultación. El listado MUST incluir reseñas de productos en cualquier estado.
- **FR-019**: El administrador MUST poder ocultar una reseña visible indicando un motivo obligatorio de 1 a 500 caracteres tras recortar espacios. Ocultar MUST registrar el motivo, el administrador y la fecha.
- **FR-020**: El administrador MUST poder mostrar de nuevo una reseña oculta. Mostrarla MUST eliminar el motivo, el administrador y la fecha de ocultación vigentes.
- **FR-021**: Ocultar una reseña ya oculta o mostrar una ya visible MUST rechazarse como conflicto de estado, sin cambiar nada.
- **FR-022**: El administrador MUST NOT poder editar el contenido de una reseña ni borrarla.

**Productos por reseñar**

- **FR-023**: El cliente MUST poder listar, paginados, los productos PUBLICADOS que recibió (FR-002) y aún no ha reseñado, con identificador, título, portada y fecha de la entrega más reciente de ese producto, de la entrega más reciente a la más antigua.

**Consistencia**

- **FR-024**: Toda creación, edición, borrado, ocultación o muestra MUST reflejarse de inmediato en las listas y resúmenes de calificaciones.

**Datos semilla**

- **FR-025**: La semilla local MUST incluir: un producto con varias reseñas visibles que cubran al menos tres valores distintos de calificación; una reseña editada; una reseña oculta con motivo; un producto PUBLICADO sin reseñas; un cliente con un producto recibido aún sin reseñar; y un cliente con un producto pagado o enviado y aún no entregado, que no puede reseñarlo.

### Key Entities

- **Reseña**: producto, autor (cuenta de cliente), calificación (1..5), comentario opcional, fecha de creación, fecha de última edición opcional, estado (VISIBLE u OCULTA) y, si está oculta, motivo, administrador que la ocultó y fecha. Única por autor y producto.
- **Resumen de calificaciones** (vista calculada, no editable): por producto, cantidad de reseñas visibles, promedio y distribución por valor.

Lee, sin modificarlas:

- **Orden y línea de orden**: dueño, estado ENTREGADA, fecha de entrega y productos comprados.
- **Producto**: estado de publicación, título y portada.
- **Cuenta**: rol y nombre visible.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un cliente con un producto recibido publica su reseña en menos de 1 minuto desde que abre el formulario.
- **SC-002**: El 100 % de los intentos de reseñar un producto no recibido, o de crear una segunda reseña del mismo producto, son rechazados.
- **SC-003**: El promedio, la cantidad y la distribución de calificaciones coinciden al 100 % con el cálculo manual sobre los datos semilla en todos los escenarios de aceptación.
- **SC-004**: Ninguna reseña oculta aparece en ninguna lectura pública ni en ningún resumen, inmediatamente después de ocultarse.
- **SC-005**: La lista de reseñas de un producto y el listado del catálogo con sus calificaciones responden en menos de 1 segundo con 100.000 reseñas y 10.000 productos.
- **SC-006**: Ninguna lectura pública revela el correo ni el identificador de cuenta de un autor.

## Assumptions

- **Elegibilidad** (confirmada en Clarifications): "compró el producto" significa "lo recibió": orden en ENTREGADA. Una orden PAGADA o ENVIADA aún puede no llegar o cancelarse con reembolso, y una ENTREGADA no se puede cancelar, así que la elegibilidad no se pierde después.
- **Publicación inmediata con moderación posterior**: las reseñas no pasan por aprobación previa; el administrador oculta las inapropiadas. Así el cliente ve su reseña al instante y el administrador no tiene una cola obligatoria.
- **Una reseña por cliente y producto**, aunque lo haya comprado varias veces; el cliente la edita en lugar de crear otra.
- La reseña no lleva título; solo calificación y comentario.
- El administrador no escribe reseñas ni responde a ellas; las cuentas ADMIN no reseñan aunque tuvieran órdenes.
- Las acciones de moderación quedan registradas en la propia reseña (motivo, administrador y fecha de la ocultación vigente). No se añaden al registro de auditoría de la feature 019, cuyo alcance queda igual; mostrar una reseña borra los datos de ocultación, por lo que no se conserva el historial de ocultaciones anteriores.
- Fuera de alcance: votos de utilidad, respuestas de la tienda, fotos o adjuntos, denuncias de reseñas por clientes, filtro automático de lenguaje, ordenar o filtrar el catálogo por calificación, notificaciones para pedir reseñas y límite de tasa de peticiones.
- Añadir el resumen de calificaciones al detalle y al listado del catálogo agrega campos a respuestas existentes sin quitar ni cambiar los actuales.
- Paginación: mismo tamaño por defecto (20) y máximo (100) que el resto de listados.
- Datos semilla: la feature añade la entidad Reseña y sus estados, por lo que la semilla y el catálogo de escenarios semilla (`docs/seed-data.md`) MUST actualizarse según FR-025.
