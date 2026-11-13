# Feature Specification: Performance & Caching del catálogo

**Feature Branch**: `025-catalog-caching-performance`

**Created**: 2026-11-13

**Status**: Draft

**Input**: User description: "Performance & Caching: Caché del catálogo, pruebas de carga, revisión de índices"

## Contexto

El catálogo público (features 003 y 004) es la parte más leída de la tienda: todo visitante, con o sin cuenta, lista, busca y filtra productos, abre su detalle y carga los menús de filtros (géneros, autores, editoriales y series). Desde la feature 023 cada tarjeta y cada detalle incluyen además el resumen de calificaciones. Hoy cada una de esas lecturas consulta la base de datos, aunque el catálogo cambia pocas veces al día y las mismas páginas se piden una y otra vez.

La feature 003 fijó un objetivo de rendimiento medido con **un solo cliente y peticiones secuenciales** (SC-002 de 003) y dejó fuera la concurrencia. Ninguna feature ha medido todavía cómo se comporta la tienda con muchos visitantes a la vez, ni se ha revisado de forma conjunta si los índices de la base de datos acompañan a las consultas que hoy se hacen.

Esta feature:

1. **Guarda en caché** las lecturas públicas del catálogo, para que las páginas repetidas no vuelvan a consultar la base de datos, sin que un visitante vea nunca datos que ya no son ciertos.
2. Añade **pruebas de carga** repetibles que miden la tienda con visitantes concurrentes y dejan un informe comparable entre versiones.
3. **Revisa los índices** de la base de datos frente a las consultas reales, añade los que faltan y retira los que sobran.

**Reglas heredadas** que esta feature reutiliza sin cambiarlas:

- Solo los productos PUBLICADOS son visibles en el catálogo público; uno no publicado responde igual que uno inexistente (features 003 y 004).
- Las lecturas del catálogo y de las reseñas públicas son anónimas; las rutas de administración exigen el rol ADMIN (constitución, principio V).
- La disponibilidad de stock se consulta en su propia ruta pública y cambia con cada reserva y ajuste (feature 005).
- El resumen de calificaciones cambia cuando cambian las reseñas visibles del producto (feature 023).
- Todo listado se pagina con tamaño máximo de página (constitución, principio IV).
- Las métricas expuestas tienen dimensiones finitas y sin datos personales (constitución, Higiene Operacional).

## Clarifications

### Session 2026-11-13

- Q: ¿Qué recorridos cubre la prueba de carga? → A: La navegación del catálogo y el flujo de compra del cliente autenticado (carrito, checkout y orden con pago simulado); el resto de rutas de cliente queda fuera (User Story 3, FR-012, FR-016). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Cómo trata la prueba de carga el límite de peticiones por IP de la feature 020? → A: Lo eleva solo en el entorno de la prueba con las variables `MANGATECA_RATE_LIMIT_*` existentes; los valores por defecto y la protección no cambian (FR-011). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿La prueba de carga forma parte de la suite habitual de tests? → A: No; se ejecuta bajo demanda, fuera del build habitual. La frescura de la caché (User Story 2) sí se comprueba en la suite habitual (FR-010a, FR-011). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Se puede desactivar la caché por configuración? → A: Sí, con un interruptor activado por defecto; con la caché desactivada todo responde igual desde la base de datos, y así se obtiene el informe de referencia (FR-010b, FR-015). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Qué índices puede retirar la revisión? → A: Solo los duplicados (cubiertos por otro índice) y los que ninguna consulta revisada usa; nunca los que sostienen claves primarias ni restricciones de unicidad (FR-017). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Pueden el carrito, el checkout y otros módulos leer el catálogo desde la caché? → A: No; la caché sirve solo a las lecturas públicas HTTP del catálogo; las lecturas internas de otros módulos (precio y estado en carrito, checkout y órdenes, entre otros) siempre usan datos actuales (FR-008). (Respuesta recomendada aceptada por el usuario.)

## Actores

