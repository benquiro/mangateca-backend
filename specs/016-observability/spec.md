# Feature Specification: Observability

**Feature Branch**: `016-observability`

**Created**: 2026-11-11

**Status**: Draft

**Input**: User description: "016    Observability 🆕    Logs con ID de correlación, health checks, métricas, eventos de Modulith. Requiere enmienda (Actuator)"

## Contexto

El backend ya entrega todos los flujos de negocio, pero quien lo opera ve muy poco de lo que pasa dentro. Cuando un cliente reporta un error, no hay forma de encontrar las líneas de log de su petición entre las de las demás. No se sabe cuántas órdenes se crean ni cuántos pagos se rechazan, ni qué tan lento responde cada operación. Tampoco se sabe si un evento entre módulos quedó sin procesar, por ejemplo un producto creado cuyo nivel de stock nunca se inicializó.

Esta feature hace observable el backend en cuatro frentes:

1. **Correlación de logs**: cada petición lleva un identificador que aparece en todas sus líneas de log, en la respuesta y en los errores, y que acompaña también al trabajo que la petición dispara de forma asíncrona.
2. **Comprobaciones de salud**: un orquestador o un operador distingue entre "el proceso está vivo" y "el proceso puede atender tráfico".
3. **Métricas**: volumen, latencia y errores de la API, más contadores de los flujos de negocio clave.
4. **Eventos entre módulos**: visibilidad de los eventos de dominio publicados, completados y pendientes.

**Estado de partida verificado** (2026-11-11):

- La herramienta de gestión expone solo `health` e `info`, como exige la Constitución ("Actuator MUST exponer solo `health` e `info`"). `health` es anónimo, muestra los componentes y nunca sus detalles.
- Los logs ya usan el formato estructurado nativo (ECS) en consola. Ninguna línea lleva un identificador de petición.
- Los errores de la API se devuelven como *Problem Details*. No incluyen ningún identificador que el cliente pueda reportar.
- CORS expone hoy las cabeceras de respuesta `Location` y `Retry-After`.
- Los módulos publican eventos de dominio: alta de usuario, cambio de contraseña, cambio de rol, bloqueo y desbloqueo de cuenta, y alta de producto. El alta de producto la escucha inventario de forma asíncrona para inicializar el stock. Las publicaciones se registran de forma persistente, y nada informa hoy de las que no se completan.

**Dependencia normativa**: las métricas no pueden exponerse sin enmendar la regla de Higiene Operacional citada arriba. La enmienda se tramita en un PR dedicado, con su ADR, antes de implementar esta feature (ver Assumptions).

## Clarifications

### Session 2026-11-11

- Q: ¿Quién puede leer las métricas? → A: Un recolector con una credencial propia inyectada por variable de entorno (FR-022).
- Q: ¿Qué hacemos con los registros de eventos que ya se completaron? → A: Se borran automáticamente 7 días después de completarse; los pendientes nunca se borran (FR-026a).
- Q: ¿El endpoint de información debe mostrar qué versión está desplegada? → A: Sí, la versión y el commit de la build, sin datos del entorno ni del sistema (FR-016a).
- Q: Como un evento pendiente puede procesarse más de una vez al reiniciar, ¿se exige que cada oyente tolere duplicados? → A: Sí, todo oyente de eventos debe ser idempotente (FR-026b).

**Actores**:

- **Operador**: despliega y vigila el backend. Consulta salud, métricas y logs.
- **Orquestador o balanceador**: sondea la salud para decidir si reinicia el proceso o le envía tráfico.
- **Sistema de recolección de métricas**: lee las métricas periódicamente.
- **Cliente de la API** (frontend o desarrollador): recibe el identificador de correlación y lo reporta junto a un error.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Rastrear una petición en los logs (Priority: P1)

Un cliente recibe un error y lo reporta con el identificador que vino en la respuesta. El operador filtra los logs por ese identificador y obtiene todas las líneas de esa petición, y solo esas, incluidas las del trabajo asíncrono que la petición disparó.

**Why this priority**: es la capacidad de diagnóstico más básica y la que más tiempo ahorra. Además, las demás historias se apoyan en ella para enlazar métricas y eventos con peticiones concretas.

