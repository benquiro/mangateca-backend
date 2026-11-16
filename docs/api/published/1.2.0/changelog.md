# Cambios de la versión 1.2.0

Respecto de la versión 1.1.0.

## Añadido

- GET /api/v1/authors/{id} endpoint agregado
- POST /api/v1/carts/me/merges endpoint agregado
- GET /api/v1/collections endpoint agregado
- GET /api/v1/collections/{slug} endpoint agregado
- POST /api/v1/contact-messages endpoint agregado
- POST /api/v1/guest-carts endpoint agregado
- GET /api/v1/guest-carts/current endpoint agregado
- DELETE /api/v1/guest-carts/current/items endpoint agregado
- POST /api/v1/guest-carts/current/items endpoint agregado
- DELETE /api/v1/guest-carts/current/items/{productId} endpoint agregado
- PUT /api/v1/guest-carts/current/items/{productId} endpoint agregado
- POST /api/v1/newsletter-subscription-confirmations endpoint agregado
- POST /api/v1/newsletter-subscriptions endpoint agregado
- POST /api/v1/newsletter-unsubscriptions endpoint agregado
- POST /api/v1/orders agregada la propiedad opcional `lines/items/id` a la respuesta con estado `201`
- POST /api/v1/orders agregada la propiedad opcional `returnRequests` a la respuesta con estado `201`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `lines/items/id` a la respuesta con estado `200`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `returnRequests` a la respuesta con estado `200`
- POST /api/v1/orders/{orderId}/payments agregada la propiedad opcional `lines/items/id` a la respuesta con estado `202`
- POST /api/v1/orders/{orderId}/payments agregada la propiedad opcional `returnRequests` a la respuesta con estado `202`
- POST /api/v1/orders/{orderId}/return-requests endpoint agregado
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `lines/items/id` a la respuesta con estado `200`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `returnRequests` a la respuesta con estado `200`
- GET /api/v1/product-facets endpoint agregado
- GET /api/v1/products agregado el nuevo parámetro `query` de solicitud opcional `available`
- GET /api/v1/products agregado el nuevo parámetro `query` de solicitud opcional `onSale`
- GET /api/v1/products agregado el nuevo parámetro `query` de solicitud opcional `publishedFrom`
- GET /api/v1/products agregado el nuevo parámetro `query` de solicitud opcional `publishedTo`
- GET /api/v1/products agregada la propiedad opcional `content/items/available` a la respuesta con estado `200`
- GET /api/v1/products agregada la propiedad opcional `content/items/offer` a la respuesta con estado `200`
- GET /api/v1/products/{id} agregada la propiedad opcional `images` a la respuesta con estado `200`
- GET /api/v1/products/{id} agregada la propiedad opcional `offer` a la respuesta con estado `200`
- GET /api/v1/products/{id}/related endpoint agregado
- GET /api/v1/publishers/{id} endpoint agregado
- GET /api/v1/search-suggestions endpoint agregado
- GET /api/v1/series/{id}/volumes agregada la propiedad opcional `content/items/available` a la respuesta con estado `200`
- GET /api/v1/series/{id}/volumes agregada la propiedad opcional `content/items/offer` a la respuesta con estado `200`

## Modificado

- GET /api/v1/products cambiado el patrón del parámetro `query` de solicitud `sort` de `^((title|price|publicationDate|createdAt)(,(asc|desc))?|relevance(,desc)?)$` a `^((title|price|publicationDate|createdAt)(,(asc|desc))?|relevance(,desc)?|bestSelling(,desc)?|rating(,desc)?)$`
- se detectó un cambio incompatible pero la versión mayor no aumentó, de `1.1.0` a `1.2.0`

## Deprecado

Sin cambios.

## Retirado

Sin cambios.

## Incompatible (reconocido)

- POST /api/v1/webhooks/payments agregado el nuevo parámetro `header` de solicitud requerido `x-request-id` — motivo: falso positivo de oasdiff; la operación ya declaraba `x-request-id` en 1.1.0 y no cambió. La operación declara `x-request-id` (obligatorio, firma del webhook) y además referencia el parámetro global `X-Request-Id`, y oasdiff los trata como el mismo nombre. Se observa igual al comparar 1.1.0 con el contrato de `main` (feature 034 no toca esta operación).
- POST /api/v1/webhooks/payments eliminado el parámetro `header` de solicitud `x-request-id` — motivo: es la otra mitad del mismo falso positivo: el parámetro `x-request-id` sigue presente y obligatorio en 1.2.0, sin cambios respecto a 1.1.0.

