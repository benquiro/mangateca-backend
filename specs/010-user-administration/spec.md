# Feature Specification: User Administration

**Feature Branch**: `010-user-administration`

**Created**: 2026-11-11

**Status**: Draft

**Input**: User description: "10    User Administration    Listar usuarios, bloquear o desbloquear, cambiar rol"

## Contexto

La feature 002 (Identity & Access) creó las cuentas con rol (`CUSTOMER` o `ADMIN`), un estado habilitada/deshabilitada y un bloqueo temporal por intentos fallidos, pero ningún administrador puede ver quién tiene cuenta ni actuar sobre ella: no hay forma de suspender a un cliente abusivo, de rehabilitar una cuenta bloqueada ni de promover a otra persona a administrador. Hoy el único administrador posible es el inicial provisionado por configuración.

Esta feature entrega la gestión de usuarios para el administrador: listado y consulta de cuentas, bloqueo y desbloqueo, y cambio de rol. Reutiliza el estado de cuenta y las sesiones de renovación de la feature 002, y protege la plataforma frente a quedarse sin administradores.

**Actores**:

- **Administrador**: usuario con rol `ADMIN`; consulta las cuentas, las bloquea o desbloquea y cambia su rol.
- **Usuario afectado**: cliente o administrador cuya cuenta se bloquea, desbloquea o cambia de rol; no participa en la operación.
- **Consumidor de la API**: el panel de administración del frontend React.

## Clarifications

### Session 2026-11-11

- Q: Tras bloquear una cuenta o cambiar su rol, ¿los tokens de acceso ya emitidos se rechazan de inmediato o expiran por sí solos (máx. 15 minutos)? → A: Se rechazan de inmediato (FR-016).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Listar y consultar usuarios (Priority: P1)

Un administrador consulta el listado paginado de cuentas, lo filtra por rol y estado, busca por correo o nombre y abre el detalle de una cuenta.

**Why this priority**: Es la base de toda la gestión: sin poder encontrar una cuenta no se puede bloquear ni cambiar su rol. Por sí sola ya da visibilidad sobre quién usa la tienda.

**Independent Test**: Con varias cuentas de distintos roles y estados, listar sin filtros, con cada filtro y con búsqueda, y abrir el detalle de una cuenta; comprobar que un cliente recibe "prohibido".

**Acceptance Scenarios**:

1. **Given** un administrador autenticado y varias cuentas, **When** consulta el listado sin filtros, **Then** recibe una página de cuentas de la más reciente a la más antigua, cada una con identificador, correo, nombre visible, rol, estado (habilitada o bloqueada), indicador de bloqueo temporal vigente y fecha de registro, sin datos sensibles.
2. **Given** un administrador autenticado, **When** filtra por rol `ADMIN`, **Then** recibe solo cuentas con ese rol.
3. **Given** un administrador autenticado, **When** filtra por estado bloqueada, **Then** recibe solo cuentas bloqueadas.
4. **Given** un administrador autenticado y la cuenta "ana.perez@mail.cl" con nombre "Ana Pérez", **When** busca "PEREZ" o "ana.p", **Then** la cuenta aparece en el resultado (búsqueda parcial sin distinguir mayúsculas).
5. **Given** un administrador autenticado, **When** pide un tamaño de página mayor al máximo permitido, **Then** recibe como mucho el máximo permitido.
6. **Given** un administrador autenticado, **When** consulta el detalle de una cuenta existente, **Then** recibe los mismos datos del listado más la fecha de última modificación.
7. **Given** un administrador autenticado, **When** consulta el detalle de un identificador inexistente, **Then** recibe "no encontrado".
8. **Given** un cliente autenticado, **When** intenta listar o consultar cuentas, **Then** recibe "prohibido"; **Given** un invitado sin sesión, **Then** recibe "no autenticado".

---

### User Story 2 - Bloquear y desbloquear cuentas (Priority: P1)

