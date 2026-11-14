# Feature Specification: Order Shipping Tracking

**Feature Branch**: `029-order-shipping-tracking`

**Created**: 2026-11-14

**Status**: Draft

**Input**: User description: "029-order-shipping-tracking │ 7 (Carrier, guía, costo envío, email) │ order"

## Contexto

Desde la feature 007 la tienda no cobra el envío: el total de una orden es la suma de sus productos. Desde la 008 un administrador marca una orden pagada como enviada (`PAID → SHIPPED`) con una nota libre opcional, y luego como entregada. La orden no registra con qué transportista salió ni su número de guía, y el cliente no recibe ningún aviso: para saber dónde está su pedido tiene que entrar a la tienda y, aun así, solo ve el estado "enviada".

Esta feature hace dos cosas. Primero, cobra el envío: el cliente ve el costo de envío antes de confirmar la compra, la orden lo guarda por separado y lo suma al total, y ese total es el que se cobra y, si corresponde, se reembolsa. Segundo, convierte el despacho en un hecho con datos propios: al despachar, el administrador registra el transportista y el número de guía. El cliente ve esos datos en el detalle de su orden, con un enlace para seguir el paquete en el sitio del transportista, y recibe un correo en el momento en que su orden sale. El módulo principal es `order`; el carrito muestra el costo de envío y el correo sale por el canal existente (feature 012).

**Actores**:

- **Cliente**: ve el costo de envío antes de comprar, lo paga con la orden, consulta el envío de sus órdenes y recibe el aviso por correo.
- **Administrador**: despacha órdenes pagadas registrando transportista y guía, y los corrige si se equivocó.
- **Consumidor de la API**: el frontend React, que muestra el costo de envío, los datos del despacho y el enlace de seguimiento.

## Clarifications

### Session 2026-11-14

- Q: ¿Cómo se calcula el costo de envío que paga el cliente? → A: Tarifa plana por orden; gratis (0) cuando el subtotal de productos alcanza el umbral de envío gratis (FR-001).
- Q: ¿Cómo cambia la tienda la tarifa de envío y el umbral de envío gratis? → A: Solo por configuración del despliegue; un cambio exige reiniciar la aplicación y no hay operación de API para editarlos (FR-001).
- Q: ¿Cómo debe cambiar la operación de despacho para el frontend, que hoy marca una orden como enviada con solo una nota opcional? → A: Transportista y guía pasan a ser obligatorios en la operación de cambio de estado actual; el contrato registra el cambio incompatible como reconocido (FR-009, FR-029).
- Q: ¿Quién ve el historial de correcciones de un despacho? → A: Solo el administrador, en el detalle de administración de la orden; el cliente ve únicamente los datos vigentes (FR-023).
- Q: ¿Con qué versión se publica el contrato, si la feature 026 (FR-007) ata la parte MAYOR a la ruta `/api/v1`? → A: Los cambios incompatibles de la 029 se suman al reconocimiento pendiente de la versión 1.1.0 (`docs/api/acknowledgements/1.1.0.md`), que se publica junto con los de la 028 (FR-029). Solo se reconocen ahí los que detecta la comparación del contrato público; los demás se documentan en OpenAPI, la guía y el registro de cambios (research R12).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Pagar el envío con la orden (Priority: P1)

El cliente revisa su carrito y ve, además del total de productos, el costo de envío y el total a pagar. Al confirmar la compra, la orden guarda el costo de envío por separado y su total incluye ese costo. El pago cobra ese total.

**Why this priority**: El envío deja de ser gratis y el monto cobrado cambia. Si el total, el cobro o el reembolso no cuadran, la tienda cobra mal, que es el error más grave de esta feature.

**Independent Test**: Crear una orden desde un carrito y comprobar que guarda el subtotal de productos, el costo de envío que corresponde (tarifa, o 0 si alcanza el umbral) y un total igual a la suma de ambos. Pagarla y comprobar que la pasarela recibe ese total. Cancelarla como administrador estando pagada y comprobar que el reembolso es el total, envío incluido.

**Acceptance Scenarios**:

1. **Given** un carrito con productos disponibles, **When** el cliente lo consulta, **Then** ve el total de productos, el costo de envío que corresponde, el total a pagar (productos + envío) y cuánto le falta para el envío gratis.
2. **Given** un carrito vacío o sin productos disponibles, **When** el cliente lo consulta, **Then** el costo de envío y el total a pagar son 0.
3. **Given** un carrito válido, **When** el cliente confirma la compra, **Then** la orden guarda el subtotal de productos, el costo de envío calculado en ese momento y un total igual a su suma.
4. **Given** un carrito cuyo total de productos alcanza o supera el umbral de envío gratis, **When** el cliente lo consulta o confirma la compra, **Then** el costo de envío es 0 y la orden guarda 0.
5. **Given** una orden con costo de envío, **When** el cliente la paga, **Then** el monto que se cobra es el total de la orden, envío incluido.
6. **Given** una orden pagada con costo de envío, **When** un administrador la cancela con reembolso, o llega un pago aprobado tarde sobre una orden cancelada o expirada, **Then** se reembolsa el total, envío incluido.
7. **Given** una orden creada con un costo de envío, **When** la tienda cambia después la tarifa o el umbral, **Then** la orden conserva el costo con el que se creó.
8. **Given** una orden creada antes de esta feature, **When** alguien la consulta, **Then** su costo de envío es 0 y su total no cambia.

---

### User Story 2 - Despachar una orden con transportista y guía (Priority: P1)

El administrador prepara un pedido pagado y lo entrega al transportista. Al marcar la orden como enviada, registra el transportista y el número de guía que le dio el transportista. La orden queda enviada con esos datos y con la fecha de despacho.

**Why this priority**: Es el dato de origen del seguimiento. Sin transportista y guía no hay nada que mostrar al cliente ni que enviarle por correo.

**Independent Test**: Marcar como enviada una orden pagada con transportista y guía válidos; comprobar que la orden queda enviada y que su detalle de administración muestra ambos datos y la fecha de despacho. Repetir sin guía y comprobar el rechazo sin cambios.

**Acceptance Scenarios**:

1. **Given** una orden pagada, **When** el administrador la marca como enviada con un transportista admitido y un número de guía válido, **Then** la orden pasa a enviada y guarda el transportista, la guía y el momento del despacho.
2. **Given** una orden pagada, **When** el administrador la marca como enviada sin transportista o sin guía, **Then** la API rechaza la petición por datos inválidos y la orden sigue pagada, sin cambios.
3. **Given** una orden pagada, **When** el administrador la marca como enviada con un transportista que no está en la lista admitida, **Then** la API rechaza la petición por datos inválidos y la orden sigue pagada.
4. **Given** una orden en cualquier estado distinto de pagada, **When** el administrador intenta marcarla como enviada, **Then** la API responde con conflicto de estado y no se guarda ningún dato de despacho.
5. **Given** una orden enviada, **When** el administrador la marca como entregada, **Then** la orden pasa a entregada y conserva intactos los datos del despacho.

---

### User Story 3 - El cliente sigue su envío (Priority: P1)

El cliente abre el detalle de una orden suya enviada o entregada y ve con qué transportista salió, el número de guía, la fecha de despacho y un enlace directo a la página de seguimiento del transportista.

**Why this priority**: Es el valor visible para el cliente y la razón por la que se registran los datos. Responde a "¿dónde está mi pedido?" sin contactar a la tienda.

**Independent Test**: Con una orden enviada con datos de despacho, consultar su detalle como su dueño y comprobar transportista, guía, fecha y enlace. Consultarla como otro cliente y comprobar que no la ve.

**Acceptance Scenarios**:

1. **Given** una orden propia enviada con datos de despacho, **When** el cliente consulta su detalle, **Then** ve el nombre del transportista, el número de guía, la fecha de despacho y el enlace de seguimiento con la guía incluida.
2. **Given** una orden propia pagada o pendiente, **When** el cliente consulta su detalle, **Then** ve el costo de envío y el total, pero no datos de despacho.
3. **Given** una orden enviada antes de esta feature (sin datos de despacho), **When** el cliente o el administrador la consultan, **Then** la orden aparece enviada o entregada sin datos de despacho y sin error.
4. **Given** una orden de otro cliente, **When** un cliente intenta consultarla, **Then** la API responde como si no existiera y no revela ningún dato.

---

### User Story 4 - Aviso por correo al despachar (Priority: P2)

Cuando el administrador marca la orden como enviada, el cliente recibe un correo con el identificador de la orden, el transportista, la guía y el enlace de seguimiento. Si el correo falla, el despacho no se ve afectado.

**Why this priority**: Acerca la información al cliente sin que tenga que entrar a la tienda. Los datos ya se pueden consultar en la orden (US3), así que no bloquea el valor principal.

**Independent Test**: Despachar una orden y comprobar que sale exactamente un correo a la dirección de la orden con transportista, guía y enlace. Forzar un fallo del servidor de correo y comprobar que la orden queda enviada igualmente.

**Acceptance Scenarios**:

1. **Given** una orden pagada, **When** el administrador la despacha con éxito, **Then** se envía un único correo a la dirección de correo de la orden con el identificador de la orden, el transportista, la guía y el enlace de seguimiento.
2. **Given** un despacho rechazado (datos inválidos o conflicto de estado), **When** la API responde con error, **Then** no se envía ningún correo.
3. **Given** el servidor de correo no disponible, **When** el administrador despacha una orden, **Then** la orden queda enviada con sus datos, la respuesta es exitosa y el fallo solo queda registrado en logs y métricas.
4. **Given** una orden enviada, **When** el administrador la marca como entregada, **Then** no se envía correo.

---

### User Story 5 - Corregir los datos del despacho (Priority: P3)

El administrador se equivocó al escribir la guía o eligió otro transportista. Mientras la orden siga enviada, corrige esos datos; el cliente ve los datos corregidos y recibe un nuevo correo con ellos.

**Why this priority**: Un error al escribir la guía deja al cliente sin seguimiento, pero es una excepción frente al flujo normal.

**Independent Test**: Corregir la guía de una orden enviada y comprobar que el detalle muestra la guía nueva, que el cambio queda registrado con su autor y que sale un correo con la guía nueva. Intentarlo sobre una orden entregada y comprobar el conflicto.

**Acceptance Scenarios**:

1. **Given** una orden enviada, **When** el administrador corrige el transportista o la guía con datos válidos, **Then** la orden guarda los datos nuevos, conserva la fecha de despacho original y la corrección queda registrada con el administrador, el momento y los valores anteriores y nuevos.
2. **Given** una corrección guardada, **When** termina la operación, **Then** se envía un correo al cliente con los datos corregidos.
3. **Given** una orden enviada, **When** el administrador envía una corrección con los mismos valores actuales, **Then** se acepta sin registrar un cambio ni enviar correo.
4. **Given** una orden entregada, cancelada, pagada o pendiente, **When** el administrador intenta corregir sus datos de despacho, **Then** la API responde con conflicto de estado sin cambios.

---

### Edge Cases

- **Tarifa o umbral cambian entre carrito y compra**: la orden usa la tarifa y el umbral vigentes al confirmar la compra; el carrito es informativo y no reserva el costo. Si el total a pagar vigente difiere del total que el cliente confirmó, la compra se rechaza con conflicto `order-total-changed`, sin crear la orden, y el cliente vuelve a consultar el carrito.
- **Subtotal exactamente igual al umbral**: el envío es gratis (el umbral es inclusivo).
- **Carrito con líneas no disponibles**: el costo de envío y el umbral se evalúan solo sobre las líneas disponibles; una línea no disponible no cuenta para alcanzar el envío gratis.
- **Tarifa 0**: es válida (envío siempre gratis); la orden guarda 0 y su total es la suma de productos.
- **Guía con espacios**: se guarda sin espacios al inicio ni al final; una guía vacía tras recortar se rechaza.
- **Guía con caracteres no admitidos**: solo letras, dígitos y guiones, entre 4 y 40 caracteres; otro valor se rechaza sin cambios (evita inyectar contenido en el enlace o en el correo).
- **Despachos concurrentes**: dos administradores despachan la misma orden a la vez; solo uno tiene éxito, el otro recibe conflicto de estado, y sale un único correo.
- **Órdenes enviadas o entregadas antes de esta feature**: no tienen datos de despacho; se muestran sin ellos, y las entregadas no se pueden completar.
- **Nota de despacho**: la nota libre opcional existente (1–500 caracteres) se mantiene junto a los datos de despacho.
- **Reporte de ventas**: el monto vendido sigue contando solo productos; el envío no infla las ventas ni el ticket promedio.

## Requirements *(mandatory)*

### Functional Requirements

**Costo de envío**

