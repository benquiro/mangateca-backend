# Datos semilla del entorno local

Los datos semilla representan flujos completos (catálogo, cuentas, órdenes en cada estado, inventario y
carritos) para visualizar y probar el frontend sin crear nada a mano. Especificación:
`specs/011-seed-data-frontend-integration/`.

## Cómo se cargan

- Solo en local: el perfil `dev` (el que activa `./mvnw spring-boot:run`) define
  `mangateca.seed.enabled: true` en `application-dev.yaml`. Con la propiedad ausente (producción, tests
  de otras features) no existe el cargador, no se lee `db/seed` y no hay ningún registro semilla.
- **Imagen de contenedor**: el perfil Maven `container-image` (usado por `Dockerfile`, feature 032) excluye
  por completo `db/seed/**` del artefacto compilado; la semilla nunca viaja en la imagen de producción.
- Al arrancar, `SeedDataRunner` aplica las versiones pendientes de `src/main/resources/db/seed/` con una
  segunda instancia de Flyway y su propio historial (`flyway_seed_history`), todas en una transacción.
  Una versión ya aplicada no se vuelve a aplicar: reiniciar no duplica ni sobrescribe nada.
- Cada versión termina con `SELECT seed.assert_invariants();`. Si una regla falla, el arranque falla con
  `seed invariant <regla> violated by <tabla> <id>` y no se aplica ninguna versión pendiente.
- El administrador de `mangateca.identity.bootstrap-admin.*` se crea antes que la semilla. Si su correo
  coincide con el de una cuenta semilla, se conserva el configurado y se omiten la cuenta semilla y sus
  datos dependientes (direcciones, carritos y órdenes).

## Restablecer

```bash
make reset    # borra los contenedores y sus volúmenes
make up       # base nueva: esquema + todas las versiones semilla
```

Editar un script ya aplicado o cargar una versión incompatible con datos modificados a mano hace fallar
el arranque; el mensaje incluye este mismo comando.

## Credenciales

Todas las cuentas usan la contraseña `Mangateca2026!`. No es un secreto: solo abre cuentas de la base
local.

## Catálogo de escenarios

### Cuentas

| Correo | Rol | Estado | Qué permite probar |
|--------|-----|--------|--------------------|
| `admin@mangateca.example` | ADMIN | habilitada | Administración de productos, usuarios, órdenes e inventario; sin teléfono |
| `operaciones@mangateca.example` | ADMIN | habilitada | Autora de los ajustes manuales de stock y de las transiciones administrativas |
| `cliente@mangateca.example` | CUSTOMER | habilitada | Cliente principal: 22 órdenes (2 páginas), 3 direcciones (una predeterminada), teléfono, carrito de 3 ítems (checkout feliz) |
| `lectora@example.com` | CUSTOMER | habilitada | Carrito con *Tokyo Ghoul, Vol. 1* ×6 con solo 3 en stock (checkout rechazado, 409); 1 dirección predeterminada |
| `otaku@example.com` | CUSTOMER | habilitada | Sin teléfono; carrito vacío; orden pendiente de pago vigente |
| `comiquero@example.com` | CUSTOMER | habilitada | Sin direcciones ni carrito; orden pagada lista para enviar |
| `bloqueado@example.com` | CUSTOMER | deshabilitada | El inicio de sesión se rechaza como credenciales inválidas |
| `cliente01…15@example.com` | CUSTOMER | habilitadas | Volumen para el listado de usuarios (2 páginas) |

### Órdenes (≥ 30)

Los ids son `5eed0000-0008-4000-8000-<n en 12 dígitos>`.

| Escenario | Ejemplo (n) | Cliente |
|-----------|-------------|---------|
| Pendiente de pago vigente | 6, 1029 | `otaku@example.com`, `cliente11@example.com` |
| Pendiente con un pago rechazado | 1021 | `cliente01@example.com` |
| Pagada | 4, 1018, 1024, 1030 | `comiquero@`, `cliente@`, `cliente04@`, `cliente12@` |
| Rechazado y luego aprobado | 1020, 1028 | `cliente@`, `cliente08@` |
| Enviada | 3, 1019, 1023 | `otaku@`, `cliente@`, `cliente03@` |
| Entregada | 1, 2, 1001…1014, 1022 | varios |
| Cancelada por el cliente | 5, 1016, 1025 | `cliente@`, `cliente@`, `cliente05@` |
| Expirada | 1015, 1026, 1031 | `cliente@`, `cliente06@`, `cliente13@` |
| Cancelada por un administrador tras el pago, con reembolso | 1017, 1027 | `cliente@`, `cliente07@` |

La orden pendiente vigente (6) vence 30 minutos después de la carga. `POST /api/v1/orders/{id}/payments` exige cabecera
`Idempotency-Key` e inicia el pago de forma asíncrona (`202` con la orden todavía `PENDING_PAYMENT` y un intento
`PENDING`): la orden pasa a `PAID` recién al entregarse el webhook de aprobación (automático en `dev` o firmado contra
`POST /api/v1/webhooks/payments`). Para obtener otra orden pendiente, crear una desde un carrito o recrear la base.

### Carritos

| Cliente | Carrito (id `5eed0000-000e-4000-8000-<n>`) | Escenario |
|---------|---------------------------------------------|-----------|
| `cliente@mangateca.example` | `…000000000001`: *One Piece, Vol. 1*, *One Piece, Vol. 2* y *Fullmetal Alchemist, Vol. 1* ×2 | Checkout feliz |
| `lectora@example.com` | `…000000000002`: *Tokyo Ghoul, Vol. 1* ×6 con 3 en stock | Checkout rechazado (409) |
| `otaku@example.com` | `…000000001001` | Carrito vacío |
| `comiquero@example.com` | — | Sin carrito |

