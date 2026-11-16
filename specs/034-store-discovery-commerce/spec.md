# Feature Specification: Descubrimiento, comercio y fidelización de la tienda

**Feature Branch**: `034-store-discovery-commerce`

**Created**: 2026-11-15

**Status**: Draft

**Input**: User description: "Hay que agregar todo esto lo que dice este documento /Users/bxqx/Proyectos/00_Activos/mangateca-main/mangateca-frontend/docs/backend-pendiente.md"

## Contexto

La API 1.1.0 cubre catálogo, cuenta, carrito, pedidos con pago, reseñas, lista de deseos y avisos de reposición. El frontend necesita lo demás que se espera de una tienda en línea: más vendidos, mejor valorados, próximos lanzamientos, disponibilidad en los listados, recuentos por filtro, sugerencias de búsqueda, productos relacionados, fichas de autor y de editorial, ofertas, colecciones, carrito sin sesión, galería de imágenes, boletín, contacto y solicitudes de devolución. El documento de origen fija tres prioridades (P1 descubrimiento, P2 comercio, P3 fidelización) y un orden sugerido; esta spec las conserva como historias independientes.

**Fuera de esta feature** (decidido en el documento de origen): cupones de descuento y preventa (descartados); vistos recientemente, páginas informativas y "novedades" (se resuelven en el frontend o ya existen con el orden por fecha de alta descendente). La sección "novedades del mes" del inicio sí usa el rango de fecha de publicación nuevo (FR-003).

## Clarifications

### Session 2026-11-15

- Q: Durante una oferta vigente, ¿qué precio se cobra? → A: El precio de venta de la oferta se cobra durante la vigencia; al terminar vuelve el precio normal, sin intervención del administrador.
- Q: ¿Qué provoca aceptar una devolución? → A: La solicitud queda esperando recepción; al confirmar el administrador que recibió el producto, el sistema reembolsa automáticamente por la pasarela el importe de las líneas y repone el stock.
- Q: Con un filtro activo, ¿qué recuentos muestran las demás opciones de ese mismo filtro? → A: Cada grupo se cuenta con todos los filtros activos excepto el suyo; el total usa todos los filtros.
- Q: ¿Con cuánto retraso pueden reflejarse las ventas en "más vendidos" y las reseñas en "mejor valorados"? → A: Las ventas, hasta 1 hora; la valoración se ordena con el mismo valor que ya muestra el producto, sin retraso adicional (recomendada, aceptada en bloque).
- Q: ¿Cuánto tiempo se conservan los datos personales del boletín y del contacto? → A: Suscripción sin confirmar: se elimina a los 7 días; al darse de baja, el correo se elimina; mensajes de contacto: se eliminan a los 24 meses (recomendada, aceptada en bloque).
- Q: ¿Cómo indica el cliente el motivo de una devolución? → A: Un motivo de una lista fija más un comentario opcional de hasta 1.000 caracteres (recomendada, aceptada en bloque).
- Q: ¿Cómo decide el frontend qué colecciones mostrar y en qué orden? → A: Cada colección tiene una posición que fija el administrador; el listado público se ordena por posición (recomendada, aceptada en bloque).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ordenar y filtrar el catálogo para el inicio (Priority: P1)

Un visitante quiere ver en el inicio y en el catálogo los títulos más vendidos, los mejor valorados, los próximos lanzamientos y las novedades del mes, y poder quedarse solo con lo que hay disponible para comprar.

**Why this priority**: Son cambios sobre el listado de productos que ya existe y completan las secciones principales del inicio. Es el primer paso del orden sugerido.

**Independent Test**: Con productos con ventas, reseñas, fechas de publicación y stock distintos, pedir el listado con cada orden y filtro nuevo y comprobar el orden y el contenido devueltos.

**Acceptance Scenarios**:

1. **Given** tres productos publicados con 10, 3 y 0 unidades vendidas en los últimos 30 días, **When** un visitante pide el catálogo ordenado por más vendidos, **Then** aparecen en ese orden (10, 3, 0).
2. **Given** un producto con 50 unidades vendidas hace 40 días y ninguna después, **When** se ordena por más vendidos, **Then** cuenta como 0 ventas.
3. **Given** un producto con valoración media 5 y 1 reseña, y otro con media 4,5 y 12 reseñas, **When** se ordena por mejor valorados, **Then** el de 12 reseñas va antes, porque el primero no alcanza el mínimo de reseñas.
4. **Given** productos con fecha de publicación en el mes actual, en el siguiente y en el pasado, **When** se filtra con fecha de publicación desde el día 1 hasta el último día del mes actual, **Then** solo aparecen los del mes actual.
5. **Given** un producto con stock 0 y otro con stock 4, **When** se filtra por solo disponibles, **Then** solo aparece el de stock 4.
6. **Given** cualquier listado, **When** se combina un orden nuevo con los filtros que ya existen (texto, género, autor, editorial, serie, tipo, precio), **Then** se aplican todos a la vez.

---

### User Story 2 - Disponibilidad y recuentos en el listado (Priority: P1)

El frontend quiere marcar "Agotado" en las tarjetas y mostrar cuántos títulos hay por género, autor, editorial y serie (y el total, "3.200 títulos") sin hacer consultas extra por página.

**Why this priority**: Evita una segunda consulta por cada página del catálogo y permite filtros con recuento, habituales en una tienda profesional.

**Independent Test**: Pedir una página del catálogo y comprobar que cada producto indica si está disponible; pedir los recuentos con y sin filtros y compararlos con el número de resultados del listado con esos mismos filtros.

**Acceptance Scenarios**:

1. **Given** una página con productos con y sin stock, **When** se pide el listado, **Then** cada producto indica si está disponible, de forma coherente con la consulta de disponibilidad que ya existe.
2. **Given** 7 productos publicados del género Shōnen y 2 no publicados, **When** se piden los recuentos sin filtros, **Then** Shōnen muestra 7.
3. **Given** un filtro de editorial activo, **When** se piden los recuentos con ese filtro, **Then** el recuento de cada género cuenta solo los productos de esa editorial, y el total coincide con el total del listado con el mismo filtro.
4. **Given** el filtro de género Shōnen activo, **When** se piden los recuentos, **Then** cada género muestra cuántos productos tendría si se eligiera él en lugar de Shōnen (con los demás filtros activos), mientras editoriales, autores y series cuentan solo dentro de Shōnen.

---

### User Story 3 - Fichas de autor y de editorial (Priority: P1)

Un visitante abre la página de un autor o de una editorial y ve su nombre, biografía o descripción e imagen, junto a sus títulos (listado ya filtrable por autor o editorial). El administrador mantiene esos datos.

**Why this priority**: Las páginas de autor y de editorial forman parte del catálogo profesional; hoy solo existen los listados de nombres.

**Independent Test**: Como administrador, completar la biografía e imagen de un autor; como visitante, pedir su ficha y comprobar los datos; pedir la ficha de un identificador inexistente y recibir "no encontrado".

**Acceptance Scenarios**:

1. **Given** un autor con biografía e imagen, **When** un visitante pide su ficha, **Then** recibe nombre, biografía, imagen y número de títulos publicados.
2. **Given** un autor sin biografía ni imagen, **When** se pide su ficha, **Then** recibe el nombre y esos campos vacíos, sin error.
3. **Given** un identificador que no existe, **When** se pide la ficha, **Then** recibe "no encontrado".
4. **Given** un administrador, **When** guarda una imagen con una dirección que no es https, **Then** se rechaza con un error de validación.

---

### User Story 4 - Sugerencias de búsqueda y productos relacionados (Priority: P1)

Mientras escribe en el buscador de la cabecera, un visitante ve sugerencias de títulos, autores y series. En la ficha de un producto ve otros productos relacionados.

**Why this priority**: Reduce búsquedas sin resultado y aumenta las páginas vistas por visita. Tercer paso del orden sugerido.

**Independent Test**: Escribir un prefijo y comprobar que se devuelven títulos, autores y series que coinciden; abrir un producto de una serie y comprobar que los relacionados empiezan por otros tomos de esa serie.

**Acceptance Scenarios**:

1. **Given** el texto "one", **When** se piden sugerencias, **Then** se devuelven por separado hasta 5 títulos publicados, 5 autores y 5 series que coinciden, sin distinguir mayúsculas ni tildes.
2. **Given** un texto de menos de 2 caracteres, **When** se piden sugerencias, **Then** se devuelve una lista vacía, sin error.
3. **Given** el tomo 3 de una serie con 5 tomos publicados, **When** se piden sus relacionados, **Then** aparecen primero los otros tomos de la serie, luego otros títulos del mismo autor, luego del mismo género, sin repetir y sin incluir el propio producto.
4. **Given** un producto sin serie, sin otros títulos del autor y sin otros del género, **When** se piden sus relacionados, **Then** se devuelve una lista vacía.
5. **Given** un producto no publicado, **When** un visitante pide sus relacionados, **Then** recibe "no encontrado", igual que al pedir su ficha.

---

### User Story 5 - Ofertas (Priority: P2)

El administrador pone un producto en oferta durante un periodo. Los visitantes ven el precio anterior tachado, una etiqueta de oferta y pueden filtrar el catálogo por productos en oferta.

**Why this priority**: Habitual en comercio electrónico y mejora la conversión, pero requiere modelo de datos y administración nuevos.

**Independent Test**: Como administrador, crear una oferta vigente para un producto; comprobar que aparece con el filtro de ofertas y con precio anterior; avanzar el reloj tras el fin de la vigencia y comprobar que deja de estar en oferta.

**Acceptance Scenarios**:

1. **Given** una oferta vigente para un producto, **When** un visitante ve el producto en el listado o en su ficha, **Then** ve el precio de venta, el precio anterior y el fin de la vigencia.
2. **Given** una oferta cuyo periodo aún no empieza o ya terminó, **When** se ve el producto, **Then** no aparece como oferta.
3. **Given** productos con y sin oferta vigente, **When** se filtra por en oferta, **Then** solo aparecen los que tienen una oferta vigente.
4. **Given** un administrador, **When** intenta guardar una oferta con precio anterior menor o igual que el precio de venta, o con un fin anterior al inicio, **Then** se rechaza con un error de validación.
5. **Given** una oferta vigente, **When** un cliente añade el producto al carrito y crea el pedido, **Then** el carrito muestra el precio de venta y el pedido cobra el precio de venta vigente en el momento de crearse.
6. **Given** un producto en el carrito cuya oferta termina antes de crear el pedido, **When** el cliente crea el pedido, **Then** se cobra el precio normal y el carrito ya lo mostraba así al consultarlo.

---

### User Story 6 - Colecciones y destacados editoriales (Priority: P2)

El administrador crea colecciones con título, descripción, imagen y una lista ordenada de productos (por ejemplo, "Coleccionismo" o el bloque principal del inicio). Los visitantes las consultan por su identificador legible.

**Why this priority**: Permite al equipo editorial destacar contenido sin cambios de código.

**Independent Test**: Crear y publicar una colección con 3 productos; pedir el listado de colecciones y la colección por su identificador legible; comprobar el orden de los productos.

**Acceptance Scenarios**:

1. **Given** una colección publicada con 3 productos en un orden dado, **When** un visitante la pide por su identificador legible, **Then** recibe título, descripción, imagen y los productos en ese orden.
2. **Given** una colección con un producto que luego se retira de la publicación, **When** se pide la colección, **Then** ese producto no aparece.
3. **Given** una colección no publicada, **When** un visitante la pide, **Then** recibe "no encontrado"; **And** no aparece en el listado.
4. **Given** un administrador, **When** crea una colección con un identificador legible ya usado, **Then** recibe un conflicto.
5. **Given** tres colecciones publicadas con posiciones 2, 1 y 3, **When** un visitante pide el listado, **Then** las recibe en el orden 1, 2, 3.

---

### User Story 7 - Carrito sin sesión (Priority: P2)

Un visitante sin cuenta añade productos al carrito. Al iniciar sesión o registrarse, ese carrito se fusiona con el de su cuenta.

**Why this priority**: Exigir sesión para añadir al carrito es una de las mayores fuentes de abandono.

**Independent Test**: Como visitante, crear un carrito anónimo y añadir productos; iniciar sesión con un cliente que ya tiene carrito; comprobar el carrito fusionado y que el anónimo deja de existir.