- **Visitante**: cualquier persona, con o sin cuenta, que lee el catálogo público.
- **Cliente**: usuario con rol CUSTOMER que compra; en la prueba de carga lo simulan clientes de prueba.
- **Administrador**: usuario con rol ADMIN; sus cambios en el catálogo y en las reseñas deben verse en el catálogo público.
- **Equipo de desarrollo**: ejecuta las pruebas de carga, lee sus informes y mantiene los índices.
- **Operador**: observa el comportamiento de la caché en las métricas de la aplicación.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Navegar el catálogo sin esperas aunque haya muchos visitantes (Priority: P1)

Un visitante entra en la tienda, recorre las páginas del listado, aplica filtros habituales y abre el detalle de varios productos. Las páginas que otros visitantes ya pidieron poco antes le llegan sin consultar la base de datos, y lo que ve es exactamente lo mismo que vería sin caché.

**Why this priority**: es la lectura más frecuente de la tienda y la que más carga genera; el resto de la feature mide o apoya este beneficio.

**Independent Test**: se pide dos veces la misma página del listado, el mismo detalle y el mismo menú de filtros; la segunda respuesta es idéntica a la primera y no genera consultas a la base de datos.

**Acceptance Scenarios**:

1. **Given** un catálogo con productos publicados, **When** dos visitantes piden la misma página del listado con los mismos filtros, orden y tamaño, **Then** ambos reciben respuestas idénticas y solo la primera consulta la base de datos.
2. **Given** un producto publicado, **When** se pide su detalle por segunda vez, **Then** la respuesta es idéntica a la primera y no consulta la base de datos.
3. **Given** el menú de géneros, autores, editoriales o series ya pedido, **When** se pide de nuevo la misma página, **Then** se responde sin consultar la base de datos.
4. **Given** un visitante anónimo y un cliente autenticado, **When** piden la misma lectura pública, **Then** reciben la misma respuesta (la caché no distingue usuarios porque el contenido no depende de quién lo pide).
5. **Given** una petición con parámetros inválidos, **When** se envía, **Then** recibe el mismo error que hoy y nada se guarda en caché.

---

### User Story 2 - Ver siempre los cambios del catálogo al instante (Priority: P1)

Un administrador cambia el precio de un producto, lo despublica, corrige su ficha, renombra un género o modera una reseña. El siguiente visitante que pide cualquier lectura afectada ve ya el cambio: la caché nunca muestra un precio anterior, un producto retirado ni una calificación desactualizada.

**Why this priority**: una caché que sirve datos falsos es peor que no tener caché; mostrar un precio o un producto que ya no es válido rompe la confianza y la coherencia con el carrito.

**Independent Test**: se pide una lectura para llenar la caché, un administrador aplica un cambio que la afecta y se vuelve a pedir; la respuesta refleja el cambio.

**Acceptance Scenarios**:

1. **Given** el detalle y el listado de un producto en caché, **When** un administrador cambia su precio, **Then** la siguiente lectura del detalle y de cualquier página del listado donde aparece muestra el precio nuevo.
2. **Given** un producto publicado en caché, **When** un administrador lo despublica, **Then** la siguiente petición de su detalle responde "no encontrado" y el producto deja de aparecer en listados, volúmenes de su serie y búsquedas.
3. **Given** un producto en borrador, **When** un administrador lo publica, **Then** aparece en las lecturas siguientes del listado, de su serie y de los menús de filtros que antes no lo incluían.
4. **Given** un género, autor, editorial o serie en caché, **When** un administrador lo modifica o elimina, **Then** las lecturas siguientes de los menús, listados y detalles afectados reflejan el cambio.
5. **Given** el resumen de calificaciones de un producto en caché, **When** cambia una reseña suya de forma que altera el resumen, **Then** la siguiente lectura del detalle y del listado muestra el resumen nuevo.
6. **Given** cualquier lectura en caché, **When** se consulta la disponibilidad de stock de un producto, **Then** la disponibilidad es siempre la actual (no se guarda en caché).

---

### User Story 3 - Medir la tienda con visitantes concurrentes (Priority: P2)

