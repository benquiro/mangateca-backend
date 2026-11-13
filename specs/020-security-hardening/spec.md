# Feature Specification: Security Hardening

**Feature Branch**: `020-security-hardening`

**Created**: 2026-11-12

**Status**: Draft

**Input**: User description: "020    Security Hardening 🆕    Rate limiting global, cabeceras de seguridad, escaneo de dependencias, CORS de producción"

## Contexto

La API ya aplica seguridad por defecto en autenticación y autorización, pero le faltan defensas transversales antes de exponerse en producción.

**Estado de partida verificado** (2026-11-12):

- **Límite de peticiones**: no existe. La única defensa contra abuso es el bloqueo de una cuenta durante 15 minutos tras 5 intentos de inicio de sesión fallidos. Ese bloqueo protege una cuenta concreta, pero no frena a quien prueba credenciales contra muchas cuentas ni a quien inunda cualquier otro endpoint.
- **Cabeceras de seguridad**: solo las que el marco de seguridad añade por defecto. No hay política de contenido (CSP), política de referer ni política de permisos, y la seguridad de transporte estricta (HSTS) no está configurada de forma explícita.
- **Escaneo de dependencias**: no existe. Una dependencia con una vulnerabilidad conocida puede llegar a producción sin que nadie lo note. El repositorio no tiene integración continua.
- **CORS**: los orígenes permitidos son una lista explícita que nunca admite `*`; la configuración base no permite ningún origen y la de desarrollo permite `http://localhost:5173`. No hay ninguna salvaguarda que impida desplegar en producción sin orígenes o con orígenes sin cifrar.

Esta feature añade esas cuatro defensas sin cambiar el comportamiento funcional de ningún endpoint para un cliente legítimo.

## Clarifications

### Session 2026-11-12

- Q: ¿Dónde y cuándo se ejecuta el escaneo de dependencias y qué bloquea? → A: En un flujo de integración continua nuevo: en cada pull request, en cada cambio a la rama principal y semanalmente; también ejecutable en local con el mismo criterio (FR-021a, FR-021b).
- Q: ¿Las reglas de producción (CORS solo https y obligatorio, HSTS) aplican por defecto o solo si el despliegue declara que es producción? → A: Por defecto; solo los entornos de desarrollo y de tests, declarados de forma explícita, las relajan (FR-012a).
- Q: ¿La documentación interactiva de la API debe seguir accesible sin autenticación en producción? → A: No; en producción no se sirve (404) y en desarrollo y tests sigue como hoy (FR-011, FR-011a).
- Q: ¿Los hallazgos de vulnerabilidad aceptados caducan? → A: Sí; cada uno lleva una fecha de revisión de como máximo 90 días tras su aceptación y, pasada esa fecha, vuelve a hacer fallar el escaneo (FR-019, FR-019a).
- Q: ¿Qué queda en los logs cuando se rechaza una petición por exceso de cuota? → A: Un único registro cuando un cliente pasa de ser atendido a ser rechazado, con la cuota, la ruta y el identificador de correlación, sin IP ni cuenta (FR-008a).
- Q: ¿Cómo se cuenta la cuota en el tiempo: ventanas fijas de un minuto o cualquier intervalo de 60 segundos? → A: Cualquier intervalo de 60 segundos, para que un cliente no duplique su cuota concentrando peticiones en el cambio de minuto (FR-001, FR-005).
- Q: ¿El límite debe funcionar con varias instancias de la API? → A: No; el repositorio no tiene ningún artefacto de despliegue multi-instancia y la constitución exige un único monolito. Varias instancias quedan fuera de alcance de forma explícita, y el estado en memoria debe estar acotado (FR-002a, FR-002b).
- Q: Las rutas anónimas (autenticación, lectura pública del catálogo y disponibilidad de stock) no validan el token de acceso. ¿Cómo se cuenta un cliente autenticado en ellas? → A: Siempre por dirección de red, aunque la petición lleve un token. Validar el token en esas rutas haría que un token caducado rechazara la navegación del catálogo, que hoy funciona (FR-022). La cuota por cuenta aplica a las rutas que exigen autenticación (FR-003).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Frenar el abuso de los endpoints de autenticación (Priority: P1)

Un atacante prueba miles de combinaciones de correo y contraseña contra el inicio de sesión, o crea cuentas en masa. Tras superar el límite, el sistema rechaza sus peticiones durante un intervalo y le indica cuándo puede volver a intentarlo, mientras los demás clientes siguen siendo atendidos con normalidad.

