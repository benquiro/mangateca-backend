# Feature Specification: Admin Audit Log

**Feature Branch**: `019-admin-audit-log`

**Created**: 2026-11-12

**Status**: Draft

**Input**: User description: "019    Admin Audit Log 🆕    Quién cambió qué y cuándo: precios, stock, órdenes, roles"

## Contexto

Los administradores cambian datos que afectan al dinero, al inventario y a la seguridad de la tienda: precios de productos, existencias, estados de órdenes y roles de cuentas. Hoy, cuando un precio aparece mal o una cuenta tiene un rol que no debería, no hay un sitio único donde preguntar "quién cambió esto, cuándo y qué valor tenía antes".

**Estado de partida verificado** (2026-11-12):

- **Precios**: un administrador reemplaza los datos de un producto, incluido su precio. No queda constancia de quién lo hizo ni del precio anterior.
- **Stock**: cada ajuste manual ya deja un movimiento con el administrador, el motivo, la nota, la variación y la cantidad resultante. Esa historia vive solo en inventario y se consulta producto a producto.
- **Órdenes**: cada cambio de estado hecho por un administrador (envío, entrega, cancelación) ya queda en el historial de la orden con su autor y su nota. Se consulta orden a orden.
- **Roles**: el cambio de rol (y el bloqueo o desbloqueo de cuenta) publica un evento con el autor, el valor anterior y el nuevo, pero ese evento no se guarda como historia consultable.

Esta feature crea un **registro de auditoría administrativa** único, inmutable y consultable por los administradores, que responde para cada cambio: quién, qué, sobre qué recurso, valor anterior, valor nuevo y cuándo. No sustituye las historias que ya existen en inventario y órdenes; las complementa con una vista transversal.

## Clarifications

### Session 2026-11-12

- Q: ¿El alcance se limita a precio, stock, órdenes y roles, o incluye otros cambios administrativos? → A: Los cuatro tipos más el bloqueo y desbloqueo de cuentas; el resto de cambios de catálogo (datos del producto, estado de publicación, borrado) queda fuera (FR-001, FR-002).
- Q: Al crear un producto, ¿se registra su precio inicial como un cambio de precio sin valor anterior? → A: Sí; el resto de la creación no se audita (FR-001a).
- Q: Al filtrar la auditoría por un producto, ¿aparecen tanto sus cambios de precio como sus ajustes de stock? → A: Sí; los recursos auditables son producto, orden y cuenta, y el ajuste de stock tiene como recurso el producto (FR-003a).
- Q: Cuando un administrador cancela una orden y eso libera su stock reservado, ¿la liberación genera su propia entrada? → A: No; solo se registra el cambio de estado de la orden (FR-008).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Saber quién cambió un precio (Priority: P1)

Un administrador ve que un producto tiene un precio inesperado. Consulta la auditoría de ese producto y ve cada cambio de precio: quién lo hizo, cuándo, el precio anterior y el nuevo.

**Why this priority**: el precio es el dato administrativo con impacto económico directo y hoy es el único de los cuatro que no deja ningún rastro. Es el hueco más grave.

**Independent Test**: un administrador cambia el precio de un producto; otro administrador consulta la auditoría filtrando por ese producto y ve una entrada con el autor, la fecha, el precio anterior y el nuevo.

**Acceptance Scenarios**:

1. **Given** un producto con precio 12.990, **When** un administrador lo reemplaza con precio 14.990, **Then** la auditoría registra una entrada de cambio de precio con ese administrador, el instante del cambio, el valor anterior 12.990 y el nuevo 14.990.
2. **Given** un administrador crea un producto con precio 9.990, **When** se consulta la auditoría de ese producto, **Then** aparece un cambio de precio con ese administrador, sin valor anterior y con 9.990 como nuevo.
3. **Given** un producto con precio 12.990, **When** un administrador reemplaza otros datos del producto sin cambiar el precio, **Then** la auditoría no registra ningún cambio de precio.
4. **Given** un administrador intenta reemplazar un producto con una versión desactualizada y la operación se rechaza, **When** se consulta la auditoría, **Then** no aparece ninguna entrada de ese intento.

---

