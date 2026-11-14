# Feature Specification: Documentación pública de la API

**Feature Branch**: `026-public-api-docs`

**Created**: 2026-11-13

**Status**: Draft

**Input**: User description: "Public API Docs: OpenAPI publicado y versionado, con ejemplos"

## Contexto

La API de Mangateca ya describe su contrato en formato OpenAPI. La feature 011 dejó una copia versionada en el repositorio (`docs/api/openapi.json`, 65 rutas y 91 operaciones) y una verificación que falla si el contrato que genera la API se desvía de esa copia. La feature 020 decidió que la documentación interactiva y la descripción OpenAPI **no se sirven en producción** (FR-011a) y que la copia del repositorio es "la referencia para integradores".

Esa referencia hoy es difícil de usar por quien no trabaja dentro del proyecto:

- **No está publicada**: un integrador externo o el equipo del frontend debe clonar el repositorio o arrancar la API en local para leerla. No hay una dirección estable donde consultarla ni un proceso de publicación: el único flujo automatizado del repositorio es el análisis de dependencias.
- **No está versionada para el lector**: el contrato lleva la versión de desarrollo (`0.0.1-SNAPSHOT`), el repositorio no tiene versiones de lanzamiento ni etiquetas, y no hay forma de consultar cómo era el contrato de una versión anterior ni qué cambió entre una versión y otra.
- **Casi no tiene ejemplos ni descripciones**: hay 29 nodos de ejemplo para 91 operaciones; 82 de las 91 operaciones no tienen ningún ejemplo de respuesta y 43 no tienen descripción. De las 22 áreas (etiquetas) en que se agrupan las operaciones, solo 3 tienen descripción.
- **No explica el conjunto**: nada describe de forma general cómo autenticarse, paginar, interpretar los errores o los límites de peticiones, ni el orden de las llamadas en los recorridos principales (registrarse, explorar el catálogo, comprar).
- **Mezcla audiencias**: 44 de las 91 operaciones (48 %) son de administración (`/api/v1/admin/...`); las 47 restantes son las que usa un cliente o un visitante (14 anónimas y 33 de cliente autenticado).

Esta feature:

1. **Publica** el contrato de las operaciones de cliente y anónimas en un sitio estático estable, separado de la API, accesible sin cuenta y sin cambiar la política de seguridad de producción.
2. **Versiona** el contrato publicado: cada versión se conserva, se identifica y deja constancia de qué cambió respecto a la anterior.
3. Añade **ejemplos realistas** a todas las operaciones publicadas (petición, respuesta y errores) y una guía general con los recorridos principales.
4. Garantiza con la verificación habitual que lo publicado **coincide con el contrato que genera la API** y que los ejemplos cumplen sus esquemas y la semilla de demostración.

**Reglas heredadas** que esta feature reutiliza sin cambiarlas:

- Las rutas se versionan bajo `/api/v1` y los errores se unifican en Problem Details (constitución, principio IV).
- El acceso anónimo a la API se limita a lectura de catálogo y reseñas públicas y a los endpoints de entrada de la autenticación; no se añaden endpoints anónimos sin enmienda de la constitución (principio V).
- La documentación interactiva servida por la propia API no se expone en producción (feature 020, FR-011a); esta feature no lo cambia.
- El contrato versionado coincide con el que genera la API y cada operación declara éxito, errores y seguridad (feature 011, FR-019 a FR-024).
- Las rutas de sondas y de actuator no forman parte del contrato de negocio.
- Los datos de demostración de la semilla local son ficticios y no contienen datos personales reales (feature 011).

## Clarifications

### Session 2026-11-13

Las tres primeras decisiones se tomaron con la opción recomendada en la revisión de la spec; en `/speckit-clarify` el usuario eligió la opción recomendada en todas las preguntas ("elige los recomendados en todo"), lo que las confirma y resuelve las dos últimas.

