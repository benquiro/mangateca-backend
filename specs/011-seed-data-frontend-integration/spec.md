# Feature Specification: Seed Data & Frontend Integration

**Feature Branch**: `011-seed-data-frontend-integration`

**Created**: 2026-11-11

**Status**: Draft

**Input**: User description: "011    Seed Data & Frontend Integration    Datos semilla desde el JSON del frontend, contrato OpenAPI, CORS"

## Contexto

Las features 001–010 entregaron el backend completo: identidad, catálogo, inventario, carrito, checkout, órdenes, perfil y administración de usuarios. Aun así, una instalación local arranca con la base vacía. No hay productos que listar, ni clientes con los que probar el carrito, ni órdenes que mostrar, ni datos con los que el frontend React pueda reemplazar su servidor simulado. El frontend (`Proyecto-Mangateca`) mantiene hoy su propio conjunto de datos de demostración en `db/*.json`: editoriales, autores, categorías, series, productos con stock, usuarios, direcciones, carritos, órdenes, reseñas y favoritos.

Esta feature cierra la integración con el frontend en tres frentes:

1. **Datos semilla**: carga en el entorno local un conjunto de datos de demostración que parte del JSON del frontend y lo adapta y enriquece. El objetivo es que represente flujos completos y detallados de todas las capacidades del backend, porque sirve tanto para probar a mano como para visualizar cada pantalla con datos realistas.
2. **Contrato OpenAPI**: el contrato publicado describe de forma completa y fiel toda la API. Se entrega como un artefacto versionado del que el frontend puede generar su cliente y detectar cambios.
3. **CORS**: un navegador en el origen del frontend puede consumir la API completa, incluidas las cabeceras de respuesta que hoy no le son legibles.

**Estado de partida verificado** (2026-11-11):

- CORS ya está configurado con orígenes explícitos (`MANGATECA_CORS_ALLOWED_ORIGINS`; `http://localhost:5173` en dev), credenciales habilitadas, métodos `GET, POST, PUT, PATCH, DELETE` y cabeceras de petición `Authorization, Content-Type`. No expone ninguna cabecera de respuesta, así que un navegador no puede leer `Location` (alta de recursos) ni `Retry-After` (bloqueo por intentos fallidos), aunque la API ya las envía.
- El contrato OpenAPI 3 se publica en `/v3/api-docs` con el esquema bearer JWT. No existe una copia versionada en el repositorio ni un control que detecte cambios no intencionados.
- El JSON del frontend difiere del modelo del backend en varios puntos:
  - Usa el tipo `BOOK` donde el backend usa `LIBRO`, y categorías donde el backend usa géneros.
  - Usa identificadores numéricos donde el backend usa UUID.
  - No trae idioma ni número de páginas, que el backend exige.
  - Trae costo de envío, que el backend no modela.
  - No trae historial de estados ni de pagos de las órdenes.
  - Trae reseñas y favoritos, que el backend no modela.

**Actores**:

- **Desarrollador del frontend**: levanta el backend en local y consume la API desde el navegador con datos reconocibles que cubren cada pantalla.
- **Desarrollador del backend o tester**: recorre y prueba a mano cada flujo sobre una base poblada con casos representativos.
- **Consumidor del contrato**: herramienta o persona que genera el cliente HTTP del frontend a partir del contrato.

## Clarifications

### Session 2026-11-11

