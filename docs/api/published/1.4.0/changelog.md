# Cambios de la versión 1.4.0

Respecto de la versión 1.3.2.

## Añadido

- GET /api/v1/authors agregado el nuevo parámetro `query` de solicitud opcional `q`
- GET /api/v1/authors/{id} agregada la propiedad opcional `titlesByType` a la respuesta con estado `200`
- GET /api/v1/carts/me agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- GET /api/v1/carts/me agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- POST /api/v1/carts/me/items agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- POST /api/v1/carts/me/items agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items/{productId} agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items/{productId} agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- PUT /api/v1/carts/me/items/{productId} agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- PUT /api/v1/carts/me/items/{productId} agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- POST /api/v1/carts/me/merges agregada la propiedad opcional `cart/items/items/authors` a la respuesta con estado `200`
- POST /api/v1/carts/me/merges agregada la propiedad opcional `cart/items/items/publisher` a la respuesta con estado `200`
- GET /api/v1/collections/{slug} agregada la propiedad opcional `products/items/addedAt` a la respuesta con estado `200`
- GET /api/v1/collections/{slug} agregada la propiedad opcional `products/items/lowStock` a la respuesta con estado `200`
- GET /api/v1/collections/{slug} agregada la propiedad opcional `products/items/publicationDate` a la respuesta con estado `200`
- GET /api/v1/collections/{slug} agregada la propiedad opcional `products/items/stockQuantity` a la respuesta con estado `200`
- POST /api/v1/guest-carts agregada la propiedad opcional `cart/items/items/authors` a la respuesta con estado `201`
- POST /api/v1/guest-carts agregada la propiedad opcional `cart/items/items/publisher` a la respuesta con estado `201`
- GET /api/v1/guest-carts/current agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- GET /api/v1/guest-carts/current agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- POST /api/v1/guest-carts/current/items agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- POST /api/v1/guest-carts/current/items agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- DELETE /api/v1/guest-carts/current/items/{productId} agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- DELETE /api/v1/guest-carts/current/items/{productId} agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- PUT /api/v1/guest-carts/current/items/{productId} agregada la propiedad opcional `items/items/authors` a la respuesta con estado `200`
- PUT /api/v1/guest-carts/current/items/{productId} agregada la propiedad opcional `items/items/publisher` a la respuesta con estado `200`
- GET /api/v1/orders agregada la propiedad opcional `content/items/paymentDeadline` a la respuesta con estado `200`
- POST /api/v1/orders agregada la propiedad opcional `returnRequests/items/lines/items/coverUrl` a la respuesta con estado `201`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `returnRequests/items/lines/items/coverUrl` a la respuesta con estado `200`
- POST /api/v1/orders/{orderId}/payments agregada la propiedad opcional `returnRequests/items/lines/items/coverUrl` a la respuesta con estado `202`
- POST /api/v1/orders/{orderId}/return-requests agregada la propiedad opcional `lines/items/coverUrl` a la respuesta con estado `201`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `returnRequests/items/lines/items/coverUrl` a la respuesta con estado `200`
- GET /api/v1/products agregada la propiedad opcional `content/items/addedAt` a la respuesta con estado `200`
- GET /api/v1/products agregada la propiedad opcional `content/items/lowStock` a la respuesta con estado `200`
- GET /api/v1/products agregada la propiedad opcional `content/items/publicationDate` a la respuesta con estado `200`
- GET /api/v1/products agregada la propiedad opcional `content/items/stockQuantity` a la respuesta con estado `200`
- GET /api/v1/products/{id} agregada la propiedad opcional `authors/items/role` a la respuesta con estado `200`
- GET /api/v1/products/{id} agregada la propiedad opcional `available` a la respuesta con estado `200`
- GET /api/v1/products/{id} agregada la propiedad opcional `lowStock` a la respuesta con estado `200`
- GET /api/v1/products/{id} agregada la propiedad opcional `stockQuantity` a la respuesta con estado `200`
- GET /api/v1/products/{id}/related agregada la propiedad opcional `items/addedAt` a la respuesta con estado `200`
- GET /api/v1/products/{id}/related agregada la propiedad opcional `items/lowStock` a la respuesta con estado `200`
- GET /api/v1/products/{id}/related agregada la propiedad opcional `items/publicationDate` a la respuesta con estado `200`
- GET /api/v1/products/{id}/related agregada la propiedad opcional `items/stockQuantity` a la respuesta con estado `200`
- GET /api/v1/products/{productId}/reviews agregado el nuevo parámetro `query` de solicitud opcional `rating`
- GET /api/v1/publishers agregado el nuevo parámetro `query` de solicitud opcional `q`
- GET /api/v1/publishers/{id} agregada la propiedad opcional `titlesByType` a la respuesta con estado `200`
- GET /api/v1/series agregada la propiedad opcional `content/items/nextVolume/oneOf[#/components/schemas/NextVolumeResponse]/productId` a la respuesta con estado `200`
- GET /api/v1/series/{id} agregada la propiedad opcional `nextVolume/oneOf[#/components/schemas/NextVolumeResponse]/productId` a la respuesta con estado `200`
- GET /api/v1/series/{id}/volumes agregada la propiedad opcional `content/items/addedAt` a la respuesta con estado `200`
- GET /api/v1/series/{id}/volumes agregada la propiedad opcional `content/items/lowStock` a la respuesta con estado `200`
- GET /api/v1/series/{id}/volumes agregada la propiedad opcional `content/items/publicationDate` a la respuesta con estado `200`
- GET /api/v1/series/{id}/volumes agregada la propiedad opcional `content/items/stockQuantity` a la respuesta con estado `200`
- GET /api/v1/users/me/reviews agregada la propiedad opcional `content/items/coverUrl` a la respuesta con estado `200`
- POST /api/v1/users/me/reviews agregada la propiedad opcional `coverUrl` a la respuesta con estado `201`
- PUT /api/v1/users/me/reviews/{reviewId} agregada la propiedad opcional `coverUrl` a la respuesta con estado `200`