- Q: ¿Por qué canal se publica la documentación? → A: Como sitio estático separado de la API, generado a partir del contrato verificado. La API de producción no cambia: sigue sin servir su documentación (020, FR-011a) y no se añade ninguna ruta anónima (constitución V).
- Q: ¿Qué alcance tienen las operaciones de administración en la documentación pública? → A: El sitio público documenta solo las operaciones anónimas y de cliente (47). Las de administración (44) quedan en un documento de administración aparte, versionado con el mismo identificador, que se conserva en el repositorio para el equipo y no se publica en el sitio.
- Q: ¿Contra qué entorno prueba un integrador los ejemplos y los recorridos, si el sandbox público y las pruebas contra producción quedan fuera de alcance? → A: Contra un entorno donde la API corre con la semilla de demostración: el entorno local del proyecto o uno no productivo que el equipo le facilite. Esta feature no provee ese entorno; la guía explica qué datos de demostración esperan los ejemplos.
- Q: ¿Cuánto tiempo debe estar deprecada una operación antes de retirarse? → A: Al menos una versión publicada; retirarla dentro de la misma versión mayor sigue siendo un cambio incompatible que exige reconocimiento explícito.
- Q: ¿Basta con validar los ejemplos contra su esquema y la semilla, o los recorridos guiados deben ejecutarse de verdad? → A: Los recorridos guiados se ejecutan automáticamente contra la API con la semilla en la verificación habitual; el resto de ejemplos se valida contra su esquema y contra la semilla.

## Actores

- **Integrador**: persona o equipo externo que construye una aplicación sobre la API y solo conoce lo que está publicado. Para probar llamadas usa un entorno con la semilla de demostración que le facilita el equipo; no depende del repositorio para entender el contrato.
- **Equipo de frontend**: consume la API a diario y necesita saber qué cambió entre versiones.
- **Mantenedor**: persona del equipo de la API que cambia endpoints y decide cuándo y con qué número se publica una versión.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Consultar el contrato de una versión publicada sin cuenta ni entorno local (Priority: P1)

Un integrador quiere saber qué ofrece la API. Abre la dirección de la documentación, ve las versiones publicadas, elige una y encuentra todas las operaciones de cliente y anónimas agrupadas por área (autenticación, perfil y direcciones, catálogo y clasificaciones, disponibilidad de stock, carrito, órdenes, reseñas, lista de deseos y alertas de reposición), cada área con su descripción, y cada operación con sus parámetros, respuestas y requisitos de autenticación. Puede descargar el contrato en un formato que sus herramientas entienden.

**Why this priority**: sin un lugar donde leer el contrato no existe documentación pública; es la base de las demás historias.

**Independent Test**: Sin cuenta y sin clonar el repositorio, abrir la dirección publicada, localizar la versión vigente y comprobar que lista las 47 operaciones del alcance público con sus parámetros y respuestas, que ninguna operación de administración aparece y que el contrato se descarga completo.

**Acceptance Scenarios**:

1. **Given** una versión publicada, **When** un visitante sin cuenta abre la documentación, **Then** ve el contrato de esa versión con todas sus operaciones públicas, parámetros, cuerpos, respuestas y requisitos de autenticación.
2. **Given** varias versiones publicadas, **When** el visitante elige una anterior, **Then** ve el contrato tal como se publicó entonces, sin las operaciones posteriores.
3. **Given** una versión publicada, **When** el integrador descarga el contrato, **Then** obtiene el documento completo del alcance público en un formato que sus herramientas pueden leer y procesar.
4. **Given** una versión que no existe, **When** alguien intenta abrirla, **Then** recibe un mensaje claro de que no está publicada y la lista de las que sí lo están.
5. **Given** la documentación publicada, **When** alguien busca una operación de `/api/v1/admin/...`, **Then** no la encuentra ni en la vista ni en el contrato descargable.

---

### User Story 2 - Entender cada operación con ejemplos realistas (Priority: P1)

Un integrador abre una operación (por ejemplo, listar productos, añadir al carrito o hacer el checkout) y ve una petición de ejemplo, la respuesta de éxito esperada y, para cada error previsto, cómo luce la respuesta de error. Los ejemplos usan datos reconocibles de la semilla de demostración (títulos, precios, cuentas, estados reales de una orden) y se pueden reproducir tal cual contra un entorno cargado con esa semilla.

**Why this priority**: el contrato describe la forma de los datos, pero los ejemplos son lo que permite empezar a usar la API; hoy 82 de 91 operaciones no tienen ninguno.

**Independent Test**: Elegir cualquier operación publicada y comprobar que muestra al menos un ejemplo de respuesta de éxito, un ejemplo de petición si recibe cuerpo, y un ejemplo por cada error documentado; reproducir el ejemplo contra el entorno local con la semilla y obtener una respuesta con la misma forma y los mismos datos de demostración.