El equipo de desarrollo ejecuta con una sola orden una prueba de carga que simula muchos visitantes a la vez recorriendo la tienda: la mayoría navega el catálogo y una parte, con sesión de cliente, añade productos al carrito, confirma la orden y la paga con la pasarela simulada. Al terminar obtiene un informe con tiempos de respuesta por tipo de petición, errores y rendimiento, y lo compara con el de una ejecución anterior.

**Why this priority**: sin una medición repetible no se puede demostrar que la caché y los índices mejoran algo, ni detectar una regresión en versiones futuras.

**Independent Test**: se prepara el entorno local con el volumen de datos de la prueba, se ejecuta la prueba de carga y se obtiene un informe que indica si se cumplen los objetivos.

**Acceptance Scenarios**:

1. **Given** el entorno local con el volumen de datos de la prueba cargado, **When** el equipo ejecuta la prueba de carga, **Then** obtiene un informe con percentiles de tiempo de respuesta, tasa de errores y peticiones por segundo, por tipo de petición.
2. **Given** dos informes de ejecuciones distintas, **When** el equipo los compara, **Then** puede ver por tipo de petición si la nueva versión es más rápida o más lenta.
3. **Given** que algún objetivo de rendimiento no se cumple, **When** termina la prueba, **Then** el informe lo señala de forma explícita y la ejecución termina con resultado de fallo.
4. **Given** la prueba de carga, **When** se ejecuta, **Then** no modifica los datos semilla funcionales ni deja datos que alteren otros escenarios.
5. **Given** productos con pocas unidades que muchos clientes de prueba intentan comprar a la vez, **When** termina la prueba, **Then** ningún producto vende más unidades de las que tenía, el stock final cuadra con las unidades vendidas y reservadas, y cada cliente que no consigue unidades recibe el error de stock insuficiente de siempre, nunca un error del servidor.

---

### User Story 4 - Índices que acompañan a las consultas reales (Priority: P2)

El equipo revisa las consultas que hace la aplicación frente a los índices de la base de datos. Añade los índices que faltan para las consultas frecuentes o lentas, retira los duplicados o sin uso, y deja documentado el resultado de la revisión para que las features futuras partan de él.

**Why this priority**: la caché reduce las lecturas repetidas, pero la primera lectura, las búsquedas variadas y las rutas no cacheadas siguen dependiendo de los índices.

**Independent Test**: con el volumen de datos de la prueba cargado, cada consulta revisada se ejecuta sin recorrer tablas grandes completas, y el documento de revisión enumera cada índice añadido o retirado con su motivo.

**Acceptance Scenarios**:

1. **Given** el volumen de datos de la prueba, **When** se ejecuta cada consulta frecuente revisada, **Then** ninguna recorre por completo una tabla grande cuando existe un filtro selectivo.
2. **Given** un índice duplicado o que ninguna consulta usa, **When** termina la revisión, **Then** se retira y el documento registra el motivo.
3. **Given** la revisión terminada, **When** un desarrollador la consulta, **Then** encuentra por cada tabla revisada sus consultas frecuentes, los índices que las sirven y las decisiones tomadas.

---

### User Story 5 - Observar la caché en funcionamiento (Priority: P3)

El operador ve en las métricas de la aplicación cuántas lecturas del catálogo se sirven desde la caché y cuántas consultan la base de datos, y cuánto ocupa la caché.

**Why this priority**: permite confirmar en marcha que la caché aporta lo esperado y detectar si deja de hacerlo; no cambia lo que ve el visitante.

**Independent Test**: tras varias lecturas repetidas, las métricas muestran aciertos y fallos de caché por tipo de lectura del catálogo.

**Acceptance Scenarios**:

1. **Given** varias lecturas repetidas del catálogo, **When** el operador consulta las métricas, **Then** ve aciertos, fallos y tamaño de la caché por tipo de lectura.
2. **Given** las métricas de caché, **When** se inspeccionan sus dimensiones, **Then** solo contienen valores de un conjunto finito y ningún dato personal ni texto de búsqueda.

---

### Edge Cases

