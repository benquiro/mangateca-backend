# Feature Specification: Payment Gateway Idempotency

**Feature Branch**: `028-payment-gateway-idempotency`

**Created**: 2026-11-14

**Status**: Draft

**Input**: User description: "028-payment-gateway-idempotency: Pago de órdenes con pasarela simulada asíncrona, idempotencia y webhooks firmados. Alcance: solo simulación local (sin pasarela real), imitando el contrato de Mercado Pago. (1) Cobro asíncrono: charge devuelve PENDING y el resultado final (aprobado/rechazado) llega por webhook. (2) Idempotencia cliente→API: header Idempotency-Key en POST /orders/{id}/payment; misma clave devuelve la misma respuesta sin volver a cobrar; misma clave con otro cuerpo → 422. (3) Idempotencia API→pasarela: cada cobro envía su clave de idempotencia (equivalente a X-Idempotency-Key de Mercado Pago). (4) Webhook firmado: el simulador hace POST a /webhooks/payments con x-signature HMAC-SHA256 sobre el manifiesto id:<data.id>;request-id:<x-request-id>;ts:<ts>; firma inválida → 401. (5) Webhook idempotente: duplicados o desordenados no cambian la orden dos veces. (6) Escenarios por token: tok_declined, tok_timeout (503), tok_pending (nunca se confirma y la orden expira), tok_duplicate_webhook. En tests el webhook se dispara de forma determinista (sin sleep); en local con un pequeño retraso. El puerto PaymentGateway se mantiene para poder añadir un adaptador real (Mercado Pago) en una spec futura, fuera de alcance aquí. Debe actualizar datos semilla con escenarios de pago pendiente y webhook duplicado."

## Contexto

La feature 007 (Checkout & Orders) cobra las órdenes con una pasarela simulada que responde en el acto: aprobado (la orden pasa a pagada) o rechazado. Una pasarela real no funciona así. El cobro queda pendiente, el resultado final llega más tarde por una notificación de la pasarela (webhook), la red puede cortarse a mitad de una petición y el cliente puede reenviar el mismo pago. Hoy, si el cliente reintenta tras un corte, nada garantiza que no se cobre dos veces, y la API no tiene ninguna vía para recibir notificaciones de una pasarela.

Esta feature sustituye la pasarela simulada síncrona por una simulada asíncrona que imita el contrato de una pasarela real (Mercado Pago como referencia). El cobro queda pendiente y el resultado llega por una notificación firmada. La API acepta cada pago una sola vez aunque el cliente lo reenvíe, la pasarela no cobra dos veces la misma petición, y las notificaciones duplicadas, desordenadas o falsificadas no alteran la orden. Todo funciona sin costo, sin cuentas externas y sin depender de internet. El puerto de la pasarela se conserva para que un adaptador real se pueda añadir en una feature futura sin tocar el dominio.

**Actores**:

- **Cliente**: paga una orden propia pendiente y consulta su estado hasta ver el resultado.
- **Pasarela de pago (simulada)**: procesa el cobro y notifica el resultado a la API.
- **Atacante**: envía notificaciones falsificadas o repetidas a la API.
- **Desarrollador**: provoca cada escenario de la pasarela (aprobado, rechazado, caída, pendiente, notificación duplicada) en local y en las pruebas.
- **Consumidor de la API**: el frontend React, que genera la clave de idempotencia de cada intento de pago y muestra el estado "pago en proceso".

## Clarifications

### Session 2026-11-14

- Q: Cuando el cliente paga una orden, ¿qué debe responder la API? → A: Responde enseguida con 202 "pago pendiente"; el frontend consulta la orden hasta ver el resultado (FR-002).
- Q: ¿La cabecera `Idempotency-Key` es obligatoria u opcional al pagar? → A: Obligatoria; sin ella, 400 (FR-010).
- Q: ¿Qué pasa si la aprobación llega cuando la orden ya expiró o fue cancelada? → A: El intento queda aprobado, la orden no se reactiva y se reembolsa el total de forma automática (FR-009).
- Q: ¿Qué ve el administrador de un pago pendiente y de las notificaciones recibidas? → A: En el detalle de la orden ve los intentos con su estado, incluido el pendiente; las recepciones de notificaciones no se exponen por la API, solo en logs y métricas (FR-042).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Pagar una orden y recibir el resultado por notificación (Priority: P1)