### Inventario

- Cada producto publicado parte de una reposición inicial; el stock final es la suma de sus movimientos.
- Hay productos agotados (*The Walking Dead, Vol. 1* y *Saga, Vol. 2*), con stock bajo (≤ 5, p. ej. *Tokyo Ghoul, Vol. 1*) y holgado.
- *Berserk, Vol. 1* (`5eed0000-0005-4000-8000-000000000003`) acumula 23 movimientos de todos los motivos
  (`RESTOCK`, `CORRECTION`, `LOSS`, `ORDER`, `RELEASE`).

### Auditoría

Versión semilla `V6` (feature 019). Las entradas de `admin_audit_entries` (ids `5eed0000-0010-4000-8000-<n>`) se
derivan de las filas semilla de los otros módulos, de modo que cada una coincide con su origen. Consultarlas en
`GET /api/v1/admin/audit-entries` con un token de administrador (`admin@mangateca.example` u
`operaciones@mangateca.example`); filtrar por recurso con `resourceType` + `resourceId`.

| Tipo | Recurso | Autor | Anterior → nuevo | Fecha |
|------|---------|-------|------------------|-------|
| `PRODUCT_PRICE` (creación) | 10 productos publicados: `5eed0000-0005-4000-8000-000000000001` … `…0010` | `admin@mangateca.example` | — → precio inicial (`16990 CLP`, `9990 CLP` y `8990 CLP` en los tres con cambio posterior; el vigente en el resto) | Alta del producto |
| `PRODUCT_PRICE` (cambio) | *Cien años de soledad* (`…0001`) | `admin@mangateca.example` | `16990 CLP` → `18990 CLP` | Alta + 20 días |
| `PRODUCT_PRICE` (cambio) | *Berserk, Vol. 1* (`…0003`) | `admin@mangateca.example` | `9990 CLP` → `10990 CLP` | Alta + 25 días |
| `PRODUCT_PRICE` (cambio) | *One Piece, Vol. 1* (`…0004`) | `operaciones@mangateca.example` | `8990 CLP` → `9990 CLP` | Alta + 30 días |
| `STOCK_ADJUSTMENT` | Un producto por cada movimiento manual de V4 (los 20 ajustes explícitos y la reposición «Stock inicial») | autor del movimiento (`operaciones@mangateca.example`) | cantidad antes → después, con motivo `RESTOCK`/`CORRECTION`/`LOSS` y nota | Instante del movimiento |
| `ORDER_STATUS` | Una por cada transición administrativa de V4: 20 envíos, 17 entregas y 2 cancelaciones | autor de la transición | estado anterior → nuevo, con nota | Instante del historial |
| `ORDER_STATUS` (cancelación con reembolso) | Órdenes 1017 y 1027 | autor de la cancelación | `PAID` → `CANCELLED`, con `refundReference` = referencia del reembolso | Instante del historial |
| `ACCOUNT_ROLE` | `operaciones@mangateca.example` | `admin@mangateca.example` | `CUSTOMER` → `ADMIN` | Alta + 1 hora |
| `ACCOUNT_STATUS` | `bloqueado@example.com` | `operaciones@mangateca.example` | `ENABLED` → `BLOCKED` | Alta + 10 días |
| `ACCOUNT_STATUS` | `cliente10@example.com` | `admin@mangateca.example`, luego `operaciones@mangateca.example` | `ENABLED` → `BLOCKED`, y dos días después `BLOCKED` → `ENABLED` | Alta + 3 y + 5 días |

Las reservas y liberaciones de stock de las órdenes, las cancelaciones del cliente y las expiraciones no tienen
entrada: no son cambios administrativos. Los instantes nunca son futuros.

### Panel de administración

Feature 021. **No añade versión semilla**: los cuatro informes de `GET /api/v1/admin/reports/…` se calculan sobre las
filas de `V4` (órdenes, historial, líneas e inventario). Consultarlos con un token de administrador
(`admin@mangateca.example` u `operaciones@mangateca.example`).

| Informe | Qué muestra sobre la semilla |
|---------|------------------------------|
| `sales` | Las órdenes `PAID`, `SHIPPED` y `DELIVERED`, fechadas por su pago, repartidas en los 120 días previos a la carga (rango de ejemplo: `hoy − 119` a `hoy`) |
| `best-sellers` | El ranking de unidades y montos de esas mismas órdenes |
| `pending-orders` | 6 órdenes `PAID` pendientes de despacho (4, 1018, 1020, 1024, 1028, 1030) y las `PENDING_PAYMENT` vigentes |
| `low-stock-products` | Productos publicados agotados (*The Walking Dead, Vol. 1*, *Saga, Vol. 2*) y con stock bajo (≤ 5, p. ej. *Tokyo Ghoul, Vol. 1*) |

Lo que **no** suma en ventas ni en más vendidos: las órdenes 1017 y 1027 (pagadas y luego canceladas con reembolso),
las canceladas por el cliente o expiradas (nunca se pagaron, incluida la 1031 con reembolso por aprobación tardía) y
las `PENDING_PAYMENT`. Los borradores y el producto despublicado no aparecen en stock bajo.