**Acceptance Scenarios**:

1. **Given** un visitante sin sesión, **When** añade un producto, **Then** se crea un carrito anónimo identificado por una credencial opaca que solo él posee, y puede consultarlo, cambiar cantidades y quitar líneas con las mismas reglas que el carrito de un cliente.
2. **Given** un carrito anónimo con el producto A ×2 y un cliente con A ×1 y B ×1, **When** el visitante inicia sesión y, a continuación, presenta su carrito anónimo, **Then** el carrito del cliente queda con A ×3 y B ×1 (respetando el máximo por línea), y el carrito anónimo deja de existir.
3. **Given** una credencial de carrito anónimo inválida, caducada o ya fusionada, **When** se usa, **Then** se responde "no encontrado", sin revelar si existió.
4. **Given** un carrito anónimo, **When** se intenta pagar sin sesión, **Then** se exige iniciar sesión (no hay compra como invitado).
5. **Given** un carrito anónimo sin actividad durante 30 días, **When** pasa ese plazo, **Then** se elimina.

---

### User Story 8 - Galería de imágenes del producto (Priority: P2)

La ficha de producto muestra, además de la portada, imágenes adicionales (contraportada, interior) que el administrador mantiene.

**Why this priority**: Mejora la decisión de compra; cambio acotado.

**Independent Test**: Como administrador, guardar 3 imágenes adicionales en un orden; como visitante, ver la ficha y comprobar el orden y los textos alternativos.

**Acceptance Scenarios**:

1. **Given** un producto con 3 imágenes adicionales ordenadas, **When** se pide su ficha, **Then** se devuelven en ese orden, cada una con su dirección y texto alternativo, además de la portada.
2. **Given** un producto sin imágenes adicionales, **When** se pide su ficha, **Then** la lista está vacía.
3. **Given** un administrador, **When** guarda más de 10 imágenes o una dirección que no es https, **Then** se rechaza con un error de validación.

---

### User Story 9 - Boletín (Priority: P3)

Un visitante se suscribe al boletín con su correo desde el inicio o el pie de página, confirma la suscripción desde un correo y puede darse de baja con un enlace.

**Why this priority**: Fidelización complementaria.

**Independent Test**: Suscribir un correo, confirmar con el enlace recibido, darse de baja con el enlace de baja y comprobar cada estado.

**Acceptance Scenarios**:

1. **Given** un correo nuevo, **When** se suscribe, **Then** queda pendiente de confirmación y recibe un correo con un enlace de confirmación.
2. **Given** una suscripción pendiente, **When** se abre el enlace de confirmación válido, **Then** queda confirmada.
3. **Given** un correo ya suscrito (pendiente o confirmado), **When** se suscribe de nuevo, **Then** la respuesta es la misma que para un correo nuevo, sin revelar que ya existía, y no se duplica.
4. **Given** una suscripción confirmada, **When** se abre el enlace de baja, **Then** queda dada de baja, y el enlace sigue respondiendo con éxito si se usa otra vez.
5. **Given** muchas suscripciones desde el mismo origen en poco tiempo, **When** se supera el límite, **Then** se rechazan con "demasiadas solicitudes".
6. **Given** una suscripción pendiente con más de 7 días, **When** se usa su enlace de confirmación, **Then** no se confirma y la respuesta es genérica; **And** la suscripción se elimina.

---

### User Story 10 - Formulario de contacto (Priority: P3)

Un visitante envía un mensaje desde la página de contacto. El administrador consulta los mensajes y los marca como atendidos.

**Why this priority**: Complementario; hoy no hay canal de contacto.

**Independent Test**: Enviar un mensaje válido, comprobar que el administrador lo ve como pendiente y marcarlo como atendido.

**Acceptance Scenarios**:

1. **Given** nombre, correo, asunto y mensaje válidos, **When** un visitante envía el formulario, **Then** se registra como pendiente y recibe confirmación.
2. **Given** un mensaje vacío o un correo mal formado, **When** se envía, **Then** se rechaza con un error de validación por campo.
3. **Given** un administrador, **When** lista los mensajes, **Then** los ve paginados del más reciente al más antiguo, filtrables por estado, y puede marcar uno como atendido.
4. **Given** muchos envíos desde el mismo origen en poco tiempo, **When** se supera el límite, **Then** se rechazan con "demasiadas solicitudes".