**Independent Test**: enviar una petición que falle, leer el identificador de la respuesta y filtrar los logs por él. Todas las líneas emitidas durante la petición lo llevan, y ninguna línea de otra petición lo lleva.

**Acceptance Scenarios**:

1. **Given** una petición sin identificador de correlación, **When** la API la atiende, **Then** genera un identificador nuevo, lo incluye en todas las líneas de log de la petición y lo devuelve en una cabecera de respuesta.
2. **Given** una petición con un identificador de correlación válido, **When** la API la atiende, **Then** reutiliza ese identificador en los logs y lo devuelve sin cambios en la respuesta.
3. **Given** una petición con un identificador de correlación inválido (demasiado largo o con caracteres no permitidos), **When** la API la atiende, **Then** descarta el valor recibido, genera uno nuevo y procesa la petición con normalidad.
4. **Given** una petición que termina en error, **When** la API devuelve el *Problem Details*, **Then** el cuerpo incluye el identificador de correlación de la petición.
5. **Given** un administrador que crea un producto, **When** inventario procesa de forma asíncrona el evento de alta, **Then** las líneas de log del procesamiento llevan el mismo identificador que la petición de alta.
6. **Given** el frontend en un origen permitido, **When** recibe una respuesta, **Then** su código puede leer la cabecera del identificador de correlación.
7. **Given** cualquier petición, **When** la API registra una línea de log, **Then** esa línea no contiene contraseñas, tokens ni datos personales, incluidos los parámetros de consulta.

---

### User Story 2 - Sondear la salud del servicio (Priority: P1)

Un orquestador consulta dos comprobaciones distintas. La de vida indica si el proceso responde, y sirve para decidir si reiniciarlo. La de disponibilidad indica si puede atender tráfico porque sus dependencias críticas responden, y sirve para decidir si enviarle peticiones.

**Why this priority**: sin esta distinción, una caída momentánea de la base de datos haría que el orquestador reiniciara el proceso en bucle en lugar de esperar a que la base vuelva.

**Independent Test**: con la base de datos disponible, ambas comprobaciones dan resultado positivo. Al detener la base, la de disponibilidad pasa a negativo y la de vida sigue en positivo. Al restaurar la base, la de disponibilidad vuelve a positivo sin reiniciar el proceso.

**Acceptance Scenarios**:

1. **Given** el backend arrancado con su base de datos disponible, **When** se consultan la vida y la disponibilidad, **Then** ambas responden positivamente.
2. **Given** el backend arrancado, **When** la base de datos deja de responder, **Then** la disponibilidad responde negativamente y la vida sigue respondiendo positivamente.
3. **Given** la base de datos restaurada, **When** se vuelve a consultar la disponibilidad, **Then** responde positivamente sin reiniciar el proceso.
4. **Given** el backend aún arrancando, **When** se consulta la disponibilidad, **Then** responde negativamente hasta que el arranque termina.
5. **Given** una consulta anónima a cualquier comprobación de salud, **When** el backend responde, **Then** muestra el estado global y el de cada componente, sin detalles internos (versiones, hosts, mensajes de error).

---

### User Story 3 - Medir el uso y el rendimiento de la API y del negocio (Priority: P2)

El operador consulta métricas de volumen, latencia y errores por operación de la API, junto a contadores de los flujos de negocio clave: órdenes creadas, pagos aprobados y rechazados, órdenes canceladas por motivo, inicios de sesión fallidos y bloqueos de cuenta.

**Why this priority**: permite detectar degradaciones y anomalías antes de que los usuarios las reporten. Depende de la enmienda constitucional, así que no puede entregarse antes que las historias P1.

**Independent Test**: con acceso autorizado a las métricas, ejecutar un flujo de compra completo y un pago rechazado, y comprobar que los contadores y las latencias correspondientes aumentan. Sin acceso autorizado, comprobar que las métricas se rechazan.

**Acceptance Scenarios**:

1. **Given** varias peticiones a una operación de la API, **When** se leen las métricas, **Then** muestran el número de peticiones, su latencia y su resultado, agrupados por operación (plantilla de ruta, método y clase de estado), nunca por la ruta concreta con identificadores.
2. **Given** un cliente que crea y paga una orden, **When** se leen las métricas, **Then** aumentan en uno los contadores de órdenes creadas y de pagos aprobados.
3. **Given** un pago rechazado por la pasarela, **When** se leen las métricas, **Then** aumenta el contador de pagos rechazados.
4. **Given** órdenes canceladas por el cliente, por expiración y por un administrador, **When** se leen las métricas, **Then** el contador de cancelaciones distingue cada motivo.
5. **Given** inicios de sesión fallidos que bloquean una cuenta, **When** se leen las métricas, **Then** aumentan los contadores de inicios fallidos y de bloqueos temporales.
6. **Given** cualquier métrica, **When** se inspeccionan sus dimensiones, **Then** ninguna contiene datos personales ni valores no acotados (correos, identificadores de usuario u orden, texto libre).
7. **Given** una consulta a las métricas sin la autorización definida, **When** el backend responde, **Then** la rechaza sin revelar ninguna métrica.

---

### User Story 4 - Vigilar los eventos entre módulos (Priority: P2)

El operador ve cuántos eventos de dominio se publican y completan, y cuántos quedan pendientes y desde cuándo. Cuando el procesamiento de un evento falla, encuentra en los logs qué evento falló, qué módulo lo procesaba y el identificador de la petición que lo originó.

**Why this priority**: un evento sin procesar deja datos incoherentes entre módulos sin ningún error visible para el usuario, como un producto publicado que no tiene nivel de stock. Es el fallo más silencioso del sistema.

**Independent Test**: provocar que el procesamiento de un evento falle y comprobar que la métrica de pendientes aumenta, que la antigüedad del pendiente más antiguo crece, y que el log del fallo identifica el tipo de evento, el módulo y el identificador de correlación.

**Acceptance Scenarios**:

1. **Given** eventos publicados y procesados con éxito, **When** se leen las métricas, **Then** los contadores de eventos publicados y completados aumentan por tipo de evento.
2. **Given** el procesamiento de un evento que falla, **When** se leen las métricas, **Then** el número de publicaciones pendientes aumenta y se informa la antigüedad de la más antigua.
3. **Given** el procesamiento de un evento que falla, **When** se revisan los logs, **Then** una línea de error indica el tipo de evento, el módulo que lo procesaba y el identificador de correlación de la petición de origen, sin el contenido del evento.
4. **Given** publicaciones pendientes, **When** se consulta la disponibilidad, **Then** el backend sigue disponible, porque los pendientes se vigilan por métricas y no deben provocar reinicios ni cortes de tráfico.
5. **Given** publicaciones pendientes al reiniciar el backend, **When** termina el arranque, **Then** se vuelven a procesar y, si tienen éxito, dejan de contar como pendientes.
6. **Given** publicaciones completadas hace más de 7 días y una pendiente igual de antigua, **When** se ejecuta la limpieza, **Then** se borran las completadas y se conserva la pendiente.

---

### Edge Cases

- Un cliente envía un identificador de correlación con saltos de línea o caracteres de control para inyectar líneas falsas en el log: se descarta y se genera uno nuevo.
- Un cliente envía el mismo identificador en peticiones distintas: se respeta; la unicidad es responsabilidad de quien lo genera.
- Una petición rechazada antes de llegar a la lógica de negocio (autenticación fallida, CORS, cuerpo malformado) también recibe y devuelve identificador de correlación.
- Un trabajo programado (por ejemplo, la expiración de órdenes impagas) no nace de una petición: cada ejecución recibe su propio identificador, y lo hereda el trabajo asíncrono que dispare.
- Una ruta inexistente (404) no debe crear una serie de métricas por cada ruta inventada; se agrupa bajo una única etiqueta de ruta desconocida.
- Las propias comprobaciones de salud y la lectura de métricas, sondeadas cada pocos segundos, no deben inundar los logs.
- La base de datos cae mientras se procesa un evento: el evento queda pendiente y se reprocesa al reiniciar, sin perderse.
- Un evento que ya se procesó, pero cuya finalización no llegó a registrarse, se reprocesa al reiniciar: el oyente idempotente no duplica su efecto.
- Una publicación pendiente con más de 7 días no se borra: la limpieza solo afecta a las completadas.
- Los datos semilla cargados al arrancar no deben dejar publicaciones de eventos pendientes.

