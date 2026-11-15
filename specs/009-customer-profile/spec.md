# Feature Specification: Customer Profile

**Feature Branch**: `009-customer-profile`

**Created**: 2026-11-11

**Status**: Draft

**Input**: User description: "009    Customer Profile    Datos personales, direcciones de envío, cambio de contraseña"

## Contexto

La feature 002 (Identity & Access) permite registrarse, iniciar sesión y consultar la identidad actual (identificador, correo, nombre visible y rol), pero el usuario no puede modificar nada de su cuenta después del registro: no puede corregir su nombre, no tiene dónde guardar un teléfono de contacto, no puede registrar direcciones de envío y no puede cambiar su contraseña si sospecha que fue comprometida.

Esta feature entrega el perfil del usuario autenticado: edición de sus datos personales, una libreta de direcciones de envío con una dirección predeterminada y el cambio de contraseña con invalidación de sesiones. Reutiliza la política de contraseñas, el almacenamiento protegido de credenciales y las sesiones de renovación de la feature 002.

**Actores**:

- **Cliente**: usuario con rol CUSTOMER; mantiene sus datos personales, sus direcciones y su contraseña.
- **Administrador**: usuario con rol ADMIN; usa el mismo perfil propio (datos personales, direcciones y contraseña). No gestiona perfiles de otros usuarios en esta feature.
- **Consumidor de la API**: el frontend React de la tienda.

## Clarifications

### Session 2026-11-11

- Q: Al cambiar la contraseña, ¿se invalidan todas las sesiones incluida la actual, o todas excepto la actual? → A: Todas, incluida la actual; el usuario vuelve a iniciar sesión cuando expira su token de acceso (FR-018).
- Q: Al actualizar los datos personales, ¿un campo ausente en la petición se conserva o se borra? → A: Actualización parcial: un campo ausente se conserva; el teléfono enviado vacío se elimina (FR-002, FR-003).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Datos personales (Priority: P1)

Un usuario autenticado consulta su perfil y actualiza su nombre visible y su teléfono de contacto. El correo y el rol se muestran pero no se pueden modificar.

**Why this priority**: Es la base del perfil y lo mínimo para que el usuario mantenga su cuenta correcta; sin ella no existe la sección "Mi cuenta".

**Independent Test**: Iniciar sesión, consultar el perfil, actualizar nombre y teléfono, y comprobar que la identidad actual (feature 002) y una nueva consulta del perfil reflejan los cambios.

**Acceptance Scenarios**:

1. **Given** un usuario autenticado, **When** consulta su perfil, **Then** recibe su identificador, correo, nombre visible, teléfono (o vacío si no lo tiene) y rol, sin datos sensibles.
2. **Given** un usuario autenticado, **When** actualiza su nombre visible a "Ana Pérez" y su teléfono a "+56912345678", **Then** el perfil y la identidad actual devuelven los nuevos valores.
3. **Given** un usuario autenticado, **When** envía un nombre vacío o solo con espacios, o de más de 100 caracteres, **Then** recibe un error de validación y el perfil no cambia.
4. **Given** un usuario autenticado, **When** envía un teléfono con formato inválido, **Then** recibe un error de validación y el perfil no cambia.
5. **Given** un usuario autenticado, **When** intenta modificar su correo, rol o estado en la misma petición, **Then** recibe un error de validación y nada cambia.
6. **Given** un usuario con teléfono registrado, **When** lo deja vacío, **Then** el teléfono queda eliminado del perfil.
7. **Given** un usuario con teléfono registrado, **When** actualiza solo su nombre sin enviar el teléfono, **Then** el teléfono se conserva.
8. **Given** un invitado sin sesión, **When** intenta consultar o modificar un perfil, **Then** recibe un error de no autenticado.

---

### User Story 2 - Direcciones de envío (Priority: P1)

Un usuario autenticado administra su libreta de direcciones: agrega, consulta, edita y elimina direcciones, y marca una como predeterminada.