El cliente paga una orden propia pendiente. La API registra el intento como pendiente y responde en el acto, sin esperar el resultado. Poco después, la pasarela notifica a la API que el pago fue aprobado o rechazado, y la orden refleja ese resultado. El cliente consulta su orden y ve el pago en proceso hasta que llega la notificación.

**Why this priority**: Es el flujo de cobro de toda la tienda. Sin él no hay pagos con el comportamiento de una pasarela real, y el resto de historias (idempotencia, firma, duplicados) no tienen sobre qué actuar.

**Independent Test**: Pagar una orden pendiente con un medio de pago válido, comprobar que la respuesta indica pago pendiente y la orden sigue pendiente de pago; entregar la notificación de la pasarela y comprobar que la orden queda pagada con un único intento aprobado. Repetir con el medio de pago que se rechaza y comprobar que la orden sigue pendiente con un intento rechazado.

**Acceptance Scenarios**:

1. **Given** una orden propia pendiente de pago dentro del plazo, **When** el cliente la paga con un medio de pago válido, **Then** la API responde que el pago fue aceptado para su procesamiento, la orden sigue pendiente de pago y tiene un intento de pago en estado pendiente.
2. **Given** una orden con un intento de pago pendiente, **When** llega la notificación de la pasarela que confirma la aprobación, **Then** el intento pasa a aprobado y la orden pasa a pagada en la misma operación.
3. **Given** una orden con un intento de pago pendiente, **When** llega la notificación de la pasarela que confirma el rechazo, **Then** el intento pasa a rechazado, la orden sigue pendiente de pago y el cliente puede volver a pagarla mientras no venza el plazo.
4. **Given** una orden con un intento de pago pendiente, **When** el cliente la consulta, **Then** ve el intento como pendiente, sin ningún dato del medio de pago.
5. **Given** una orden con un intento de pago pendiente, **When** el cliente intenta pagarla otra vez con una clave de idempotencia distinta, **Then** la API lo rechaza con conflicto porque ya hay un pago en proceso, y la pasarela no recibe un segundo cobro.

---

### User Story 2 - Reenviar el mismo pago sin cobrar dos veces (Priority: P1)

El cliente paga y la conexión se corta antes de recibir la respuesta. El frontend reenvía exactamente la misma petición con la misma clave de idempotencia. La API devuelve la misma respuesta que dio la primera vez y no inicia un segundo cobro.

**Why this priority**: Un cobro duplicado es el error más grave que puede tener un pago: daña al cliente y a la tienda. La idempotencia es el objetivo central de esta feature.

**Independent Test**: Enviar el mismo pago dos veces con la misma clave y el mismo cuerpo, y comprobar que ambas respuestas son idénticas, que la orden tiene un único intento y que la pasarela recibió un único cobro. Enviar la misma clave con otro cuerpo y comprobar el rechazo.

**Acceptance Scenarios**:

1. **Given** un pago ya aceptado con la clave K, **When** el cliente reenvía la misma petición con la clave K y el mismo cuerpo, **Then** la API devuelve el mismo código y el mismo cuerpo de la primera respuesta, sin registrar otro intento ni volver a cobrar.
2. **Given** un pago ya aceptado con la clave K, **When** el cliente envía la clave K con un cuerpo distinto (otro medio de pago), **Then** la API responde 422 y no cobra.
3. **Given** un pago con la clave K que todavía se está procesando en la API, **When** llega otra petición con la misma clave K, **Then** la API responde con conflicto (la primera sigue en curso) y no cobra dos veces.
4. **Given** un pago sin clave de idempotencia, **When** el cliente lo envía, **Then** la API responde 400 y no cobra.
5. **Given** la clave K usada por un cliente, **When** otro cliente usa la misma clave K para pagar su propia orden, **Then** se trata como una petición nueva e independiente: las claves no se comparten entre clientes.
6. **Given** un pago con la clave K que falló porque la pasarela no respondía, **When** el cliente lo reenvía con la clave K, **Then** la API vuelve a intentar el cobro (un fallo de la pasarela no deja la respuesta fijada), y la pasarela recibe la misma clave de idempotencia que en el primer intento, así que nunca cobra dos veces.