**Why this priority**: los endpoints de autenticación son anónimos por diseño y son el objetivo principal de ataques automatizados (prueba masiva de credenciales, registro masivo). El bloqueo por cuenta no cubre un ataque repartido entre muchas cuentas.

**Independent Test**: desde un mismo cliente, enviar más inicios de sesión de los permitidos en un minuto; las peticiones que superan el límite reciben un rechazo por exceso de peticiones con el tiempo de espera, y otro cliente distinto inicia sesión sin problema en ese mismo minuto.

**Acceptance Scenarios**:

1. **Given** un cliente que ha agotado su cuota de peticiones a los endpoints de autenticación en los últimos 60 segundos, **When** envía otro inicio de sesión, **Then** recibe un rechazo por exceso de peticiones en formato Problem Details, con el número de segundos que debe esperar, y el intento no se evalúa (no cuenta como intento fallido de la cuenta).
2. **Given** un cliente rechazado por exceso de peticiones, **When** pasa el tiempo de espera indicado, **Then** su siguiente petición se atiende con normalidad.
3. **Given** un cliente que ha agotado su cuota de autenticación, **When** otro cliente distinto inicia sesión, **Then** el segundo cliente es atendido con normalidad.
4. **Given** un cliente que ha agotado su cuota de autenticación, **When** el mismo cliente consulta el catálogo, **Then** es atendido con normalidad mientras no agote también la cuota general.

---

### User Story 2 - Proteger toda la API frente a inundaciones de peticiones (Priority: P1)

Un cliente, por error o con intención, envía una ráfaga de peticiones contra cualquier endpoint de la API. El sistema limita a ese cliente sin degradar el servicio para los demás.

**Why this priority**: sin un límite general, un solo cliente puede agotar los recursos del monolito (conexiones a la base de datos, hilos) y dejar la tienda sin servicio para todos.

**Independent Test**: desde un mismo cliente, superar la cuota general contra un endpoint público de catálogo; las peticiones sobrantes se rechazan con el tiempo de espera, y las sondas de salud siguen respondiendo.

**Acceptance Scenarios**:

1. **Given** un cliente anónimo que ha agotado su cuota general en los últimos 60 segundos, **When** envía otra petición a cualquier endpoint de la API, **Then** recibe un rechazo por exceso de peticiones con el tiempo de espera.
2. **Given** un cliente autenticado que supera la cuota general en rutas que exigen autenticación, **When** envía otra petición a una de esas rutas, **Then** recibe el mismo rechazo; su cuota se cuenta por cuenta de usuario, no por dirección, de modo que otros usuarios autenticados que comparten su red no se ven afectados. En las rutas anónimas se cuenta por dirección aunque lleve token (FR-003).
3. **Given** cualquier cliente que ha superado su cuota, **When** el orquestador consulta las sondas de salud o el recolector de métricas consulta su endpoint, **Then** ambos siguen respondiendo con normalidad.
4. **Given** un navegador que envía la comprobación previa de CORS (preflight), **When** se procesa, **Then** no consume cuota del cliente.

---

### User Story 3 - Endurecer las respuestas del navegador (Priority: P2)

Un cliente web consume la API desde el navegador. Cada respuesta indica al navegador que no la interprete como otro tipo de contenido, que no la incruste en marcos de otros sitios, que no filtre la URL de origen, que no cargue contenido activo y, en producción, que use siempre conexión cifrada.

**Why this priority**: son defensas en profundidad baratas frente a clickjacking, interpretación errónea de tipos de contenido, fugas por referer y degradación a HTTP. No bloquean ningún ataque inmediato a la API, por eso van detrás del límite de peticiones.

**Independent Test**: inspeccionar las cabeceras de una respuesta correcta y de una de error (401, 404, 429); todas llevan las cabeceras exigidas. En desarrollo, la documentación interactiva lleva las mismas cabeceras y sigue funcionando en el navegador; en producción no se sirve.

**Acceptance Scenarios**:

1. **Given** cualquier respuesta de la API, incluidas las de error, **When** llega al cliente, **Then** incluye las cabeceras de FR-010.
2. **Given** el entorno de producción y una petición sobre conexión cifrada, **When** se responde, **Then** la respuesta incluye la cabecera de seguridad de transporte estricta con una vigencia de al menos un año, aplicada también a los subdominios.
3. **Given** el entorno de desarrollo y la documentación interactiva de la API, **When** se abre en un navegador, **Then** se muestra y funciona, porque su política de contenido permite solo los recursos que la propia documentación sirve desde el mismo origen.
4. **Given** el entorno de producción, **When** se pide la documentación interactiva o la descripción OpenAPI sin autenticación, **Then** la respuesta es 404 en Problem Details, igual que una ruta pública inexistente (no 401).