- **FR-001**: La tienda MUST tener una tarifa de envío plana por orden y un umbral de envío gratis, ambos en pesos chilenos sin decimales y fijados solo por configuración del despliegue (sin operación de API para editarlos; un cambio se aplica al reiniciar la aplicación): la tarifa entre 0 y 100.000 inclusive y el umbral mayor que 0. El costo de envío de una compra MUST ser 0 cuando el subtotal de productos es mayor o igual que el umbral, y la tarifa en otro caso.
- **FR-002**: El carrito MUST mostrar el total de productos disponibles, el costo de envío que resulta de FR-001 sobre ese total, el total a pagar y cuánto falta para alcanzar el umbral de envío gratis (0 si ya se alcanzó). Sin líneas disponibles, el costo de envío y el total a pagar MUST ser 0.
- **FR-003**: Al crear una orden, MUST guardarse el subtotal de productos, el costo de envío calculado con la tarifa y el umbral vigentes en ese momento y un total igual a su suma. El costo guardado MUST NOT cambiar después, aunque cambien la tarifa o el umbral.
- **FR-004**: El monto cobrado al pagar una orden MUST ser su total, envío incluido.
- **FR-005**: Todo reembolso de una orden (cancelación de un administrador desde pagada y pago aprobado tarde sobre una orden cancelada o expirada) MUST ser por el total, envío incluido.
- **FR-006**: Las órdenes creadas antes de esta feature MUST quedar con costo de envío 0, subtotal de productos igual a su total actual y total sin cambios.
- **FR-007**: El detalle de la orden, para el cliente dueño y para el administrador, y los listados de órdenes MUST mostrar el subtotal de productos, el costo de envío y el total.
- **FR-008**: El reporte de ventas MUST seguir sumando solo productos: su monto y su ticket promedio MUST NOT incluir el costo de envío.

**Despacho**

- **FR-009**: Marcar una orden pagada como enviada, en la operación de cambio de estado existente, MUST exigir transportista y número de guía; la nota libre MUST seguir siendo opcional. Una petición de paso a enviada sin ellos MUST rechazarse como cuerpo inválido. MUST NOT existir otra vía para pasar una orden a enviada.
- **FR-010**: El transportista MUST pertenecer a la lista cerrada de transportistas admitidos: Chilexpress, Starken, Correos de Chile y Blue Express. Cada uno MUST tener un nombre visible y una plantilla de enlace de seguimiento que incluye la guía.
- **FR-011**: El número de guía MUST recortarse y tener entre 4 y 40 caracteres formados solo por letras, dígitos y guiones.
- **FR-012**: El despacho MUST guardar transportista, guía y momento del despacho en la misma operación que cambia la orden a enviada; si un dato es inválido o el estado no lo permite, la orden MUST quedar sin cambios.
- **FR-013**: El orden de comprobación del despacho MUST ser el existente: cuerpo inválido (400) → orden inexistente (404) → transición no permitida (409 `order-status-conflict`) → efecto.
- **FR-014**: Marcar como entregada MUST conservar los datos de despacho y MUST NOT exigir datos nuevos.

**Seguimiento**

- **FR-015**: El detalle de una orden enviada o entregada con datos de despacho MUST mostrar, al cliente dueño y al administrador, el transportista (código y nombre visible), la guía, el momento del despacho y el enlace de seguimiento.
- **FR-016**: Las órdenes sin datos de despacho (no despachadas o despachadas antes de esta feature) MUST mostrarse sin ellos y sin error.
- **FR-017**: Un cliente MUST NOT ver ningún dato de una orden ajena; la respuesta MUST ser la misma que para una orden inexistente.

**Correo**

- **FR-018**: Un despacho exitoso MUST enviar exactamente un correo de "orden enviada" a la dirección de correo registrada en la orden, con el identificador de la orden, el transportista, la guía y el enlace de seguimiento.
- **FR-019**: El correo MUST enviarse solo después de que el despacho quede confirmado; un despacho rechazado o revertido MUST NOT enviar correo.
- **FR-020**: Un fallo al enviar el correo MUST NOT afectar al despacho ni a la respuesta; MUST registrarse en logs y métricas por tipo de correo, sin destinatario, asunto ni cuerpo, igual que los correos existentes.
- **FR-021**: Marcar como entregada MUST NOT enviar correo.

**Corrección**

- **FR-022**: Un administrador MUST poder corregir el transportista y la guía de una orden enviada, con las mismas reglas de validación del despacho; la fecha de despacho y el costo de envío MUST conservarse. Una orden enviada antes de esta feature (sin datos de despacho) MAY completarse por esta vía: la corrección registra valores anteriores vacíos y la fecha de despacho es la de su cambio a enviada en el historial.
- **FR-023**: Cada corrección efectiva MUST quedar registrada de forma inmutable con el administrador, el momento y los valores anteriores y nuevos. El detalle de administración de la orden MUST mostrar estas correcciones de la más antigua a la más reciente; el detalle del cliente MUST mostrar solo los datos vigentes.
- **FR-024**: Una corrección efectiva MUST enviar un nuevo correo de "orden enviada" con los datos corregidos.
- **FR-025**: Corregir una orden en un estado distinto de enviada MUST responder con conflicto de estado sin cambios. Una corrección idéntica a los valores actuales MUST aceptarse sin registro ni correo.

**Seguridad, auditoría, datos y contrato**

