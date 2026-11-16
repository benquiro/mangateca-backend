# ADR-020: Carrito de invitado, formularios públicos y sus límites

- **Estado**: Aceptado (feature 034; acompaña la enmienda constitucional v9.0.0)
- **Fecha**: 2026-11-15

## Contexto y problema

La feature 034 pide que un visitante sin cuenta pueda usar el carrito, suscribirse al boletín y escribir
al equipo (FR-017, FR-021, FR-024). El principio V v8.0.0 limitaba el acceso anónimo a la lectura de
catálogo y reseñas, a los endpoints de entrada de `auth` y a la notificación de pagos, y solo admitía
JWT, la credencial del recolector de métricas y la firma de la pasarela como mecanismos de acceso. Un
carrito sin sesión necesita que el visitante vuelva a encontrar *su* carrito sin tener cuenta, y los
formularios públicos son una superficie de abuso (inundar buzones, rellenar la base de datos). Detalle
en `specs/034-store-discovery-commerce/research.md` (R12–R15, R17).

## Alternativas consideradas

- **Exigir sesión para el carrito**: contradice US7; exigir cuenta antes de añadir al carrito es la
  causa de abandono que la historia corrige. Descartado.
- **Carrito solo en el navegador** (almacenamiento local, sin servidor): el stock, los máximos por
  línea y el precio efectivo no se validarían hasta el pago, y la fusión tendría que reconstruir el
  carrito desde el cliente. Descartado.
- **JWT anónimo emitido al visitante**: crearía una identidad autenticada con un rol nuevo (los roles
  son solo `CUSTOMER` y `ADMIN`) y reutilizaría el mecanismo de autenticación para algo que solo
  identifica un recurso. Descartado.
- **Credencial en la URL o en una cookie**: en la URL queda en registros, historiales y cabeceras
  `Referer`; una cookie añade CSRF a rutas de escritura que hoy no lo necesitan. Descartado.
- **Fusión dentro de `login`/`register`**: obliga a una dependencia `identity → cart` o a transportar la
  credencial en un evento, y cambia contratos de `auth` 1.1.0. Descartado.
- **Tablas propias de carrito de invitado**: duplican todas las reglas del agregado `Cart`. Descartado.

## Decisión

1. **Credencial de recurso, no de autenticación**: 32 bytes de `SecureRandom` en Base64-URL, devueltos
   una única vez al crear el carrito, guardados solo como SHA-256 (`carts.guest_token_hash`, único) y
   enviados en la cabecera `Guest-Cart-Token`. No crea `Authentication`, no concede rol y solo da acceso
   a su propio carrito. Una credencial inválida, caducada (30 días sin escritura) o ya fusionada responde
   el mismo 404.
2. **Mismo agregado**: `Cart` admite como dueño un cliente o una credencial de invitado (`CHECK
   num_nonnulls(customer_id, guest_token_hash) = 1`), con las mismas reglas de cantidad, líneas y stock.
3. **Fusión** con `POST /api/v1/carts/me/merges` (rol `CUSTOMER`), que el frontend llama justo después de
   `login` o `register`: bloquea primero el carrito del cliente y después el del invitado, suma
   cantidades, recorta a los máximos y al stock, borra el carrito de invitado y devuelve las líneas
   ajustadas. Repetirla responde 404 sin volver a sumar. Pagar sigue exigiendo `CUSTOMER`.
4. **Rutas anónimas nuevas** (lista cerrada del principio V v9.0.0): `POST /api/v1/guest-carts`,
   `/api/v1/guest-carts/current/**`, `POST /api/v1/newsletter-subscriptions`,
   `POST /api/v1/newsletter-subscription-confirmations`, `POST /api/v1/newsletter-unsubscriptions` y
   `POST /api/v1/contact-messages`, cada una en la `SecurityFilterChain` de su módulo.
5. **Límites por IP** con el `RateLimitFilter` existente: `GUEST_CART_CREATION` 20/h, `NEWSLETTER` 5/h
   (suscripción, confirmación y baja) y `CONTACT` 5/h; 429 con `Retry-After`. Además, el boletín limita
   los reenvíos a 3 por correo y día, descartándolos en silencio.
6. **Sin revelar existencia**: la suscripción responde siempre 202 y la baja siempre 204, y los enlaces
   del boletín viajan en el fragmento (`#token=`), que no llega a los registros del servidor del frontend.
   Ni correos, ni nombres, ni mensajes, ni credenciales en los registros.

Sin dependencias nuevas.

## Consecuencias

- Quien obtenga la credencial de un carrito de invitado puede leerlo y modificarlo hasta que caduque o
  se fusione; no obtiene acceso a nada más. El riesgo se acota con 256 bits de entropía, transporte en
  cabecera y caducidad a 30 días.
- El frontend debe guardar la credencial y llamar a la fusión tras iniciar sesión o registrarse: es una
  petición más a cambio de no tocar los contratos de `auth`.
- Las cuotas por IP pueden afectar a varios visitantes detrás de una misma NAT; los límites se fijaron
  holgados para el uso esperado y se ajustan por configuración.
- Cada ruta anónima nueva exige una enmienda constitucional, como esta.
