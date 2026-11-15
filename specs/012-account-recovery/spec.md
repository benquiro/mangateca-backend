# Feature Specification: Account Recovery

**Feature Branch**: `012-account-recovery`

**Created**: 2026-11-11

**Status**: Draft

**Updated**: 2026-11-14 (alcance ampliado: canal de correo común y aviso de reposición por correo)

**Input**: User description: "012    Account Recovery 🆕    “Olvidé mi contraseña”: token de un solo uso, expiración, invalidar sesiones" — ampliado el 2026-11-14: "012-account-recovery (ya creada) │ 3 + 4 (Mailpit, EmailSender, recovery) │ platform, identity, wishlist"

## Contexto

La feature 002 (Identity & Access) permite registrarse e iniciar sesión, y la feature 009 permite cambiar la contraseña, pero solo a quien ya conoce la actual y tiene una sesión abierta. Un usuario que olvida su contraseña no tiene hoy ninguna forma de recuperar el acceso a su cuenta, sus pedidos ni su perfil. Tampoco existe ningún canal para enviar mensajes al usuario fuera de la API.

Esta feature entrega primero un canal de correo saliente común a toda la aplicación, con un buzón de pruebas local para desarrollo, y lo usa en dos sitios. El principal es la recuperación de cuenta: el usuario pide un enlace de recuperación indicando su correo, recibe un token de un solo uso con expiración y, con él, define una contraseña nueva. Al restablecerla se cierran todas las sesiones de la cuenta. Reutiliza la política de contraseñas, el almacenamiento protegido de credenciales y las sesiones de renovación de la feature 002, y el rechazo inmediato de tokens de acceso de la feature 010.

El segundo uso es la lista de deseos (feature 024): hoy el aviso de reposición solo se ve dentro de la tienda (024, FR-013 prohíbe el correo porque el backend no tenía canal). Con el canal disponible, el aviso de reposición también se envía por correo al cliente.

**Actores**:

- **Usuario que olvidó su contraseña**: cliente o administrador sin sesión; pide la recuperación y restablece su contraseña.
- **Cliente con lista de deseos** (feature 024): recibe por correo el aviso de que un producto de su lista volvió a estar disponible.
- **Desarrollador**: levanta el entorno local y abre en el buzón de pruebas los correos que envía la aplicación.
- **Consumidor de la API**: el frontend React, con una página "Olvidé mi contraseña" y una página de restablecimiento a la que apunta el enlace recibido.

## Clarifications

### Session 2026-11-14

- Q: ¿El cliente puede desactivar los correos de aviso de reposición? → A: Sí; activados por defecto y el cliente puede desactivarlos y volver a activarlos desde la página de preferencias de su cuenta (la misma que enlaza el correo, FR-030); el aviso en la tienda no cambia (FR-028).
- Q: ¿Hay que limitar los correos de aviso de reposición de un mismo producto cuando se agota y se repone varias veces seguidas? → A: Como máximo 1 correo por cliente y producto cada 24 horas; los avisos que superen el límite solo aparecen en la tienda (FR-029).
- Q: ¿El correo de aviso de reposición lleva una forma de dejar de recibirlos? → A: Sí, un enlace a la página del frontend donde el cliente, con su sesión, gestiona la preferencia; no hay baja anónima de un clic (FR-030).
- Q: ¿Recibe correos de aviso de reposición una cuenta bloqueada por un administrador? → A: No; el aviso en la tienda se genera igual que en la feature 024, pero no se envía correo (FR-031).

### Session 2026-11-11

- Q: ¿Esta feature envía correo real o solo define el puerto de entrega con un adaptador local? → A: Correo real por un servidor de correo saliente configurable por entorno, con un buzón de pruebas local en desarrollo (FR-006).
- Q: Tras restablecer la contraseña con el enlace, ¿se avisa al titular por correo de que la contraseña cambió? → A: Sí, solo tras un restablecimiento por recuperación; el aviso no lleva enlace ni token (FR-020).
- Q: Además del límite por cuenta, ¿se limita cuántas solicitudes de recuperación puede hacer un mismo origen? → A: Sí, como máximo 10 solicitudes por origen y hora; el exceso recibe "demasiadas solicitudes" con el tiempo de espera, sin enviar nada (FR-021).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Solicitar la recuperación (Priority: P1)