- Una búsqueda con texto libre poco común se pide una sola vez: la caché no debe crecer sin límite con combinaciones que nunca se repiten; al llegar a su límite, descarta primero lo menos usado.
- La caché se vacía o la aplicación se reinicia: las lecturas siguen funcionando con los mismos resultados, solo más lentas hasta que se vuelve a llenar.
- Un cambio de administración falla o se deshace (por ejemplo, conflicto de versión): la caché no debe reflejar un cambio que no llegó a guardarse.
- Una lectura en curso y un cambio de administración ocurren a la vez: tras completarse el cambio, ninguna lectura posterior devuelve el dato anterior.
- Muchos visitantes piden a la vez una página que acaba de salir de la caché: la aplicación sigue respondiendo correctamente aunque varias peticiones consulten la base de datos.
- Un producto pasa de PUBLICADO a DESPUBLICADO y vuelve a PUBLICADO: cada paso se refleja en la lectura siguiente.
- Una página más allá de la última se pide repetidamente: responde la página vacía de siempre, también desde caché.
- Las rutas de administración del catálogo y la disponibilidad de stock nunca se sirven desde caché.
- Un producto despublicado o con precio nuevo que sigue en el carrito de un cliente: el carrito y el checkout ven el estado y el precio actuales, nunca los de la caché.
- La prueba de carga se lanza sin elevar el límite de peticiones: el informe muestra respuestas `429` y no cumple los objetivos; la documentación indica cómo configurarlo.

## Requirements *(mandatory)*

### Functional Requirements

**Caché del catálogo**

- **FR-001**: El sistema MUST servir desde caché las lecturas públicas del catálogo: listado, búsqueda y filtros de productos; detalle de producto; listado y detalle de series y volúmenes de una serie; y los listados de géneros, autores y editoriales.
- **FR-002**: Una respuesta servida desde caché MUST ser idéntica en contenido, forma y código de estado a la que se obtendría consultando la base de datos en ese momento.
- **FR-003**: Todo cambio guardado que afecte a una lectura pública del catálogo MUST verse en la siguiente lectura afectada que empiece después de completarse el cambio. Esto incluye: crear, reemplazar, publicar, despublicar y eliminar productos; crear, modificar y eliminar géneros, autores, editoriales y series; y todo cambio de reseñas que altere el resumen de calificaciones.
- **FR-004**: Un cambio que no llega a guardarse (rechazado, en conflicto o deshecho) MUST NOT alterar lo que devuelve la caché.
- **FR-005**: Un producto no publicado MUST NOT devolverse desde caché en ninguna lectura pública; su detalle MUST responder igual que uno inexistente.
- **FR-006**: La caché MUST NOT depender de la identidad de quien pide: la misma lectura pública devuelve lo mismo a visitantes anónimos y a usuarios autenticados, y ninguna respuesta cacheada contiene datos de un usuario concreto.
- **FR-007**: Las peticiones con parámetros inválidos y los errores MUST responderse como hoy y MUST NOT guardarse en caché.
- **FR-008**: La disponibilidad de stock, las rutas de administración y cualquier ruta que dependa del usuario autenticado MUST NOT servirse desde caché. La caché MUST servir solo a las lecturas públicas HTTP del catálogo de FR-001; las lecturas del catálogo que hacen otros módulos (precio y estado de publicación en carrito, checkout y órdenes, entre otras) MUST usar siempre datos actuales.
- **FR-009**: La caché MUST tener un tamaño máximo acotado; al alcanzarlo MUST descartar primero las entradas menos usadas. Cada entrada MUST además caducar tras un tiempo máximo, como red de seguridad adicional a la invalidación de FR-003.
- **FR-010**: Si la caché se vacía o no está disponible, todas las lecturas MUST seguir respondiendo correctamente desde la base de datos.
- **FR-010a**: La suite habitual de tests MUST comprobar de forma automática los escenarios de frescura de la User Story 2.
- **FR-010b**: La caché MUST poder desactivarse por configuración y MUST estar activada por defecto. Con la caché desactivada, todas las lecturas MUST responder igual que con ella, consultando la base de datos.

**Pruebas de carga**