---

### User Story 3 - Rechazar notificaciones falsificadas (Priority: P1)

La vía por la que la pasarela notifica resultados es pública: cualquiera puede enviarle peticiones. La API solo acepta notificaciones firmadas con el secreto compartido con la pasarela, y descarta las que no tienen firma, tienen una firma incorrecta o son demasiado antiguas.

**Why this priority**: Sin esta protección, cualquiera podría marcar como pagada una orden sin pagarla. Es un requisito de seguridad que bloquea la historia 1.

**Independent Test**: Enviar una notificación de aprobación sin firma, con firma incorrecta y con una marca de tiempo antigua, y comprobar en cada caso el rechazo y que la orden no cambia. Enviar la misma notificación bien firmada y comprobar que se procesa.

**Acceptance Scenarios**:

1. **Given** una notificación sin firma, **When** llega a la API, **Then** la API responde 401 y la orden no cambia.
2. **Given** una notificación cuya firma no corresponde al secreto compartido o a su contenido, **When** llega a la API, **Then** la API responde 401 y la orden no cambia.
3. **Given** una notificación correctamente firmada cuya marca de tiempo tiene más de 5 minutos, **When** llega a la API, **Then** la API responde 401 y la orden no cambia (protección contra reenvío de notificaciones capturadas).
4. **Given** una notificación correctamente firmada y reciente, **When** llega a la API, **Then** la API la procesa.
5. **Given** una notificación válida que afirma un resultado (por ejemplo "aprobado"), **When** la API la procesa, **Then** el resultado se toma consultando a la pasarela por ese pago, nunca del contenido de la notificación.

---

### User Story 4 - Ignorar notificaciones duplicadas o desordenadas (Priority: P2)

Las pasarelas reales reenvían notificaciones cuando no reciben confirmación y no garantizan el orden. La API procesa cada notificación de forma que recibir la misma varias veces, o recibirlas en otro orden, deja la orden exactamente igual que recibirla una vez.

**Why this priority**: Sin esto, una notificación repetida podría registrar dos pagos o hacer retroceder una orden ya pagada. Depende de la historia 1 y completa la idempotencia en el sentido pasarela → API.

**Independent Test**: Entregar la misma notificación de aprobación dos veces y comprobar que la orden tiene un único intento aprobado y un único cambio de estado a pagada. Entregar una notificación que la pasarela marca como pendiente después de una aprobada y comprobar que la orden sigue pagada.

**Acceptance Scenarios**:

1. **Given** una orden ya pagada por una notificación de aprobación, **When** la misma notificación llega otra vez, **Then** la API responde éxito, la orden sigue pagada y no se registra un segundo intento ni un segundo cambio de estado.
2. **Given** un intento ya en estado final (aprobado o rechazado), **When** llega cualquier notificación posterior sobre ese pago, **Then** el estado final no cambia.
3. **Given** una notificación sobre un pago que la API no conoce, **When** llega correctamente firmada, **Then** la API responde éxito sin cambiar nada (para que la pasarela no la reenvíe indefinidamente) y lo deja registrado para diagnóstico.
4. **Given** el medio de pago de prueba que provoca notificaciones duplicadas, **When** el cliente paga con él, **Then** la pasarela envía la notificación de aprobación dos veces y la orden termina pagada una sola vez.

---

### User Story 5 - Provocar cada escenario de la pasarela en local y en pruebas (Priority: P2)

El desarrollador elige el comportamiento de la pasarela simulada con el medio de pago: aprobado, rechazado, caída, pendiente para siempre o notificación duplicada. En local la notificación llega con un pequeño retraso, como en una pasarela real. En las pruebas automáticas la entrega es determinista: la prueba decide cuándo se entrega, sin esperas.

**Why this priority**: Sin escenarios reproducibles no se pueden demostrar ni probar las historias anteriores. Es la herramienta de trabajo, no un valor para el cliente final.

**Independent Test**: Pagar con cada medio de pago de prueba y comprobar el comportamiento documentado de cada uno; en las pruebas, comprobar que no se usan esperas por tiempo.