Un usuario sin sesión indica su correo en "Olvidé mi contraseña". Si existe una cuenta habilitada con ese correo, recibe un mensaje con un enlace de recuperación de un solo uso que expira a los 30 minutos. La respuesta de la API es siempre la misma, de modo que nadie puede averiguar qué correos tienen cuenta.

**Why this priority**: Sin la solicitud no hay token ni recuperación posible; es la puerta de entrada de toda la feature.

**Independent Test**: Solicitar la recuperación para un correo registrado y para uno inexistente, comprobar que ambas respuestas son idénticas y que solo el correo registrado recibe un mensaje con enlace.

**Acceptance Scenarios**:

1. **Given** una cuenta habilitada, **When** se solicita la recuperación con su correo, **Then** la respuesta es la confirmación neutra y la cuenta recibe un mensaje con un enlace de recuperación válido durante 30 minutos.
2. **Given** un correo sin cuenta, **When** se solicita la recuperación, **Then** la respuesta es la misma confirmación neutra (mismo código y mismo cuerpo) y no se envía ningún mensaje.
3. **Given** una cuenta bloqueada por un administrador (feature 010), **When** se solicita la recuperación con su correo, **Then** la respuesta es la misma confirmación neutra y no se emite token ni se envía mensaje.
4. **Given** una cuenta bloqueada temporalmente por intentos fallidos (feature 002, FR-010), **When** se solicita la recuperación, **Then** se emite el token y se envía el mensaje como para cualquier cuenta habilitada.
5. **Given** una cuenta con un token de recuperación vigente, **When** se vuelve a solicitar la recuperación, **Then** se emite un token nuevo y el anterior deja de ser válido.
6. **Given** un correo escrito con otras mayúsculas o con espacios alrededor, **When** se solicita la recuperación, **Then** se trata igual que en el inicio de sesión y corresponde a la misma cuenta.
7. **Given** una petición sin correo o con un correo de formato inválido, **When** se solicita la recuperación, **Then** se recibe un error de validación y no se envía nada.
8. **Given** una cuenta que ya recibió 3 mensajes de recuperación en la última hora, **When** se vuelve a solicitar, **Then** la respuesta es la misma confirmación neutra, no se envía mensaje y el token vigente sigue siendo válido.
9. **Given** un origen que ya hizo 10 solicitudes de recuperación en la última hora, para cualquier correo, **When** hace otra, **Then** recibe "demasiadas solicitudes" con el tiempo de espera, no se emite token ni se envía mensaje, y la respuesta es la misma exista o no la cuenta.

---

### User Story 2 - Restablecer la contraseña con el token (Priority: P1)

El usuario abre el enlace recibido, escribe una contraseña nueva y la confirma. El token se consume y, desde ese momento, solo puede iniciar sesión con la contraseña nueva.

**Why this priority**: Es el resultado que el usuario busca; junto con la historia 1 forma el flujo mínimo útil.

**Independent Test**: Con un token recién emitido, restablecer la contraseña, iniciar sesión con la nueva, comprobar que la antigua falla y que el mismo token ya no sirve.

**Acceptance Scenarios**:

1. **Given** un token vigente y una contraseña nueva válida, **When** se restablece la contraseña, **Then** el cambio se confirma, el token queda consumido y en adelante la cuenta solo inicia sesión con la contraseña nueva.
2. **Given** un token ya usado, **When** se intenta restablecer de nuevo, **Then** se recibe el error genérico de enlace inválido o expirado y nada cambia.
3. **Given** un token emitido hace más de 30 minutos, **When** se intenta restablecer, **Then** se recibe el mismo error genérico y nada cambia.
4. **Given** un token desconocido, malformado o reemplazado por una solicitud posterior, **When** se intenta restablecer, **Then** se recibe el mismo error genérico y nada cambia.
5. **Given** un token vigente y una contraseña nueva que no cumple la política (8 a 64 caracteres), **When** se intenta restablecer, **Then** se recibe un error de validación, la contraseña no cambia y el token sigue vigente para reintentar.
6. **Given** un token vigente de una cuenta que un administrador bloqueó después de emitirlo, **When** se intenta restablecer, **Then** se recibe el mismo error genérico y la contraseña no cambia.
7. **Given** una cuenta bloqueada temporalmente por intentos fallidos, **When** se restablece la contraseña con un token vigente, **Then** el bloqueo temporal y el contador de intentos fallidos se reinician y la cuenta puede iniciar sesión de inmediato con la contraseña nueva.
8. **Given** un restablecimiento exitoso, **When** se recibe la respuesta, **Then** no contiene tokens de acceso ni de renovación: el usuario debe iniciar sesión.
9. **Given** un restablecimiento exitoso, **When** se completa, **Then** el correo de la cuenta recibe un aviso de que la contraseña cambió, sin enlace ni token.