- Q: ¿La carga incluye también datos transaccionales de demostración (direcciones, carritos, órdenes) o se limita a catálogo, stock y cuentas? → A: Incluye todo. Los datos semilla MAY modificarse y refactorizarse libremente respecto al JSON del frontend. MUST representar flujos completos y detallados, porque también sirven para probar y visualizar (FR-008–FR-016).
- Q: ¿Cómo se mantiene la semilla alineada con las features que aún quedan por implementar? → A: Con un control automático que carga la semilla en cada verificación (FR-030) y una regla en las instrucciones del proyecto para cada feature futura (FR-031).
- Q: ¿Las cuentas de demostración conservan las contraseñas del frontend o reciben contraseñas nuevas y documentadas? → A: Una única contraseña de demostración común para todas las cuentas semilla, documentada (FR-010).
- Q: Después de probar un flujo, ¿cómo se vuelve a la semilla original y cómo recibe una base ya sembrada los escenarios de las features futuras? → A: Las versiones nuevas de la semilla se aplican automáticamente al arrancar sin tocar lo existente; para restablecer se recrea la base local con un comando documentado (FR-003, FR-029).
- Q: ¿La semilla debe tener suficientes registros para que cada listado paginado muestre más de una página? → A: Sí; cada listado paginado supera al menos una página completa con el tamaño de página por defecto (FR-006a).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Catálogo de demostración en local (Priority: P1)

Un desarrollador levanta el backend en su entorno local por primera vez y, sin pasos manuales, el catálogo público muestra los títulos, editoriales, autores, géneros y series que el frontend ya conoce. Hay productos de los tres tipos y casos de stock agotado y bajo. El administrador ve además productos en borrador y despublicados.

**Why this priority**: sin catálogo no hay nada que integrar. Es la base de todos los demás flujos del frontend: navegación, búsqueda, ficha y carrito.

**Independent Test**: arrancar el entorno local sobre una base vacía y consultar el catálogo público y el de administración. Deben aparecer los productos semilla con su editorial, autores, géneros, serie y stock, y cada estado de publicación y de stock debe tener al menos un ejemplo.

**Acceptance Scenarios**:

1. **Given** una base local vacía, **When** el backend arranca en el entorno local, **Then** el catálogo público lista todos los productos publicados de la semilla, que incluyen los títulos activos del JSON del frontend.
2. **Given** el catálogo sembrado, **When** se consulta la ficha de "Berserk, Vol. 1", **Then** muestra su editorial, autor, géneros, la serie "Berserk" con su número de volumen, el precio y el stock disponible.
3. **Given** el catálogo sembrado, **When** se filtra por tipo, **Then** cada tipo (manga, libro, cómic) devuelve resultados, y las series muestran varios volúmenes ordenados.
4. **Given** el catálogo sembrado, **When** un administrador consulta los productos, **Then** encuentra al menos uno en borrador, uno publicado y uno despublicado; y entre los publicados, al menos uno agotado y uno con stock bajo.
5. **Given** una base ya sembrada, **When** el backend se reinicia, **Then** no se duplica ningún registro y los cambios hechos sobre los datos sembrados se conservan.
6. **Given** un entorno distinto del local (producción), **When** el backend arranca, **Then** no se carga ningún dato semilla.

---

### User Story 2 - Cuentas de demostración con estados distintos (Priority: P1)

Un desarrollador del frontend inicia sesión con las cuentas de demostración que ya conoce, entre ellas un administrador y varios clientes, y encuentra además cuentas que ilustran los demás estados de cuenta: una bloqueada y un segundo administrador.

**Why this priority**: los flujos autenticados son la mayor parte de la integración. No se pueden probar sin cuentas con rol y estado.

**Independent Test**: iniciar sesión con `cliente@mangateca.com` y con `admin@mangateca.com` usando las credenciales de demostración documentadas. Cada una obtiene acceso según su rol, y la cuenta bloqueada es rechazada.

**Acceptance Scenarios**:

1. **Given** el entorno local sembrado, **When** se inicia sesión con `admin@mangateca.com` y la contraseña de demostración común, **Then** la cuenta tiene rol `ADMIN` y accede al panel de administración.
2. **Given** el entorno local sembrado, **When** se inicia sesión con una cuenta cliente semilla, **Then** la cuenta tiene rol `CUSTOMER` y no accede a operaciones de administración.
3. **Given** el entorno local sembrado, **When** se inicia sesión con la cuenta cliente bloqueada, **Then** el acceso se rechaza como para cualquier cuenta bloqueada.
4. **Given** el entorno local sembrado, **When** un administrador quita el rol de administrador a otro, **Then** la operación procede porque existen al menos dos administradores; la protección del último administrador sigue pudiendo demostrarse.
5. **Given** un administrador inicial ya provisionado por configuración con el mismo correo que una cuenta semilla, **When** se cargan los datos semilla, **Then** se conserva la cuenta existente y no se crea un duplicado.