Las `PENDING_PAYMENT` (6, 1021 y 1029) vencen 30 minutos después de la carga: pasado ese plazo `pendingPaymentCount` baja a 0.

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@mangateca.example","password":"Mangateca2026!"}' | jq -r .access_token)
H="Authorization: Bearer $TOKEN"
curl -s -H "$H" 'localhost:8080/api/v1/admin/reports/sales?groupBy=WEEK' | jq .totals
curl -s -H "$H" 'localhost:8080/api/v1/admin/reports/best-sellers?limit=10' | jq .
curl -s -H "$H" 'localhost:8080/api/v1/admin/reports/pending-orders' | jq .
curl -s -H "$H" 'localhost:8080/api/v1/admin/reports/low-stock-products' | jq .
```

`SeedDataIT` cruza las cifras con un cálculo SQL independiente (SC-002).

### Reseñas

Versión semilla `V7` (feature 023). Las reseñas (ids `5eed0000-0011-4000-8000-<n>`) usan compras entregadas de V4 y
dos órdenes `DELIVERED` nuevas de esta versión (`5eed0000-0008-4000-8000-000000002001` y `…002002`, con su historial,
pago aprobado, movimiento de stock y auditoría). Probarlas con las rutas de `quickstart.md` §3.

**Producto P** = *Harry Potter y la piedra filosofal* (`5eed0000-0005-4000-8000-000000000010`), recibido por cuatro
clientes distintos. Resumen esperado: `count` 3, `average` 3.7 (calificaciones 5, 4 y 2), distribución
`5:1, 4:1, 3:0, 2:1, 1:0`; la oculta no cuenta.

| Reseña (id `…`) | Autor | Calificación | Estado | Qué permite probar |
|-----------------|-------|--------------|--------|--------------------|
| `…0011-4000-8000-000000000001` | `lectora@example.com` | 5 | `VISIBLE` | Reseña reciente de una orden nueva |
| `…0011-4000-8000-000000000002` | `cliente02@example.com` | 4 | `VISIBLE`, editada (`edited_at` > `created_at`) | `editedAt` en la lista pública |
| `…0011-4000-8000-000000000003` | `cliente01@example.com` | 2 | `VISIBLE` | Tres calificaciones distintas |
| `…0011-4000-8000-000000000004` | `cliente@mangateca.example` | 1 | `HIDDEN` por `admin@mangateca.example`, motivo «Lenguaje ofensivo» | Moderación: no aparece en la lista pública ni en el resumen; el autor ve el motivo en `GET /users/me/reviews`; el administrador puede volver a mostrarla |

| Escenario | Producto / cuenta | Qué permite probar |
|-----------|-------------------|--------------------|
| Publicado sin reseñas (**Q**) | *One Piece, Vol. 2* (`…0039`) | `rating` con `count` 0 y sin `average` |
| Recibido sin reseñar (**R**) | `cliente@mangateca.example` y *Berserk, Vol. 1* (`…0003`) | Aparece en `GET /users/me/reviewable-products`; crear su reseña (201) |
| Pagado o enviado sin entregar (**S**) | `otaku@example.com` y *Fullmetal Alchemist, Vol. 1* (`…0022`, orden `SHIPPED` `…000003`) | No aparece en «por reseñar» y `POST` responde 409 `review-product-not-received` |

`seed.assert_invariants()` comprueba además `review-author` (autor `CUSTOMER` con una orden `DELIVERED` propia que
contiene el producto), `review-hidden` (ocultación coherente y `hidden_by` ADMIN) y `review-rating` (1..5 y una
reseña por autor y producto). `SeedDataIT` verifica los escenarios y que los resúmenes coinciden con un cálculo SQL
independiente (SC-003).

### Lista de deseos y avisos

Versión semilla `V8` (feature 024) sobre la migración `V14`. Los avisos usan ids
`5eed0000-0012-4000-8000-<n>` (código `0012`, `restock_alert`); los elementos de lista no tienen id propio (su clave es
cliente + producto). Probarlos con las rutas de `specs/024-wishlist-stock-alerts/quickstart.md` §3. Las letras son las
del quickstart.

| Letra | Escenario | Producto / cliente | Qué permite probar |
|-------|-----------|--------------------|--------------------|
| **D** | Producto con stock en una lista | *Berserk, Vol. 1* (`5eed0000-0005-4000-8000-000000000003`) en la lista de `lectora@example.com` | `price` y `available: true` |
| — | Producto agotado en una lista | *The Walking Dead, Vol. 1* (`…0031`, stock 0) en la lista de `lectora@example.com` | `price` presente y `available: false` |
| **U** | Producto despublicado en una lista | *El alquimista* (`…0012`) en la lista de `lectora@example.com` | Sin `price` y `available: false`; añadirlo de nuevo da 404 |
| **X** | Agotado deseado por 2 clientes | *Saga, Vol. 2* (`…0043`, stock 0) en las listas de `cliente01@example.com` y `cliente02@example.com` | Reponer con un ajuste `RESTOCK` genera un aviso por cliente |
| **C** | Cliente con avisos leídos y sin leer | `cliente01@example.com`: 2 sin leer y 1 leído (`5eed0000-0012-4000-8000-000000000001` y `…02` sin leer, `…03` leído) de los productos `…0004`, `…0010` y `…0001`, que hoy tienen stock | Recuento, marcar uno o todos |
| **E** | Cliente con la lista vacía | `otaku@example.com`: sin elementos ni avisos | Página vacía y recuento 0 |
| **Q** | Publicado con stock en ninguna lista | *Harry Potter y la piedra filosofal* (`…0010`) | Añadirlo (204) y consultar la pertenencia |

Cada aviso de `cliente01@example.com` copia la `stock_version` y el instante del último movimiento real de 0 a 1 o
más del producto (se consultan con un `SELECT` en la propia migración, no a mano), y su `created_at` es ese instante.

`seed.assert_invariants()` comprueba además `wishlist-owner` (dueño `CUSTOMER` de cada elemento y aviso),
`wishlist-product` (producto existente y no `DRAFT`), `wishlist-capacity` (máximo 100 elementos por cliente) y
`alert-movement` (cada aviso corresponde a un movimiento con la misma versión, `delta > 0`, `quantity_after - delta = 0` y
el mismo instante). `SeedDataIT` verifica los escenarios.

### Recuperación de cuenta y correos

Versión semilla `V9` (feature 012) sobre la migración `V17`. Los tokens usan ids `5eed0000-0013-4000-8000-<n>` (código
`0013`, `password_recovery_token`). Probarlos con `specs/012-account-recovery/quickstart.md`.

| Escenario | Cuenta | Qué permite probar |
|-----------|--------|--------------------|
| Historial de tokens: usado, expirado e invalidado | `cliente@mangateca.example` y `otaku@example.com` (3 por cuenta, ninguno vigente) | Un token del historial da siempre el error `invalid-recovery-token`; solicitar la recuperación crea el primer token vigente |
| Correo de reposición desactivado | `cliente02@example.com` (desea *Saga, Vol. 2*, agotado) | `GET /api/v1/users/me/restock-email-preference` → `{"enabled": false}`; el aviso en la tienda se genera igual |
| Correo de reposición activado (sin fila) | `cliente01@example.com` (también desea *Saga, Vol. 2*) | Reponer *Saga, Vol. 2* envía correo solo a `cliente01@` |

Los hashes son aleatorios y no existe valor en claro conocido: los tokens semilla son historial, no sirven para
restablecer ninguna contraseña. `restock_email_log` queda vacío.

**Mailpit** (buzón local): con la aplicación en `dev` (`./mvnw spring-boot:run`) y Docker, el servicio `mailpit` del
`compose.yaml` captura todo el correo saliente en <http://localhost:8025> (SMTP en `localhost:1025`); nunca reenvía a
destinatarios reales.

- **Correo de recuperación**: `POST /api/v1/auth/password-recovery-requests` con `{"email": "cliente@mangateca.example"}`
  (202 sin cuerpo). El mensaje aparece en Mailpit con el enlace `http://localhost:5173/reset-password#token=…`; el token
  del enlace va en el cuerpo de `POST /api/v1/auth/password-resets`.