**Why this priority**: Las direcciones son el dato que la tienda necesita para despachar; tenerlas guardadas evita volver a escribirlas y prepara la integración con el checkout.

**Independent Test**: Crear varias direcciones, cambiar la predeterminada, editar y eliminar una, y verificar que otro usuario no puede ver ni modificar ninguna de ellas.

**Acceptance Scenarios**:

1. **Given** un usuario sin direcciones, **When** agrega su primera dirección, **Then** queda guardada y marcada como predeterminada aunque no lo haya pedido.
2. **Given** un usuario con direcciones, **When** agrega una nueva marcándola como predeterminada, **Then** la nueva es la predeterminada y la anterior deja de serlo.
3. **Given** un usuario con varias direcciones, **When** consulta su libreta, **Then** recibe solo sus direcciones, con la predeterminada primero y el resto de la más reciente a la más antigua.
4. **Given** un usuario con una dirección, **When** la edita con datos válidos, **Then** los cambios quedan guardados.
5. **Given** un usuario con varias direcciones, **When** marca otra como predeterminada, **Then** existe exactamente una predeterminada.
6. **Given** un usuario, **When** elimina una dirección no predeterminada, **Then** deja de aparecer en su libreta y la predeterminada no cambia.
7. **Given** un usuario, **When** elimina su dirección predeterminada y le quedan otras, **Then** la más reciente de las restantes pasa a ser la predeterminada.
8. **Given** un usuario con 10 direcciones, **When** intenta agregar otra, **Then** recibe un error de conflicto que indica el límite y no se crea.
9. **Given** un usuario, **When** envía una dirección con campos obligatorios vacíos o que exceden su largo máximo, **Then** recibe un error de validación por campo y nada cambia.
10. **Given** dos usuarios A y B, **When** A intenta consultar, editar, eliminar o marcar como predeterminada una dirección de B, **Then** recibe "no encontrado", igual que con una dirección inexistente, y la dirección de B no cambia.

---

### User Story 3 - Cambio de contraseña (Priority: P2)

Un usuario autenticado cambia su contraseña indicando la actual y la nueva. Tras el cambio, sus demás sesiones dejan de poder renovarse.

**Why this priority**: Es una medida de seguridad esencial ante sospecha de compromiso, pero la cuenta es usable sin ella.

**Independent Test**: Cambiar la contraseña, comprobar que el inicio de sesión funciona solo con la nueva y que los tokens de renovación emitidos antes del cambio quedan rechazados según FR-018.

**Acceptance Scenarios**:

1. **Given** un usuario autenticado, **When** cambia su contraseña indicando la actual correcta y una nueva válida, **Then** el cambio se confirma y en adelante solo puede iniciar sesión con la nueva.
2. **Given** un usuario autenticado, **When** indica una contraseña actual incorrecta, **Then** recibe un error y la contraseña no cambia.
3. **Given** un usuario autenticado, **When** la nueva contraseña no cumple la política (8 a 64 caracteres), **Then** recibe un error de validación y la contraseña no cambia.
4. **Given** un usuario autenticado, **When** la nueva contraseña es igual a la actual, **Then** recibe un error de validación y la contraseña no cambia.
5. **Given** un usuario con sesiones abiertas en varios dispositivos, **When** cambia su contraseña, **Then** las sesiones quedan invalidadas según FR-018.
6. **Given** un usuario que falla la contraseña actual 5 veces consecutivas, **When** vuelve a intentarlo, **Then** la cuenta queda bloqueada temporalmente igual que en el inicio de sesión (feature 002, FR-010).

---

### Edge Cases