### User Story 2 - Saber quién cambió el rol o el estado de una cuenta (Priority: P1)

Un administrador detecta una cuenta con rol `ADMIN` que no reconoce, o una cuenta bloqueada sin motivo aparente. Consulta la auditoría de esa cuenta y ve quién cambió su rol o su estado, cuándo y qué valor tenía antes.

**Why this priority**: un cambio de rol concede o quita privilegios y un bloqueo corta el acceso de una persona; sin rastro, una escalada de privilegios o un bloqueo indebido pasan inadvertidos. Es un requisito básico de seguridad.

**Independent Test**: un administrador promueve una cuenta a `ADMIN`; la auditoría filtrada por esa cuenta muestra la entrada con el autor, el rol anterior y el nuevo.

**Acceptance Scenarios**:

1. **Given** una cuenta `CUSTOMER`, **When** un administrador la cambia a `ADMIN`, **Then** la auditoría registra un cambio de rol con el autor, el instante, `CUSTOMER` como anterior y `ADMIN` como nuevo.
2. **Given** una cuenta `CUSTOMER`, **When** un administrador le asigna `CUSTOMER` (sin cambio efectivo), **Then** la auditoría no registra ninguna entrada.
3. **Given** una cuenta habilitada, **When** un administrador la bloquea, **Then** la auditoría registra un cambio de estado de cuenta con el autor, el instante, `ENABLED` como anterior y `BLOCKED` como nuevo; al desbloquearla registra el cambio inverso.

---

### User Story 3 - Revisar la actividad administrativa en una sola vista (Priority: P2)

Un administrador abre la auditoría sin filtros y ve, de la más reciente a la más antigua, todos los cambios administrativos de precios, stock, órdenes, roles y estado de cuentas. Puede acotar por tipo de cambio, por administrador que lo hizo, por recurso afectado y por rango de fechas.

**Why this priority**: las historias de stock y órdenes ya existen por recurso; lo que falta es la vista transversal ("¿qué hizo este administrador ayer?"). Aporta valor una vez que precios y roles quedan registrados.

**Independent Test**: tras un ajuste de stock, un envío de orden, un cambio de precio y un cambio de rol hechos por distintos administradores, la auditoría sin filtros lista las cuatro entradas en orden cronológico inverso, y cada filtro devuelve solo las que le corresponden.

**Acceptance Scenarios**:

1. **Given** un administrador ajusta el stock de un producto en −2 por pérdida con una nota, **When** se consulta la auditoría, **Then** aparece una entrada de ajuste de stock con el autor, el producto como recurso afectado, la cantidad anterior, la nueva, el motivo y la nota.
2. **Given** un administrador marca una orden pagada como enviada, **When** se consulta la auditoría, **Then** aparece una entrada de cambio de estado de orden con el autor, la orden, `PAID` como anterior, `SHIPPED` como nuevo y la nota, si la hubo.
3. **Given** un administrador cancela una orden pagada con reembolso, **When** se consulta la auditoría, **Then** la entrada indica `PAID` → `CANCELLED` y la referencia del reembolso.
4. **Given** entradas de varios administradores en varios días, **When** se filtra por un administrador y un rango de fechas, **Then** solo aparecen las entradas de ese administrador dentro del rango, ordenadas de la más reciente a la más antigua.
5. **Given** muchas entradas, **When** se consulta la auditoría, **Then** el resultado se entrega paginado con un tamaño máximo de página.

---

### User Story 4 - Confiar en que la auditoría no se altera (Priority: P2)

Un administrador necesita que la auditoría sea una fuente fiable: ninguna entrada puede editarse ni borrarse desde la aplicación, ni siquiera por un administrador, y ningún cambio auditable puede quedar aplicado sin su entrada.

**Why this priority**: una auditoría que se puede editar, o que pierde entradas, no sirve como evidencia.

**Independent Test**: no existe ninguna operación para modificar o borrar entradas; si el registro de la entrada falla, el cambio de negocio tampoco se aplica.

**Acceptance Scenarios**:

1. **Given** una entrada de auditoría, **When** cualquier usuario intenta modificarla o borrarla, **Then** no existe operación para hacerlo.
2. **Given** un cambio auditable cuya entrada no puede registrarse, **When** se procesa el cambio, **Then** el cambio se rechaza y el recurso queda como estaba.
3. **Given** un usuario `CUSTOMER` o anónimo, **When** intenta consultar la auditoría, **Then** se le niega el acceso.

---

### Edge Cases

- **Cambio sin efecto**: asignar el mismo rol, bloquear una cuenta ya bloqueada, o reemplazar un producto sin cambiar su precio, no genera entrada.
- **Cambios del sistema, no de un administrador**: la reserva de stock al crear una orden, la cancelación por el cliente, la expiración por plazo de pago y el pago aprobado no son cambios administrativos y no generan entrada.
- **Concurrencia**: si dos administradores cambian el mismo precio casi a la vez y uno se rechaza por versión desactualizada, solo el cambio aplicado genera entrada y su valor anterior es el que realmente había.
- **Administrador que pierde su rol o queda bloqueado**: sus entradas pasadas siguen visibles con su identificación tal como era al hacer el cambio.
- **Cuenta o producto inexistente en el filtro**: la consulta devuelve una página vacía, no un error.
- **Rango de fechas invertido** (desde posterior a hasta): la consulta se rechaza como petición inválida.
- **Cambio de rol sobre la propia cuenta**: si las reglas existentes lo permiten, se registra como cualquier otro, con autor y afectado iguales.
- **Cancelación administrativa que libera stock**: cancelar una orden pendiente o pagada libera su stock reservado; esa liberación no genera entrada propia, solo el cambio de estado de la orden.
- **Filtro por producto**: devuelve juntos sus cambios de precio y sus ajustes de stock.
- **Producto borrado después de auditarse**: sus entradas siguen consultables por su identificador.

## Requirements *(mandatory)*

### Functional Requirements

**Registro**

- **FR-001**: El sistema MUST registrar una entrada de auditoría por cada cambio administrativo efectivo de estos tipos:
  - cambio de precio de un producto;
  - ajuste manual de stock (reposición, corrección, pérdida);
  - cambio de estado de una orden hecho por un administrador (envío, entrega, cancelación);
  - cambio de rol de una cuenta;
  - bloqueo o desbloqueo de una cuenta.
- **FR-001a**: Al crear un producto, el precio inicial MUST registrarse como un cambio de precio sin valor anterior. Ningún otro dato de la creación se audita.
- **FR-002**: Los demás cambios administrativos de catálogo (datos del producto distintos del precio, estado de publicación, borrado de productos y cambios de clasificaciones) MUST NOT registrarse en esta auditoría.
- **FR-003**: Cada entrada MUST contener: el tipo de cambio, el administrador que lo hizo (identificador y correo tal como eran en ese momento), el recurso afectado (tipo e identificador), el valor anterior, el valor nuevo y el instante del cambio.
- **FR-003a**: Los tipos de recurso auditables MUST ser producto, orden y cuenta. El cambio de precio y el ajuste de stock tienen como recurso el producto; el cambio de rol y el de estado de cuenta, la cuenta afectada; el cambio de estado de orden, la orden.
- **FR-004**: Cuando el cambio lo incluya, la entrada MUST conservar además el contexto propio del tipo: la nota y el motivo del ajuste de stock; la nota y la referencia de reembolso del cambio de estado de orden.
- **FR-005**: Un cambio que no altera el valor (mismo rol, mismo estado de cuenta, mismo precio) MUST NOT generar entrada.
- **FR-006**: Un intento rechazado (validación, versión desactualizada, transición no permitida, falta de permisos) MUST NOT generar entrada.
- **FR-007**: La entrada MUST registrarse de forma atómica con el cambio: o se aplican ambos o ninguno. Un cambio auditable MUST NOT quedar aplicado sin su entrada.
- **FR-008**: Los cambios hechos por el sistema o por clientes (reserva y liberación de stock por órdenes, cancelación por el cliente, expiración, pago) MUST NOT registrarse en esta auditoría. Esto incluye la liberación de stock que provoca la cancelación de una orden por un administrador: solo se registra el cambio de estado de la orden.

**Inmutabilidad y acceso**