**Acceptance Scenarios**:

1. **Given** una operación que recibe un cuerpo, **When** el integrador la abre, **Then** ve un ejemplo de petición válido y completo.
2. **Given** una operación con respuesta de éxito, **When** el integrador la abre, **Then** ve un ejemplo de esa respuesta con datos coherentes con el ejemplo de petición.
3. **Given** una operación que puede fallar por validación, permisos, recurso inexistente o conflicto, **When** el integrador la abre, **Then** ve un ejemplo del error en el formato unificado de errores por cada caso documentado.
4. **Given** una operación con filtros, orden o paginación, **When** el integrador la abre, **Then** ve ejemplos de parámetros que devuelven resultados sobre la semilla de demostración.

---

### User Story 3 - Seguir un recorrido completo con una guía de inicio (Priority: P2)

Un integrador nuevo lee una guía de inicio incluida en la documentación: cómo registrarse e iniciar sesión, cómo usar el token en las demás llamadas, cómo se paginan los listados, cómo se reportan los errores, qué significa el límite de peticiones, cómo usar el identificador de correlación para pedir soporte y qué datos de demostración esperan los ejemplos. La guía enlaza los recorridos principales como una secuencia de llamadas con ejemplos encadenados: explorar el catálogo, armar el carrito, hacer el checkout y consultar la orden.

**Why this priority**: acelera la primera integración, pero depende de que el contrato y los ejemplos existan.

**Independent Test**: Una persona que no conoce la API sigue la guía contra el entorno local cargado con la semilla y completa registro, inicio de sesión, búsqueda de un producto, compra con pago simulado y consulta de la orden, usando solo la documentación publicada.

**Acceptance Scenarios**:

1. **Given** la documentación publicada, **When** el integrador abre la guía de inicio, **Then** encuentra explicados autenticación, paginación, errores, límite de peticiones, correlación, reglas de origen cruzado y datos de demostración esperados.
2. **Given** un recorrido principal, **When** el integrador lo sigue paso a paso, **Then** cada ejemplo de respuesta aporta los datos que el siguiente ejemplo de petición necesita.
3. **Given** el recorrido de compra, **When** el integrador lo completa contra un entorno con la semilla, **Then** llega a una orden con el estado que muestra la guía.

---

### User Story 4 - Ver qué cambió entre versiones y evitar roturas inesperadas (Priority: P2)

El equipo de frontend actualiza su cliente. Antes de hacerlo consulta el registro de cambios de la nueva versión: operaciones añadidas, campos nuevos, operaciones deprecadas y retiradas, y cualquier cambio incompatible. Del lado del mantenedor, si un cambio rompe a los clientes existentes dentro de la misma versión mayor, se detecta antes de publicar y la publicación se detiene hasta que se resuelva o se reconozca de forma explícita.

**Why this priority**: da confianza para adoptar versiones nuevas, pero tiene sentido cuando ya hay documentación publicada y versiones que comparar.

**Independent Test**: Publicar una primera versión y luego una segunda con diferencias conocidas (una operación añadida, un campo eliminado, una operación anónima que pasa a exigir token) y comprobar que el registro de la primera dice "versión inicial", que el de la segunda lista las diferencias y que los cambios incompatibles se señalan antes de publicar.

**Acceptance Scenarios**:

1. **Given** dos versiones publicadas, **When** el equipo de frontend abre el registro de cambios de la más reciente, **Then** ve lo añadido, modificado, deprecado y retirado respecto a la anterior.
2. **Given** un cambio que elimina un campo de una respuesta, vuelve obligatorio un parámetro opcional o hace que una operación anónima exija autenticación dentro de `/api/v1`, **When** el mantenedor prepara la publicación, **Then** el cambio se señala como incompatible y la publicación no continúa sin una decisión explícita.
3. **Given** una operación deprecada, **When** el integrador la ve en la documentación, **Then** aparece marcada como deprecada con la versión desde la que lo está y qué usar en su lugar.
4. **Given** que no hay ninguna versión publicada, **When** el mantenedor publica la primera, **Then** su registro de cambios la identifica como versión inicial y no se ejecuta la comparación de incompatibilidades.

---

### User Story 5 - Confiar en que lo publicado es lo que la API declara (Priority: P2)