## Requirements *(mandatory)*

### Functional Requirements

**Correlación de logs**

- **FR-001**: Cada petición HTTP MUST tener un identificador de correlación. Si la petición trae uno válido en la cabecera de correlación, se reutiliza; si no trae ninguno o es inválido, se genera uno nuevo.
- **FR-002**: Un identificador recibido MUST considerarse válido solo si tiene entre 1 y 64 caracteres y usa exclusivamente letras ASCII, dígitos, guion, guion bajo y punto.
- **FR-003**: Toda respuesta MUST incluir el identificador de correlación en la misma cabecera, incluidas las respuestas de error y las rechazadas por seguridad.
- **FR-004**: Todo *Problem Details* de error MUST incluir el identificador de correlación como propiedad del cuerpo.
- **FR-005**: Toda línea de log emitida mientras se atiende una petición MUST incluir el identificador de correlación como campo estructurado.
- **FR-006**: El trabajo asíncrono disparado por una petición, incluido el procesamiento de eventos de dominio, MUST registrar sus logs con el identificador de correlación de esa petición.
- **FR-007**: Cada ejecución de un trabajo programado MUST recibir su propio identificador de correlación, y lo hereda el trabajo asíncrono que dispare.
- **FR-008**: Las líneas de log de una petición autenticada MUST incluir el identificador interno del usuario y MUST NOT incluir su correo ni otros datos personales.
- **FR-009**: El backend MUST registrar una línea por petición atendida con método, plantilla de ruta, estado, duración e identificador de correlación. MUST NOT registrar parámetros de consulta, cuerpos ni cabeceras de autenticación. Las comprobaciones de salud y la lectura de métricas MUST NOT generar esta línea.
- **FR-010**: CORS MUST exponer la cabecera de correlación a los orígenes permitidos, además de las ya expuestas.
- **FR-011**: El contrato OpenAPI MUST documentar la cabecera de correlación en las peticiones y respuestas, y la propiedad de correlación en el esquema de error.

**Comprobaciones de salud**

- **FR-012**: El backend MUST ofrecer una comprobación de vida y una de disponibilidad, separadas y anónimas.
- **FR-013**: La comprobación de vida MUST depender solo del estado interno del proceso y MUST NOT depender de la base de datos ni de otros sistemas externos.
- **FR-014**: La comprobación de disponibilidad MUST responder negativamente mientras el arranque no ha terminado o la base de datos no responde, y MUST volver a positivo sola cuando la base se recupera.
- **FR-015**: Las publicaciones de eventos pendientes MUST NOT afectar a la vida ni a la disponibilidad.
- **FR-016**: Las respuestas anónimas de salud MUST mostrar el estado global y el de cada componente, y MUST NOT mostrar detalles internos.
- **FR-016a**: La información anónima del servicio MUST mostrar la versión y el commit de la build desplegada, y MUST NOT mostrar datos del entorno, del sistema operativo ni de la máquina virtual.

**Métricas**

- **FR-017**: El backend MUST medir el número de peticiones, la latencia y el resultado de cada operación de la API, agrupados por método, plantilla de ruta y clase de estado. Las rutas sin coincidencia MUST agruparse bajo una única etiqueta.
- **FR-018**: El backend MUST contar: órdenes creadas, pagos aprobados, pagos rechazados, órdenes canceladas por motivo (cliente, expiración, administrador), inicios de sesión fallidos y bloqueos temporales de cuenta por intentos fallidos.
- **FR-019**: El backend MUST exponer las métricas estándar del proceso y de su conexión a la base de datos: memoria, hilos, tiempo activo y uso del pool de conexiones.
- **FR-020**: Ninguna dimensión de métrica MUST contener datos personales ni valores no acotados; cada dimensión MUST tener un conjunto de valores finito y conocido.
- **FR-021**: Las métricas MUST estar disponibles en un formato que un sistema de recolección pueda leer periódicamente.
- **FR-022**: El acceso a las métricas MUST restringirse a un recolector autenticado con una credencial propia, distinta de las cuentas de usuario e inyectada por variable de entorno. Sin esa credencial configurada, las métricas MUST permanecer inaccesibles. Una consulta sin credencial o con una credencial incorrecta MUST rechazarse sin revelar métricas. La credencial MUST NOT versionarse ni registrarse en los logs.