---

### User Story 3 - Cerrar todas las sesiones al restablecer (Priority: P2)

Quien olvida su contraseña puede estar recuperando una cuenta comprometida. Al restablecerla, todas las sesiones abiertas de la cuenta, en cualquier dispositivo, dejan de funcionar de inmediato.

**Why this priority**: Protege frente a un tercero que ya tenga acceso, pero el flujo de recuperación aporta valor aunque esta garantía llegue después.

**Independent Test**: Abrir sesión en dos dispositivos, restablecer la contraseña con un token, y comprobar que ambos dispositivos no pueden renovar sesión ni usar sus tokens de acceso vigentes.

**Acceptance Scenarios**:

1. **Given** una cuenta con sesiones abiertas en varios dispositivos, **When** se restablece su contraseña, **Then** todas sus sesiones de renovación quedan invalidadas en la misma operación.
2. **Given** un token de acceso emitido antes del restablecimiento y todavía no expirado, **When** se usa en una petición, **Then** se rechaza como no autenticado.
3. **Given** un restablecimiento completado, **When** el usuario inicia sesión con la contraseña nueva, **Then** obtiene una sesión nueva que funciona con normalidad.
4. **Given** una cuenta con un token de recuperación vigente, **When** su dueño cambia la contraseña desde el perfil (feature 009), **Then** el token de recuperación deja de ser válido.

---

### User Story 4 - Recibir por correo el aviso de reposición (Priority: P3)

Un cliente tiene en su lista de deseos un producto agotado. Cuando vuelve el stock, además del aviso dentro de la tienda (feature 024), recibe un correo con el título del producto y un enlace a su página en la tienda.

**Why this priority**: El aviso ya existe dentro de la tienda; el correo lo hace llegar a quien no está navegando, pero la recuperación de cuenta es la necesidad principal de esta feature.

**Independent Test**: Con dos clientes que tienen un producto agotado en su lista, reponer su stock y comprobar en el buzón de pruebas que cada uno recibe un correo, y que un cliente sin ese producto no recibe nada.

**Acceptance Scenarios**:

1. **Given** el producto PUBLICADO P agotado en la lista de los clientes A y B, **When** se repone stock de P, **Then** A y B reciben cada uno, además del aviso en la tienda, un correo con el título de P y un enlace a su página en el frontend.
2. **Given** cualquier caso en que la feature 024 no genera aviso (P no estaba agotado, P no está PUBLICADO, el cliente no tiene P en su lista), **When** se repone stock de P, **Then** tampoco se envía correo.
3. **Given** que el envío del correo a A falla, **When** se repone stock de P, **Then** la reposición y el aviso en la tienda se mantienen; el fallo queda registrado sin el correo de A.
4. **Given** un cliente A que desactivó los correos de aviso de reposición, **When** se genera un aviso para A, **Then** A recibe el aviso en la tienda y no recibe correo.
5. **Given** un cliente que nunca cambió la preferencia, **When** consulta su preferencia de correos de aviso, **Then** está activada.
6. **Given** un cliente A con los correos desactivados, **When** los vuelve a activar y después se genera un aviso para A, **Then** A recibe el correo; los avisos generados mientras estaban desactivados no se envían después.
7. **Given** que A recibió hace 3 horas un correo de aviso de P, **When** P se agota, se repone y se genera un aviso nuevo para A, **Then** A ve el aviso en la tienda y no recibe correo; **When** se genera otro aviso de P pasadas 24 horas desde el último correo, **Then** A recibe el correo.
8. **Given** un correo de aviso de reposición, **When** A lo abre, **Then** incluye un enlace a la página del frontend donde, con su sesión, puede desactivar estos correos.
9. **Given** un cliente A bloqueado por un administrador (feature 010) con P agotado en su lista, **When** se repone P, **Then** se genera el aviso en la tienda como en la feature 024 y no se envía correo.