Un mantenedor cambia un endpoint, un esquema o un mensaje de error. Si olvida actualizar el contrato o sus ejemplos, la verificación habitual del proyecto falla y le indica qué operación o ejemplo no coincide. Un ejemplo que ya no cumple su esquema, que referencia un dato que la semilla ya no tiene, o que contiene un secreto, tampoco llega a publicarse.

**Why this priority**: sin esta garantía la documentación se desactualiza en pocas semanas y pierde su valor.

**Independent Test**: Cambiar un campo de una respuesta sin actualizar el contrato y ver fallar la verificación; modificar un ejemplo para que incumpla su esquema y ver fallar la verificación; añadir una operación pública sin ejemplo y ver fallar la verificación; cambiar en un ejemplo un producto de la semilla por uno inexistente y ver fallar la verificación.

**Acceptance Scenarios**:

1. **Given** un cambio en una operación sin actualizar el contrato versionado, **When** se ejecuta la verificación habitual, **Then** falla e indica la operación que difiere.
2. **Given** un ejemplo que no cumple el esquema de su operación, **When** se ejecuta la verificación, **Then** falla e identifica el ejemplo.
3. **Given** una operación pública nueva sin ejemplos o sin descripción, **When** se ejecuta la verificación, **Then** falla e identifica la operación.
4. **Given** un ejemplo que contiene un patrón de secreto (FR-028), **When** se ejecuta la verificación, **Then** falla e identifica el ejemplo y el patrón.
5. **Given** un ejemplo que referencia una cuenta, un producto o un identificador que no existe en la semilla, o un listado cuyos parámetros de ejemplo no devuelven resultados sobre ella, **When** se ejecuta la verificación, **Then** falla e identifica el ejemplo.
6. **Given** un cambio que hace que un paso de un recorrido guiado devuelva algo distinto de su ejemplo, **When** se ejecuta la verificación, **Then** falla e identifica el recorrido y el paso.

---

### Edge Cases

- **Primera publicación**: no hay versión anterior; el registro de cambios dice "versión inicial" y no hay comparación de incompatibilidades.
- **Operación pública añadida sin ejemplos o sin descripción**: la verificación lo detecta antes de publicar (User Story 5); no se publica una operación a medias.
- **Ejemplo que depende de datos que cambian** (fechas, identificadores, existencias): los ejemplos usan valores fijos tomados de la semilla y coherentes entre sí; no dependen de la fecha en que se lee la documentación.
- **Cambio en la semilla que deja obsoleto un ejemplo**: la verificación falla (FR-029) hasta que el ejemplo o la semilla se alinean.
- **Credenciales de demostración en los ejemplos**: el recorrido de inicio de sesión muestra cuentas y contraseñas de la semilla, que son ficticias y solo válidas en entornos con la semilla; los tokens se muestran como marcadores evidentes, nunca como tokens válidos.
- **Cambio incompatible sin cambio de versión mayor**: se señala antes de publicar; no se puede publicar como si fuera compatible.
- **Nueva versión mayor de la API (`/api/v2`)**: fuera de alcance; esta feature compara versiones dentro de `/api/v1`.
- **Versión pedida que no existe o aún no se publicó**: respuesta clara con las versiones disponibles, no una página vacía.
- **Operación retirada sin haber estado deprecada en una versión publicada**: la publicación se detiene como cambio incompatible (FR-012).
- **Operación retirada en una versión posterior**: sigue visible en las versiones donde existía y figura como retirada en el registro de cambios.
- **Rutas internas** (sondas, actuator, métricas) y **operaciones de administración**: no aparecen en el contrato publicado.
- **Muchas lecturas de la documentación a la vez**: el sitio es independiente de la API; leerlo no consume cuota de la API ni afecta a su disponibilidad.
- **Contrato publicado y contrato que genera la API**: no pueden diferir; lo publicado se obtiene del mismo contrato verificado.

## Requirements *(mandatory)*

### Functional Requirements

**Publicación**

