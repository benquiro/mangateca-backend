# Feature Specification: Production Packaging, Horizontal Scaling and Distributed Tracing

**Feature Branch**: `032-production-scaling-tracing`

**Created**: 2026-11-14

**Status**: Draft

**Input**: User description: "032-production-scaling-tracing │ 10 + 11 + 12 (Docker, Redis/ShedLock, OTel) │ platform (transversal)"

## Contexto

Hoy la aplicación solo se ejecuta desde el código fuente y está pensada para **una sola instancia**. Varias decisiones previas lo dejan escrito como límite conocido:

- **Caché del catálogo y de las calificaciones** (ADR-009): cada instancia tiene su propia caché y su propio contador de generación; un cambio de catálogo hecho en una instancia no invalida la caché de las demás, que seguirían sirviendo datos viejos.
- **Límite de peticiones** (`docs/security.md`, FR-002a de la feature 020): los contadores viven en la memoria de cada instancia; con N instancias el límite efectivo se multiplica por N.
- **Tareas programadas**: la expiración de pedidos pendientes (cada 30 s), la limpieza de carritos abandonados, de tokens de refresco, de claves de idempotencia de pagos y de publicaciones de eventos completadas, y el refresco de las métricas de eventos pendientes se ejecutarían a la vez en cada instancia.
- **Republicación de eventos pendientes al arrancar** (`docs/observability.md`): pensada para una sola instancia; con varias, cada arranque podría reprocesar publicaciones que otra instancia está procesando.
- **Diagnóstico**: cada petición lleva un identificador de correlación (`X-Request-Id`, feature 016), pero no hay forma de ver **dónde se fue el tiempo** de una petición lenta (base de datos, envío de correo, pasarela de pago, oyentes asíncronos).

Esta feature agrupa los puntos 10, 11 y 12 de la hoja de ruta: empaquetar la aplicación como imagen de contenedor lista para producción, permitir varias instancias detrás de un balanceador sin cambiar el comportamiento observable, y añadir trazas distribuidas.

## Clarifications

### Session 2026-11-14

- Q: ¿Es el almacén compartido obligatorio en todos los entornos o la aplicación puede funcionar sin él como instancia única en memoria? → A: Obligatorio en todos los entornos; sin él configurado el arranque falla, y si cae en marcha se degrada (FR-013). No existe modo en memoria.
- Q: ¿Cómo se comportan los límites de peticiones (incluidos los de autenticación) si el almacén compartido cae en marcha? → A: Todas las cuotas, también las de autenticación, pasan a contarse por instancia hasta que el almacén vuelve; nunca se desactivan ni se rechazan con `503`.
- Q: ¿Qué objetivo de rendimiento se exige con dos instancias? → A: Con la misma carga total que la referencia de la feature 025 repartida entre dos instancias, el p95 de las lecturas del catálogo no empeora más de un 10 % frente a una sola instancia; no se exige un multiplicador de capacidad.
- Q: ¿Qué protección se exige a la conexión con el almacén compartido fuera de desarrollo? → A: Contraseña obligatoria inyectada por entorno (sin ella el arranque falla); cifrado de la conexión activable por configuración, no obligatorio.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Desplegar la aplicación desde una imagen de contenedor (Priority: P1)

Como operador, quiero construir una única imagen de contenedor de la aplicación y arrancarla en cualquier entorno inyectando solo la configuración y los secretos de ese entorno, para desplegar siempre el mismo artefacto verificado.

**Why this priority**: es el requisito previo de los otros dos puntos: sin un artefacto desplegable no hay varias instancias que coordinar ni trazas de producción que mirar. Por sí sola ya aporta valor: un despliegue reproducible.

**Independent Test**: construir la imagen, arrancarla contra una base de datos vacía con las variables de entorno documentadas y comprobar que aplica las migraciones, responde `UP` en liveness y readiness y sirve el catálogo público; detenerla y comprobar que termina las peticiones en curso.

**Acceptance Scenarios**:

1. **Given** el código de una versión, **When** el operador construye la imagen con el comando documentado, **Then** obtiene una imagen que contiene solo lo necesario para ejecutar la aplicación (sin código fuente, herramientas de compilación ni dependencias de desarrollo o de prueba).
2. **Given** la imagen, **When** se arranca con la configuración y los secretos inyectados por variables de entorno, **Then** la aplicación arranca, aplica las migraciones pendientes y las sondas de liveness y readiness responden `UP`.
3. **Given** la imagen, **When** se arranca sin un secreto obligatorio (p. ej. las claves de firma de tokens), **Then** el arranque falla de inmediato con un mensaje que nombra la variable que falta y sin mostrar valores de otros secretos.
4. **Given** una instancia atendiendo peticiones, **When** el orquestador le pide que se detenga, **Then** deja de declararse lista, termina las peticiones en curso dentro del plazo de apagado y sale sin cortar respuestas a medias.
5. **Given** la imagen en ejecución, **When** se inspecciona el proceso, **Then** no se ejecuta como superusuario y no contiene secretos, claves ni datos semilla.
6. **Given** la imagen en ejecución, **When** se consulta el endpoint de información, **Then** muestra la versión y el commit con que se construyó la imagen.

---

### User Story 2 - Ejecutar varias instancias sin cambiar el comportamiento (Priority: P1)

Como operador, quiero ejecutar dos o más instancias de la aplicación contra la misma base de datos detrás de un balanceador, para absorber más carga y sobrevivir a la caída de una instancia, sin que los clientes noten ninguna diferencia frente a una sola instancia.

**Why this priority**: es el objetivo de escalado de la feature y elimina los límites de "una sola instancia" documentados en ADR-009, `docs/security.md` y `docs/observability.md`. Sin esto, desplegar una segunda réplica produce datos viejos, límites de peticiones multiplicados y tareas duplicadas.

**Independent Test**: levantar dos instancias contra la misma base de datos y el mismo almacén compartido, enviar las peticiones alternando entre ellas y comprobar los escenarios siguientes.

**Acceptance Scenarios**:

1. **Given** dos instancias que ya sirvieron (y guardaron en caché) el detalle de un producto, **When** un administrador cambia ese producto a través de una de ellas, **Then** la siguiente lectura en **cualquiera** de las dos devuelve el dato nuevo.
2. **Given** un cliente con una cuota de N peticiones por ventana, **When** reparte sus peticiones entre dos instancias, **Then** se le atienden como mucho N en la ventana en total (no N por instancia) y la petición N+1 recibe `429` con el mismo cuerpo y cabecera `Retry-After` que hoy.
3. **Given** dos instancias en marcha, **When** llega la hora de cualquier tarea programada, **Then** esa ejecución la hace una sola instancia; si esa instancia cae a mitad, la siguiente ejecución programada la hace otra.
4. **Given** un pedido pendiente que ha superado su plazo, **When** las dos instancias están en marcha, **Then** se expira una sola vez: el stock reservado se libera una sola vez y se emite un solo evento de expiración.
5. **Given** publicaciones de eventos pendientes y dos instancias que arrancan a la vez, **When** se republican, **Then** cada publicación pendiente la procesa una sola instancia.
6. **Given** dos instancias, **When** una se detiene o cae, **Then** la otra sigue atendiendo todas las peticiones, ejecutando las tareas programadas y sirviendo tokens válidos emitidos por la caída.
7. **Given** una sesión iniciada en una instancia, **When** sus siguientes peticiones o su renovación de token llegan a la otra, **Then** se aceptan igual que si llegaran a la primera.

---

### User Story 3 - Seguir una petición de principio a fin (Priority: P2)

Como desarrollador u operador, quiero ver cada petición como una traza con sus pasos (entrada HTTP, consultas a la base de datos, llamadas salientes y oyentes asíncronos que desencadena) y sus tiempos, para encontrar en minutos por qué una petición concreta fue lenta o falló.

**Why this priority**: mejora el diagnóstico pero no cambia lo que ven los clientes; las métricas y los logs correlacionados (feature 016) ya cubren la detección. Depende de US1 para tener trazas en el entorno desplegado.

**Independent Test**: con el recolector de trazas local en marcha, hacer un pedido completo (checkout y pago simulado) y comprobar en el visor que aparece una traza con los pasos esperados y que su identificador figura en las líneas de log de esa petición.

**Acceptance Scenarios**:

1. **Given** el recolector de trazas configurado, **When** se atiende una petición, **Then** se registra una traza con un paso de entrada (método, ruta como plantilla, estado) y pasos hijos para cada consulta a la base de datos y cada llamada saliente (correo, pasarela de pago).
2. **Given** una petición que publica un evento atendido por un oyente asíncrono, **When** el oyente se ejecuta, **Then** su trabajo aparece en la misma traza que la petición de origen.
3. **Given** una petición atendida, **When** se miran sus líneas de log, **Then** cada una lleva el identificador de traza además del `requestId`, y con ese identificador se encuentra la traza.
4. **Given** una petición que falla con un error interno, **When** se consulta su traza, **Then** el paso que falló aparece marcado como error con el tipo de excepción, sin el mensaje ni datos de la petición.
5. **Given** una tarea programada que se ejecuta, **When** termina, **Then** aparece como su propia traza con sus consultas a la base de datos.
6. **Given** que el recolector de trazas no está disponible, **When** se atienden peticiones, **Then** responden igual y sin empeorar su latencia más allá del margen de FR-031; las trazas se pierden sin errores visibles para el cliente.
7. **Given** una petición entrante que ya trae contexto de traza de un cliente externo, **When** se atiende, **Then** la traza de la aplicación continúa la del cliente.

---

### Edge Cases

- **Almacén compartido caído o lento**: la aplicación sigue atendiendo. Las lecturas del catálogo van a la base de datos (sin caché) y el límite de peticiones pasa a contarse por instancia hasta que el almacén vuelve; ambos casos dejan una métrica y una línea WARN por transición (no por petición). La readiness **no** cae por el almacén compartido: perderlo degrada pero no impide servir.
- **Almacén compartido vuelve tras una caída**: ninguna instancia sirve desde caché un dato cambiado durante la caída.
- **Coordinación de tareas programadas no disponible** (la base de datos caída): ninguna tarea se ejecuta; cuando vuelve, la siguiente ejecución programada se hace normalmente.
- **Una tarea tarda más que su intervalo** (p. ej. la expiración de pedidos, cada 30 s): no se solapan dos ejecuciones de la misma tarea, ni en la misma instancia ni en otra.
- **Instancia que muere con la tarea a medias**: el bloqueo de esa tarea se libera solo tras un plazo máximo y otra instancia la retoma en la siguiente ejecución; el plazo máximo es mayor que la duración normal de la tarea.
- **Relojes de instancias desalineados**: la exclusión de tareas programadas no depende del reloj local de cada instancia.
- **Refresco de métricas de eventos pendientes**: cada instancia sigue exponiendo el mismo valor (es una lectura), pero la consulta a la base de datos la hace una sola instancia por intervalo o, si cada una lo lee, no se duplica ningún efecto.
- **Despliegue escalonado** (instancias de la versión vieja y la nueva a la vez): la caché compartida no rompe a ninguna de las dos; un dato guardado por una versión con otra forma se ignora y se vuelve a cargar, nunca produce un error.
- **Trazas con datos sensibles**: los pasos de base de datos no incluyen los valores de los parámetros; los atributos de la traza no incluyen cuerpos, tokens, contraseñas, correos ni la cadena de consulta.
- **Muestreo**: con un porcentaje de muestreo inferior al 100 %, una traza se conserva o se descarta entera (no a trozos), incluidos sus oyentes asíncronos.
- **Sondas, métricas y documentación** (`/actuator/**`, la UI de la API): no generan trazas, para no ahogar las útiles.
- **Imagen arrancada sin almacén compartido configurado, o sin su contraseña fuera de desarrollo**: el arranque falla con un mensaje que nombra la variable que falta (FR-012a, FR-012b).

## Requirements *(mandatory)*

### Functional Requirements

#### Empaquetado y despliegue (punto 10)