---

### User Story 5 - Ver los correos en el entorno local (Priority: P2)

Un desarrollador levanta el entorno local con los demás servicios de siempre. Los correos que envía la aplicación quedan capturados en un buzón de pruebas que puede abrir en el navegador; ninguno sale fuera de su máquina.

**Why this priority**: Sin buzón local no se puede probar ni visualizar ningún flujo de correo, ni con datos semilla ni a mano.

**Independent Test**: Levantar el entorno local, solicitar la recuperación de una cuenta semilla y abrir el mensaje en el buzón de pruebas, con un enlace que funciona contra el frontend local.

**Acceptance Scenarios**:

1. **Given** el entorno local levantado, **When** la aplicación envía cualquier correo, **Then** aparece en el buzón de pruebas con remitente, destinatario, asunto y cuerpo legibles, y no se entrega a ningún destinatario real.
2. **Given** el buzón de pruebas detenido, **When** la aplicación intenta enviar un correo, **Then** la operación que lo provocó termina igual que si el envío hubiera fallado (confirmación neutra en la recuperación, reposición confirmada en la lista de deseos) y el fallo queda registrado.
3. **Given** un entorno distinto del local sin servidor de correo configurado, **When** arranca la aplicación, **Then** el arranque falla con un mensaje que nombra la configuración que falta.

---

### Edge Cases

- Dos restablecimientos simultáneos con el mismo token: exactamente uno tiene éxito; el otro recibe el error genérico.
- Dos solicitudes simultáneas para la misma cuenta: al terminar queda como máximo un token vigente.
- Un usuario con sesión abierta solicita la recuperación: se procesa igual que sin sesión; la sesión no se ve afectada hasta que se restablezca la contraseña.
- La entrega del mensaje falla: la respuesta sigue siendo la confirmación neutra; el fallo queda registrado sin el token ni el correo y el usuario puede volver a solicitarla.
- La entrega del aviso de contraseña cambiada falla: el restablecimiento sigue confirmado; el fallo queda registrado sin el correo.
- El token expira mientras el usuario escribe la contraseña nueva: el restablecimiento se rechaza con el error genérico y el usuario debe pedir otro enlace.
- La contraseña nueva coincide con la actual: se acepta; el usuario no la recuerda y el token prueba el control del correo.
- Peticiones con campos adicionales no permitidos (por ejemplo rol, estado o identificador de cuenta): error de validación sin efectos.
- Un token vacío o de longitud anómala: error genérico de enlace inválido, sin revelar el motivo.
- Una reposición genera avisos para muchos clientes a la vez: todos los correos se envían sin retrasar la confirmación de la reposición al administrador.
- El servidor de correo responde despacio: la respuesta de la solicitud de recuperación no se retrasa por ello (SC-003) y la reposición no espera al envío.

## Requirements *(mandatory)*

### Functional Requirements

**Canal de correo**

- **FR-022**: El sistema MUST disponer de un único canal de correo saliente, común a toda la aplicación, que cualquier funcionalidad use para enviar correos a un destinatario con asunto y cuerpo en texto plano y en HTML. Remitente y servidor de correo MUST configurarse por entorno; sus credenciales MUST NOT versionarse.
- **FR-023**: El envío MUST realizarse fuera de la operación que lo provoca: la respuesta al usuario y la confirmación de esa operación MUST NOT esperar al servidor de correo, y un fallo de envío MUST NOT deshacerla.
- **FR-024**: Un fallo de envío MUST registrarse con el tipo de correo y el identificador de correlación, sin destinatario, asunto, cuerpo, enlaces ni tokens. El sistema MUST contar los correos enviados y fallidos por tipo en sus métricas.
- **FR-025**: El entorno local MUST incluir un buzón de pruebas, junto a los demás servicios locales, que capture todos los correos sin entregarlos fuera y permita leerlos en el navegador. Fuera del entorno local, la aplicación MUST negarse a arrancar sin servidor de correo configurado.

**Solicitud de recuperación**