- **Correo de reposición**: como administrador, reponer *Saga, Vol. 2* (`5eed0000-0005-4000-8000-000000000043`) con un
  ajuste `RESTOCK`. Se generan 2 avisos en la tienda (`cliente01@` y `cliente02@`) pero el correo llega solo a
  `cliente01@example.com`, porque `cliente02@` lo desactivó.

`seed.assert_invariants()` comprueba además `recovery-token-live` (como máximo un token sin consumir ni invalidar por
cuenta) y `recovery-token-owner` (ningún token de una cuenta inexistente). `SeedDataIT` verifica los escenarios.

### Pagos asíncronos

Versión semilla `V10` (feature 028) sobre la migración `V18`. Las recepciones de webhook usan ids
`5eed0000-0014-4000-8000-<n>` (código `0014`, `payment_notification`). Probarlos con
`specs/028-payment-gateway-idempotency/quickstart.md`.

| Orden (id `…0008-…`) | Cuenta | Estado e historial | Qué permite probar |
|----------------------|--------|--------------------|--------------------|
| `…000000001029` | `cliente11@example.com` | `PENDING_PAYMENT` (vence a los 30 min) con 1 intento `PENDING` (`…000b-…0031`) | Pago en curso visible al consultar detalle (`paymentAttempts[0].result == PENDING`) |
| `…000000001030` | `cliente12@example.com` | `PAID` con 1 intento `APPROVED` (`…000b-…0032`) y 2 notificaciones (`APPLIED`, `DUPLICATE`) | Pago confirmado vía webhook y registro de notificación duplicada |
| `…000000001031` | `cliente13@example.com` | `CANCELLED` `EXPIRED` con intento `APPROVED` resuelto tras vencer (`…000b-…0033`), reembolso `LATE_APPROVAL` (`…000c-…0003`) y 1 notificación `APPLIED` | Aprobación tardía con reembolso automático `LATE_APPROVAL` |

Tokens de prueba admitidos en `POST /api/v1/orders/{id}/payments` (requiere `Idempotency-Key`):

- `tok_declined`: acepta `202` y luego notifica `DECLINED` (la orden permanece `PENDING_PAYMENT`).
- `tok_timeout`: la pasarela falla con `503 payment-gateway-unavailable` y libera la clave de idempotencia.
- `tok_pending`: acepta `202` y nunca envía notificación (la orden expira al vencer el plazo).
- `tok_duplicate_webhook`: acepta `202` y entrega el webhook `APPROVED` dos veces (`APPLIED` y `DUPLICATE`).
- Cualquier otro token (p. ej. `tok_visa`): acepta `202` y notifica `APPROVED`.

`seed.assert_invariants()` comprueba además `order-payment` (incluyendo un único `PENDING` y aprobaciones tardías con
reembolso `LATE_APPROVAL`), `order-refund` (motivos `ADMIN_CANCELLATION` y `LATE_APPROVAL`) y `payment-notification`
(cada recepción apunta a un intento coherente o es `UNKNOWN`). `SeedDataIT` verifica los escenarios.

### Envío y seguimiento

Versión semilla `V11` (feature 029) sobre la migración `V19`. Las correcciones de despacho usan ids
`5eed0000-0015-4000-8000-<n>` (código `0015`, `shipment_correction`). Configuración por defecto en local: tarifa plana
`mangateca.shipping.flat-rate=3990` CLP y envío gratis desde `mangateca.shipping.free-threshold=50000` CLP
(`MANGATECA_SHIPPING_FLAT_RATE` / `MANGATECA_SHIPPING_FREE_THRESHOLD`).