**Eventos entre módulos**

- **FR-023**: El backend MUST contar los eventos de dominio publicados y completados por tipo de evento.
- **FR-024**: El backend MUST informar el número de publicaciones de eventos pendientes y la antigüedad de la más antigua.
- **FR-025**: Cuando falle el procesamiento de un evento, el backend MUST registrar una línea de error con el tipo de evento, el módulo que lo procesaba y el identificador de correlación de origen, y MUST NOT registrar el contenido del evento.
- **FR-026**: Las publicaciones pendientes MUST reprocesarse al reiniciar el backend.
- **FR-026a**: Las publicaciones completadas MUST borrarse automáticamente 7 días después de su finalización. Las publicaciones pendientes MUST NOT borrarse, sea cual sea su antigüedad.
- **FR-026b**: Todo oyente de eventos de dominio MUST ser idempotente: procesar dos veces el mismo evento MUST dejar el mismo resultado que procesarlo una vez.

**Gobierno**

- **FR-027**: La enmienda de la regla "Actuator MUST exponer solo `health` e `info`" MUST aprobarse y fusionarse en un PR dedicado, con su ADR, antes de exponer cualquier capacidad de gestión adicional.
- **FR-028**: Ningún endpoint de gestión distinto de los autorizados por la Constitución enmendada MUST quedar expuesto.

### Key Entities

- **Identificador de correlación**: valor opaco que identifica una petición o una ejecución programada y acompaña a todo el trabajo derivado de ella. No se persiste en el dominio.
- **Comprobación de salud**: resultado de vida o de disponibilidad, con su estado global y el estado de cada componente.
- **Métrica**: medida con nombre, tipo (contador, duración, valor instantáneo) y dimensiones acotadas.
- **Publicación de evento**: registro persistente existente de un evento de dominio entregado a un módulo oyente, con su momento de publicación y, si terminó, de finalización. Se conserva 7 días después de completarse; mientras está pendiente, se conserva indefinidamente.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A partir del identificador de un error reportado, un operador obtiene en una sola búsqueda el 100 % de las líneas de log de esa petición, incluidas las de su trabajo asíncrono.
- **SC-002**: El 100 % de las respuestas de la API, incluidas las de error, llevan identificador de correlación.
- **SC-003**: Ante una caída de la base de datos, el servicio deja de recibir tráfico en el siguiente sondeo de disponibilidad y lo recupera en el siguiente sondeo tras volver la base, sin ningún reinicio del proceso.
- **SC-004**: Un evento que no se procesa se detecta por métricas en menos de 1 minuto desde el fallo.
- **SC-005**: Un operador responde en menos de 1 minuto a "¿cuántas órdenes se crearon y cuántos pagos se rechazaron en la última hora?" sin consultar la base de datos.
- **SC-006**: Ninguna línea de log ni dimensión de métrica contiene contraseñas, tokens, correos ni otros datos personales, comprobado por pruebas automáticas.
- **SC-007**: Medir y registrar no añade más de un 5 % de latencia media a las operaciones de la API.

## Assumptions

- La cabecera de correlación será `X-Request-Id`, el nombre más extendido; puede ajustarse en el plan.
- El formato de log sigue siendo el estructurado nativo ya configurado (ECS); esta feature solo añade campos.
- El identificador interno del usuario (UUID opaco) no se considera dato personal a efectos de logs, porque no identifica a la persona sin acceso a la base de datos.
- La recolección y el almacenamiento de métricas y logs (servidores de métricas, paneles, alertas) quedan fuera de alcance; esta feature solo los produce y los expone.
- El rastreo distribuido entre servicios queda fuera de alcance, porque el backend es un único monolito.
- No se ofrece reprocesamiento manual de eventos pendientes; el reprocesamiento ocurre al reiniciar.
- La enmienda constitucional es MAJOR (relaja una regla) y requiere ADR porque añade dependencias y un segundo mecanismo de autenticación, exclusivo del recolector de métricas.
- Esta feature no añade entidades, estados ni motivos de dominio. Los datos semilla no cambian, pero la verificación que carga la semilla completa debe seguir pasando sin dejar eventos pendientes.