- **FR-001**: Un usuario sin sesión MUST poder solicitar la recuperación de su cuenta indicando su correo.
- **FR-002**: La respuesta a una solicitud con correo de formato válido MUST ser idéntica (mismo código, mismo cuerpo) exista o no la cuenta, esté bloqueada o se haya superado el límite de FR-007, de modo que ni la existencia ni el estado de la cuenta sean observables. La única respuesta distinta es la de FR-021, que depende solo del origen y nunca del correo indicado.
- **FR-003**: El sistema MUST emitir un token de recuperación solo para cuentas habilitadas, incluidas las bloqueadas temporalmente por intentos fallidos; MUST NOT emitirlo para correos sin cuenta ni para cuentas bloqueadas por un administrador.
- **FR-004**: El token MUST ser impredecible, de un solo uso y expirar 30 minutos después de emitirse. MUST almacenarse solo en forma protegida (nunca en claro), igual que los tokens de renovación de la feature 002.
- **FR-005**: Una cuenta MUST tener como máximo un token de recuperación vigente; emitir uno nuevo MUST invalidar el anterior.
- **FR-006**: El sistema MUST entregar al correo de la cuenta un mensaje con un enlace a la página de restablecimiento del frontend que incluya el token; la dirección base de esa página MUST configurarse por entorno. El mensaje MUST enviarse como correo real a través de un servidor de correo saliente configurable por entorno, cuyas credenciales MUST NOT versionarse; en el entorno local MUST usarse un buzón de pruebas que capture los mensajes sin entregarlos fuera y permita abrir el enlace.
- **FR-007**: Una cuenta MUST recibir como máximo 3 mensajes de recuperación por hora móvil; las solicitudes que superen el límite MUST responder con la confirmación neutra sin emitir token ni enviar mensaje, y el token vigente MUST seguir siendo válido.
- **FR-008**: El correo MUST validarse (formato y longitud máxima) y normalizarse igual que en el inicio de sesión de la feature 002 antes de buscar la cuenta.
- **FR-021**: Un mismo origen MUST poder hacer como máximo 10 solicitudes de recuperación por hora móvil, cualquiera que sea el correo indicado; las que superen el límite MUST rechazarse con "demasiadas solicitudes" indicando el tiempo de espera, sin emitir token ni enviar mensaje. Este límite MUST evaluarse antes de buscar la cuenta.

**Restablecimiento**

- **FR-009**: Un usuario sin sesión MUST poder restablecer la contraseña presentando un token y la contraseña nueva.
- **FR-010**: Un token desconocido, malformado, expirado, ya usado, invalidado o perteneciente a una cuenta bloqueada por un administrador MUST rechazarse con un único error genérico de enlace inválido o expirado, sin revelar el motivo y sin aplicar ningún cambio.
- **FR-011**: La contraseña nueva MUST cumplir la misma política que el registro (8 a 64 caracteres, sin reglas de composición) y MUST almacenarse protegida como en la feature 002 (FR-004). Si no cumple la política, MUST responderse con error de validación sin consumir el token.
- **FR-012**: Un restablecimiento exitoso MUST, en una sola operación: cambiar la contraseña, consumir el token, invalidar cualquier otro token de recuperación de la cuenta y reiniciar el contador de intentos fallidos y el bloqueo temporal.
- **FR-013**: Ante usos concurrentes del mismo token, exactamente uno MUST tener éxito.
- **FR-014**: La respuesta a un restablecimiento exitoso MUST NOT iniciar sesión ni contener tokens de acceso o de renovación.

**Sesiones**

- **FR-015**: Un restablecimiento exitoso MUST invalidar todas las sesiones de renovación de la cuenta en la misma operación.
- **FR-016**: Los tokens de acceso emitidos antes del restablecimiento MUST rechazarse de inmediato, con el mismo mecanismo (`tokenVersion`) que la feature 010 (FR-016) y el cambio de contraseña de la feature 009 (FR-018, H12) usan al bloquear una cuenta, cambiar su rol o cambiar su contraseña.
- **FR-017**: Un cambio de contraseña desde el perfil (feature 009) MUST invalidar el token de recuperación vigente de la cuenta.

**Seguridad y registros**

- **FR-018**: Las respuestas y los registros MUST NOT contener el token, la contraseña nueva, sus hashes ni el correo solicitado.
- **FR-019**: Las peticiones de solicitud y de restablecimiento con campos no permitidos MUST rechazarse con error de validación sin efectos.