---

### User Story 11 - Solicitud de devolución (Priority: P3)

Un cliente pide la devolución de un pedido entregado desde el detalle del pedido. El administrador la acepta o la rechaza.

**Why this priority**: Complementario; hoy solo existe el reembolso al cancelar un pedido.

**Independent Test**: Con un pedido entregado, crear una solicitud con líneas y motivo; como administrador, aceptarla, confirmar la recepción y comprobar el reembolso, el stock repuesto y el estado visible para el cliente; repetir la confirmación y comprobar que no se reembolsa dos veces.

**Acceptance Scenarios**:

1. **Given** un pedido propio entregado hace 10 días o menos, **When** el cliente solicita la devolución de algunas líneas con un motivo, **Then** se registra como pendiente y la ve en el detalle del pedido.
2. **Given** un pedido no entregado, entregado hace más de 10 días, o de otro cliente, **When** se solicita la devolución, **Then** se rechaza (conflicto en los dos primeros casos, "no encontrado" en el tercero).
3. **Given** un pedido con una solicitud no rechazada (pendiente, aceptada, reembolsada o con reembolso fallido), **When** se solicita otra para las mismas unidades, **Then** se rechaza con un conflicto.
4. **Given** una solicitud pendiente, **When** el administrador la rechaza con un comentario, **Then** queda rechazada, el cliente lo ve y las unidades pueden volver a solicitarse dentro del plazo.
5. **Given** una solicitud pendiente, **When** el administrador la acepta, **Then** queda esperando la recepción del producto, y el cliente lo ve.
6. **Given** una solicitud aceptada, **When** el administrador confirma la recepción, **Then** el sistema reembolsa por la pasarela el precio pagado de las unidades devueltas, repone su stock con el motivo DEVOLUCION en el historial de movimientos y la solicitud queda reembolsada.
7. **Given** una confirmación de recepción cuyo reembolso falla en la pasarela, **When** se procesa, **Then** el stock no se repone, la solicitud queda con reembolso fallido y el administrador puede reintentarlo; **And** un reintento o una confirmación repetida nunca reembolsa dos veces.

---

### Edge Cases

- Empates en "más vendidos" y "mejor valorados": se desempatan por fecha de alta descendente y luego por identificador, para que la paginación sea estable.
- Productos sin ventas o sin reseñas suficientes: aparecen al final del orden correspondiente, no se excluyen.
- Los pedidos cancelados o pendientes de pago no cuentan como ventas.
- Las reseñas ocultas no cuentan para la valoración ni para el mínimo de reseñas.
- Rango de fechas con inicio posterior al fin, o fecha mal formada: error de validación.
- `solo disponibles` falso o ausente: no filtra.
- Recuentos y sugerencias nunca cuentan ni muestran productos no publicados, ni autores, series o editoriales sin productos publicados.
- Una oferta solapada con otra del mismo producto: se rechaza con un conflicto.
- Un producto que se retira de la publicación desaparece de colecciones, relacionados, sugerencias y recuentos.
- Fusión de carritos que excede el stock disponible o el máximo por línea: la cantidad se ajusta al máximo permitido y la respuesta indica qué líneas se ajustaron.
- Enlaces de confirmación o baja del boletín manipulados o caducados: respuesta genérica, sin revelar si el correo existe.
- Volver a suscribir un correo pendiente reenvía el correo de confirmación como máximo 3 veces al día por correo, para que el formulario no sirva para inundar un buzón ajeno; los reenvíos de más se descartan sin cambiar la respuesta.
- Una solicitud de devolución con una cantidad mayor que la comprada en la línea: error de validación.

## Requirements *(mandatory)*

### Functional Requirements

**Descubrimiento del catálogo (P1)**