---

### User Story 4 - Desplegar en producción con CORS seguro (Priority: P2)

Quien despliega la API en producción configura los orígenes del cliente web. Si olvida configurarlos o pone un origen sin cifrar, la aplicación se niega a arrancar con un mensaje que explica qué falta, en lugar de arrancar con una configuración insegura o inservible.

**Why this priority**: un error de configuración de CORS en producción o deja el cliente web sin servicio o abre la API a un origen interceptable. Detectarlo al arrancar es más barato que descubrirlo con usuarios.

**Independent Test**: arrancar la aplicación en modo producción sin orígenes, y luego con un origen `http://`; en ambos casos el arranque falla con un mensaje que nombra la propiedad. Con un origen `https://` arranca y acepta peticiones de ese origen.

**Acceptance Scenarios**:

1. **Given** el entorno de producción sin ningún origen permitido configurado, **When** arranca la aplicación, **Then** el arranque falla con un mensaje que nombra la propiedad de orígenes y explica que producción exige al menos un origen `https`.
2. **Given** el entorno de producción con un origen `http://`, **When** arranca la aplicación, **Then** el arranque falla con un mensaje que nombra el origen rechazado.
3. **Given** el entorno de producción con el origen `https://tienda.mangateca.com`, **When** ese origen hace una petición con credenciales, **Then** la petición se acepta; **When** cualquier otro origen la hace, **Then** se rechaza con 403 en Problem Details, como hoy.
4. **Given** el entorno de desarrollo, **When** arranca con el origen `http://localhost:5173`, **Then** arranca como hoy.
5. **Given** un arranque que no declara ningún entorno y sin orígenes configurados, **When** arranca la aplicación, **Then** el arranque falla como en el escenario 1, porque sin declaración se aplican las reglas de producción.

---

### User Story 5 - Detectar dependencias vulnerables antes de producción (Priority: P3)

Quien mantiene el proyecto quiere saber si alguna dependencia tiene una vulnerabilidad conocida de gravedad alta o crítica antes de desplegar, sin depender de revisarlo a mano.

**Why this priority**: es una defensa de la cadena de suministro con efecto preventivo, no protege la API en ejecución. Su valor depende de que se ejecute de forma rutinaria.

**Independent Test**: introducir temporalmente una versión de una dependencia con una vulnerabilidad crítica publicada y ejecutar el escaneo; el escaneo falla nombrando la dependencia y la vulnerabilidad. Con las dependencias actuales, el escaneo pasa o lista solo hallazgos documentados como aceptados.

**Acceptance Scenarios**:

1. **Given** una dependencia con una vulnerabilidad conocida de gravedad alta o crítica, **When** se ejecuta el escaneo, **Then** falla e indica la dependencia, su versión y el identificador de la vulnerabilidad.
2. **Given** un hallazgo evaluado y aceptado, documentado con su justificación y con su fecha de revisión aún no alcanzada, **When** se ejecuta el escaneo, **Then** ese hallazgo no lo hace fallar.
3. **Given** un hallazgo aceptado cuya fecha de revisión ya pasó, **When** se ejecuta el escaneo, **Then** el escaneo falla por ese hallazgo como si no estuviera aceptado.
4. **Given** solo vulnerabilidades de gravedad media o baja, **When** se ejecuta el escaneo, **Then** las informa sin fallar.
5. **Given** un pull request abierto contra la rama principal, **When** se crea o actualiza, **Then** la integración continua ejecuta el escaneo y el pull request muestra la comprobación fallida si hay hallazgos que bloquean.
6. **Given** la rama principal sin cambios durante una semana, **When** se publica una vulnerabilidad alta o crítica en una de sus dependencias, **Then** el escaneo programado semanal falla y lo hace visible a quien mantiene el proyecto.

---

### Edge Cases