**Acceptance Scenarios**:

1. **Given** el medio de pago `tok_declined`, **When** el cliente paga, **Then** la notificación posterior confirma el rechazo.
2. **Given** el medio de pago `tok_timeout`, **When** el cliente paga, **Then** la API responde 503 (pasarela no disponible), no registra ningún intento y la orden sigue pendiente.
3. **Given** el medio de pago `tok_pending`, **When** el cliente paga, **Then** el intento queda pendiente, la pasarela nunca notifica, y al vencer el plazo de pago la orden expira y su stock vuelve al inventario.
4. **Given** el medio de pago `tok_duplicate_webhook`, **When** el cliente paga, **Then** la pasarela aprueba y envía la notificación dos veces.
5. **Given** cualquier otro medio de pago, **When** el cliente paga, **Then** la notificación posterior confirma la aprobación.
6. **Given** el entorno local, **When** el cliente paga, **Then** la notificación llega por sí sola tras un retraso breve y configurable.

---

### User Story 6 - Ver pagos pendientes y notificaciones duplicadas en los datos semilla (Priority: P3)

Al levantar el entorno local con los datos semilla, el desarrollador y el frontend encuentran órdenes que muestran los estados nuevos: una orden con un pago pendiente y una orden pagada que recibió su notificación dos veces.

**Why this priority**: Es la regla del proyecto desde la feature 011 (la semilla cubre cada estado o flujo nuevo) y permite al frontend construir la vista de "pago en proceso" sin provocar el escenario a mano.

**Independent Test**: Cargar la semilla completa y comprobar que existen las órdenes de cada escenario nuevo con el estado esperado, y que el catálogo de escenarios semilla las documenta.

**Acceptance Scenarios**:

1. **Given** la semilla cargada, **When** un cliente semilla consulta sus órdenes, **Then** encuentra una orden pendiente de pago con un intento pendiente.
2. **Given** la semilla cargada, **When** se consulta la orden del escenario de notificación duplicada, **Then** está pagada con un único intento aprobado, y quedan registradas dos recepciones de su notificación.
3. **Given** el catálogo de escenarios semilla, **When** el desarrollador lo consulta, **Then** describe ambos escenarios y con qué cuenta verlos.

### Edge Cases

- **Aprobación tardía**: la notificación de aprobación de un pago llega cuando la orden ya expiró o fue cancelada. La orden no se reactiva; el intento queda aprobado, y la API pide a la pasarela el reembolso automático del total y lo registra en la orden.
- **Pago y expiración simultáneos**: el cliente paga justo cuando vence el plazo. Se aplica el orden actual de la feature 007: si el plazo venció, la orden expira y el pago se rechaza con conflicto sin llegar a la pasarela.
- **Notificación y expiración simultáneas**: la notificación de aprobación y la expiración de la orden se procesan a la vez. Se serializan sobre la orden: o la orden queda pagada y no expira, o expira primero y la aprobación sigue el caso de aprobación tardía. El stock nunca se libera dos veces.
- **Dos notificaciones simultáneas del mismo pago**: se serializan; solo una produce el cambio de estado.
- **Cancelación por el cliente con un pago pendiente**: el cliente cancela una orden con un intento pendiente. La orden se cancela y, si después llega la aprobación, se aplica el caso de aprobación tardía.
- **Cancelación por un administrador con un pago pendiente**: se trata como una orden pendiente de pago (sin reembolso en ese momento); si después llega la aprobación, se aplica el caso de aprobación tardía.
- **Clave de idempotencia caducada**: la misma clave se reenvía después del periodo de retención. Se trata como una petición nueva; la regla de "un pago en proceso por orden" y el estado de la orden siguen impidiendo un cobro doble.
- **Clave de idempotencia con formato inválido**: vacía o de más de 64 caracteres. La API responde 400 sin cobrar.
- **Notificación con contenido malformado** pero firma válida: la API responde 400 y no cambia nada.
- **Secreto de firma no configurado**: la aplicación no arranca, en lugar de aceptar notificaciones sin verificar.
- **La pasarela no responde al consultar el estado** de un pago notificado: la API responde con error a la notificación para que la pasarela la reenvíe, sin cambiar la orden.
- **Reintentos de entrega**: si la API no confirma una notificación, la pasarela simulada la reenvía hasta 3 veces con espera creciente, como una pasarela real.