## Modificado

- se detectó un cambio incompatible pero la versión mayor no aumentó, de `1.3.2` a `1.4.0`
- GET /api/v1/product-facets removida la restricción enum del parámetro `query` de solicitud `type`
- GET /api/v1/product-facets para el parámetro `query` de solicitud `authorId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/product-facets para el parámetro `query` de solicitud `genreId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/product-facets para el parámetro `query` de solicitud `publisherId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/product-facets para el parámetro `query` de solicitud `seriesId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/product-facets para el parámetro `query` de solicitud `type`, el `type` fue ampliado de `string, null` a `array<string>, null`
- GET /api/v1/products removida la restricción enum del parámetro `query` de solicitud `type`
- GET /api/v1/products para el parámetro `query` de solicitud `authorId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/products para el parámetro `query` de solicitud `genreId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/products para el parámetro `query` de solicitud `publisherId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/products para el parámetro `query` de solicitud `seriesId`, el `type/format` fue ampliado de `string, null/uuid` a `array<string/uuid>, null`
- GET /api/v1/products para el parámetro `query` de solicitud `type`, el `type` fue ampliado de `string, null` a `array<string>, null`
- GET /api/v1/products/{id} `#/components/schemas/NamedResponse` fue removido de la lista `oneOf` de la propiedad de respuesta `series` para el estado `200`

## Deprecado

Sin cambios.

## Retirado

Sin cambios.

## Incompatible (reconocido)

- GET /api/v1/product-facets para el parámetro `query` de solicitud `authorId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/product-facets para el parámetro `query` de solicitud `genreId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/product-facets para el parámetro `query` de solicitud `publisherId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/product-facets para el parámetro `query` de solicitud `seriesId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/product-facets para el parámetro `query` de solicitud `type`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/products para el parámetro `query` de solicitud `authorId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/products para el parámetro `query` de solicitud `genreId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/products para el parámetro `query` de solicitud `publisherId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/products para el parámetro `query` de solicitud `seriesId`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/products para el parámetro `query` de solicitud `type`, el valor maxItems fue establecido en `20` — motivo: S3 de la feature 037; el filtro admite ahora varios valores (lista) y se limita a 20 por parámetro; un único valor se comporta igual que antes y más de 20 responde 400.
- GET /api/v1/products/{id} `#/components/schemas/SeriesReferenceResponse` fue agregado a la lista `oneOf` de la propiedad de respuesta `series` para el estado `200` — motivo: S7 de la feature 037; `series` pasa de `NamedResponse` a `SeriesReferenceResponse`, que conserva `id` y `name` y añade `volumeCount`; es un cambio aditivo.
- POST /api/v1/webhooks/payments agregado el nuevo parámetro `header` de solicitud requerido `x-request-id` — motivo: falso positivo de oasdiff, el mismo de 1.3.0, 1.3.1 y 1.3.2; el parámetro `x-request-id` del webhook sigue presente y obligatorio, sin cambios.
- POST /api/v1/webhooks/payments eliminado el parámetro `header` de solicitud `x-request-id` — motivo: falso positivo de oasdiff, el mismo de 1.3.0, 1.3.1 y 1.3.2; el parámetro `x-request-id` del webhook sigue presente y obligatorio, sin cambios.