- **Cliente detrás de un proxy**: si la API está detrás de un proxy inverso de confianza configurado, el cliente se identifica por su dirección original; la cabecera de dirección reenviada que llegue de un origen que no es ese proxy se ignora, para que nadie pueda eludir el límite falsificándola.
- **Token inválido o caducado**: una petición a una ruta que exige autenticación con un token que no se puede validar cuenta contra la dirección de origen, no contra la cuenta que dice ser. En las rutas anónimas el token no se valida y la petición se cuenta por dirección (FR-003).
- **Varias cadenas de seguridad**: las rutas de autenticación, la lectura pública del catálogo, la disponibilidad de stock y el endpoint del recolector se atienden con configuraciones de seguridad propias; el límite y las cabeceras se aplican igual en todas (FR-001, FR-009).
- **Bloqueo de cuenta y límite a la vez**: el límite de peticiones se evalúa antes que la autenticación; una petición rechazada por exceso no incrementa los intentos fallidos de la cuenta ni reinicia su bloqueo.
- **Reinicio de la aplicación**: los contadores del límite se pierden al reiniciar; tras el reinicio, todos los clientes empiezan con la cuota completa.
- **Muchos clientes distintos**: un atacante que rota direcciones de red no hace crecer la memoria sin límite, porque el estado de cada cliente se descarta 60 segundos después de su última petición (FR-002b).
- **Peticiones concentradas en el cambio de minuto**: un cliente que gasta su cuota en los últimos segundos de un minuto sigue rechazado al empezar el siguiente, hasta que pasan 60 segundos desde esas peticiones.
- **Respuesta 429 desde otro origen permitido**: el cliente web en otro origen puede leer el tiempo de espera de la respuesta de rechazo (la cabecera ya está expuesta por CORS).
- **Error antes de llegar a un controlador** (401, 403, 404, 405): lleva las mismas cabeceras de seguridad que una respuesta correcta.
- **Orígenes en producción con mayúsculas o barra final**: se aplican las mismas reglas de validación de origen que hoy (esquema y host, sin ruta, sin barra final, nunca `*`).

## Requirements *(mandatory)*

### Functional Requirements

**Límite de peticiones**

- **FR-001**: El sistema MUST limitar las peticiones atendidas de cada cliente de modo que, en cualquier intervalo de 60 segundos, no supere su cuota; no basta con reiniciar el contador al cambiar de minuto. El límite MUST aplicarse en todas las configuraciones de seguridad de la API. Hay dos cuotas independientes:
  - **autenticación**: `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh` y `POST /api/v1/auth/logout`; por defecto 10 peticiones por minuto;
  - **general**: todas las demás rutas de la API; por defecto 120 peticiones por minuto.
- **FR-002**: Ambas cuotas MUST ser configurables por entorno sin cambiar código.
- **FR-002a**: El límite MUST aplicarse por instancia de la aplicación. Un despliegue con varias instancias MUST NOT soportarse en esta feature.
- **FR-002b**: El estado que el sistema guarda de un cliente MUST descartarse cuando deja de influir en su cuota (60 segundos sin peticiones), de modo que la memoria usada dependa de los clientes activos y no de todos los que han hecho alguna petición.
- **FR-003**: En las rutas que exigen autenticación, un cliente MUST identificarse por su cuenta de usuario cuando la petición lleva un token de acceso válido, y por su dirección de red en cualquier otro caso. Las peticiones a rutas anónimas (autenticación, lectura pública del catálogo y disponibilidad de stock) MUST contarse siempre por dirección de red, aunque lleven un token.
- **FR-004**: La dirección de red MUST ser la de la conexión directa, salvo que esa conexión provenga de un proxy de confianza configurado; solo entonces MUST usarse la dirección original que el proxy reenvía.
- **FR-005**: Al superar una cuota, el sistema MUST responder 429 en formato Problem Details, con la cabecera `Retry-After` en segundos hasta que el cliente recupere cuota, y MUST NOT ejecutar la petición.
- **FR-006**: Una petición rechazada por exceso MUST NOT contar como intento de inicio de sesión fallido ni alterar el bloqueo de una cuenta.
- **FR-007**: Las sondas de salud, `info`, el endpoint del recolector de métricas y las comprobaciones previas de CORS MUST quedar fuera del límite.
- **FR-008**: El sistema MUST contar los rechazos por exceso en una métrica cuya única dimensión es la cuota (autenticación o general); MUST NOT incluir la dirección de red, la cuenta ni otro dato personal.
- **FR-008a**: Cuando un cliente pasa de ser atendido a ser rechazado en una cuota, el sistema MUST registrar un único evento de log con la cuota, la ruta pedida y el identificador de correlación de la petición. Los rechazos consecutivos siguientes del mismo cliente en esa cuota MUST NOT registrarse hasta que vuelva a ser atendido. El evento MUST NOT contener la dirección de red, la cuenta, el token ni otro dato personal.

