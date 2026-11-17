# Cambios de la versión 1.3.2

Respecto de la versión 1.3.1.

## Añadido

- POST /api/v1/orders agregada la propiedad opcional `lines/items/coverUrl` a la respuesta con estado `201`
- GET /api/v1/orders/{orderId} agregada la propiedad opcional `lines/items/coverUrl` a la respuesta con estado `200`
- POST /api/v1/orders/{orderId}/payments agregada la propiedad opcional `lines/items/coverUrl` a la respuesta con estado `202`
- PUT /api/v1/orders/{orderId}/status agregada la propiedad opcional `lines/items/coverUrl` a la respuesta con estado `200`
- GET /api/v1/users/me/wishlist-items agregada la propiedad opcional `content/items/offer` a la respuesta con estado `200`

## Modificado

- se detectó un cambio incompatible pero la versión mayor no aumentó, de `1.3.1` a `1.3.2`

## Deprecado

Sin cambios.

## Retirado

Sin cambios.

## Incompatible (reconocido)

- POST /api/v1/webhooks/payments agregado el nuevo parámetro `header` de solicitud requerido `x-request-id` — motivo: falso positivo de oasdiff, el mismo de 1.3.0 y 1.3.1; el parámetro `x-request-id` del webhook sigue presente y obligatorio, sin cambios.
- POST /api/v1/webhooks/payments eliminado el parámetro `header` de solicitud `x-request-id` — motivo: falso positivo de oasdiff, el mismo de 1.3.0 y 1.3.1; el parámetro `x-request-id` del webhook sigue presente y obligatorio, sin cambios.