| Orden (id `…0008-…`) | Cuenta | Estado e historial | Qué permite probar |
|----------------------|--------|--------------------|--------------------|
| `…000000003001` | `cliente14@example.com` | `PENDING_PAYMENT`, envío `3990`, total `13980` | Orden pendiente con costo de envío congelado |
| `…000000003002` | `cliente14@example.com` | `PAID`, envío `3990`, total `13980` | Orden lista para despachar con transportista y guía |
| `…000000003003` | `cliente14@example.com` | `SHIPPED` (`CHILEXPRESS` `CHX-3003001`), envío `3990` | Despacho vigente con Chilexpress y `trackingUrl` |
| `…000000003004` | `cliente15@example.com` | `SHIPPED` (`STARKEN` `STK-3004001`), envío `3990` | Despacho vigente con Starken |
| `…000000003005` | `cliente15@example.com` | `SHIPPED` (`CORREOS_CHILE` `CC-3005001`), envío `3990` | Despacho vigente con Correos de Chile |
| `…000000003006` | `cliente15@example.com` | `SHIPPED` (`BLUE_EXPRESS` `BX-3006001`, corregida desde `CHILEXPRESS` `CHX-3006000`), envío `3990` | Despacho con Blue Express, 1 fila en `shipment_corrections` y 2 entradas `ORDER_SHIPMENT` en auditoría |
| `…000000003007` | `cliente14@example.com` | `DELIVERED` (`CHILEXPRESS` `CHX-3007001`), envío `3990` | Orden entregada con despacho conservado |
| `…000000003008` | `cliente15@example.com` | `DELIVERED` (`STARKEN` `STK-3008001`), subtotal `59940 ≥ 50000`, envío `0` | Envío gratis automático sobre el umbral de `50000` CLP |
| `…000000003009` | `cliente14@example.com` | `CANCELLED` (`ADMIN` desde `PAID`), envío `3990`, reembolso `13980` | Cancelación administrativa con reembolso del total incluyendo envío |

Las órdenes de `V4`, `V7` y `V10` conservan `shipping_cost = 0` y sin despacho previo. `seed.assert_invariants()` valida
además `order-total` (`total = products_subtotal + shipping_cost`), `order-shipment` (despacho coherente con `SHIPPED` y
`DELIVERED`) y `shipment-correction` (correcciones solo sobre órdenes con despacho, cadena contigua y última igual al
despacho vigente). `SeedDataIT` verifica los escenarios.

### Catálogo

El producto despublicado es *El alquimista* (`5eed0000-0005-4000-8000-000000000012`) y los borradores son `…001001` (manga) y `…001002` (cómic).

57 productos (`V2` + `V12`): 54 publicados, 1 despublicado y 2 borradores (`…0000001001`, `…0000001002`); 22 libros, 20
mangas y 15 cómics; 28 con serie (*Berserk* con 3 volúmenes consecutivos). Los datos iniciales provienen de los
JSON del frontend, convertidos una sola vez, ampliados por `V12__catalog_search.sql`.

#### Búsqueda (`V12__catalog_search.sql`)

`V12` incorpora 1 autor (`5eed0000-0002-4000-8000-000000002001`, *Monsterini*), 2 series (`…0000002001` *Monster Rancher*,
`…0000002002` *Dragon Ball*) y 10 productos publicados (`5eed0000-0005-4000-8000-000000002001` a `…2010`), todos con stock
inicial de 10 unidades (`5eed0000-000d-4000-8000-000000009001` a `…9010`):

| ID | Título | Tipo | Papel en las consultas |
|---|---|---|---|
| `…0000002001` | *Monster* | `MANGA` | Nivel 2 para `q=monster` (título exacto normalizado) |
| `…0000002002` | *Monster Hunter Stories* | `MANGA` | Nivel 3 para `q=monster` (título empieza por) |
| `…0000002003` | *El pequeño Monster* | `LIBRO` | Nivel 4 para `q=monster` (palabra completa no inicial en título) |
| `…0000002004` | *Little Monsters* | `COMIC` | Nivel 5 para `q=monster` (fragmento en título) |
| `…0000002005` | *La casa del lago* | `LIBRO` | Nivel 6 para `q=monster` (coincidencia en autor *Monsterini*) |
| `…0000002006` | *Granja de leyendas* | `MANGA` | Nivel 7 para `q=monster` (coincidencia en serie *Monster Rancher*, vol. 1) |
| `…0000002007` | *Noches de feria* | `LIBRO` | Nivel 8 para `q=monster` (palabra completa en sinopsis) |
| `…0000002008` | *Mar abierto* | `LIBRO` | Coincidencia por palabra completa en sinopsis (`q=piratas`) |
| `…0000002009` | *La saga de Freezer* | `MANGA` | Coincidencia multipalabra en serie (`q=dragon ball`, vol. 1 de *Dragon Ball*) |
| `…0000002010` | *Alba sobre la cordillera* | `LIBRO` | Contiene «mañana» en la sinopsis: no aparece en `q=ana` (palabra completa) |

Consultas de ejemplo sobre `GET /api/v1/products`:

| Consulta | Comportamiento y orden esperado |
|---|---|
| `q=monster` | Devuelve los 7 productos en orden de relevancia 2→8: *Monster*, *Monster Hunter Stories*, *El pequeño Monster*, *Little Monsters*, *La casa del lago*, *Granja de leyendas*, *Noches de feria* |
| `q=9781593070205` / `q=978-1593070205` | Nivel 1 (ISBN exacto con o sin guiones): *Berserk, Vol. 1* primero |
| `q=piratas` | Coincidencia de sinopsis: incluye *Mar abierto* y *One Piece, Vol. 1* |
| `q=dragon%20ball` | Coincidencia de serie: *La saga de Freezer* |
| `q=ana` | Devuelve *El diario de Ana Frank*; excluye *Alba sobre la cordillera* («mañana» no es palabra completa) |
| `q=berserc` | Tolerancia a error de escritura (`FR-009`): incluye *Berserk, Vol. 1* entre los 3 primeros resultados |