**Cabeceras de seguridad**

- **FR-009**: Las cabeceras de seguridad MUST aplicarse a toda respuesta, en todas las configuraciones de seguridad de la API, incluidas las de error generadas antes de llegar a un controlador y los rechazos por exceso de peticiones.
- **FR-010**: Toda respuesta MUST incluir:
  - prohibición de interpretar el contenido como un tipo distinto del declarado (`X-Content-Type-Options: nosniff`);
  - prohibición de incrustarse en marcos (`X-Frame-Options: DENY` y `frame-ancestors 'none'` en la CSP);
  - política de referer que no envía la URL de origen (`Referrer-Policy: no-referrer`);
  - política de contenido que no permite cargar ningún recurso (`Content-Security-Policy: default-src 'none'; frame-ancestors 'none'`), salvo FR-011;
  - política de permisos que deniega cámara, micrófono y geolocalización;
  - prohibición de almacenar en caché las respuestas de la API.
- **FR-011**: En los entornos de desarrollo y de tests, las páginas de la documentación interactiva de la API MUST tener una política de contenido que permita solo los recursos servidos desde el mismo origen que la documentación necesita para funcionar; el resto de cabeceras de FR-010 MUST aplicarse igual.
- **FR-011a**: En el entorno de producción, la documentación interactiva y la descripción OpenAPI de la API MUST NOT servirse; sus rutas MUST responder 404 en Problem Details, también sin autenticación, como una ruta pública inexistente.
- **FR-012a**: El entorno de producción MUST ser el comportamiento por defecto: toda ejecución que no se declare de forma explícita como entorno de desarrollo o de tests MUST aplicar las reglas de producción (FR-012, FR-013, FR-014).
- **FR-012**: En el entorno de producción, las respuestas sobre conexión cifrada MUST incluir la seguridad de transporte estricta con una vigencia de al menos un año, extendida a los subdominios.

**CORS de producción**

- **FR-013**: En el entorno de producción, la aplicación MUST negarse a arrancar si no hay ningún origen permitido configurado, con un mensaje que nombre la propiedad de orígenes.
- **FR-014**: En el entorno de producción, la aplicación MUST negarse a arrancar si algún origen permitido no usa `https`, con un mensaje que nombre el origen rechazado.
- **FR-015**: En los entornos de desarrollo y de tests, la validación de orígenes MUST mantenerse como hoy (http o https, nunca `*`; una lista vacía no permite ningún origen).
- **FR-016**: El comportamiento CORS en ejecución MUST mantenerse como hoy: credenciales permitidas, métodos y cabeceras permitidos y expuestos actuales, y rechazo de orígenes no permitidos con 403 en Problem Details.

**Escaneo de dependencias**

- **FR-017**: El proyecto MUST disponer de un escaneo que compare las dependencias de la aplicación (directas y transitivas) con una base pública de vulnerabilidades conocidas.
- **FR-018**: El escaneo MUST fallar ante cualquier vulnerabilidad de gravedad alta o crítica (CVSS ≥ 7.0) no aceptada, e informar la dependencia, su versión y el identificador de la vulnerabilidad.
- **FR-019**: Los hallazgos evaluados y aceptados MUST registrarse en un fichero versionado con su justificación, la fecha de aceptación y una fecha de revisión; solo ellos MAY eximirse del fallo, y solo hasta su fecha de revisión.
- **FR-019a**: La fecha de revisión MUST NOT superar los 90 días desde la aceptación. Pasada esa fecha, el hallazgo MUST volver a hacer fallar el escaneo hasta que se renueve con una nueva evaluación o se retire.
- **FR-020**: Las vulnerabilidades de gravedad media o baja MUST informarse sin hacer fallar el escaneo.
- **FR-021**: La forma de ejecutar el escaneo y de gestionar los hallazgos aceptados MUST documentarse para quien mantiene el proyecto.
- **FR-021a**: El escaneo MUST ejecutarse en un flujo de integración continua nuevo del repositorio: en cada pull request contra la rama principal, en cada cambio que llega a la rama principal y de forma programada una vez por semana. Su resultado MUST quedar visible como comprobación del pull request o de la ejecución programada.
- **FR-021b**: El escaneo MUST poder ejecutarse también en local con el mismo criterio de fallo que en la integración continua.