**Aviso de cambio**

- **FR-020**: Tras un restablecimiento exitoso, el sistema MUST enviar al correo de la cuenta, por el mismo canal de FR-006, un aviso de que la contraseña cambió, con el instante del cambio y una indicación de qué hacer si no fue el titular. El aviso MUST NOT contener enlaces de restablecimiento ni tokens, MUST NOT contar para el límite de FR-007, y un fallo al enviarlo MUST NOT deshacer el restablecimiento. El cambio de contraseña desde el perfil (feature 009) MUST NOT enviar este aviso.

**Aviso de reposición por correo**

- **FR-026**: Cada vez que la feature 024 genera un aviso de reposición para un cliente (024, FR-009), el sistema MUST enviarle además un correo con el título del producto y un enlace a su página en el frontend, cuya dirección base MUST configurarse por entorno. Esta feature reemplaza la prohibición de correo de la feature 024 (FR-013); el aviso dentro de la tienda MUST seguir igual.
- **FR-027**: El correo de aviso de reposición MUST NOT incluir precio ni unidades en stock, y un fallo al enviarlo MUST NOT afectar a la reposición ni al aviso en la tienda.
- **FR-028**: Cada cliente MUST poder consultar, activar y desactivar su preferencia de correos de aviso de reposición; la preferencia MUST estar activada para todo cliente que nunca la cambió. Con la preferencia desactivada, MUST NOT enviarse el correo de FR-026 y el aviso en la tienda MUST generarse igual. Cambiarla a su valor actual MUST tener éxito sin cambiar nada, y cada cliente MUST leer y cambiar solo la suya.
- **FR-029**: Un cliente MUST recibir como máximo 1 correo de aviso de reposición por producto en cualquier intervalo de 24 horas. Los avisos que superen el límite MUST generarse en la tienda sin enviar correo, y MUST NOT enviarse después.
- **FR-030**: El correo de aviso de reposición MUST incluir un enlace a la página del frontend donde el cliente gestiona su preferencia (FR-028), con dirección base configurable por entorno. Ese enlace MUST NOT contener tokens ni permitir cambiar la preferencia sin sesión.
- **FR-031**: MUST NOT enviarse correo de aviso de reposición a cuentas bloqueadas por un administrador (feature 010); el aviso en la tienda MUST generarse igual que en la feature 024.

### Key Entities

- **Token de recuperación**: autorización de un solo uso para restablecer la contraseña de una cuenta; guarda la cuenta, el valor protegido, el instante de emisión, el de expiración y el de consumo o invalidación. Estados: vigente, usado, expirado, invalidado.
- **Mensaje de recuperación**: comunicación enviada al correo de la cuenta con el enlace de restablecimiento; cuenta para el límite de FR-007.
- **Aviso de contraseña cambiada**: comunicación enviada al correo de la cuenta tras un restablecimiento exitoso, sin enlace ni token; no cuenta para el límite de FR-007.
- **Correo saliente**: mensaje con tipo (recuperación, contraseña cambiada, aviso de reposición), destinatario, asunto y cuerpo; se envía por el canal común (FR-022) y no se conserva tras el envío.
- **Aviso de reposición** (feature 024): al generarse, provoca además un correo de aviso de reposición (FR-026) si el cliente tiene activada su preferencia.
- **Preferencia de correos de aviso**: por cliente, activada o desactivada; activada por defecto (FR-028).
- **Cuenta** (feature 002): su contraseña, contador de intentos fallidos y bloqueo temporal cambian al restablecer.
- **Sesión / Token de renovación** (feature 002): se invalidan al restablecer (FR-015).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un usuario que olvidó su contraseña recupera el acceso (desde abrir el enlace hasta iniciar sesión con la contraseña nueva) en menos de 2 minutos.
- **SC-002**: El 95% de los mensajes de recuperación llega al buzón del usuario en menos de 1 minuto desde la solicitud.
- **SC-003**: Las respuestas a solicitudes para correos registrados, inexistentes, bloqueados o por encima del límite no se distinguen por contenido, y la diferencia entre sus tiempos de respuesta medianos en 100 solicitudes de cada tipo es menor de 50 ms.
- **SC-004**: El 100% de los intentos de reutilizar un token usado, expirado o reemplazado es rechazado.
- **SC-005**: Tras un restablecimiento, el 100% de las renovaciones de sesión y de las peticiones con tokens de acceso emitidos antes de él son rechazadas.
- **SC-006**: Ninguna cuenta recibe más de 3 mensajes de recuperación por hora.
- **SC-007**: En ningún caso un token, una contraseña, su hash o el correo solicitado aparece en respuestas o registros de esta feature.
- **SC-008**: Ningún origen consigue más de 10 solicitudes de recuperación procesadas por hora, sea cual sea el número de correos distintos que use.
- **SC-009**: El 95% de los correos de aviso de reposición llega al buzón del cliente en menos de 1 minuto desde la reposición, incluso cuando una reposición genera avisos para 100 clientes.
- **SC-010**: Con el servidor de correo caído, el 100% de las solicitudes de recuperación y de las reposiciones se completan con la misma respuesta que con el servidor disponible.
- **SC-011**: En el entorno local, ningún correo enviado por la aplicación sale de la máquina del desarrollador.
- **SC-012**: Ningún cliente recibe más de 1 correo de aviso de reposición del mismo producto en 24 horas.