### Descubrimiento y comercio (034) (`V13__store_discovery_commerce.sql`)

Un único archivo con una sección por historia de la feature 034; cada sección documenta aquí sus escenarios. Envuelve
la función de invariantes de V10 (`seed.assert_invariants_v10()`) y añade las suyas.

| Historia | Escenario | Dónde verlo |
|----------|-----------|-------------|
| US1 | **Ventas de 30 días**: `product_metrics` se recalcula con las órdenes semilla `PAID`/`SHIPPED`/`DELIVERED` pagadas en los últimos 30 días; los productos sin ventas quedan en 0 (p. ej. One Piece, Vol. 1 encabeza `sort=bestSelling`) | `GET /api/v1/products?sort=bestSelling` |
| US1 | **Valoración y mínimo de 3 reseñas**: Harry Potter y la piedra filosofal (3 reseñas, media 3,7) va antes que dos productos con una sola reseña (Cien años de soledad 5,0 y One Piece, Vol. 1 4,0, reseñas `5eed0000-0011-…-00000000300x` de clientes que recibieron el producto); el resto sin reseñas va al final | `GET /api/v1/products?sort=rating` |
| US1 | **Próximo lanzamiento** `5eed0000-0005-4000-8000-000000003001` (`publication_date` = hoy + 20 días) y **Novedad del mes** `…3002` (hoy − 3 días); fechas relativas a `current_date` | `publishedFrom=<mañana>&sort=publicationDate` |
| US1 | **Agotado de la semana** `5eed0000-0005-4000-8000-000000003003`: publicado, stock 0 sin movimientos (`available = false`) | `available=true` lo excluye |
| US2 | **Disponibilidad en la misma página**: *Próximo lanzamiento* (`…3001`) y *Novedad del mes* (`…3002`) con stock 10 y *Agotado de la semana* (`…3003`) en 0 aparecen juntos con `available` `true`, `true` y `false` | `GET /api/v1/products?sort=publicationDate` |
| US2 | **Recuento solo de publicados**: *Borrador de la semana* (`…3004`, `DRAFT`) comparte género con los publicados `…3001`–`…3003` y no entra en `GET /api/v1/product-facets` (`total` y recuento del género no lo cuentan) | `GET /api/v1/product-facets?genreId=5eed0000-0003-4000-8000-000000000002` |
| US3 | **Ficha completa**: el autor Kentaro Miura (`5eed0000-0002-4000-8000-000000000003`) y la editorial VIZ Media (`5eed0000-0001-4000-8000-000000000004`) tienen biografía o descripción e imagen https | `GET /api/v1/authors/5eed0000-0002-4000-8000-000000000003`, `GET /api/v1/publishers/5eed0000-0001-4000-8000-000000000004` |
| US3 | **Ficha vacía**: el autor Eiichiro Oda (`…0004`) y la editorial Dark Horse Comics (`5eed0000-0001-4000-8000-000000000003`) devuelven el nombre con `biography`/`description` e `imageUrl` en `null`, sin error | `GET /api/v1/authors/5eed0000-0002-4000-8000-000000000004` |
| US4 | **Serie con 5 tomos**: *Crónicas del Ámbar* (`5eed0000-0004-4000-8000-000000003001`), tomos `5eed0000-0005-4000-8000-000000003011`–`…3015`, de la autora *Úrsula Ámbar* (`5eed0000-0002-4000-8000-000000003001`); el tomo 3 (`…3013`) relaciona primero los otros 4 tomos por volumen y después *Relatos del Ámbar* (`…3016`, misma autora y género *Fantasía épica*, fuera de la serie), sin más relleno porque ningún otro producto comparte ese género | `GET /api/v1/products/5eed0000-0005-4000-8000-000000003013/related` |
| US4 | **Producto aislado**: *Ñandú: un viaje solitario* (`…3017`) tiene autor (*Ñandú Solitario*), género (*Divulgación ilustrada*) y sin serie propios, así que su lista de relacionados es vacía | `GET /api/v1/products/5eed0000-0005-4000-8000-000000003017/related` |
| US4 | **Sugerencias con tildes**: `q=ambar` o `q=úrsula` encuentran títulos, la serie y la autora sin distinguir acentos; `q=nandu` encuentra el título y el autor del producto aislado | `GET /api/v1/search-suggestions?q=ambar` |
| US5 | **Oferta vigente**: *Relatos del Ámbar* (`5eed0000-0005-4000-8000-000000003016`) a 9.990 (antes 11.990), desde hace 2 días hasta dentro de 30; `price` ya es 9.990 y `offer` trae `previousPrice` y `endsAt` | `GET /api/v1/products?onSale=true`, `GET /api/v1/products/5eed0000-0005-4000-8000-000000003016` |
| US5 | **Oferta futura**: *Ñandú: un viaje solitario* (`…3017`) tendrá 12.990 entre dentro de 10 y 20 días; hoy su `price` es 16.990 y no trae `offer` | `GET /api/v1/admin/products/5eed0000-0005-4000-8000-000000003017/offers` |
| US5 | **Oferta vencida**: *Crónicas del Ámbar, Vol. 5* (`…3015`) tuvo 14.000 hasta hace 10 días; hoy muestra su precio normal sin `offer` | `GET /api/v1/admin/products/5eed0000-0005-4000-8000-000000003015/offers` |
| US6 | **Colección publicada con orden**: «coleccionismo» (`5eed0000-0016-4000-8000-000000000001`, posición 1) lista *Relatos del Ámbar* (`…3016`, con su oferta vigente), *Crónicas del Ámbar, Vol. 1* (`…3011`) y *Agotado de la semana* (`…3003`, `available = false`) en ese orden | `GET /api/v1/collections/coleccionismo` |
| US6 | **Producto retirado de una colección**: «bloque-principal» (`…0016-…0002`, posición 2) incluye 3001, 3002 y el borrador 3004; solo 3001 y 3002 se muestran y 3004 volvería a aparecer si se publicara | `GET /api/v1/collections/bloque-principal` |
| US6 | **Colección en borrador**: «proximamente» (`…0016-…0003`, posición 3) no figura en el listado y su slug responde 404; se publica con `PUT /api/v1/admin/collections/5eed0000-0016-4000-8000-000000000003/status` | `GET /api/v1/collections` (solo 2), `GET /api/v1/admin/collections?status=DRAFT` |
| US8 | **Producto con galería**: *Crónicas del Ámbar, Vol. 1* (`5eed0000-0005-4000-8000-000000003011`) tiene 3 imágenes adicionales con `altText`, en orden; los demás productos devuelven `images: []` | `GET /api/v1/products/5eed0000-0005-4000-8000-000000003011`; se reemplaza con `PUT /api/v1/admin/products/5eed0000-0005-4000-8000-000000003011/images` |
| US7 | **Carrito de invitado vigente**: `5eed0000-000e-4000-8000-000000002001` (sin cuenta) con *One Piece, Vol. 1* ×1 y *Berserk, Vol. 1* ×2; actividad de hace 1 día, así que caduca 29 días después de cargar la semilla. Credencial en claro: `MangatecaSeedGuestCartCredential-0000000001` | `GET /api/v1/guest-carts/current` con la cabecera `Guest-Cart-Token`; se fusiona con `POST /api/v1/carts/me/merges` |
| US7 | **Carrito de invitado caducado**: `5eed0000-000e-4000-8000-000000002002` con *Fullmetal Alchemist, Vol. 1* ×1, sin escrituras desde hace 31 días; responde el mismo 404 que una credencial inventada hasta que el trabajo de limpieza lo borra. Credencial en claro: `MangatecaSeedGuestCartCredential-0000000002` | `GET /api/v1/guest-carts/current` con esa credencial ⇒ 404 |
| US9 | **Suscripción pendiente vigente**: `5eed0000-0017-4000-8000-000000000001` (`pendiente@boletin.example`), la credencial de confirmación vale 6 días más. Confirmación `MangatecaSeedNewsletterPendConfirm-00000000`; baja `MangatecaSeedNewsletterPendUnsub-0000000000` | `POST /api/v1/newsletter-subscription-confirmations {"token": "…"}` ⇒ 204 y queda `CONFIRMED` |
| US9 | **Suscripción pendiente vencida**: `…0017-…0002` (`vencida@boletin.example`), creada hace 9 días; confirmarla responde 404 `newsletter-link-invalid` y borra la fila (el trabajo diario también). Confirmación `MangatecaSeedNewsletterExpConfirm-000000000` | `POST /api/v1/newsletter-subscription-confirmations` ⇒ 404 |
| US9 | **Suscripción confirmada**: `…0017-…0003` (`confirmada@boletin.example`), única que lista el administrador. Baja `MangatecaSeedNewsletterConfUnsub-0000000000` | `GET /api/v1/admin/newsletter-subscriptions` y `POST /api/v1/newsletter-unsubscriptions {"token": "…"}` ⇒ 204 |
| US9 | **Suscripción dada de baja**: `…0017-…0004`, sin correo ni credenciales (FR-028a); no aparece en ningún listado | consulta directa a `newsletter_subscriptions` |
| US10 | **Mensaje de contacto pendiente**: `5eed0000-0018-4000-8000-000000000001` (`marina@contacto.example`), recibido hace 2 días | `GET /api/v1/admin/contact-messages?status=PENDING`; se atiende con `PUT /api/v1/admin/contact-messages/5eed0000-0018-4000-8000-000000000001/status {"status": "HANDLED"}`; el atendido (`…0018-…0002`) se reabre con `{"status": "PENDING"}` |
| US10 | **Mensaje de contacto con cuenta (feature 036)**: el pendiente `…0018-…0001` se escribió con sesión `lectora@` (`userId` = `5eed0000-0006-4000-8000-000000000003`); el atendido `…0018-…0002` trae `userId: null` (sin sesión) | `GET /api/v1/admin/contact-messages` y `GET /api/v1/admin/contact-messages/{id}` |
| US5 | **Oferta en la lista de deseos (feature 036)**: `cliente03@example.com` tiene en su lista *Relatos del Ámbar* (`…3016`) con oferta vigente; el elemento trae `offer` (`salePrice` 9.990, `previousPrice` 11.990, `endsAt`) y los demás elementos no traen `offer` | `GET /api/v1/users/me/wishlist-items` como `cliente03@example.com` |
| US10 | **Mensaje de contacto atendido**: `…0018-…0002` (`tomas@contacto.example`), recibido hace 10 días y atendido hace 9 | `GET /api/v1/admin/contact-messages/5eed0000-0018-4000-8000-000000000002` (`handledAt` informado); repetir el `PUT` no cambia la fecha |
| US11 | **Solicitud de devolución pendiente**: `5eed0000-0019-4000-8000-000000000001` sobre la orden entregada `5eed0000-0008-4000-8000-000000003008` (cliente15@, 6 unidades de One Piece, Vol. 1, entregada hace unos 5 días), 1 unidad, creada hace 4 días | `GET /api/v1/admin/return-requests?status=PENDING`; se decide con `PUT /api/v1/admin/return-requests/5eed0000-0019-4000-8000-000000000001/status {"status": "ACCEPTED"}` |
| US11 | **Solicitud rechazada**: `…0019-…0002`, con el comentario del administrador; sus unidades quedan libres | `GET /api/v1/admin/return-requests/5eed0000-0019-4000-8000-000000000002` |
| US11 | **Solicitud aceptada (esperando recepción)**: `…0019-…0003`; la recepción reembolsa 9.990 y repone 1 unidad | `PUT /api/v1/admin/return-requests/5eed0000-0019-4000-8000-000000000003/receipt` (repetirla responde `REFUNDED` sin otro reembolso ni otra reposición) |
| US11 | **Solicitud reembolsada**: `…0019-…0004`, con `refundGatewayReference` y su movimiento de stock `RETURN` (`5eed0000-000d-4000-8000-000000009801`, con el id de la orden) | `GET /api/v1/admin/products/5eed0000-0005-4000-8000-000000000004/stock-movements` (motivo `RETURN`) |
| US11 | **Solicitud con reembolso fallido**: `…0019-…0005` (`REFUND_FAILED`, 1 fallo, sin stock repuesto) | `PUT /api/v1/admin/return-requests/5eed0000-0019-4000-8000-000000000005/receipt` ⇒ `REFUNDED` sin doble reembolso |
| US11 | **Orden entregada sin solicitudes**: `5eed0000-0008-4000-8000-000000003007` (cliente14@, entregada hace unos 6 días, dentro de los 10 días) para crear una devolución. En la orden `…3008` quedan 2 de las 6 unidades libres: las 4 de las solicitudes no rechazadas están ocupadas | `POST /api/v1/orders/5eed0000-0008-4000-8000-000000003007/return-requests` ⇒ 201 |