**Transversal**

- **FR-022**: Los endpoints MUST NOT cambiar su comportamiento funcional para un cliente que respeta las cuotas y usa un origen permitido.
- **FR-023**: La documentación de la API MUST declarar la respuesta 429 en los endpoints sujetos a límite.

### Key Entities

- **Cuota de peticiones**: límite de peticiones atendidas en cualquier intervalo de 60 segundos para un grupo de rutas (autenticación o general). Configurable por entorno. No se persiste.
- **Cliente limitado**: identidad sobre la que se cuenta una cuota: la cuenta de usuario de un token válido en una ruta que exige autenticación, o la dirección de red. Vive solo en memoria y se descarta tras 60 segundos sin peticiones.
- **Hallazgo aceptado**: vulnerabilidad conocida de una dependencia que se ha evaluado y aceptado, con su identificador, la dependencia afectada, la justificación, la fecha de aceptación y la fecha de revisión (como máximo 90 días después). Versionado junto al código.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un cliente que envía 1.000 inicios de sesión en un minuto consigue que se evalúen como máximo los 10 de su cuota; el resto se rechaza sin tocar la cuenta.
- **SC-002**: Mientras un cliente supera su cuota general, el 100 % de las peticiones de otros clientes dentro de su propia cuota se atienden con normalidad, y las sondas de salud siguen respondiendo.
- **SC-003**: El 100 % de las respuestas de la API, incluidas las de error, llevan las cabeceras de seguridad exigidas.
- **SC-004**: Un análisis externo de cabeceras de seguridad sobre la API en producción no reporta ninguna cabecera recomendada ausente.
- **SC-005**: Un despliegue en producción sin orígenes o con un origen sin cifrar falla al arrancar en el 100 % de los casos, con un mensaje que permite corregirlo sin consultar el código.
- **SC-006**: Una dependencia con una vulnerabilidad crítica conocida y no aceptada se detecta antes de llegar a producción en el 100 % de los casos.
- **SC-007**: El cliente web y la semilla local se usan a ritmo humano sin recibir ningún rechazo por exceso de peticiones.

## Assumptions

- **Instancia única** (verificado 2026-11-12: el repositorio no tiene artefactos de despliegue multi-instancia y la constitución exige un único monolito): los contadores del límite viven en memoria del proceso (FR-002a). Si en el futuro se despliegan varias instancias, el límite necesitará contadores compartidos y una feature propia.
- **Valores por defecto de las cuotas**: 10 peticiones por minuto en autenticación y 120 en general por cliente son valores habituales para una tienda con cliente SPA. El refresco del token de acceso (cada ~15 minutos) queda muy por debajo de la cuota de autenticación.
- **Entorno de producción**: es el comportamiento por defecto (FR-012a). Desarrollo y tests se declaran de forma explícita con la configuración de entorno que ya usa el proyecto. Las reglas de producción no dependen de detectar la red ni el nombre de host. Arrancar en local sin declarar el entorno de desarrollo exige, por tanto, configurar al menos un origen `https`.
- **Proxy de confianza**: por defecto no hay ninguno configurado, de modo que se usa la dirección de la conexión directa y se ignora toda cabecera de dirección reenviada.
- **Documentación interactiva**: deja de servirse en producción (FR-011a). La descripción del contrato versionada en el repositorio (`docs/api/`) sigue siendo la referencia para integradores.
- **Bloqueo de cuenta existente**: se mantiene sin cambios (5 intentos, 15 minutos) y se complementa con el límite por cliente.
- **Datos semilla**: esta feature no añade ni cambia entidades, estados ni migraciones, por lo que no añade escenarios semilla. La cuota general por defecto no debe interferir con el uso del cliente web sobre la semilla (SC-007).
- **Alcance de la integración continua**: el flujo nuevo solo ejecuta el escaneo de dependencias. Compilar y ejecutar los tests en integración continua queda fuera de alcance de esta feature. El repositorio se aloja en GitHub y la rama principal es `main`.
- **Dependencias nuevas**: el mecanismo del límite de peticiones y la herramienta de escaneo se eligen en `/speckit-plan`; toda librería o herramienta nueva requiere un ADR según la constitución (III), y se priorizan capacidades nativas. La herramienta de escaneo MUST permitir fijar una fecha de caducidad por hallazgo aceptado (FR-019a) y ejecutarse en local (FR-021b).