- **FR-001**: El contrato OpenAPI de cada versión publicada MUST ser consultable sin cuenta en una dirección estable de un sitio estático separado de la API, generado a partir del contrato verificado.
- **FR-002**: La documentación MUST ofrecer el contrato completo del alcance público para descarga en un formato que las herramientas de integración y de generación de clientes puedan procesar, y una vista legible para personas.
- **FR-003**: La documentación publicada MUST mostrar el índice de versiones disponibles y MUST indicar cuál es la vigente.
- **FR-004**: Pedir una versión inexistente MUST producir un mensaje claro con las versiones que sí están publicadas.
- **FR-005**: La publicación MUST NOT modificar el comportamiento ni la superficie de la API en producción: no se añaden rutas anónimas, no se sirve documentación desde la API en producción y no se relajan reglas de seguridad.
- **FR-006**: Publicar una versión MUST ser un paso explícito y reproducible del mantenedor que ejecuta la verificación (FR-025 a FR-030) y la comparación de incompatibilidades (FR-010) antes de publicar, y que no publica nada si alguna falla.

**Versionado**

- **FR-007**: Cada versión publicada MUST llevar un identificador único con forma `MAYOR.MENOR.PARCHE`, visible en el contrato y en el índice, que el mantenedor fija al publicar; la primera versión publicada es `1.0.0` y la parte `MAYOR` corresponde a la versión de ruta (`/api/v1` → `1`). Una versión de desarrollo como `0.0.1-SNAPSHOT` MUST NOT publicarse.
- **FR-008**: Todas las versiones publicadas MUST conservarse y seguir siendo consultables; publicar una versión nueva MUST NOT alterar el contenido de las anteriores, y un identificador ya publicado MUST NOT reutilizarse.
- **FR-009**: Cada versión publicada MUST incluir un registro de cambios respecto a la versión anterior, con operaciones añadidas, modificadas, deprecadas y retiradas, y señalando los cambios incompatibles. El registro de la primera versión MUST indicar que es la versión inicial.
- **FR-010**: Antes de publicar una versión que no es la primera, el sistema MUST comparar su contrato con el de la última versión publicada y MUST señalar todo cambio incompatible para clientes existentes dentro de la misma versión mayor: eliminar o renombrar una operación, un campo de respuesta o un parámetro; volver obligatorio un parámetro o un campo de petición opcional; estrechar los valores aceptados (longitudes, rangos, formatos o valores permitidos); cambiar el tipo de un campo; y exigir autenticación o un rol a una operación que antes no lo exigía.
- **FR-011**: Un cambio incompatible señalado MUST detener la publicación hasta que el mantenedor lo resuelva o lo reconozca de forma explícita; el reconocimiento MUST quedar registrado en el registro de cambios de esa versión.
- **FR-012**: Una operación deprecada MUST marcarse como tal en el contrato, con la versión desde la que lo está y la alternativa recomendada. Una operación MUST figurar como deprecada en al menos una versión publicada antes de retirarse; retirarla dentro de la misma versión mayor sigue siendo un cambio incompatible (FR-010, FR-011).

**Alcance y contenido**

- **FR-013**: El contrato publicado MUST incluir todas las operaciones anónimas y de cliente y MUST NOT incluir las operaciones de administración (`/api/v1/admin/...`). Las operaciones de administración MUST conservarse en un documento de administración aparte, con el mismo identificador de versión, que queda en el repositorio y no se publica en el sitio.
- **FR-014**: Toda operación del contrato publicado MUST incluir resumen, descripción, parámetros, respuestas de éxito, errores previstos y requisito de autenticación o de rol, y cada área en que se agrupan las operaciones MUST tener una descripción.
- **FR-015**: Toda operación publicada con cuerpo de petición MUST incluir al menos un ejemplo de petición válido, y toda operación publicada con respuesta de éxito MUST incluir al menos un ejemplo de esa respuesta.
- **FR-016**: Toda operación publicada MUST incluir un ejemplo, en el formato unificado de errores, por cada error previsto que documente.
- **FR-017**: Los ejemplos de una misma operación MUST ser coherentes entre sí (el ejemplo de respuesta corresponde al de petición) y los de operaciones encadenadas en un recorrido MUST compartir los mismos datos (el identificador devuelto por una llamada es el que usa la siguiente).
- **FR-018**: Los ejemplos MUST usar los datos ficticios de la semilla de demostración (catálogo, cuentas y escenarios de `docs/seed-data.md`). Los ejemplos MAY mostrar las cuentas y contraseñas de demostración de la semilla; los tokens de acceso y de refresco MUST mostrarse como marcadores evidentes que no son tokens válidos.
- **FR-019**: Los ejemplos MUST usar valores fijos, independientes de la fecha en que se consulta la documentación.
- **FR-020**: Los parámetros de filtro, orden y paginación de cada listado publicado MUST incluir ejemplos que devuelvan resultados sobre la semilla de demostración.
- **FR-021**: La documentación MUST incluir una guía general con la autenticación y el uso del token, la paginación y su tamaño máximo, el formato unificado de errores, los límites de peticiones y su respuesta, el identificador de correlación, las reglas de origen cruzado para clientes en navegador y los datos de demostración que esperan los ejemplos.
- **FR-022**: La documentación MUST incluir los recorridos principales como secuencias de llamadas con ejemplos encadenados: registro e inicio de sesión, exploración del catálogo, carrito y checkout hasta la orden con pago simulado, reseñas y lista de deseos con alertas de reposición.
- **FR-023**: Las rutas de sondas, de actuator y de métricas MUST NOT aparecer en el contrato publicado ni en el documento de administración.
- **FR-024**: El contrato publicado MUST NOT revelar datos de infraestructura (direcciones internas, nombres de servidores, rutas de archivos, claves o variables de entorno).