- **FR-001**: El proyecto MUST producir, con un comando documentado, una imagen de contenedor que ejecute la aplicación y contenga solo lo necesario en tiempo de ejecución: sin código fuente, herramientas de compilación, dependencias de desarrollo o de prueba, secretos, claves ni datos semilla.
- **FR-002**: La imagen MUST configurarse por completo mediante variables de entorno (base de datos, almacén compartido, correo, claves de firma, credencial de métricas, orígenes CORS, recolector de trazas); `docs/` MUST listar cada variable, si es obligatoria y su valor por defecto.
- **FR-003**: El proceso de la imagen MUST NOT ejecutarse como superusuario.
- **FR-004**: La imagen MUST declarar su comprobación de salud usando la sonda de liveness existente, y la documentación MUST indicar qué sonda usar para liveness y cuál para readiness.
- **FR-005**: Al recibir la orden de parada, la instancia MUST dejar de declararse lista, terminar las peticiones en curso dentro de un plazo configurable (por defecto 30 s) y salir.
- **FR-006**: El endpoint de información MUST mostrar la versión y el commit de la imagen, sin datos del entorno, del sistema operativo ni de la máquina virtual (Higiene Operacional).
- **FR-007**: Los logs de la instancia en contenedor MUST salir por la salida estándar en el formato estructurado actual.
- **FR-008**: El repositorio MUST incluir una definición para levantar localmente un entorno de tipo producción con **dos** instancias de la imagen detrás de un balanceador, la base de datos, el almacén compartido y el recolector de trazas, para verificar US2 y US3 de extremo a extremo.
- **FR-009**: La integración continua MUST construir la imagen en cada cambio y fallar si la construcción falla; publicarla en un registro queda fuera de alcance.

#### Varias instancias (punto 11)

- **FR-010**: La caché de lecturas del catálogo y la de calificaciones MUST ser coherente entre instancias: tras un cambio confirmado en cualquier instancia, ninguna instancia MUST servir el dato anterior en lecturas que empiecen después de la confirmación (mismo contrato que hoy tiene una sola instancia, FR-005 de la feature 025).
- **FR-011**: Las garantías actuales de la caché MUST mantenerse: no se guardan errores, no se guarda la disponibilidad de stock, se guardan vistas y no entidades, y una lectura que empezó antes de una invalidación no puede dejar en caché un dato viejo.
- **FR-012**: El límite de peticiones por cliente MUST contarse de forma conjunta entre todas las instancias: un cliente no puede obtener más de N peticiones atendidas por ventana sumando todas las instancias. Las cuotas, las ventanas, la clave de cliente, la respuesta `429` y la cabecera `Retry-After` MUST NOT cambiar.
- **FR-012a**: El almacén compartido MUST ser obligatorio en todos los entornos (desarrollo, pruebas y producción): si su conexión no está configurada, el arranque MUST fallar con un mensaje que nombre la variable que falta. MUST NOT existir un modo alternativo con caché y límite de peticiones solo en memoria.
- **FR-012b**: Fuera del perfil de desarrollo, la conexión con el almacén compartido MUST autenticarse con una contraseña inyectada por variable de entorno; si falta, el arranque MUST fallar con un mensaje que nombre la variable, sin mostrar su valor. El cifrado de la conexión MUST poder activarse por configuración y está desactivado por defecto. La contraseña MUST NOT versionarse ni registrarse en logs (Higiene Operacional).
- **FR-013**: Si el almacén compartido no responde, la aplicación MUST seguir atendiendo: las lecturas del catálogo y las calificaciones van a la base de datos sin caché, y todas las cuotas del límite de peticiones, incluidas las de autenticación, se cuentan por instancia (el límite efectivo es como mucho N por el número de instancias; nunca se desactiva ni responde `503` por esta causa) hasta que el almacén vuelve, momento en que se retoma el conteo conjunto; cada transición (pérdida y recuperación) MUST dejar una línea WARN y quedar reflejada en una métrica. La pérdida del almacén MUST NOT hacer caer la readiness.
- **FR-014**: Al recuperar el almacén compartido, ninguna instancia MUST servir desde caché un dato que cambió mientras estaba caído.
- **FR-015**: Cada tarea programada existente (expiración de pedidos, limpieza de carritos abandonados, de tokens de refresco, de claves de idempotencia de pagos y de publicaciones de eventos completadas) MUST ejecutarse en una sola instancia por cada ejecución programada, y dos ejecuciones de la misma tarea MUST NOT solaparse.
- **FR-016**: Cada tarea programada MUST tener un plazo máximo de bloqueo, mayor que su duración normal, tras el cual otra instancia puede ejecutarla si la que la tenía cayó.
- **FR-017**: El refresco de las métricas de eventos pendientes MUST seguir exponiendo en cada instancia el valor correcto, sin efectos duplicados.
- **FR-018**: La republicación de publicaciones de eventos pendientes MUST garantizar que cada publicación la procesa una sola instancia aunque varias arranquen a la vez.
- **FR-019**: Los tokens emitidos por cualquier instancia MUST validarse en todas (las claves de firma vienen del entorno, ADR-006) y la renovación y el cierre de sesión MUST funcionar con independencia de la instancia que atienda cada petición.
- **FR-020**: El comportamiento observable por los clientes de la API (respuestas, códigos, cabeceras, eventos de negocio y correos enviados) con dos instancias MUST ser el mismo que con una; en particular, ningún correo ni evento de negocio MUST emitirse dos veces por culpa de haber dos instancias.
- **FR-021**: Las métricas MUST seguir siendo por instancia y MUST permitir distinguir de qué instancia proceden; los contadores nuevos (fallos del almacén compartido, ejecuciones de tareas omitidas por estar bloqueadas) MUST tener dimensiones de valores finitos y sin PII.