---

### User Story 3 - Flujos transaccionales completos (Priority: P1)

Un tester o desarrollador del frontend abre el perfil, el carrito, el historial de órdenes y el panel de órdenes y de inventario del administrador, y encuentra en cada pantalla casos que cubren todos los estados y caminos que el backend soporta: órdenes en cada estado con su historial, pagos rechazados y aprobados, cancelaciones por cada motivo, reembolsos y movimientos de stock coherentes con todo lo anterior.

**Why this priority**: es el objetivo explícito de esta feature. Los datos semilla sirven como forma de probar y visualizar los flujos, no solo de llenar el catálogo.

**Independent Test**: con cada cuenta cliente semilla, consultar perfil, carrito e historial; con una cuenta administradora, consultar órdenes e inventario. Cada estado y motivo listado en FR-011–FR-014 debe tener al menos un ejemplo, y los totales y el stock deben cuadrar.

**Acceptance Scenarios**:

1. **Given** el entorno local sembrado, **When** el cliente principal consulta su historial, **Then** ve órdenes en distintos estados, cada una con su detalle de líneas, dirección de envío e historial de estados en orden cronológico.
2. **Given** el entorno local sembrado, **When** un administrador filtra las órdenes por estado, **Then** cada estado (pendiente de pago, pagada, enviada, entregada, cancelada) devuelve al menos una orden.
3. **Given** una orden semilla pendiente de pago, **When** su cliente la paga por la API, **Then** el pago se procesa como el de cualquier orden recién creada, porque su plazo de pago sigue vigente al cargar la semilla.
4. **Given** una orden semilla pagada, **When** un administrador la marca como enviada y luego como entregada, **Then** las transiciones proceden como en una orden real.
5. **Given** las órdenes canceladas sembradas, **When** se consultan, **Then** hay una cancelada por el cliente, una expirada por falta de pago y una cancelada por un administrador después del pago con su reembolso.
6. **Given** el inventario sembrado, **When** un administrador consulta el historial de movimientos de un producto vendido, **Then** el stock actual coincide con la suma de sus movimientos, y las ventas y liberaciones de las órdenes semilla figuran como movimientos.
7. **Given** el entorno local sembrado, **When** un cliente con carrito activo procede al checkout, **Then** el checkout funciona y crea una orden nueva; otro cliente tiene en su carrito un producto que ya no tiene stock suficiente, y el checkout lo rechaza como lo haría con datos reales.

---

### User Story 4 - Consumo desde el navegador (Priority: P2)

El frontend, servido desde su propio origen, consume la API completa con el navegador: lee las cabeceras de respuesta que necesita y mantiene la sesión con la cookie de renovación.

**Why this priority**: la configuración actual ya permite la mayoría de las llamadas. Esta historia cierra los huecos que hoy obligarían al frontend a usar soluciones alternativas.

**Independent Test**: desde un navegador en un origen permitido, crear un recurso y leer la cabecera `Location`, y provocar el bloqueo temporal de la cuenta por intentos fallidos y leer `Retry-After` en el 429 del cambio de contraseña. Desde un origen no permitido, comprobar que el navegador rechaza la respuesta.

**Acceptance Scenarios**:

1. **Given** el frontend en un origen permitido, **When** una petición crea un recurso y la respuesta incluye `Location`, **Then** el código del frontend puede leer esa cabecera.
2. **Given** el frontend en un origen permitido, **When** el cambio de contraseña se rechaza con 429 por bloqueo temporal de la cuenta, con `Retry-After`, **Then** el código del frontend puede leer esa cabecera.
3. **Given** el frontend en un origen permitido, **When** el navegador envía una petición de comprobación previa (*preflight*), **Then** recibe autorización y la reutiliza durante un periodo definido sin repetirla en cada llamada.
4. **Given** un origen no incluido en la lista de orígenes permitidos, **When** el navegador llama a la API, **Then** la respuesta no lo autoriza, igual que hoy.
5. **Given** el frontend en un origen permitido, **When** inicia sesión y luego renueva la sesión, **Then** el navegador envía la cookie de renovación y la renovación tiene éxito.

---

### User Story 5 - Contrato OpenAPI versionado y fiel (Priority: P2)

El consumidor del contrato obtiene del repositorio un contrato OpenAPI versionado. Describe todos los endpoints con sus peticiones, respuestas de éxito y respuestas de error, y permite generar un cliente utilizable. Un cambio en la API que no se refleje en el contrato versionado se detecta antes de integrarse.

**Why this priority**: el frontend necesita un contrato estable para generar tipos. Sin un control de desviación, el contrato queda obsoleto sin que nadie lo note.

**Independent Test**: comparar el contrato versionado con el que publica la aplicación en ejecución (deben coincidir) y revisar que cada operación declare sus respuestas de error con el formato unificado de problemas.

**Acceptance Scenarios**:

1. **Given** el repositorio, **When** se consulta el contrato versionado, **Then** contiene todas las operaciones expuestas bajo `/api/v1` y coincide con el que publica la aplicación.
2. **Given** un cambio en la API que altera el contrato publicado, **When** se ejecuta la verificación del proyecto sin actualizar el contrato versionado, **Then** la verificación falla e indica que el contrato difiere.
3. **Given** el contrato, **When** se revisa cualquier operación, **Then** declara sus respuestas de error (400, 401, 403, 404, 409 o 422 según aplique) con el formato de problemas RFC 9457, y su requisito de seguridad (anónima o con token).
4. **Given** el contrato, **When** se revisan las operaciones de autenticación y las de lectura pública del catálogo, **Then** figuran como accesibles sin token, y el resto como protegidas con token bearer.

---

### Edge Cases

- **Campos ausentes en el JSON**: el idioma y el número de páginas no existen en el frontend y el backend los exige. Se completan con valores realistas por producto.
- **Campos sin equivalente**:
  - `slug`, `compareAtPrice` y el rol del colaborador (`WRITER`, `ILLUSTRATOR`) se descartan; todos los colaboradores quedan como autores del producto.
  - El costo de envío del frontend se descarta; los totales de las órdenes siguen las reglas del backend.
- **Datos que violan una invariante del backend** (ISBN inválido, serie con volumen repetido, precio no positivo, total que no cuadra con sus líneas, stock que no cuadra con sus movimientos): la carga falla y nombra el registro ofensor, en lugar de cargar un conjunto parcial.
- **Dependencia del tiempo**: si las fechas fueran absolutas, una orden pendiente de pago quedaría expirada al cargarse días después de escribirse la semilla. Las fechas de la semilla se expresan en relación con el momento de la carga.
- **Expiración automática**: si el proceso de expiración de órdenes impagas corre tras la carga, las órdenes pendientes semilla siguen vigentes durante su plazo normal y expiran después como cualquier otra.
- **Base parcialmente sembrada o modificada a mano**: la carga no sobrescribe registros existentes ni falla por ellos.
- **Versión nueva incompatible con datos modificados localmente** (p. ej. un escenario nuevo que referencia un registro semilla borrado a mano): el arranque falla nombrando el conflicto e indicando el comando de recreación de la base (FR-003a), en lugar de aplicar la versión a medias.
- **Reseñas y favoritos**: el backend no los modela; se excluyen de la carga.
- **Origen permitido mal configurado** (`*` o formato inválido): la aplicación sigue negándose a arrancar, como hoy.

## Requirements *(mandatory)*

