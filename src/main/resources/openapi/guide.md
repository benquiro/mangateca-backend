API REST de Mangateca: catálogo de manga, cómics y libros, cuenta de cliente, carrito, órdenes con pago simulado, reseñas y lista de deseos. Todas las rutas cuelgan de `/api/v1`, hablan JSON (`application/json`) y devuelven los errores como Problem Details (`application/problem+json`).

Este documento describe solo lo que usa un cliente: las operaciones anónimas y las de un cliente autenticado. Cada operación indica su descripción, su rol, ejemplos de petición y de respuesta, y los errores que puede devolver. Más abajo hay cinco recorridos completos, paso a paso, con las mismas peticiones y respuestas de los ejemplos.

## Autenticación

1. **Registro**: `POST /api/v1/auth/register` crea una cuenta con el rol `CUSTOMER`. No inicia sesión.
2. **Inicio de sesión**: `POST /api/v1/auth/login` con `email` y `password` devuelve un token de acceso (`access_token`, `token_type: "Bearer"`, `expires_in` en segundos).
3. **Uso del token**: envíelo en cada petición que lo requiera con la cabecera `Authorization: Bearer <token-de-acceso>`.
4. **Duración**: el token de acceso dura **15 minutos** (`expires_in: 900`). Un token vencido, ausente o inválido responde `401`.
5. **Renovación**: el inicio de sesión también entrega un token de renovación, **solo** en la cookie `refresh_token` (`HttpOnly`, `Secure`, `SameSite=Strict`, válida 7 días y limitada a `/api/v1/auth`). `POST /api/v1/auth/refresh` la lee, devuelve un token de acceso nuevo y rota la cookie. Reutilizar una cookie ya rotada revoca toda la sesión.
6. **Cierre de sesión**: `POST /api/v1/auth/logout` revoca la sesión y borra la cookie. Es idempotente: responde `204` aunque no haya sesión.

Los marcadores `<token-de-acceso>` y `<token-de-renovación>` de los ejemplos nunca son tokens válidos: use los que devuelve el inicio de sesión.

## Roles

Hay dos roles: `CUSTOMER` (cliente) y `ADMIN` (administración). Cada operación declara en su requisito de seguridad (`bearerAuth`) el rol o los roles que la usan; las operaciones sin requisito de seguridad son anónimas y no necesitan token. Una cuenta sin el rol de la operación recibe `403`. Las operaciones de administración no forman parte de este documento.

## Paginación

Los listados aceptan `page` (desde 0) y `size` (entre 1 y 100; 20 por defecto) y responden `{ "content": [...], "page": { "size", "number", "totalElements", "totalPages" } }`. Un valor fuera de rango responde `400`.

## Búsqueda en el catálogo

`GET /api/v1/products` acepta búsqueda por texto (`q`, máximo 100 caracteres literales, en blanco se ignora) y orden (`sort`):

- **Campos buscados**: cada palabra de `q` debe aparecer, sin distinguir mayúsculas ni tildes, en el título, algún autor, el nombre de la serie (coincidencia parcial) o la sinopsis (solo palabra completa, p. ej. `ana` no coincide con «mañana»), o bien `q` completo puede coincidir con el ISBN (con o sin guiones).
- **Orden y `relevance`**: cuando `q` contiene texto y no se envía `sort`, el orden por defecto es `relevance` (y `createdAt,desc` cuando no hay `q` o cuando se pide `sort=relevance` sin `q`). La relevancia prioriza: (1) ISBN exacto, (2) título igual a `q`, (3) título que empieza por `q`, (4) todas las palabras como palabra completa en el título, (5) todas las palabras como fragmento en el título, (6) autores, (7) serie y (8) sinopsis; en coincidencias repartidas entre campos prevalece el peor nivel de cada palabra. Los empates se resuelven por fecha de primera publicación descendente e `id` ascendente.
- **Tolerancia a errores de escritura**: solo en el catálogo público, cuando la búsqueda normal (con los filtros aplicados) no devuelve resultados, se muestran los productos publicados cuyo título se parezca al texto (tolerando una letra cambiada, añadida u omitida en palabras de 4 o más letras, cumpliendo todos los filtros), ordenados de mayor a menor similitud de título con el mismo desempate (salvo orden explícito). La respuesta conserva exactamente el mismo esquema.
- **Validación de `sort`**: admite `relevance` (o `relevance,desc`), `title`, `price`, `publicationDate` y `createdAt` (con `,asc` o `,desc`), y desde 1.2.0 `bestSelling` y `rating` (solo `,desc`; ver `listProducts`). Enviar `relevance,asc` u otra clave devuelve `400` con `errors[].message = "sort debe ser relevance, title, price, publicationDate o createdAt, opcionalmente seguido de ,asc o ,desc (relevance solo admite ,desc)"`.
- **Filtros con varios valores (desde 1.4.0)**: `type`, `genreId`, `authorId`, `publisherId` y `seriesId` de `GET /api/v1/products` y `GET /api/v1/product-facets` aceptan hasta 20 valores, repetidos (`genreId=a&genreId=b`) o separados por comas (`genreId=a,b`). Dentro de un mismo filtro basta con cumplir uno de los valores; los filtros distintos se combinan con «y». Con un solo valor el comportamiento es el de siempre; más de 20 valores o un valor inválido devuelven `400`.
- **Disponibilidad y stock bajo (desde 1.4.0)**: `available` indica si hay stock; `lowStock` si quedan pocas unidades; `stockQuantity` solo se informa con stock bajo (nulo en otro caso), nunca el inventario exacto. Las tarjetas de producto traen además `publicationDate` (fecha de publicación del tomo) y `addedAt` (primera publicación en la tienda).

## Errores