- **FR-001**: El listado público de productos MUST aceptar el orden "más vendidos", según las unidades vendidas en pedidos pagados (pagados, enviados o entregados) en los últimos 30 días, de mayor a menor. Las ventas MAY reflejarse con hasta 1 hora de retraso.
- **FR-002**: El listado MUST aceptar el orden "mejor valorados", según la valoración media de reseñas visibles, de mayor a menor; los productos con menos de 3 reseñas visibles van después de los que alcanzan el mínimo. El orden MUST usar la misma valoración que muestra cada producto.
- **FR-003**: El listado MUST aceptar un rango de fecha de publicación (desde y hasta, ambos opcionales e inclusivos).
- **FR-004**: El listado MUST aceptar el filtro "solo disponibles", que deja solo productos con stock mayor que 0.
- **FR-005**: Cada producto del listado MUST indicar si está disponible, con el mismo criterio que la consulta de disponibilidad existente.
- **FR-006**: El sistema MUST ofrecer recuentos de productos publicados por género, autor, editorial y serie, y el total, aceptando los mismos filtros que el listado. Cada grupo MUST contarse con todos los filtros activos excepto el de ese mismo grupo; el total MUST contarse con todos los filtros activos y coincidir con el total del listado. Cada grupo MUST devolver como máximo 50 opciones, de mayor a menor recuento (desempate por nombre); si el filtro de ese grupo está activo, su opción MUST aparecer aunque quede fuera de las 50 primeras.
- **FR-007**: El sistema MUST ofrecer sugerencias de búsqueda a partir de 2 caracteres: hasta 5 títulos publicados, 5 autores y 5 series que coinciden por prefijo de palabra, sin distinguir mayúsculas ni tildes.
- **FR-008**: El sistema MUST ofrecer hasta 12 productos relacionados con uno publicado: misma serie, luego mismo autor, luego mismo género; sin el propio producto, sin repetidos y solo publicados.
- **FR-009**: El sistema MUST ofrecer la ficha pública de un autor (nombre, biografía, imagen, número de títulos publicados) y de una editorial (nombre, descripción, imagen, número de títulos publicados).
- **FR-010**: El administrador MUST poder editar la biografía o descripción (hasta 2.000 caracteres) y la imagen (dirección https) de autores y editoriales.
- **FR-011**: Los órdenes y filtros nuevos MUST combinarse con los existentes y respetar los límites de paginación actuales; un valor de orden o filtro no válido MUST responder un error de validación.

**Comercio (P2)**

- **FR-012**: El administrador MUST poder crear, modificar y eliminar ofertas de un producto con precio de venta, precio anterior, inicio y fin; el precio anterior MUST ser mayor que el de venta y las ofertas de un mismo producto MUST NOT solaparse.
- **FR-013**: El listado y la ficha MUST mostrar, para un producto con oferta vigente, el precio de venta, el precio anterior y el fin de la vigencia; el listado MUST aceptar el filtro "en oferta".
- **FR-014**: La vigencia de una oferta MUST evaluarse con la hora actual del sistema en cada consulta, sin procesos manuales al inicio o fin.
- **FR-014a**: Durante la vigencia, el precio de venta de la oferta MUST ser el precio efectivo del producto en el catálogo, el carrito y el pedido; fuera de ella, el precio normal. El pedido MUST fijar el precio efectivo en el momento de crearse, y un pedido ya creado MUST NOT cambiar si la oferta empieza o termina después.
- **FR-015**: El administrador MUST poder crear, modificar, publicar, retirar y eliminar colecciones con identificador legible único, título, descripción, imagen, posición de visualización y una lista ordenada de productos (máximo 50).
- **FR-016**: Los visitantes MUST poder listar las colecciones publicadas, ordenadas por su posición, y consultar una por su identificador legible; los productos no publicados MUST NOT aparecer.
- **FR-017**: Un visitante sin sesión MUST poder crear un carrito anónimo y operar sobre él con las mismas reglas que el carrito de un cliente, usando una credencial opaca, no adivinable, que solo devuelve el sistema al crearlo.
- **FR-018**: Tras iniciar sesión o registrarse, el cliente MUST poder presentar la credencial de su carrito anónimo y el sistema MUST fusionarlo con el carrito del cliente (sumando cantidades y respetando máximos y stock) y eliminar el anónimo; repetir la fusión MUST NOT cambiar el carrito del cliente y MUST responder "no encontrado", porque el anónimo ya no existe.
- **FR-019**: Los carritos anónimos sin actividad durante 30 días MUST eliminarse automáticamente.
- **FR-020**: El administrador MUST poder mantener hasta 10 imágenes adicionales ordenadas por producto, cada una con dirección https y texto alternativo; la ficha pública MUST devolverlas en orden.