- El usuario es deshabilitado mientras tiene un token de acceso vigente: las operaciones de perfil MUST rechazarse igual que cualquier recurso protegido.
- Dos ediciones simultáneas del mismo perfil o dirección: gana la última en confirmarse; nunca queda un registro mezclado ni dos direcciones predeterminadas.
- Dos peticiones simultáneas que marcan distintas direcciones como predeterminadas: al terminar existe exactamente una predeterminada.
- Dos altas simultáneas cuando el usuario tiene 9 direcciones: el límite de 10 MUST respetarse.
- Eliminar la única dirección: la libreta queda vacía sin predeterminada.
- Una petición de actualización de perfil sin cambios efectivos: responde con éxito y el perfil queda igual.
- Campos con espacios al inicio o al final: se recortan antes de validar y guardar.
- Una petición de cambio de contraseña con la cuenta bloqueada temporalmente: se rechaza sin evaluar la contraseña.

## Requirements *(mandatory)*

### Functional Requirements

**Datos personales**

- **FR-001**: Un usuario autenticado MUST poder consultar su perfil: identificador, correo, nombre visible, teléfono (opcional) y rol. La respuesta MUST NOT incluir la credencial, su hash ni datos de bloqueo o sesiones.
- **FR-002**: Un usuario autenticado MUST poder actualizar su nombre visible y su teléfono mediante actualización parcial: un campo ausente en la petición MUST conservar su valor actual. El nombre MUST tener entre 1 y 100 caracteres tras recortar espacios (misma regla que el registro de la feature 002).
- **FR-003**: El teléfono MUST ser opcional; si se informa, MUST tener formato internacional: un `+` inicial seguido de 8 a 15 dígitos, sin espacios ni separadores tras normalizar. Enviarlo vacío MUST eliminarlo.
- **FR-004**: El correo, el rol y el estado de la cuenta MUST NOT poder modificarse mediante el perfil; una petición que los incluya MUST rechazarse con error de validación sin aplicar ningún cambio.
- **FR-005**: La identidad actual de la feature 002 MUST reflejar el nombre visible actualizado.

**Direcciones de envío**

- **FR-006**: Un usuario autenticado MUST poder agregar, consultar, editar y eliminar sus direcciones de envío.
- **FR-007**: Cada dirección MUST tener: nombre del destinatario (1–100), teléfono de contacto (formato de FR-003), calle y número (1–150), complemento opcional (hasta 100: depto., oficina), comuna (1–100), región (una de las 16 regiones de Chile) y código postal opcional (7 dígitos). Todo texto MUST recortarse antes de validar.
- **FR-008**: Un usuario MUST tener como máximo 10 direcciones; superar el límite MUST responder con error de conflicto sin crear la dirección, también ante altas simultáneas.
- **FR-009**: Si el usuario tiene al menos una dirección, exactamente una MUST ser la predeterminada. La primera dirección creada MUST quedar como predeterminada automáticamente.
- **FR-010**: El usuario MUST poder marcar cualquiera de sus direcciones como predeterminada, al crearla, al editarla o mediante una acción explícita; la anterior predeterminada MUST dejar de serlo en la misma operación.
- **FR-011**: Al eliminar la dirección predeterminada, si quedan otras, la más reciente de las restantes MUST pasar a ser la predeterminada.
- **FR-012**: El listado de direcciones MUST devolver solo las del usuario autenticado, con la predeterminada primero y el resto de la más reciente a la más antigua, paginado con tamaño máximo conforme a la Constitución (IV).
- **FR-013**: Un usuario MUST NOT poder leer ni modificar direcciones de otro usuario; una dirección ajena MUST responder igual que una inexistente ("no encontrado"). La identidad MUST obtenerse del token, nunca de parámetros del cliente (Constitución V).
- **FR-014**: La eliminación de una dirección MUST ser definitiva y MUST NOT afectar órdenes ya creadas.

**Cambio de contraseña**