#### Trazas distribuidas (punto 12)

- **FR-022**: Cada petición HTTP atendida MUST producir una traza con un paso raíz que registre método, ruta como plantilla (no la ruta concreta) y estado de la respuesta.
- **FR-023**: La traza MUST incluir pasos hijos para las consultas a la base de datos, los envíos de correo, las llamadas a la pasarela de pago y los accesos al almacén compartido, con su duración.
- **FR-024**: Los oyentes asíncronos de eventos MUST continuar la traza de la petición que publicó el evento; las tareas programadas MUST producir su propia traza.
- **FR-025**: Cada línea de log emitida durante una petición, un oyente o una tarea programada MUST incluir el identificador de traza y el de paso, además del `requestId` existente, que MUST NOT cambiar.
- **FR-026**: Las trazas MUST NOT contener valores de parámetros de consultas, cuerpos de petición o respuesta, cadenas de consulta, cabeceras de autorización, tokens, contraseñas, correos ni otros datos personales.
- **FR-027**: Un paso que termina con excepción MUST marcarse como error con el tipo de la excepción, sin su mensaje.
- **FR-028**: El porcentaje de muestreo MUST configurarse por entorno (por defecto: 100 % en desarrollo, 10 % en producción); la decisión de muestreo MUST aplicarse a la traza completa, incluidos sus oyentes asíncronos.
- **FR-029**: Una petición entrante con contexto de traza en el formato estándar MUST continuar esa traza.
- **FR-030**: Las peticiones a `/actuator/**` y a la documentación de la API MUST NOT generar trazas.
- **FR-031**: Las trazas MUST enviarse a un recolector configurable en un formato estándar abierto; si el recolector no está configurado o no responde, la aplicación MUST seguir funcionando sin errores visibles, descartando trazas, y el p95 de las lecturas del catálogo MUST NOT empeorar más de un 10 % frente al mismo escenario con el recolector disponible.
- **FR-032**: El stack local de observabilidad (perfil `observability` de `compose.yaml`) MUST incluir un recolector y un visor de trazas, y la documentación de observabilidad MUST explicar cómo ir de una línea de log o de un pico en una métrica a la traza correspondiente.

#### Documentación y decisiones

- **FR-033**: Cada dependencia o servicio externo nuevo MUST justificarse en un ADR (Constitución III); ADR-009 MUST actualizarse para retirar el límite de "una sola instancia", y `docs/security.md` y `docs/observability.md` MUST dejar de describir el comportamiento por instancia como límite.

### Key Entities