**Fidelización y contenido (P3)**

- **FR-021**: Un visitante MUST poder suscribirse al boletín con su correo; la suscripción MUST confirmarse con un enlace enviado por correo antes de considerarse activa.
- **FR-022**: Cada correo del boletín y el de confirmación MUST incluir un enlace de baja que funcione sin sesión; la baja MUST ser idempotente.
- **FR-023**: El administrador MUST poder listar las suscripciones confirmadas, paginadas.
- **FR-024**: Un visitante MUST poder enviar un mensaje de contacto con nombre, correo, asunto y mensaje (hasta 5.000 caracteres); el administrador MUST poder listarlos y marcarlos como atendidos.
- **FR-025**: Un cliente MUST poder solicitar la devolución de líneas de un pedido propio entregado hace 10 días o menos, con un motivo de una lista fija (producto dañado, producto equivocado, no corresponde a la descripción, arrepentimiento) y un comentario opcional de hasta 1.000 caracteres; MUST NOT poder solicitar más unidades que las compradas ni repetir unidades ya incluidas en una solicitud no rechazada (pendiente, aceptada, reembolsada o con reembolso fallido).
- **FR-026**: El administrador MUST poder listar las solicitudes de devolución y aceptarlas o rechazarlas con un comentario; el cliente MUST ver el estado en el detalle de su pedido.
- **FR-026a**: Una solicitud aceptada MUST quedar esperando la recepción. Al confirmarla, el administrador provoca, en este orden: el reembolso por la pasarela del precio pagado de las unidades devueltas y, solo si tiene éxito, la reposición de su stock con un motivo nuevo DEVOLUCION (`RETURN` en el código) en el historial de movimientos de la feature 005 (con el identificador del pedido, como los movimientos de orden).
- **FR-026b**: El reembolso de una devolución MUST ser idempotente: confirmaciones repetidas o reintentos MUST NOT reembolsar ni reponer stock dos veces. Si la pasarela falla, la solicitud MUST quedar con reembolso fallido, sin reponer stock, y el administrador MUST poder reintentarlo.
- **FR-026c**: La suma reembolsada por devoluciones de un pedido MUST NOT superar el importe pagado del pedido.
- **FR-027**: Las suscripciones al boletín, los mensajes de contacto, la creación de carritos anónimos y las sugerencias de búsqueda MUST tener un límite de solicitudes por origen: 5 por hora para el boletín (suscripción, confirmación y baja) y para el contacto, 20 por hora para la creación de carritos anónimos, y el límite general existente (120 por minuto) para las sugerencias.
- **FR-028**: Las respuestas de suscripción al boletín y de uso de credenciales o enlaces MUST NOT revelar si un correo o carrito existe.
- **FR-028a**: El enlace de confirmación del boletín MUST caducar a los 7 días y las suscripciones sin confirmar MUST eliminarse a los 7 días. Al darse de baja, el correo MUST eliminarse; el enlace de baja MUST seguir respondiendo con éxito. Los mensajes de contacto MUST eliminarse a los 24 meses de su envío.

**Transversales**

- **FR-029**: Todo cambio MUST mantener la compatibilidad de la API 1.1.0: los campos y parámetros nuevos son aditivos y los clientes existentes siguen funcionando sin cambios.
- **FR-030**: Los datos semilla MUST incluir al menos un ejemplo de cada estado y flujo nuevo (ventas recientes, reseñas por encima y por debajo del mínimo, próximos lanzamientos, oferta vigente, futura y vencida, colección publicada y no publicada, autor y editorial con ficha completa, producto con galería, carrito anónimo, suscripción pendiente, confirmada y dada de baja, mensaje de contacto pendiente y atendido, solicitud de devolución pendiente, rechazada, aceptada, reembolsada y con reembolso fallido), y el catálogo de escenarios semilla MUST documentarlos.
- **FR-031**: La documentación pública de la API MUST describir cada parámetro, campo y operación nuevos, y su versión MUST subir de versión menor.