### Functional Requirements

**Carga de datos semilla**

- **FR-001**: El sistema MUST cargar automáticamente los datos semilla al arrancar en el entorno local de desarrollo, sin pasos manuales.
- **FR-002**: El sistema MUST NOT cargar datos semilla en ningún entorno distinto del local (en particular, en producción).
- **FR-003**: La semilla MUST organizarse en versiones sucesivas. Al arrancar, el sistema MUST aplicar una sola vez cada versión aún no aplicada, de modo que una base ya sembrada reciba automáticamente los escenarios añadidos por features posteriores. Reiniciar MUST NOT reaplicar versiones ya aplicadas, duplicar registros ni sobrescribir los existentes, incluidos los modificados tras la siembra.
- **FR-003a**: Para volver al estado semilla original, la documentación MUST indicar un comando que recree la base local; tras recrearla, el siguiente arranque aplica todas las versiones. La aplicación MUST NOT exponer una operación de restablecimiento.
- **FR-004**: Cada registro semilla MUST obtener siempre el mismo identificador, de modo que dos instalaciones locales compartan los mismos identificadores para los mismos datos.
- **FR-005**: Todo dato semilla MUST cumplir las mismas invariantes de dominio que un dato creado por la API, y el conjunto MUST ser coherente entre módulos. Si un registro o una relación las viola, la carga MUST fallar nombrando el registro.
- **FR-006**: Las fechas de la semilla MUST expresarse en relación con el momento de la carga y distribuirse en los meses previos, de modo que los listados ordenados por fecha y los plazos vigentes se vean realistas en cualquier momento en que se cargue.
- **FR-006a**: La semilla MUST contener registros suficientes para que cada listado paginado de la API (catálogo público y de administración, órdenes del cliente principal y del administrador, usuarios, movimientos de stock de al menos un producto) supere al menos una página completa con el tamaño de página por defecto. No se exige un volumen mayor.

**Catálogo e inventario**

- **FR-007**: El catálogo semilla MUST partir del JSON del frontend (editoriales, autores, categorías como géneros, series y productos con su editorial, autores, géneros, serie, volumen, precio, ISBN, fecha de publicación, descripción e imagen de portada). MAY corregirse, completarse y ampliarse donde haga falta para cumplir las invariantes del backend o cubrir los casos de FR-008.
- **FR-008**: El catálogo semilla MUST incluir al menos:
  - productos de los tres tipos (`BOOK` del frontend se carga como libro, `LIBRO`);
  - productos en cada estado de publicación: borrador, publicado y despublicado;
  - productos con y sin serie, con al menos una serie de varios volúmenes;
  - productos publicados agotados, con stock bajo y con stock holgado.
- **FR-009**: Cada producto MUST tener un historial de movimientos de stock cuya suma coincida con su stock actual, con al menos un ejemplo de cada motivo: reposición, corrección, pérdida, venta por orden y liberación por cancelación. Los ajustes manuales MUST atribuirse a una cuenta administradora semilla.

**Cuentas y perfil**

- **FR-010**: Las cuentas semilla MUST incluir las 5 cuentas del JSON del frontend con su correo, nombre y rol (`admin` → `ADMIN`, `client` → `CUSTOMER`). Además MUST incluir al menos un segundo administrador y un cliente bloqueado. Todas las cuentas semilla MUST compartir una única contraseña de demostración común, documentada y conforme a la política de contraseñas del backend, que solo se almacena hasheada.
- **FR-011**: Los clientes semilla MUST cubrir los casos del perfil:
  - un cliente con varias direcciones de envío, una de ellas predeterminada;
  - un cliente sin direcciones;
  - clientes con y sin teléfono.

**Carritos y órdenes**

- **FR-012**: Los carritos semilla MUST incluir:
  - un cliente con carrito activo de varios productos, listo para checkout;
  - un cliente con carrito que contiene un producto sin stock suficiente;
  - un cliente con carrito vacío o sin carrito.