Un administrador bloquea una cuenta para impedir que siga usando la tienda, y la desbloquea cuando corresponde.

**Why this priority**: Es la principal herramienta de moderación y seguridad: permite cortar el acceso de una cuenta comprometida o abusiva.

**Independent Test**: Bloquear una cuenta con sesiones abiertas, comprobar que no puede iniciar sesión ni renovar; desbloquearla y comprobar que vuelve a iniciar sesión.

**Acceptance Scenarios**:

1. **Given** un administrador y una cuenta habilitada, **When** la bloquea, **Then** la cuenta queda bloqueada y en adelante no puede iniciar sesión, con la misma respuesta que unas credenciales inválidas (feature 002, FR-009).
2. **Given** una cuenta con sesiones abiertas en varios dispositivos, **When** un administrador la bloquea, **Then** todas sus sesiones de renovación quedan invalidadas y sus tokens de acceso vigentes dejan de ser aceptados.
3. **Given** un administrador y una cuenta bloqueada, **When** la desbloquea, **Then** la cuenta queda habilitada y puede volver a iniciar sesión con su contraseña.
4. **Given** una cuenta bloqueada temporalmente por intentos fallidos (feature 002, FR-010), **When** un administrador la desbloquea, **Then** el bloqueo temporal y el contador de intentos fallidos se reinician y la cuenta puede iniciar sesión de inmediato.
5. **Given** una cuenta ya bloqueada, **When** un administrador vuelve a bloquearla, **Then** la operación responde con éxito, la cuenta sigue bloqueada y no se registra un nuevo cambio; lo mismo al desbloquear una cuenta ya habilitada.
6. **Given** un administrador autenticado, **When** intenta bloquear su propia cuenta, **Then** recibe un error de conflicto y nada cambia.
7. **Given** dos administradores habilitados A y B, **When** A bloquea a B, **Then** B queda bloqueado y A sigue siendo administrador habilitado; si luego B fuese desbloqueado y ambos intentaran bloquearse mutuamente a la vez, al menos uno MUST seguir habilitado (FR-015).
8. **Given** un administrador, **When** bloquea o desbloquea un identificador inexistente, **Then** recibe "no encontrado".

---

### User Story 3 - Cambiar el rol de una cuenta (Priority: P2)

Un administrador promueve un cliente a administrador o degrada a un administrador a cliente.

**Why this priority**: Permite incorporar más administradores sin tocar la configuración del entorno, pero la tienda opera sin ello gracias al administrador inicial.

**Independent Test**: Promover un cliente, comprobar que tras volver a iniciar sesión accede a recursos de administrador; degradarlo y comprobar que pierde ese acceso.

**Acceptance Scenarios**:

1. **Given** un administrador y una cuenta `CUSTOMER`, **When** cambia su rol a `ADMIN`, **Then** la cuenta queda con rol `ADMIN` y, tras su próximo inicio de sesión, accede a los recursos de administrador.
2. **Given** un administrador y otra cuenta `ADMIN`, **When** cambia su rol a `CUSTOMER`, **Then** la cuenta queda con rol `CUSTOMER` y deja de acceder a los recursos de administrador de inmediato.
3. **Given** un cambio de rol efectivo, **When** se aplica, **Then** todas las sesiones de renovación de la cuenta quedan invalidadas y sus tokens de acceso vigentes dejan de ser aceptados, de modo que el nuevo rol rige desde el próximo inicio de sesión.
4. **Given** un administrador, **When** asigna a una cuenta el rol que ya tiene, **Then** la operación responde con éxito, nada cambia y las sesiones se conservan.
5. **Given** un administrador autenticado, **When** intenta cambiar su propio rol, **Then** recibe un error de conflicto y nada cambia.
6. **Given** un administrador, **When** envía un rol distinto de `CUSTOMER` o `ADMIN`, **Then** recibe un error de validación y nada cambia.
7. **Given** una cuenta bloqueada, **When** un administrador cambia su rol, **Then** el rol cambia y la cuenta sigue bloqueada.