Todo error es un Problem Details (`application/problem+json`) con `type`, `title`, `status`, `detail` e `instance`:

- Un `type` `urn:mangateca:problem:<tipo>` identifica un error de negocio estable (por ejemplo `email-already-in-use`): úselo para decidir qué hacer; el `detail` es solo para personas.
- `type: "about:blank"` es un error genérico del protocolo (`400`, `401`, `403`, `404`, `429`…); la causa está en `status`.
- Un `400` de validación trae además `errors`, con un elemento `{ "field", "message" }` por campo inválido.
- Un `401` lleva la cabecera `WWW-Authenticate: Bearer`.

## Límites de peticiones

Cada cliente tiene un límite por ventana deslizante de 60 segundos: **10 peticiones por minuto** en las rutas de autenticación (`/api/v1/auth/**`) y **120 por minuto** en el resto. Al superarlo, la API responde `429` y la cabecera `Retry-After` indica cuántos segundos esperar. Cambiar de contraseña con una cuenta bloqueada temporalmente también responde `429`.

## Trazabilidad

Cada respuesta lleva la cabecera `X-Request-Id`. Puede enviar la suya en la petición (de 1 a 64 caracteres: letras, números, `.`, `_` y `-`); si falta o no es válida, la API genera una. Cítela al pedir soporte.

## CORS

Un navegador solo puede llamar a la API desde los orígenes autorizados por el servicio. Se aceptan `GET`, `POST`, `PUT`, `PATCH` y `DELETE` con las cabeceras `Authorization`, `Content-Type` y `X-Request-Id`, y la API expone `Location`, `Retry-After` y `X-Request-Id`. Para que el navegador envíe y reciba la cookie de renovación, haga las peticiones con `credentials: "include"` (`fetch`) o `withCredentials: true` (XHR).

## Datos de demostración

Los ejemplos de esta documentación usan los **datos semilla** del entorno local, que se carga con el perfil de desarrollo: son datos ficticios y estables, y cada ejemplo se verifica contra ellos.

- Cuentas de cliente: `cliente@mangateca.example` (cliente principal, con carrito, direcciones y 22 órdenes), `lectora@example.com`, `otaku@example.com`, `comiquero@example.com` y `cliente01@example.com` a `cliente15@example.com`. Todas usan la contraseña `Mangateca2026!`. Esa contraseña solo abre cuentas de la base local de demostración.
- Identificadores: los registros de la semilla tienen la forma `5eed0000-EEEE-4000-8000-NNNNNNNNNNNN` (`EEEE` identifica el tipo de registro). Los registros que crea un ejemplo (una dirección, una orden, una reseña) usan el prefijo reservado `ea000000-` para distinguirlos: en su entorno la API genera identificadores distintos.
- Pago simulado y flujo asíncrono: no hay tarjetas. `POST /api/v1/orders/{orderId}/payments` exige la cabecera `Idempotency-Key` (1 a 64 caracteres ASCII imprimibles sin espacios), registra un intento `PENDING` y responde `202 Accepted` de inmediato sin esperar el resultado. La pasarela notifica después el resultado en `POST /api/v1/webhooks/payments` (autenticado solo por firma HMAC-SHA256 en `x-signature`), y el cliente consulta `GET /api/v1/orders/{orderId}` hasta ver la orden `PAID` o el intento `DECLINED`. Reintentar con la misma `Idempotency-Key` e idéntico cuerpo reproduce la respuesta original con `Idempotent-Replayed: true`; usar la clave con otra orden o `paymentToken` responde `422`. Los errores transitorios (`400`, `503`, `409 payment-in-progress`) no fijan la clave.
- Tokens de prueba de pago: `tok_declined` (rechazo asíncrono), `tok_timeout` (`503` al crear o consultar el pago), `tok_pending` (queda `PENDING`, nunca se notifica) y `tok_duplicate_webhook` (entrega la aprobación dos veces seguidas); cualquier otro token (como `tok_demo_aprobado`) se aprueba por webhook.
- Semilla de pagos asíncronos: órdenes `1029` (`PENDING_PAYMENT` con intento `PENDING`, cuenta `cliente11@example.com`), `1030` (`PAID` con notificaciones `APPLIED` y `DUPLICATE`, cuenta `cliente12@example.com`) y `1031` (`CANCELLED` `EXPIRED` con aprobación tardía y reembolso `LATE_APPROVAL`, cuenta `cliente13@example.com`).
- Envío, seguimiento y cambio de significado de `total` (desde `1.1.0`): el carrito expone `productsSubtotal`, `shippingCost`, `total` (`productsSubtotal + shippingCost`), `missingForFreeShipping` y `totalQuantity`. En órdenes anteriores a `1.1.0`, `shippingCost` es `0` y `shipment` es `null`. Al confirmar la compra (`POST /api/v1/orders`), `expectedTotal` incluye el envío y la orden fija `productsSubtotal`, `shippingCost` y `total`. Al despachar a `SHIPPED`, el equipo de administración informa `carrier` (`CHILEXPRESS`, `STARKEN`, `CORREOS_CHILE`, `BLUE_EXPRESS`) y `trackingNumber`, lo que dispara el correo `ORDER_SHIPPED` y expone `shipment` (incluido `trackingUrl`) en `GET /api/v1/orders/{orderId}`.
- Semilla de envíos y seguimiento: órdenes `3001` a `3009` en cuentas `cliente14@example.com` y `cliente15@example.com` (órdenes `PAID` listas para despachar, `SHIPPED` con los cuatro transportistas, una con corrección de despacho registrada y una `DELIVERED`).
- Registro de cuentas nuevas: use un correo que usted controle. Los ejemplos usan correos que terminan en `.example`, un dominio reservado que nunca existe.