- **FR-013**: Las órdenes semilla MUST incluir al menos una orden en cada estado: pendiente de pago (con plazo vigente al cargarse), pagada, enviada, entregada y cancelada.
- **FR-014**: Las órdenes canceladas semilla MUST incluir al menos una por cada motivo:
  - cancelada por el cliente;
  - expirada por falta de pago;
  - cancelada por un administrador tras el pago, con su reembolso registrado.
- **FR-015**: Cada orden semilla MUST tener:
  - líneas con precio unitario congelado;
  - un total igual a la suma de sus líneas;
  - una dirección de envío congelada;
  - un historial de estados completo y cronológico, coherente con su estado final;
  - los intentos de pago que correspondan, incluido al menos un caso de pago rechazado seguido de uno aprobado en la misma orden.
- **FR-016**: Las órdenes semilla MUST reflejarse en el inventario: los productos vendidos registran el movimiento de venta, y las cancelaciones tras la reserva registran la liberación (FR-009).
- **FR-017**: Reseñas y favoritos del JSON MUST NOT cargarse, porque el backend no los modela.
- **FR-018**: Si ya existe una cuenta con el correo de una cuenta semilla (p. ej. el administrador inicial provisionado), la carga MUST conservar la existente y omitir esa cuenta semilla y los datos que dependen de ella.

**Contrato OpenAPI**

- **FR-019**: El repositorio MUST contener una copia versionada del contrato OpenAPI 3 completo de la API.
- **FR-020**: La verificación del proyecto MUST fallar cuando el contrato publicado por la aplicación difiera de la copia versionada.
- **FR-021**: Cada operación del contrato MUST declarar sus respuestas de éxito y de error, estas últimas con el formato de problemas RFC 9457.
- **FR-022**: Cada operación del contrato MUST declarar su requisito de seguridad: las operaciones anónimas (lectura pública del catálogo y entrada de autenticación) sin token, y el resto con token bearer.
- **FR-023**: El contrato MUST describir los esquemas de petición y respuesta con sus restricciones de validación (obligatoriedad, longitudes, rangos, formatos) tal como las aplica la API.
- **FR-024**: El contrato publicado MUST seguir disponible en la ruta actual (`/v3/api-docs`), sin cambios incompatibles para quien ya lo consume.

**CORS**

- **FR-025**: Las respuestas a orígenes permitidos MUST exponer al código del navegador las cabeceras `Location` y `Retry-After`.
- **FR-026**: Las respuestas de comprobación previa MUST indicar un periodo de reutilización explícito.
- **FR-027**: Los orígenes permitidos MUST seguir configurándose explícitamente, y `*` MUST NOT aceptarse (se conserva el comportamiento actual).
- **FR-028**: Las peticiones con credenciales desde un origen permitido (cookie de renovación) MUST seguir funcionando (se conserva el comportamiento actual).

**Documentación**

- **FR-029**: La documentación del proyecto MUST incluir:
  - un catálogo de escenarios semilla que indique, para cada cuenta de demostración, sus credenciales y qué flujos permite visualizar o probar (p. ej. "cliente con orden pendiente de pago");
  - cómo se cargan los datos semilla, cómo se añade una versión nueva y cómo se restablecen recreando la base local;
  - cómo regenerar el contrato versionado;
  - cómo configurar los orígenes permitidos para el frontend.

**Mantenimiento de la semilla**

- **FR-030**: La verificación del proyecto MUST cargar el conjunto semilla completo contra el esquema vigente y fallar si no carga o si incumple FR-005. Así, una feature futura que cambie el modelo sin actualizar la semilla se detecta antes de integrarse.
- **FR-031**: Las instrucciones del proyecto MUST exigir que toda feature que añada o cambie entidades, estados, motivos, invariantes o migraciones actualice la semilla y el catálogo de escenarios con al menos un ejemplo de cada estado o flujo nuevo.

### Key Entities