---

### Edge Cases

- Dos administradores se bloquean o degradan mutuamente al mismo tiempo cuando son los únicos administradores habilitados: al terminar MUST quedar al menos un administrador habilitado; la operación que lo violaría MUST rechazarse sin cambios: con error de conflicto, o con «prohibido» o «no autenticado» si al procesarse su autor ya fue bloqueado o degradado (FR-016).
- Bloquear o degradar a un administrador cuando existen otros administradores habilitados: se permite.
- Un administrador es bloqueado o degradado mientras tiene un token de acceso vigente: sus peticiones posteriores a recursos protegidos MUST rechazarse.
- Una cuenta desbloqueada no recupera las sesiones invalidadas al bloquearla: debe volver a iniciar sesión.
- El administrador inicial provisionado por configuración se gestiona como cualquier otro administrador; reiniciar la aplicación no lo recrea ni lo desbloquea si ya existe (feature 002, FR-017).
- Búsqueda con espacios al inicio o al final: se recortan; una búsqueda vacía equivale a no filtrar.
- Filtros con valores desconocidos (rol o estado inexistente): error de validación.
- Peticiones de bloqueo, desbloqueo o cambio de rol con campos adicionales no permitidos (por ejemplo correo o contraseña): error de validación sin aplicar cambios.

## Requirements *(mandatory)*

### Functional Requirements

**Listado y consulta**

- **FR-001**: Un administrador MUST poder listar las cuentas de forma paginada, con tamaño máximo de página conforme a la Constitución (IV), ordenadas de la más reciente a la más antigua.
- **FR-002**: El listado MUST permitir filtrar por rol (`CUSTOMER`, `ADMIN`) y por estado (habilitada, bloqueada), combinables entre sí y con la búsqueda.
- **FR-003**: El listado MUST permitir buscar por coincidencia parcial en correo o nombre visible, sin distinguir mayúsculas; el texto de búsqueda MUST recortarse y tener como máximo 100 caracteres.
- **FR-004**: Cada cuenta MUST mostrarse con identificador, correo, nombre visible, rol, estado, indicador de bloqueo temporal vigente y fecha de registro; el detalle MUST agregar la fecha de última modificación.
- **FR-005**: Las respuestas MUST NOT incluir la credencial, su hash, el contador de intentos fallidos, tokens ni datos de sesiones.
- **FR-006**: El detalle de un identificador inexistente MUST responder "no encontrado".

**Bloqueo y desbloqueo**

- **FR-007**: Un administrador MUST poder bloquear una cuenta habilitada; una cuenta bloqueada MUST NOT poder iniciar sesión ni renovar sesión, con la misma respuesta que la feature 002 usa para cuentas deshabilitadas (FR-009, FR-011).
- **FR-008**: Al bloquear una cuenta, el sistema MUST invalidar todas sus sesiones de renovación en la misma operación.
- **FR-009**: Un administrador MUST poder desbloquear una cuenta bloqueada; el desbloqueo MUST además reiniciar el contador de intentos fallidos y cualquier bloqueo temporal vigente.
- **FR-010**: Bloquear una cuenta ya bloqueada o desbloquear una ya habilitada MUST responder con éxito sin cambios ni eventos (idempotencia).

**Cambio de rol**

- **FR-011**: Un administrador MUST poder cambiar el rol de una cuenta a `CUSTOMER` o `ADMIN`; cualquier otro valor MUST rechazarse con error de validación.
- **FR-012**: Un cambio de rol efectivo MUST invalidar todas las sesiones de renovación de la cuenta en la misma operación; asignar el rol actual MUST responder con éxito sin cambios ni eventos.
- **FR-013**: El cambio de rol MUST NOT alterar el estado de bloqueo de la cuenta.

**Salvaguardas**