Invariante `metrics-coherent`: todo producto tiene su fila de `product_metrics` y coincide con stock, reseñas
visibles y órdenes. Invariante `offers-no-overlap`: ningún producto tiene dos ofertas con periodos solapados.
Invariante `collections-max-50`: ninguna colección tiene más de 50 productos. Invariante `carts-max-50-lines`:
ningún carrito, de cliente o de invitado, tiene más de 50 líneas. Invariantes `return-units`, `return-refund-cap` y
`return-restock`: las unidades devueltas por línea (solicitudes no rechazadas) no superan las compradas y solo en órdenes
entregadas del mismo cliente, lo reembolsado no supera el total pagado y cada solicitud `REFUNDED` tiene su movimiento
`RETURN` (y solo ella). Las galerías (`product_images`) admiten
hasta 10 imágenes por producto por CHECK de posición (0..9) y por la clave `(product_id, position)`.

## Patrón de IDs

`5eed0000-EEEE-4000-8000-NNNNNNNNNNNN`: `EEEE` es el código de entidad y `NNNN…` conserva el `id` del JSON
del frontend (los registros nuevos empiezan en 1001).

| EEEE | Entidad | EEEE | Entidad |
|------|---------|------|---------|
| `0001` | publisher | `0009` | order_line |
| `0002` | author | `000a` | order_status_change |
| `0003` | genre | `000b` | payment_attempt |
| `0004` | series | `000c` | refund |
| `0005` | product | `000d` | stock_movement |
| `0006` | user | `000e` | cart |
| `0007` | shipping_address | `000f` | cart_item |
| `0008` | order | `0010` | admin_audit_entry |
| `0011` | review | `0012` | restock_alert |
| `0013` | password_recovery_token | `0014` | payment_notification |
| `0015` | shipment_correction | `0016` | collection (feature 034) |
| `0017` | newsletter_subscription (feature 034) | `0018` | contact_message (feature 034) |
| `0019` | return_request (feature 034) | | |