- **Imagen de la aplicación**: artefacto inmutable de una versión; se identifica por versión y commit; no contiene configuración de entorno.
- **Bloqueo de tarea programada**: registro compartido por todas las instancias que indica qué tarea está en ejecución, por quién y hasta cuándo como máximo; se libera al terminar o al vencer su plazo.
- **Entrada de caché**: vista inmutable de una lectura del catálogo o de calificaciones, guardada en cada instancia y asociada a la generación vigente cuando se cargó; la generación es compartida por todas las instancias, así que la entrada es invisible en cualquier instancia para lecturas posteriores a una invalidación.
- **Contador de límite de peticiones**: peticiones atendidas por cliente y cuota dentro de su ventana, compartido por todas las instancias.
- **Traza / paso**: registro de una unidad de trabajo (petición, consulta, llamada saliente, oyente, tarea) con identificador, padre, nombre, duración, estado y atributos sin datos sensibles.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Desde un clon limpio, un operador construye la imagen y arranca la aplicación contra una base de datos vacía siguiendo solo la documentación, y liveness y readiness responden `UP` en menos de 60 s tras arrancar el contenedor.
- **SC-002**: Al detener una instancia bajo carga constante, el 100 % de las peticiones ya aceptadas reciben su respuesta completa.
- **SC-003**: Con dos instancias, tras un cambio de catálogo confirmado, el 100 % de las lecturas posteriores en cualquiera de las dos devuelven el dato nuevo (0 lecturas viejas en 1 000 intentos alternados).
- **SC-004**: Con dos instancias, un cliente que reparte sus peticiones entre ambas recibe como máximo N peticiones atendidas por ventana (con N su cuota), en 10 de 10 repeticiones.
- **SC-005**: Con dos instancias durante 10 minutos, cada tarea programada se ejecuta una sola vez por ejecución programada, y ningún pedido se expira ni ningún correo se envía dos veces.
- **SC-006**: Al tumbar una de dos instancias bajo carga, la otra atiende el 100 % de las peticiones posteriores y retoma las tareas programadas en la siguiente ejecución.
- **SC-007**: Con el almacén compartido caído, el 100 % de las lecturas públicas siguen respondiendo correctamente y la readiness sigue en `UP`.
- **SC-008**: En la prueba de carga de referencia (feature 025) con una instancia, el p95 de las lecturas del catálogo no empeora más de un 10 % frente a la referencia actual, con el muestreo de trazas de producción activo.
- **SC-008a**: Con la misma carga total de la prueba de referencia (feature 025) repartida entre dos instancias, el p95 de las lecturas del catálogo no empeora más de un 10 % frente a la misma carga sobre una sola instancia. No se exige un aumento mínimo de capacidad.
- **SC-009**: Partiendo de una línea de log de una petición lenta, un desarrollador localiza su traza e identifica el paso más lento en menos de 2 minutos.
- **SC-010**: Ninguna traza capturada en las pruebas contiene valores de parámetros, tokens, contraseñas, correos ni cuerpos (verificado por una prueba automatizada sobre las trazas de un flujo completo de registro, inicio de sesión, checkout y pago).

## Assumptions

- **Tecnologías elegidas por el usuario**: la descripción de la feature fija el empaquetado como imagen de contenedor (Docker), el almacén compartido (Redis), la coordinación de tareas programadas mediante bloqueos compartidos (ShedLock) y el estándar de trazas (OpenTelemetry). El plan decide cómo se integran; cada una necesita su ADR (FR-033).
- **El almacén compartido es obligatorio en todos los entornos** (desarrollo, pruebas, producción): un único camino de código (Constitución VII). En desarrollo lo levanta `compose.yaml` como hoy la base de datos y el buzón de correo; en las pruebas, contenedores efímeros. Sin él configurado, el arranque falla (FR-012a); si cae en marcha, se degrada (FR-013).
- **El bloqueo de tareas programadas vive en la base de datos** que ya comparten las instancias, para no hacer depender las tareas de un segundo servicio; añade una tabla de infraestructura vía migración, sin datos de negocio.
- **Fuera de alcance**: manifiestos de un orquestador concreto (Kubernetes, ECS…), publicación de la imagen en un registro, autoescalado, réplicas de lectura o particionado de la base de datos, alta disponibilidad del propio almacén compartido y del recolector de trazas, y sesiones pegajosas (no hacen falta: la API ya no guarda estado de sesión en la instancia).
- **Despliegue escalonado**: varias versiones pueden convivir unos minutos durante un despliegue; las migraciones siguen siendo compatibles hacia atrás como hasta ahora.
- **Métricas**: siguen siendo por instancia y las agrega el recolector de métricas; no se centralizan en el almacén compartido.
- **El identificador de correlación `X-Request-Id`** (feature 016) se mantiene sin cambios; el identificador de traza se añade a su lado, no lo sustituye.
- **Datos semilla**: la feature no añade entidades, estados ni motivos de negocio, así que no añade escenarios semilla; la verificación que carga la semilla completa MUST seguir pasando (CLAUDE.md, feature 011), y la imagen de producción no incluye la semilla.
- **Rama base**: la rama parte de `031-catalog-fulltext-search`, aún sin fusionar en `main`.