### Key Entities

- **Ventas recientes de un producto**: unidades vendidas en pedidos pagados dentro de los últimos 30 días; se deriva de los pedidos.
- **Ficha de autor / editorial**: datos de presentación (biografía o descripción, imagen) añadidos a autores y editoriales existentes.
- **Oferta**: producto, precio de venta, precio anterior, inicio, fin; vigente cuando la hora actual está en el periodo.
- **Colección**: identificador legible único, título, descripción, imagen, posición de visualización, estado de publicación y lista ordenada de productos.
- **Carrito anónimo** (en el plan, las tareas y la API: carrito de invitado, *guest cart*): carrito sin cliente, identificado por una credencial opaca, con fecha de última actividad; se fusiona o caduca.
- **Imagen de producto**: producto, posición, dirección, texto alternativo.
- **Suscripción al boletín**: correo, estado (pendiente, confirmada, dada de baja), fechas de alta, confirmación y baja; el correo se elimina al darse de baja.
- **Mensaje de contacto**: nombre, correo, asunto, mensaje, estado (pendiente, atendido), fecha.
- **Solicitud de devolución**: pedido, líneas y cantidades, motivo (lista fija), comentario del cliente, estado (pendiente, rechazada, aceptada —esperando recepción—, reembolsada, reembolso fallido), comentario del administrador, importe reembolsado, referencia del reembolso en la pasarela, fechas.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Las cuatro secciones del inicio (más vendidos, mejor valorados, próximos lanzamientos, novedades del mes) se cargan, cada una, con una sola consulta al catálogo.
- **SC-002**: Una página del catálogo con indicación de agotado y filtros con recuento se muestra con 2 consultas como máximo, frente a 1 + 1 por página hoy.
- **SC-003**: Las sugerencias de búsqueda responden en menos de 300 ms en el 95 % de los casos con el catálogo semilla, para que se perciban mientras se escribe.
- **SC-004**: El 100 % de los recuentos coinciden con el total del listado con los mismos filtros en las pruebas de aceptación.
- **SC-005**: Un visitante puede añadir al carrito, iniciar sesión y conservar el 100 % de sus productos (dentro de los límites de stock y cantidad).
- **SC-006**: Una oferta empieza y termina de mostrarse en la hora exacta de su vigencia, sin intervención del administrador.
- **SC-007**: Los clientes existentes de la API 1.1.0 siguen pasando sus pruebas sin cambios.
- **SC-008**: La semilla completa carga sin errores y muestra al menos un ejemplo de cada estado nuevo.

## Assumptions

- "Más vendidos" usa una ventana fija de 30 días y cuenta unidades, no importes; los pedidos pendientes de pago y cancelados no cuentan. Se admite un retraso de hasta 1 hora en reflejar las ventas.
- El mínimo para "mejor valorados" es de 3 reseñas visibles.
- Los recuentos se ofrecen con los mismos filtros del listado (opción de facetas del documento de origen), con cada grupo excluyendo su propio filtro, lo que también cubre el total del inicio.
- Las sugerencias usan coincidencia por prefijo de palabra; la búsqueda completa de la feature 031 no cambia.
- Los relacionados se basan en el catálogo (serie, autor, género); "quienes compraron esto también compraron" queda fuera de esta feature.
- Las imágenes (autor, editorial, colección, galería) son direcciones https externas, igual que la portada actual; no se suben archivos.
- No hay compra como invitado: el carrito anónimo exige iniciar sesión para pagar. El carrito anónimo caduca a los 30 días sin actividad.
- El boletín usa doble confirmación (práctica habitual y exigible para comunicaciones comerciales); el envío de campañas queda fuera: esta feature solo gestiona suscripciones.
- El plazo de devolución es de 10 días desde la entrega, contados desde el estado "entregado" de la feature 029.
- Los mensajes de contacto no se reenvían por correo al equipo; se consultan desde la administración.
- La moneda sigue siendo CLP sin decimales y los cupones siguen fuera del alcance.