- **FR-015**: Un usuario autenticado MUST poder cambiar su contraseña indicando la contraseña actual y la nueva.
- **FR-016**: Si la contraseña actual es incorrecta, el cambio MUST rechazarse sin modificar nada. Cada fallo MUST sumar al contador de intentos fallidos de la cuenta, y la cuenta MUST bloquearse con las mismas reglas que el inicio de sesión (feature 002, FR-010); un cambio exitoso MUST reiniciar el contador.
- **FR-017**: La nueva contraseña MUST cumplir la misma política que el registro (8 a 64 caracteres, sin reglas de composición), MUST ser distinta de la actual y MUST almacenarse protegida como en la feature 002 (FR-004).
- **FR-018**: Tras un cambio exitoso, el sistema MUST invalidar todas las sesiones de renovación del usuario, incluida la sesión desde la que se hizo el cambio, e incrementar la versión de token (`tokenVersion`) para rechazar de inmediato todos los tokens de acceso previos; la respuesta `200` MUST entregar un nuevo token de acceso Bearer para la sesión que realizó el cambio sin reabrir sesiones de renovación en otras pestañas.
- **FR-019**: Las respuestas y los registros MUST NOT contener la contraseña actual, la nueva ni sus hashes.

**Transversales**

- **FR-020**: Todas las operaciones de esta feature MUST requerir autenticación y estar disponibles para los roles `CUSTOMER` y `ADMIN`, siempre sobre la cuenta propia.
- **FR-021**: Todos los errores MUST responder en formato ProblemDetail, sin exponer trazas, con errores de validación detallados por campo.
- **FR-022**: Al cambiar la contraseña, el sistema MUST publicar un evento de dominio "contraseña cambiada" con el identificador del usuario y el instante, sin datos sensibles, para que otros módulos (por ejemplo, notificaciones futuras) puedan reaccionar.

### Key Entities

- **Usuario** (feature 002, ampliado): se agrega el teléfono de contacto opcional. El nombre visible pasa a ser editable.
- **Dirección de envío**: pertenece a un único usuario. Atributos: identificador, destinatario, teléfono de contacto, calle y número, complemento, comuna, región, código postal, indicador de predeterminada, fechas de creación y última modificación.
- **Sesión / Token de renovación** (feature 002): se invalidan al cambiar la contraseña según FR-018.
- **Evento "contraseña cambiada"**: hecho de dominio con identificador de usuario e instante; no contiene datos sensibles.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un usuario puede actualizar sus datos personales y ver el cambio reflejado en menos de 30 segundos desde el frontend.
- **SC-002**: Un usuario puede registrar una dirección de envío completa en menos de 1 minuto.
- **SC-003**: En el 100% de los intentos de acceder a direcciones de otro usuario, la respuesta es indistinguible de la de una dirección inexistente y nada cambia.
- **SC-004**: En todo momento, el 100% de los usuarios con al menos una dirección tienen exactamente una predeterminada y ninguno supera 10 direcciones, incluso bajo operaciones simultáneas.
- **SC-005**: Tras un cambio de contraseña, el 100% de los intentos de iniciar sesión con la contraseña anterior y de renovar sesiones invalidadas son rechazados.
- **SC-006**: En ningún caso una contraseña o su hash aparece en respuestas o registros de esta feature.

## Assumptions

- El cambio de correo queda fuera de alcance: es la identidad de inicio de sesión y requeriría verificación del nuevo correo, que no existe en el sistema.
- La recuperación de contraseña olvidada (sin sesión, por correo) queda fuera de alcance: no hay envío de correos y la Constitución (V) no permite nuevos endpoints anónimos sin enmienda.
- Las direcciones son chilenas (región entre las 16 de Chile, comuna como texto libre); la validación de comunas contra un catálogo oficial queda fuera de alcance.
- Las órdenes de la feature 007 no registran dirección de envío; usar la libreta en el checkout es una integración futura y queda fuera de alcance.
- Un administrador no puede ver ni editar perfiles, direcciones ni contraseñas de otros usuarios en esta feature.
- La eliminación de cuenta y la exportación de datos personales quedan fuera de alcance.
- Ante ediciones simultáneas del mismo registro gana la última confirmada; no se exige control de versiones optimista en la API.
