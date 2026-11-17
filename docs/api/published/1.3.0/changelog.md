# Cambios de la versión 1.3.0

Respecto de la versión 1.2.0.

## Añadido

- POST /api/v1/contact-messages agregada la nueva propiedad de solicitud opcional `orderId`
- POST /api/v1/contact-messages agregada la nueva propiedad de solicitud opcional `productId`
- POST /api/v1/contact-messages agregada la nueva propiedad de solicitud opcional `website`
- POST /api/v1/orders agregada la propiedad opcional `returnRequests/items/customer` a la respuesta con estado `201`
- POST /api/v1/orders agregada la propiedad opcional `returnRequests/items/decidedBy` a la respuesta con estado `201`
- POST /api/v1/orders agregada la propiedad opcional `returnRequests/items/deliveredAt` a la respuesta con estado `201`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `returnRequests/items/customer` a la respuesta con estado `200`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `returnRequests/items/decidedBy` a la respuesta con estado `200`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `returnRequests/items/deliveredAt` a la respuesta con estado `200`
- POST /api/v1/orders/{orderId}/payments agregada la propiedad opcional `returnRequests/items/customer` a la respuesta con estado `202`
- POST /api/v1/orders/{orderId}/payments agregada la propiedad opcional `returnRequests/items/decidedBy` a la respuesta con estado `202`
- POST /api/v1/orders/{orderId}/payments agregada la propiedad opcional `returnRequests/items/deliveredAt` a la respuesta con estado `202`
- POST /api/v1/orders/{orderId}/return-requests agregada la propiedad opcional `customer` a la respuesta con estado `201`
- POST /api/v1/orders/{orderId}/return-requests agregada la propiedad opcional `decidedBy` a la respuesta con estado `201`
- POST /api/v1/orders/{orderId}/return-requests agregada la propiedad opcional `deliveredAt` a la respuesta con estado `201`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `returnRequests/items/customer` a la respuesta con estado `200`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `returnRequests/items/decidedBy` a la respuesta con estado `200`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `returnRequests/items/deliveredAt` a la respuesta con estado `200`
- GET /api/v1/products/{productId}/reviews agregada la propiedad opcional `content/items/title` a la respuesta con estado `200`
- GET /api/v1/series agregado el nuevo parámetro `query` de solicitud opcional `authorId`
- GET /api/v1/series agregado el nuevo parámetro `query` de solicitud opcional `genreId`
- GET /api/v1/series agregado el nuevo parámetro `query` de solicitud opcional `publisherId`
- GET /api/v1/series agregado el nuevo parámetro `query` de solicitud opcional `q`
- GET /api/v1/series agregado el nuevo parámetro `query` de solicitud opcional `type`
- GET /api/v1/series agregada la propiedad opcional `content/items/authors` a la respuesta con estado `200`
- GET /api/v1/series agregada la propiedad opcional `content/items/coverUrl` a la respuesta con estado `200`
- GET /api/v1/series agregada la propiedad opcional `content/items/genres` a la respuesta con estado `200`
- GET /api/v1/series agregada la propiedad opcional `content/items/nextVolume` a la respuesta con estado `200`
- GET /api/v1/series agregada la propiedad opcional `content/items/publisher` a la respuesta con estado `200`
- GET /api/v1/series agregada la propiedad opcional `content/items/type` a la respuesta con estado `200`
- GET /api/v1/series agregada la propiedad opcional `content/items/volumeCount` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `authors` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `coverUrl` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `genres` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `nextVolume` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `publisher` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `type` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `volumeCount` a la respuesta con estado `200`
- GET /api/v1/series/{id}/volumes agregado el nuevo parámetro `query` de solicitud opcional `available`
- GET /api/v1/series/{id}/volumes agregado el nuevo parámetro `query` de solicitud opcional `sort`
- GET /api/v1/users/me/reviews agregada la propiedad opcional `content/items/title` a la respuesta con estado `200`
- POST /api/v1/users/me/reviews agregada la nueva propiedad de solicitud opcional `title`
- POST /api/v1/users/me/reviews agregada la propiedad opcional `title` a la respuesta con estado `201`
- PUT /api/v1/users/me/reviews/{reviewId} agregada la nueva propiedad de solicitud opcional `title`
- PUT /api/v1/users/me/reviews/{reviewId} agregada la propiedad opcional `title` a la respuesta con estado `200`

## Modificado

- se detectó un cambio incompatible pero la versión mayor no aumentó, de `1.2.0` a `1.3.0`
- POST /api/v1/contact-messages el valor maxLength de la propiedad de solicitud `subject` fue removido de `150`

## Deprecado

Sin cambios.

## Retirado

Sin cambios.

## Incompatible (reconocido)

- POST /api/v1/contact-messages la propiedad de solicitud `subject` fue restringida a una lista de valores enum — motivo: requisito explícito de frontend (feature 035, punto 5) para normalizar `subject` al enum `ContactSubject` (`ORDER`, `SHIPPING`, `RETURN`, `PRODUCT`, `ACCOUNT`, `OTHER`), aún antes de salir a producción.
- POST /api/v1/webhooks/payments agregado el nuevo parámetro `header` de solicitud requerido `x-request-id` — motivo: falso positivo de oasdiff; la operación ya declaraba `x-request-id` en 1.2.0 y no cambió. La operación declara `x-request-id` (obligatorio, firma del webhook) y además referencia el parámetro global `X-Request-Id`, y oasdiff los trata como el mismo nombre.
- POST /api/v1/webhooks/payments eliminado el parámetro `header` de solicitud `x-request-id` — motivo: es la otra mitad del mismo falso positivo: el parámetro `x-request-id` sigue presente y obligatorio en 1.3.0, sin cambios respecto a 1.2.0.

