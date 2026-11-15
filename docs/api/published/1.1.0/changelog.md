# Cambios de la versión 1.1.0

Respecto de la versión 1.0.0.

## Añadido

- POST /api/v1/auth/password-recovery-requests endpoint agregado
- POST /api/v1/auth/password-resets endpoint agregado
- GET /api/v1/carts/me agregada la propiedad opcional `missingForFreeShipping` a la respuesta con estado `200`
- GET /api/v1/carts/me agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `200`
- GET /api/v1/carts/me agregada la propiedad opcional `shippingCost` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items agregada la propiedad opcional `missingForFreeShipping` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items agregada la propiedad opcional `shippingCost` a la respuesta con estado `200`
- POST /api/v1/carts/me/items agregada la propiedad opcional `missingForFreeShipping` a la respuesta con estado `200`
- POST /api/v1/carts/me/items agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `200`
- POST /api/v1/carts/me/items agregada la propiedad opcional `shippingCost` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items/{productId} agregada la propiedad opcional `missingForFreeShipping` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items/{productId} agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `200`
- DELETE /api/v1/carts/me/items/{productId} agregada la propiedad opcional `shippingCost` a la respuesta con estado `200`
- PUT /api/v1/carts/me/items/{productId} agregada la propiedad opcional `missingForFreeShipping` a la respuesta con estado `200`
- PUT /api/v1/carts/me/items/{productId} agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `200`
- PUT /api/v1/carts/me/items/{productId} agregada la propiedad opcional `shippingCost` a la respuesta con estado `200`
- GET /api/v1/orders agregada la propiedad opcional `content/items/productsSubtotal` a la respuesta con estado `200`
- GET /api/v1/orders agregada la propiedad opcional `content/items/shippingCost` a la respuesta con estado `200`
- POST /api/v1/orders agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `201`
- POST /api/v1/orders agregada la propiedad opcional `refund/reason` a la respuesta con estado `201`
- POST /api/v1/orders agregada la propiedad opcional `shipment` a la respuesta con estado `201`
- POST /api/v1/orders agregada la propiedad opcional `shippingCost` a la respuesta con estado `201`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `200`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `refund/reason` a la respuesta con estado `200`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `shipment` a la respuesta con estado `200`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `shippingCost` a la respuesta con estado `200`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `productsSubtotal` a la respuesta con estado `200`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `refund/reason` a la respuesta con estado `200`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `shipment` a la respuesta con estado `200`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `shippingCost` a la respuesta con estado `200`
- GET /api/v1/users/me/restock-email-preference endpoint agregado
- PUT /api/v1/users/me/restock-email-preference endpoint agregado
- POST /api/v1/webhooks/payments endpoint agregado

## Modificado

- GET /api/v1/products cambiado el patrón del parámetro `query` de solicitud `sort` de `^(title|price|publicationDate|createdAt)(,(asc|desc))?$` a `^((title|price|publicationDate|createdAt)(,(asc|desc))?|relevance(,desc)?)$`
- se detectó un cambio incompatible pero la versión mayor no aumentó, de `1.0.0` a `1.1.0`
- GET /api/v1/carts/me el valor min de la propiedad de respuesta `total` fue establecido en `0.00` para el estado `200`
- DELETE /api/v1/carts/me/items el valor min de la propiedad de respuesta `total` fue establecido en `0.00` para el estado `200`
- POST /api/v1/carts/me/items el valor min de la propiedad de respuesta `total` fue establecido en `0.00` para el estado `200`
- DELETE /api/v1/carts/me/items/{productId} el valor min de la propiedad de respuesta `total` fue establecido en `0.00` para el estado `200`
- PUT /api/v1/carts/me/items/{productId} el valor min de la propiedad de respuesta `total` fue establecido en `0.00` para el estado `200`
- GET /api/v1/orders el valor min de la propiedad de respuesta `content/items/total` fue establecido en `1.00` para el estado `200`
- POST /api/v1/orders el valor min de la propiedad de respuesta `total` fue establecido en `1.00` para el estado `201`
- GET /api/v1/orders/{orderId} el valor min de la propiedad de respuesta `total` fue establecido en `1.00` para el estado `200`
- POST /api/v1/orders/{orderId}/payments agregado el estado de respuesta no exitosa `422`
- POST /api/v1/orders/{orderId}/payments agregado el estado de respuesta exitosa `202`
- PUT /api/v1/orders/{orderId}/status el valor min de la propiedad de respuesta `total` fue establecido en `1.00` para el estado `200`
- GET /api/v1/products el parámetro de solicitud `query` `sort` se volvió nulable
- PUT /api/v1/users/me/password agregado el estado de respuesta exitosa `200`

## Deprecado

Sin cambios.

## Retirado

Sin cambios.

## Incompatible (reconocido)

- GET /api/v1/authors para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/genres para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/orders para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- POST /api/v1/orders agregado el nuevo valor enum `PENDING` a la propiedad de respuesta `paymentAttempts/items/result` para el estado `201` — motivo: el modelo `PaymentAttemptResult` incorpora el estado `PENDING` para representar los intentos aceptados de forma asíncrona antes de recibir la notificación de la pasarela (feature 028).
- GET /api/v1/orders/{orderId} agregado el nuevo valor enum `PENDING` a la propiedad de respuesta `paymentAttempts/items/result` para el estado `200` — motivo: el cliente consulta el detalle de la orden mientras un intento de pago `PENDING` espera confirmación asíncrona del webhook (feature 028).
- POST /api/v1/orders/{orderId}/payments agregado el nuevo parámetro `header` de solicitud requerido `idempotency-key` — motivo: el inicio de pago exige `Idempotency-Key` para garantizar cobro único ante reintentos de red del cliente (feature 028, FR-011).
- POST /api/v1/orders/{orderId}/payments removido el estado de respuesta exitosa `200` — motivo: el pago pasa de respuesta síncrona `200 OK` a aceptación asíncrona `202 Accepted` mientras la orden permanece `PENDING_PAYMENT` hasta que la pasarela notifica por webhook (feature 028, FR-001).
- PUT /api/v1/orders/{orderId}/status agregado el nuevo valor enum `PENDING` a la propiedad de respuesta `paymentAttempts/items/result` para el estado `200` — motivo: cancelar una orden pendiente devuelve `OrderDetailResponse`, cuyo historial `paymentAttempts` puede contener un intento `PENDING` (feature 028).
- GET /api/v1/products para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/products/{productId}/reviews para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/publishers para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/series para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/series/{id}/volumes para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/users/me/addresses para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- PUT /api/v1/users/me/password removido el estado de respuesta exitosa `204` — motivo: cambiar la contraseña ahora incrementa `tokenVersion` e invalida tokens emitidos anteriormente, por lo que devuelve `200 OK` con un nuevo `TokenResponse` (feature 033, H12 / FR-016).
- GET /api/v1/users/me/restock-alerts para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/users/me/reviewable-products para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/users/me/reviews para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).
- GET /api/v1/users/me/wishlist-items para el parámetro `query` de solicitud `page`, el máximo fue disminuido de `1000000.00` a `500.00` — motivo: acotar la profundidad máxima de paginación a `500` para evitar consultas PostgreSQL con desplazamientos (`OFFSET`) excesivos (feature 033, H26).