- **FR-011**: El proyecto MUST incluir una prueba de carga repetible que el equipo ejecuta bajo demanda, con una sola orden documentada, contra el entorno local, con un número configurable de visitantes concurrentes y una duración configurable. La prueba de carga MUST NOT formar parte del build ni de la suite habitual de tests. MUST ejecutarse con el límite de peticiones elevado solo en su entorno, mediante las variables `MANGATECA_RATE_LIMIT_*` existentes, y su documentación MUST indicar los valores usados; los valores por defecto del límite MUST NOT cambiar.
- **FR-012**: La prueba de carga MUST simular una mezcla realista de dos recorridos: la navegación del catálogo (listado, búsqueda, filtros, detalle, volúmenes de serie y menús de filtros) y el flujo de compra de clientes autenticados (añadir al carrito, confirmar la orden y pagarla con la pasarela simulada). MUST usar parámetros variados (páginas, filtros, búsquedas, productos y clientes distintos), no una misma petición repetida, e incluir productos con poco stock que varios clientes intentan comprar a la vez. La proporción de visitantes de cada recorrido MUST ser configurable.
- **FR-013**: La prueba de carga MUST producir un informe con, por tipo de petición: percentiles 50, 95 y 99 del tiempo de respuesta, tasa de errores y peticiones por segundo; y MUST terminar con resultado de fallo si no se cumple algún objetivo de los criterios de éxito.
- **FR-014**: El proyecto MUST incluir una forma documentada de preparar el volumen de datos de la prueba de carga (productos publicados con stock, clientes de prueba con dirección de envío y su forma de obtener sesión), separada de los datos semilla funcionales, que no altere los escenarios semilla existentes. Las órdenes, reservas y movimientos de stock que genera la prueba MUST poder descartarse para repetirla desde el mismo punto de partida.
- **FR-014a**: Al terminar la prueba de carga, el informe MUST verificar que ningún producto vendió o reservó más unidades de las que tenía y que el stock final cuadra con las unidades vendidas y reservadas.
- **FR-015**: Los informes de la prueba de carga MUST poder compararse entre ejecuciones; el documento de la feature MUST registrar el informe de referencia, obtenido con la caché desactivada (FR-010b) y antes de la revisión de índices, y el informe con caché e índices revisados.

**Revisión de índices**

- **FR-016**: El equipo MUST revisar frente a los índices existentes, con el volumen de datos de la prueba cargado, las consultas de los dos recorridos de la prueba de carga (catálogo, resumen de calificaciones, carrito, órdenes, pagos e inventario) y las consultas frecuentes del resto de módulos.
- **FR-017**: La revisión MUST añadir los índices que falten para las consultas revisadas y MUST retirar los índices duplicados (cubiertos por otro índice) o que ninguna consulta revisada usa, siempre mediante cambios de esquema versionados. Los índices que sostienen claves primarias o restricciones de unicidad MUST NOT retirarse.
- **FR-018**: El resultado de la revisión MUST documentarse: por tabla revisada, sus consultas frecuentes, el índice que sirve cada una y cada índice añadido o retirado con su motivo.

**Observabilidad**

- **FR-019**: El sistema MUST exponer en sus métricas, por tipo de lectura del catálogo, los aciertos, los fallos, los descartes y el número de entradas de la caché.
- **FR-020**: Las métricas de caché MUST tener dimensiones de un conjunto finito de valores y MUST NOT contener datos personales, identificadores de producto ni textos de búsqueda.

### Key Entities

- **Entrada de caché del catálogo**: una respuesta pública del catálogo guardada para una combinación concreta de parámetros (ruta, filtros, texto de búsqueda, orden, página y tamaño, o identificador). No es un dato de negocio: puede perderse en cualquier momento sin consecuencias funcionales.
- **Informe de carga**: resultado de una ejecución de la prueba de carga: fecha, versión, configuración (visitantes, duración, mezcla) y, por tipo de petición, percentiles, errores y rendimiento, con el veredicto frente a los objetivos.
- **Revisión de índices**: documento que registra por tabla las consultas frecuentes, los índices que las sirven y las decisiones de añadir o retirar índices con su motivo.