**Fidelidad y verificación**

- **FR-025**: La verificación habitual del proyecto MUST fallar si el contrato que genera la API difiere del contrato versionado del que se obtiene lo publicado, indicando la operación afectada (se conserva y amplía la garantía de la feature 011).
- **FR-026**: La verificación MUST fallar si algún ejemplo no cumple el esquema de su operación, indicando el ejemplo.
- **FR-027**: La verificación MUST fallar si una operación del alcance publicado carece de descripción, de ejemplo de éxito, de ejemplo de petición (cuando recibe cuerpo) o de ejemplo de error por cada error documentado, o si un área carece de descripción.
- **FR-028**: La verificación MUST fallar, identificando el ejemplo y el patrón, si un ejemplo contiene: una cadena con estructura de token firmado (tres segmentos codificados separados por puntos), un bloque de clave privada o certificado, un número de tarjeta que supera la validación de dígito de control y no es un número de prueba del pago simulado, una dirección de correo fuera de los dominios de la semilla y de los dominios reservados para ejemplos, o un valor con forma de clave de API o secreto.
- **FR-029**: La verificación MUST fallar si un ejemplo referencia una cuenta, un producto, una serie u otro identificador que no existe en la semilla, o si los parámetros de ejemplo de un listado no devuelven resultados sobre ella, indicando el ejemplo.
- **FR-030**: La verificación habitual MUST ejecutar cada recorrido guiado (FR-022) contra la API cargada con la semilla, usando las peticiones de ejemplo en orden, y MUST fallar si una respuesta difiere en forma, estado o datos de demostración de su ejemplo o no aporta los datos que necesita el paso siguiente, indicando el recorrido y el paso.
- **FR-031**: La publicación MUST obtenerse del mismo contrato que la verificación comprueba; no se admite una copia mantenida a mano.
- **FR-032**: El README y la documentación técnica MUST explicar dónde consultar la documentación pública, cómo se publica una versión nueva, cómo regenerar el contrato y sus ejemplos, y cómo mantener los ejemplos alineados cuando cambia la semilla.

### Key Entities *(include if feature involves data)*