## Requirements *(mandatory)*

### Functional Requirements

**Cobro asíncrono**

- **FR-001**: Pagar una orden MUST registrar un intento de pago en estado pendiente y responder sin esperar el resultado final; la orden MUST seguir pendiente de pago hasta que llegue el resultado.
- **FR-002**: La respuesta a un pago aceptado para su procesamiento MUST ser 202, MUST indicar que el pago está pendiente e incluir el detalle de la orden con el intento pendiente; la API MUST NOT esperar la notificación de la pasarela antes de responder. El cliente conoce el resultado consultando la orden.
- **FR-003**: Los estados de un intento de pago MUST ser pendiente, aprobado y rechazado. Pendiente MUST poder pasar solo a aprobado o rechazado; aprobado y rechazado MUST ser finales.
- **FR-004**: Un intento aprobado MUST pasar la orden a pagada en la misma operación; una orden MUST NOT tener nunca dos intentos aprobados.
- **FR-005**: Mientras una orden tenga un intento pendiente, un nuevo pago con otra clave de idempotencia MUST rechazarse con conflicto sin llegar a la pasarela.
- **FR-006**: Se MUST mantener el orden de comprobación de la feature 007 antes de cobrar: cuerpo y cabeceras → orden propia → plazo vencido (la orden expira) → estado distinto de pendiente de pago.
- **FR-007**: Si la pasarela no responde o falla al iniciar el cobro, la API MUST responder 503, MUST NOT registrar ningún intento y la orden MUST seguir pendiente.
- **FR-008**: Una orden con un intento pendiente MUST expirar al vencer su plazo de pago como cualquier orden pendiente, liberando su stock una sola vez.
- **FR-009**: Una aprobación que llegue cuando la orden ya no está pendiente de pago (expirada o cancelada) MUST registrar el intento como aprobado sin cambiar el estado de la orden, y MUST solicitar a la pasarela el reembolso del total y registrarlo en la orden.

**Idempotencia cliente → API**

- **FR-010**: Pagar una orden MUST exigir una clave de idempotencia enviada por el cliente en la cabecera `Idempotency-Key`, de 1 a 64 caracteres; sin ella o con un formato inválido, la API MUST responder 400 sin cobrar.
- **FR-011**: La clave MUST tener alcance por cliente: la misma clave de dos clientes distintos MUST tratarse como dos peticiones independientes.
- **FR-012**: Una petición con una clave ya usada por el mismo cliente y el mismo contenido (misma orden y mismo medio de pago) MUST devolver el mismo código y el mismo cuerpo de la primera respuesta, sin registrar otro intento ni cobrar.
- **FR-013**: Una petición con una clave ya usada por el mismo cliente y un contenido distinto MUST responder 422 sin cobrar.
- **FR-014**: Una petición con una clave cuya primera petición sigue en curso MUST responder con conflicto sin cobrar.
- **FR-015**: Solo las respuestas definitivas MUST quedar fijadas a la clave (pago aceptado como pendiente, orden no encontrada, conflicto de estado de la orden). Un fallo de la pasarela (503), un error de validación o el conflicto por un pago en curso (FR-005, transitorio) MUST NOT fijarse: el cliente MUST poder reintentar con la misma clave.
- **FR-016**: Las claves y sus respuestas MUST conservarse al menos 24 horas; después MAY eliminarse.
- **FR-017**: Ni la clave ni la respuesta guardada MUST contener el medio de pago en claro; para comparar el contenido MUST usarse una huella que no permita recuperarlo.

**Idempotencia API → pasarela**

- **FR-018**: Cada cobro MUST enviar a la pasarela una clave de idempotencia propia, estable para la misma petición del cliente: reintentar con la misma clave del cliente MUST reenviar a la pasarela la misma clave de cobro.
- **FR-019**: La pasarela (simulada) MUST devolver el mismo pago, sin cobrar otra vez, cuando recibe una clave de cobro ya usada.