- **FR-026**: El despacho y la corrección MUST ser exclusivos del rol `ADMIN`; la consulta del cliente MUST limitarse a sus propias órdenes.
- **FR-027**: El despacho y cada corrección MUST quedar en la auditoría de administración existente con autor, orden, transportista y guía.
- **FR-028**: Los datos semilla MUST incluir al menos: órdenes con costo de envío en cada estado, una orden con envío gratis por alcanzar el umbral, una orden enviada con datos de despacho por cada transportista admitido, una orden entregada con datos de despacho, una orden enviada con una corrección registrada, una orden cancelada con reembolso que incluye el envío, y órdenes antiguas con costo de envío 0 y sin datos de despacho. `docs/seed-data.md` MUST documentarlas.
- **FR-029**: El contrato público de la API MUST documentar los nuevos campos del carrito, de la orden y del despacho, la operación de corrección y sus errores; el contrato MUST publicarse en la versión 1.1.0 pendiente (junto con la feature 028). Los cambios incompatibles que detecte la comparación del contrato público MUST reconocerse en `docs/api/acknowledgements/1.1.0.md`. Los cambios que esa comparación no detecta MUST documentarse en la descripción de los campos y operaciones afectados, en la guía de la API (`src/main/resources/openapi/guide.md`) y en el registro de cambios: transportista y guía obligatorios al pasar a enviada (operación de administración, fuera del contrato público de la feature 026) y el cambio de significado del total del carrito y de la orden (ahora incluye el envío).

### Key Entities

- **Política de envío**: tarifa plana y umbral de envío gratis de la tienda, en CLP, que se aplican a las órdenes nuevas.
- **Orden** (existente): gana el subtotal de productos y el costo de envío; su total pasa a ser la suma de ambos. Su estado, historial y reglas de transición no cambian.
- **Despacho (Shipment)**: datos del despacho de una orden: transportista, número de guía, momento del despacho. Uno como máximo por orden; existe solo en órdenes enviadas o entregadas despachadas desde esta feature.
- **Transportista (Carrier)**: valor de una lista cerrada con código, nombre visible y plantilla de enlace de seguimiento.
- **Corrección de despacho**: registro inmutable de un cambio en el transportista o la guía: administrador, momento, valores anteriores y nuevos.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: En el 100 % de las órdenes nuevas, el total es exactamente la suma del subtotal de productos y el costo de envío, y ese mismo total es el que se cobra.
- **SC-002**: El 100 % de los reembolsos de órdenes con envío devuelven el total, envío incluido.
- **SC-003**: El cliente conoce el costo de envío y el total a pagar antes de confirmar la compra, sin pasos adicionales.
- **SC-004**: El 100 % de las órdenes despachadas desde esta feature tienen transportista y guía; ninguna llega a enviada sin ellos.
- **SC-005**: El cliente llega desde el detalle de su orden a la página de seguimiento del transportista en un solo paso.
- **SC-006**: Cada despacho exitoso genera exactamente un correo de orden enviada; los rechazados generan cero. Con el servidor de correo caído, el 100 % de los despachos válidos se completan.
- **SC-007**: Todas las órdenes existentes se siguen consultando sin error y con el mismo total que antes.
- **SC-008**: La semilla completa carga y muestra al menos un ejemplo de cada escenario de FR-028.

## Assumptions

- La tarifa plana es igual para todo Chile y, como el umbral, se fija por configuración (valores por defecto sugeridos: tarifa CLP 3.990 y umbral CLP 50.000). Las tarifas por región o por peso y la edición de la tarifa o el umbral desde la API quedan fuera de alcance. Una configuración inválida (tarifa fuera de rango o umbral no positivo) impide arrancar la aplicación.
- La tienda despacha solo dentro de Chile; la lista de transportistas (FR-010) cubre los habituales del país y se puede ampliar en una feature futura.
- No hay integración con las APIs de los transportistas: el seguimiento es un enlace a su sitio público y el estado "entregada" lo sigue marcando el administrador a mano.
- Hay un único despacho por orden; envíos parciales o en varios bultos con guías distintas quedan fuera de alcance.
- Lo que la tienda le paga al transportista no se registra; solo se registra lo que se cobra al cliente.
- El correo se envía en español, con el mismo canal, remitente y garantías del correo existente (feature 012), a la dirección de correo guardada en la orden.
- No se envía correo al marcar como entregada ni al cancelar; esos avisos quedan fuera de alcance.
- No hay impuestos, descuentos ni cupones (feature 007); la moneda sigue siendo CLP sin decimales.
- Esta feature reemplaza la suposición de la feature 007 de que no se cobran costos de envío.