- **Versión del contrato**: instantánea inmutable del contrato público en el momento de su publicación; tiene identificador `MAYOR.MENOR.PARCHE`, fecha de publicación, registro de cambios y estado (vigente o anterior).
- **Documento de administración**: contrato de las operaciones de administración con el mismo identificador de versión que la versión pública correspondiente; se conserva en el repositorio y no se publica.
- **Operación documentada**: cada combinación de método y ruta del alcance público, con resumen, descripción, parámetros, respuestas, errores y requisito de autenticación.
- **Área**: agrupación de operaciones (autenticación, carrito, órdenes, etc.) con su descripción.
- **Ejemplo**: petición, respuesta de éxito o respuesta de error ficticia y coherente, asociada a una operación, que cumple su esquema y usa datos de la semilla.
- **Registro de cambios**: lista de diferencias entre una versión del contrato y la anterior, clasificadas como añadido, modificado, deprecado, retirado o incompatible, con los reconocimientos explícitos de incompatibilidad; en la primera versión indica "versión inicial".
- **Recorrido guiado**: secuencia ordenada de operaciones con ejemplos encadenados que lleva de un punto de partida a un resultado (por ejemplo, de la inscripción a una orden pagada).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Una persona que no conoce la API completa, usando solo la documentación publicada y un entorno cargado con la semilla de demostración, el recorrido de registro, inicio de sesión, búsqueda de un producto, compra con pago simulado y consulta de la orden en menos de 30 minutos y sin pedir ayuda al equipo.
- **SC-002**: Se pasa de 9 de 91 operaciones con ejemplo de respuesta a que el 100 % de las 47 operaciones del alcance público muestre al menos un ejemplo de respuesta de éxito; el 100 % de las que reciben cuerpo muestra un ejemplo de petición; el 100 % de los errores documentados muestra un ejemplo; el 100 % de las operaciones y áreas públicas tiene descripción.
- **SC-003**: El 100 % de los ejemplos cumple el esquema de su operación y referencia solo datos existentes en la semilla, y el 100 % de los recorridos guiados se completa al ejecutarse contra la API con la semilla, comprobado automáticamente en cada ejecución de la verificación.
- **SC-004**: Ninguna diferencia entre el contrato que genera la API y el publicado llega a publicarse: toda desviación introducida a propósito en una prueba (campo cambiado, operación añadida, error nuevo) es detectada antes de publicar.
- **SC-005**: El 100 % de los cambios incompatibles introducidos a propósito en una prueba (eliminar un campo, volver obligatorio un parámetro, cambiar un tipo, exigir autenticación a una operación anónima) es señalado antes de publicar una versión.
- **SC-006**: Cualquier versión publicada se alcanza en no más de dos pasos desde la dirección de la documentación, sin iniciar sesión.
- **SC-007**: El contrato y los ejemplos publicados no contienen ningún patrón de secreto de FR-028 ni ninguna operación de administración, comprobado automáticamente en cada ejecución de la verificación.
- **SC-008**: El equipo de frontend identifica los cambios que le afectan al pasar de una versión a la siguiente consultando solo el registro de cambios, sin comparar los contratos a mano, en menos de 10 minutos.

## Assumptions

- Los lectores del sitio son integradores externos, el equipo de frontend y los mantenedores; no se requiere cuenta ni clave de API para leer la documentación.
- El contrato versionado de la feature 011 (`docs/api/openapi.json`) y su verificación son el punto de partida; esta feature los amplía, no los reemplaza.
- Hoy no existe proceso de publicación ni versiones de lanzamiento: el paso de publicación (FR-006) y la primera versión `1.0.0` son nuevos y forman parte de esta feature. El destino concreto del sitio estático se decide en el plan.
- La versión del contrato publicado la fija el mantenedor al publicar; publicar una versión nueva dentro de la misma versión mayor no cambia la ruta `/api/v1`. Las versiones mayores nuevas (`/api/v2`) quedan fuera de alcance.
- El documento de administración no recibe la obligación de ejemplos de esta feature; conserva las garantías de la feature 011 (respuestas, errores y seguridad declarados y coincidencia con lo que genera la API).
- Los textos de la documentación (descripciones, guía y registro de cambios) se redactan en español, como el contrato actual; los nombres de campos, rutas y valores no se traducen.
- Los ejemplos se basan en el catálogo, las cuentas y los escenarios de la semilla local (feature 011). Los dominios de correo de la semilla (`mangateca.com`, `example.com`) se consideran dominios de demostración del proyecto. Esta feature no añade entidades, estados ni migraciones, por lo que la semilla no cambia; solo se leen sus datos como fuente de ejemplos, y toda feature futura que cambie la semilla MUST mantener alineados los ejemplos (FR-029).
- El entorno donde un integrador prueba los ejemplos (local o no productivo con la semilla) lo provee el equipo fuera de esta feature.
- Fuera de alcance: servidor de pruebas (sandbox) público, generación y publicación de SDK o clientes, portal de desarrolladores con registro, claves de API o cuotas por integrador, traducción de la documentación a otros idiomas, "probar en vivo" desde la documentación publicada y publicar la documentación de administración.
- Fuera de alcance: cambiar el límite de peticiones, la autenticación o la política de seguridad de la API.
- La retención de versiones publicadas es indefinida mientras la versión siga soportada; retirar una versión antigua es una decisión del mantenedor y queda registrada en el registro de cambios.