**Notificaciones de la pasarela**

- **FR-020**: La API MUST exponer una vía para recibir notificaciones de la pasarela sobre pagos (`POST /api/v1/webhooks/payments`), sin sesión de usuario.
- **FR-021**: Cada notificación MUST verificarse antes de procesarse con la firma de la cabecera `x-signature` (formato `ts=<marca de tiempo>,v1=<firma>`): HMAC-SHA256 con el secreto compartido sobre el manifiesto `id:<data.id>;request-id:<x-request-id>;ts:<ts>;`, comparado en tiempo constante.
- **FR-022**: Una notificación sin firma, con firma incorrecta o con una marca de tiempo de más de 5 minutos de antigüedad MUST responder 401 sin cambiar nada.
- **FR-023**: La notificación MUST identificar el pago por su identificador en la pasarela y MUST NOT usarse como fuente del resultado: la API MUST consultar a la pasarela el estado de ese pago y actuar según la respuesta.
- **FR-024**: Procesar la misma notificación varias veces, o notificaciones del mismo pago en cualquier orden, MUST dejar la orden igual que procesarla una vez; un intento en estado final MUST NOT cambiar.
- **FR-025**: Una notificación válida sobre un pago desconocido MUST responder éxito sin cambiar nada.
- **FR-026**: Una notificación con contenido malformado y firma válida MUST responder 400 sin cambiar nada.
- **FR-027**: Si la pasarela no responde al consultar el estado del pago, la API MUST responder con error a la notificación sin cambiar nada, para que la pasarela la reenvíe.
- **FR-028**: Cada notificación con firma válida que la API procesa MUST registrarse con su identificador de petición, el pago al que se refiere, el instante y el resultado del procesamiento (aplicada, duplicada, desconocida), para diagnóstico y para detectar duplicados. Las que responden 400 (FR-026) o 503 (FR-027) no se registran como recepción; quedan solo en logs.
- **FR-029**: El secreto de firma MUST inyectarse por variable de entorno y MUST NOT versionarse; sin él, la aplicación MUST NOT arrancar.
- **FR-030**: Abrir una vía sin sesión de usuario contradice la regla de acceso anónimo de la Constitución (principio V). Esta feature MUST acompañarse de la enmienda que admita esta vía, autenticada solo con la firma de la pasarela, antes de integrarse.

**Pasarela simulada**

- **FR-031**: La pasarela simulada MUST comportarse según el medio de pago: `tok_declined` → rechazo notificado; `tok_timeout` → no responde al cobro (la API responde 503); `tok_pending` → pago pendiente que nunca se notifica; `tok_duplicate_webhook` → aprobación notificada dos veces; cualquier otro → aprobación notificada.
- **FR-032**: La pasarela simulada MUST entregar sus notificaciones a la API por la misma vía y con la misma firma que usaría una pasarela externa, sin atajos internos.
- **FR-033**: En el entorno local, la pasarela simulada MUST entregar cada notificación tras un retraso configurable (por defecto unos pocos segundos).
- **FR-034**: En las pruebas automáticas, la entrega de notificaciones MUST ser determinista: la prueba MUST poder decidir cuándo se entrega cada notificación, sin esperas por tiempo.
- **FR-035**: Si la API no confirma una notificación, la pasarela simulada MUST reenviarla hasta 3 veces con espera creciente.
- **FR-036**: El reembolso que hace un administrador al cancelar una orden pagada (feature 008) MUST seguir funcionando igual.
- **FR-037**: El puerto de la pasarela MUST seguir siendo la única dependencia del dominio hacia la pasarela, de modo que un adaptador real se pueda añadir sin cambiar el dominio.

**Observabilidad, documentación y semilla**