- **Conjunto semilla**: los datos de demostración derivados del JSON del frontend, corregidos y ampliados. Se versiona junto al backend y solo se aplica en local.
- **Escenario semilla**: un caso de demostración con nombre (cuenta, orden, producto o carrito) que ilustra un flujo o estado concreto, documentado en el catálogo de escenarios.
- **Correspondencia de identificadores**: relación estable entre cada registro semilla y su identificador en el backend.
- **Contrato versionado**: copia del contrato OpenAPI 3 que publica la aplicación, guardada en el repositorio como referencia para el frontend.
- **Política CORS**: orígenes permitidos, métodos, cabeceras de petición, cabeceras de respuesta expuestas y periodo de reutilización de la comprobación previa.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un desarrollador obtiene un entorno local con catálogo navegable, cuentas, carritos, órdenes e inventario poblados en un único arranque, sin comandos adicionales.
- **SC-002**: Todos los títulos activos del JSON del frontend aparecen en el catálogo público semilla.
- **SC-003**: El 100 % de los estados y motivos enumerados en FR-008, FR-009 y FR-011–FR-015 tiene al menos un ejemplo en la semilla, verificable consultando la API.
- **SC-003a**: Cada listado paginado enumerado en FR-006a devuelve al menos dos páginas con el tamaño de página por defecto.
- **SC-004**: En el 100 % de los productos semilla el stock actual coincide con la suma de sus movimientos, y en el 100 % de las órdenes semilla el total coincide con la suma de sus líneas.
- **SC-005**: Tres arranques consecutivos sobre la misma base producen exactamente los mismos recuentos de registros.
- **SC-006**: Todas las cuentas de demostración documentadas inician sesión (o se rechazan, la bloqueada) con el resultado y el rol esperados.
- **SC-007**: Una orden semilla pendiente de pago puede pagarse y una pagada puede avanzar hasta entregada usando solo la API, en cualquier momento dentro de su plazo normal tras la carga.
- **SC-008**: El 100 % de las operaciones bajo `/api/v1` figura en el contrato versionado con respuestas de error y requisito de seguridad declarados.
- **SC-009**: Un cambio de API que no actualice el contrato versionado se detecta en el 100 % de los casos antes de integrarse.
- **SC-010**: El frontend en un origen permitido lee `Location` y `Retry-After` sin soluciones alternativas, y un origen no permitido sigue rechazado.
- **SC-011**: Un arranque en producción contiene cero registros semilla.
- **SC-012**: Un cambio de esquema que deje la semilla sin cargar se detecta en el 100 % de los casos antes de integrarse.

## Assumptions

- El JSON del frontend (`Proyecto-Mangateca/db/*.json`) es el punto de partida. Su contenido se incorpora al repositorio del backend como un conjunto adaptado y versionado, y no se lee del otro repositorio en tiempo de ejecución. A partir de esta feature, la semilla del backend pasa a ser la fuente de datos de demostración, y puede divergir del JSON cuando haga falta para cubrir flujos.
- El idioma y el número de páginas de cada producto se completan con valores realistas, al no existir en el JSON.
- Los hashes de contraseña del JSON del frontend se descartan, porque su texto en claro no está documentado. La contraseña de demostración común no es un secreto: solo da acceso a cuentas que existen en el entorno local (FR-002).
- Los campos de perfil que el JSON no trae se completan cuando un escenario lo requiere y, si no, quedan vacíos.
- El bloqueo temporal por intentos fallidos no se siembra, porque caduca en minutos. Se demuestra provocándolo en vivo (User Story 4, escenario 2).
- Las rutas, métodos y cabeceras de petición CORS actuales bastan para el frontend; esta feature solo añade cabeceras expuestas y el periodo de comprobación previa.
- No se añade ningún endpoint nuevo ni se cambia ninguno existente. El control del contrato puede revelar descripciones incompletas, que se corrigen sin alterar el comportamiento.
- No hay migración de datos en producción: la siembra es exclusiva del entorno local.