## Success Criteria *(mandatory)*

### Measurable Outcomes

Condiciones de medición comunes: entorno local de desarrollo, catálogo de 10.000 productos publicados con el volumen de datos de la prueba de carga, caché llena tras un periodo de calentamiento.

- **SC-001**: Con 100 visitantes concurrentes durante 10 minutos, el 95 % de las peticiones de lectura del catálogo responde en menos de 300 ms y el 99 % en menos de 800 ms.
- **SC-002**: En la misma prueba, la tasa de errores es menor que el 0,1 % y ninguna respuesta es un error del servidor.
- **SC-003**: Con la caché caliente, una página del listado, un detalle o un menú de filtros ya pedidos responden en menos de 50 ms en el 95 % de los casos, y al menos el 80 % de las lecturas del catálogo de la mezcla de la prueba se sirven sin consultar la base de datos.
- **SC-004**: Frente al informe de referencia sin caché, la mezcla de lectura del catálogo reduce al menos un 70 % las consultas a la base de datos y al menos un 50 % el percentil 95 del tiempo de respuesta.
- **SC-005**: El 100 % de los cambios de catálogo y de reseñas de los escenarios de aceptación de la User Story 2 se ven en la siguiente lectura afectada.
- **SC-006**: Con la caché vacía, el objetivo de la feature 003 se sigue cumpliendo: el 95 % de las consultas de listado con un solo cliente responde en menos de 500 ms.
- **SC-007**: Con el volumen de datos de la prueba, ninguna consulta revisada recorre por completo una tabla de más de 10.000 filas cuando existe un filtro selectivo, y la revisión no deja índices duplicados.
- **SC-008**: En la prueba de SC-001, con el 20 % de los visitantes en el flujo de compra, el 95 % de las peticiones de ese flujo responde en menos de 1 s y ninguna es un error del servidor.
- **SC-009**: Tras la prueba de carga, el 100 % de los productos mantiene un stock coherente: ninguno vende ni reserva más unidades de las que tenía, incluidos los de poco stock disputados por varios clientes a la vez.

## Assumptions

- La aplicación se despliega como un único monolito con una sola instancia; la coherencia de la caché entre varias instancias queda fuera de esta feature y se tratará si se despliegan varias.
- La caché es interna a la aplicación. Las cabeceras de caché HTTP para navegadores o CDN (validación condicional, tiempos de vida en el cliente) quedan fuera de esta feature.
- Los volúmenes de referencia (10.000 productos publicados, 100 visitantes concurrentes) continúan los de la feature 003 y son estimaciones razonables para una tienda especializada; la prueba los permite ajustar.
- Los objetivos se miden en el entorno local de desarrollo; el rendimiento en una infraestructura de producción queda fuera.
- La disponibilidad de stock no se cachea porque cambia con cada reserva y ajuste; la frecuencia y forma en que el frontend la pide no cambia.
- La caducidad máxima por entrada de FR-009 es una red de seguridad; la frescura la garantiza la invalidación de FR-003, no la caducidad.
- Esta feature no añade entidades de negocio, estados ni motivos, por lo que los escenarios semilla funcionales no cambian; el volumen de datos de la prueba de carga es independiente de ellos. La verificación que carga la semilla completa debe seguir pasando.
- Si la caché o la prueba de carga requieren una dependencia externa nueva, se justificará en un ADR según la constitución (principio III), priorizando capacidades nativas.
- No cambia ningún contrato HTTP público: rutas, parámetros, respuestas y errores quedan iguales.
- El pago de la prueba de carga usa la pasarela simulada existente (feature 007); no interviene ningún tercero real.
- Lista de deseos, avisos, reseñas, perfil y rutas de administración quedan fuera de la prueba de carga; sus consultas frecuentes entran igualmente en la revisión de índices (FR-016).
- La prueba de carga mide y señala problemas de concurrencia en la compra; si aparece uno (por ejemplo, sobreventa), su corrección forma parte de esta feature solo si es necesaria para cumplir SC-008 y SC-009.