- **FR-009**: Las entradas MUST ser inmutables: la aplicación MUST NOT ofrecer ninguna operación para modificarlas ni borrarlas.
- **FR-010**: Solo los usuarios con rol `ADMIN` MUST poder consultar la auditoría; cualquier otro acceso MUST denegarse.
- **FR-011**: Las entradas MUST NOT contener contraseñas, tokens ni datos personales del cliente más allá de los identificadores de los recursos y la identificación del administrador autor.

**Consulta**

- **FR-012**: Los administradores MUST poder listar las entradas ordenadas de la más reciente a la más antigua, paginadas con un tamaño máximo de página.
- **FR-013**: La consulta MUST admitir filtros combinables por tipo de cambio, administrador autor, recurso afectado (tipo e identificador) y rango de fechas (desde, hasta).
- **FR-014**: Un rango de fechas con inicio posterior al fin MUST rechazarse como petición inválida.
- **FR-015**: Un filtro por un recurso o administrador sin entradas MUST devolver una página vacía.

**Datos semilla**

- **FR-016**: Los datos semilla MUST incluir al menos una entrada de cada tipo de cambio, hechas por más de un administrador y repartidas en varios días, coherentes con los precios, movimientos de stock, historiales de órdenes y roles y estados de cuenta que ya contiene la semilla; el catálogo de escenarios semilla MUST documentarlas.

### Key Entities

- **Entrada de auditoría administrativa**: constancia inmutable de un cambio administrativo. Atributos: tipo de cambio, administrador autor (identificador y correo en el momento del cambio), tipo (producto, orden o cuenta) e identificador del recurso afectado, valor anterior, valor nuevo, contexto opcional (motivo, nota, referencia de reembolso) e instante.
- **Tipo de cambio**: conjunto cerrado de cambios auditables (precio de producto, ajuste de stock, estado de orden, rol de cuenta, estado de cuenta).
- **Administrador autor**: la cuenta `ADMIN` autenticada que hizo el cambio; se identifica por su identidad tomada de la sesión, nunca por datos que envíe el cliente.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: El 100 % de los cambios administrativos efectivos de los tipos auditados tiene exactamente una entrada; ningún intento rechazado ni cambio sin efecto tiene entrada.
- **SC-002**: Un administrador responde "quién fijó o cambió este precio (o rol, o estado de cuenta) por última vez y qué valor tenía antes" con una sola consulta, en menos de 30 segundos.
- **SC-003**: Las consultas de auditoría devuelven su página en menos de 1 segundo con al menos 100.000 entradas registradas.
- **SC-004**: Ningún usuario sin rol `ADMIN` puede leer entradas de auditoría, y nadie puede modificarlas ni borrarlas desde la aplicación.
- **SC-005**: Al cargar la semilla local, la auditoría muestra ejemplos de los cinco tipos de cambio listos para visualizarse.

## Assumptions

- **Sin migración retroactiva**: la auditoría empieza a registrar desde que la feature se activa. Las historias existentes de stock y de órdenes siguen siendo la fuente de su pasado; no se copian a la auditoría (salvo los ejemplos de la semilla local).
- **Las historias existentes no cambian**: los movimientos de stock y el historial de estados de órdenes siguen igual; la auditoría es una vista transversal adicional.
- **Retención indefinida**: no hay borrado automático de entradas. Una política de retención, si se necesita, será otra feature.
- **Valores como texto legible**: el valor anterior y el nuevo se guardan en una forma legible por personas (p. ej. el precio con su moneda, el nombre del rol o del estado), suficiente para auditar; no se reconstruye el recurso completo.
- **Identificación del autor congelada**: se guarda el correo del administrador en el momento del cambio, porque la cuenta puede cambiar o bloquearse después.
- **Solo consulta por API**: la feature expone la consulta para el cliente SPA; la interfaz visual queda fuera de este backend.
- **Sin exportación ni alertas**: exportar la auditoría o avisar ante ciertos cambios queda fuera de alcance.
- **Dependencias**: reutiliza la autenticación y los roles existentes (002, 010), los ajustes de stock (005), la gestión administrativa de órdenes (008) y la administración de productos (004).