Fechas: `now() - interval '…'` repartidas en los 120 días previos; solo `publication_date` es absoluta.

## Mejoras de backend-pendiente (feature 037, V15)

| Escenario | Dato semilla | Cómo verlo |
|---|---|---|
| Tomo anunciado de una serie | Serie **Crónicas del Alba** (`5eed0000-0004-4000-8000-000000000020`) con *Próximo lanzamiento* (`…0005-…3001`, hoy + 20 días) como tomo 1 | `GET /api/v1/series/5eed0000-0004-4000-8000-000000000020` → `nextVolume.productId` = `5eed0000-0005-4000-8000-000000003001` |
| Mover una colección | Colecciones *Coleccionismo* (1), *Bloque principal del inicio* (2) y *Próximamente* (3, borrador), con posiciones únicas | `PUT /api/v1/admin/collections/5eed0000-0016-4000-8000-000000000003/position {"position": 1}` deja *Próximamente* en 1 y desplaza a las otras a 2 y 3 en la misma operación |
| Papel de los autores | *Berserk, Vol. 1* (`…0005-…0003`): Kentaro Miura `STORY_AND_ART`. Producto `…0005-…0024`: autor `…0002-…0025` `STORY` y `…0002-…0026` `ART`. El resto, sin rol | `GET /api/v1/products/5eed0000-0005-4000-8000-000000000024` → `authors[].role` |

## Añadir una versión

1. Crear `src/main/resources/db/seed/V<n>__<descripcion>.sql`; nunca editar una versión aplicada.
2. Usar IDs con el patrón anterior y fechas `now() - interval '…'`.
3. Si hay invariantes nuevas, reemplazar `seed.assert_invariants()` con `CREATE OR REPLACE`.
4. Terminar con `SELECT seed.assert_invariants();`.
5. Añadir los escenarios nuevos a este documento y a las aserciones de cobertura de `SeedDataIT`.

## Semilla y documentación de la API

Cambiar la semilla exige alinear `src/main/resources/openapi/examples/` y `src/main/resources/openapi/walkthroughs.json`
(los ejemplos y recorridos de la documentación pública usan IDs, cuentas y totales de la semilla).
`ApiExamplesSeedIT` y `WalkthroughsIT` fallan si no están alineados; `SeedDataIT` debe seguir pasando.