## Assumptions

- La expiración del token es de 30 minutos y el límite es de 3 mensajes por cuenta y hora móvil; son valores habituales y no se exponen como configuración del usuario.
- Las cuentas bloqueadas temporalmente por intentos fallidos pueden recuperarse: la recuperación es la salida natural de ese bloqueo. Las bloqueadas por un administrador no, porque el bloqueo es una decisión de administración (feature 010).
- Tanto el cambio de contraseña desde el perfil (feature 009 FR-018, enmienda H12) como el restablecimiento por recuperación (FR-016) incrementan `tokenVersion` para rechazar de inmediato los tokens de acceso emitidos previamente; el cambio desde el perfil devuelve además un token de acceso nuevo en `200 OK` sin cookie de renovación para quien ejecutó el cambio.
- No se exige que la contraseña nueva sea distinta de la actual, porque el usuario no la recuerda.
- El restablecimiento no inicia sesión automáticamente; el usuario inicia sesión con la contraseña nueva.
- El buzón de pruebas local forma parte del entorno de desarrollo, junto a los demás servicios locales; en otros entornos el servidor de correo saliente lo provee la infraestructura de despliegue.
- Los correos fallidos no se reintentan automáticamente en esta feature: el usuario puede volver a pedir la recuperación y el aviso de reposición sigue visible en la tienda. Un envío con reintentos y cola persistente queda fuera de alcance.
- El límite de FR-021 es específico de la recuperación y se suma a las cuotas generales y de autenticación por origen de la feature 020; ninguna de ellas sustituye a la otra.
- Los administradores no tienen lista de deseos (feature 024) y no reciben correos de aviso de reposición; sí pueden recuperar su cuenta.
- El origen de FR-021 es la dirección IP del cliente; cómo obtenerla de forma fiable detrás de un proxy se decide en el plan. El tiempo de espera viaja en una cabecera que el frontend ya puede leer (feature 011, FR-025).
- Los mensajes se redactan en español; plantillas en otros idiomas quedan fuera de alcance.
- **Dependencia**: la constitución (sección V) enumera de forma cerrada los endpoints anónimos; los dos endpoints de esta feature requieren una enmienda antes de implementarse.
- Los datos semilla (feature 011) se alinean en el plan con al menos un ejemplo de token usado, expirado e invalidado; un token vigente con valor conocido no se versiona, porque los tokens no pueden versionarse en claro. El catálogo de escenarios semilla documenta cómo provocar con cuentas semilla un correo de recuperación y uno de aviso de reposición y verlos en el buzón de pruebas, e incluye al menos un cliente con la preferencia de correos de aviso desactivada.
- Quedan fuera de alcance: correos de pedidos (confirmación, envío, cancelación), de bienvenida o de marketing, plantillas editables por un administrador, avisar al usuario cuando cambia la contraseña desde el perfil (feature 009), recuperación por SMS o preguntas de seguridad, autenticación multifactor, verificación del correo en el registro, CAPTCHA, límites por origen en el restablecimiento (el token es impredecible), y que un administrador restablezca contraseñas ajenas.