- **FR-038**: Las métricas de pagos MUST distinguir los intentos pendientes, aprobados y rechazados, y MUST contar las notificaciones por resultado (aplicada, duplicada, desconocida, firma inválida), sin PII ni datos del medio de pago.
- **FR-039**: El medio de pago, el secreto de firma y la firma de cada notificación MUST NOT registrarse en los logs.
- **FR-040**: La documentación de la API MUST describir la cabecera de idempotencia, la nueva respuesta del pago, los códigos 400/409/422/503, la vía de notificaciones con su formato de firma, y los medios de pago de prueba.
- **FR-041**: Los datos semilla MUST incluir al menos una orden con un pago pendiente y una orden pagada cuya notificación se recibió dos veces, y el catálogo de escenarios semilla MUST describirlas; la verificación que carga la semilla completa MUST pasar.
- **FR-042**: El detalle administrativo de una orden (feature 008) MUST mostrar los intentos de pago con su estado, incluido el pendiente, y el reembolso automático de una aprobación tardía. Las recepciones de notificaciones MUST NOT exponerse por la API; solo quedan en logs (sin firma ni secreto) y métricas.

### Key Entities

- **Intento de pago** (existente, ampliado): un cobro de una orden. Ahora tiene estado pendiente, aprobado o rechazado, el identificador del pago en la pasarela y la clave de cobro enviada a la pasarela. Sigue sin guardar el medio de pago.
- **Registro de idempotencia**: la primera respuesta definitiva a una petición de pago de un cliente. Clave del cliente, cliente, huella del contenido, código y cuerpo de la respuesta, instante de creación y estado (en curso o completado).
- **Recepción de notificación**: cada notificación de la pasarela recibida con firma válida. Identificador de petición, pago en la pasarela, instante de recepción y resultado del procesamiento.
- **Reembolso** (existente): ahora también se crea de forma automática ante una aprobación tardía.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: En 100 reenvíos de la misma petición de pago con la misma clave, la orden tiene exactamente un intento y la pasarela registra exactamente un cobro.
- **SC-002**: El 100 % de las notificaciones sin firma, con firma incorrecta o caducadas se rechazan, y ninguna cambia una orden.
- **SC-003**: Entregar la misma notificación hasta 5 veces deja la orden con un único intento aprobado y un único cambio de estado a pagada.
- **SC-004**: El cliente recibe la respuesta a su pago en menos de 1 segundo, sin esperar el resultado de la pasarela.
- **SC-005**: En el entorno local, una orden pagada con un medio de pago válido pasa a pagada en menos de 10 segundos sin intervención manual.
- **SC-006**: Cada uno de los 5 comportamientos de la pasarela simulada (aprobado, rechazado, caída, pendiente, duplicado) se reproduce de forma determinista en las pruebas, sin esperas por tiempo.
- **SC-007**: Ninguna orden queda con dos pagos aprobados efectivos: toda aprobación tardía termina con su reembolso registrado.
- **SC-008**: El proyecto sigue sin ningún costo externo: ninguna prueba ni el entorno local requieren una cuenta, una credencial de un tercero ni acceso a internet.

## Assumptions

- La pasarela real queda fuera de alcance; Mercado Pago es solo la referencia del contrato imitado (cabecera de idempotencia, formato de firma, notificación que solo identifica el pago y obliga a consultar su estado). Un adaptador real se puede añadir en una feature futura.
- La ruta de pago existente es `POST /api/v1/orders/{orderId}/payments` (feature 007); la descripción de entrada la nombra `/orders/{id}/payment`, y se mantiene la ruta existente.
- Cambia el contrato del pago: hoy responde 200 con la orden pagada o 409 si se rechaza; ahora responde que el pago está pendiente, y el rechazo llega por notificación. Además, la cabecera `Idempotency-Key` pasa a ser obligatoria. El frontend debe generar una clave por intento de pago y consultar la orden hasta ver el resultado. Se asume que el frontend se adapta en paralelo.
- La retención de 24 horas de las claves de idempotencia y la tolerancia de 5 minutos en la marca de tiempo de la firma siguen la práctica habitual de pasarelas reales.
- El reembolso sigue siendo síncrono y siempre aprobado en la pasarela simulada, como en la feature 008; hacerlo asíncrono queda fuera de alcance.
- La vía de notificaciones es la primera entrada a la API autenticada con algo distinto del token de usuario y del recolector de métricas; requiere una enmienda MAJOR de la Constitución (principio V), como la que hizo la feature 012.
- Fuera de alcance: pagos parciales, cuotas, otros medios de pago, contracargos, conciliación con la pasarela y notificaciones de tipos distintos al pago.