- **FR-014**: Un administrador MUST NOT poder bloquear su propia cuenta ni cambiar su propio rol; el intento MUST responder con error de conflicto sin cambios.
- **FR-015**: En todo momento MUST existir al menos un administrador habilitado; una operación de bloqueo o degradación que lo impida MUST rechazarse sin cambios con error de conflicto; ante operaciones simultáneas, la que se procese después de que su autor fuera bloqueado o degradado MUST rechazarse con «no autenticado» (token ya invalidado, FR-016) o «prohibido» (el autor ya no es administrador habilitado).
- **FR-016**: Tras bloquear una cuenta o cambiar su rol, los tokens de acceso emitidos antes del cambio MUST dejar de ser aceptados en los recursos protegidos, sin esperar a su expiración.

**Transversales**

- **FR-017**: Todas las operaciones de esta feature MUST requerir autenticación con rol `ADMIN`; un `CUSTOMER` MUST recibir "prohibido" y un invitado "no autenticado".
- **FR-018**: La identidad del administrador que actúa MUST obtenerse del token, nunca de parámetros del cliente (Constitución V).
- **FR-019**: Todos los errores MUST responder en formato ProblemDetail, sin exponer trazas, con errores de validación detallados por campo.
- **FR-020**: Cada bloqueo, desbloqueo y cambio de rol efectivo MUST publicar un evento de dominio con el identificador de la cuenta afectada, el del administrador que actuó, el valor anterior y el nuevo, y el instante, sin datos sensibles.

### Key Entities

- **Usuario** (feature 002): se gestionan su rol y su estado (habilitada/bloqueada); el bloqueo administrativo corresponde al estado "deshabilitada" de la feature 002 y es distinto del bloqueo temporal por intentos fallidos.
- **Sesión / Token de renovación** (feature 002): se invalidan al bloquear la cuenta o cambiar su rol (FR-008, FR-012).
- **Evento de administración de cuenta**: hecho de dominio "cuenta bloqueada", "cuenta desbloqueada" o "rol cambiado", con cuenta afectada, administrador, valor anterior y nuevo, e instante.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un administrador encuentra una cuenta por correo o nombre y la bloquea en menos de 30 segundos desde el panel.
- **SC-002**: Tras bloquear una cuenta, el 100% de sus intentos de iniciar sesión, renovar sesión o usar un token de acceso emitido antes del bloqueo son rechazados.
- **SC-003**: Tras un cambio de rol, el 100% de las peticiones con tokens emitidos antes del cambio son rechazadas y el nuevo rol rige desde el siguiente inicio de sesión.
- **SC-004**: En todo momento existe al menos un administrador habilitado, incluso bajo operaciones simultáneas de bloqueo o degradación.
- **SC-005**: El 100% de los intentos de un cliente o invitado de usar estas operaciones son rechazados y nada cambia.
- **SC-006**: En ningún caso una contraseña, su hash o un token aparece en respuestas o registros de esta feature.

## Assumptions

- "Bloquear" corresponde al estado deshabilitada de la feature 002 (FR-011); el bloqueo temporal por intentos fallidos (FR-010) sigue siendo automático y el administrador solo lo levanta al desbloquear.
- La invalidación inmediata de tokens de acceso (FR-016) se limita a las cuentas bloqueadas o con rol cambiado; el cambio de contraseña de la feature 009 conserva su comportamiento (expiración natural del token de acceso).
- El bloqueo no requiere motivo ni duración; un registro de auditoría consultable y las notificaciones al usuario afectado quedan fuera de alcance (los eventos de FR-020 permiten agregarlos más adelante).
- Crear, editar o eliminar cuentas desde el panel, editar perfiles o direcciones ajenas, restablecer contraseñas ajenas y la suplantación de usuarios quedan fuera de alcance.
- El listado no incluye datos de órdenes, carrito ni direcciones de las cuentas.
- Ante operaciones simultáneas sobre la misma cuenta gana la última confirmada, salvo la salvaguarda de FR-015, que siempre se respeta.
