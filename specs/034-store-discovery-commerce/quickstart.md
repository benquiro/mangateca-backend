# Quickstart: validar la feature 034

Guía de validación de punta a punta. Contratos: [contracts/](contracts/). Modelo:
[data-model.md](data-model.md). Datos semilla: [docs/seed-data.md](../../docs/seed-data.md) (sección de la
feature 034).

## Requisitos

- Docker en marcha, Java 25, `./mvnw`.
- Constitución v9.0.0 aprobada (rutas anónimas nuevas, research R13).

```bash
make reset && make up               # esquema V1–V32 y semilla V1–V13
./mvnw spring-boot:run              # perfil dev, semilla activa
export API=http://localhost:8080/api/v1
ADMIN=$(curl -s -X POST $API/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@mangateca.example","password":"Mangateca2026!"}' | jq -r .access_token)
CLIENT=$(curl -s -X POST $API/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"cliente@mangateca.example","password":"Mangateca2026!"}' | jq -r .access_token)
```

## Pruebas automáticas

```bash
./mvnw verify                                        # compila sin advertencias, unitarios, IT, Modulith
./mvnw test -Dtest=SeedDataIT                        # semilla completa V1–V13 (obligatoria antes del commit)
./mvnw test -Dtest=OpenApiContractIT                 # contrato 1.2.0 sin diferencias
```

## Escenarios manuales

| # | Historia | Petición | Resultado esperado |
|---|----------|----------|--------------------|
| 1 | US1 | `GET $API/products?sort=bestSelling&size=5` | productos con ventas de la semilla primero; el de ventas de hace 40 días cuenta 0 |
| 2 | US1 | `GET $API/products?sort=rating` | el producto con ≥ 3 reseñas va antes que el de media 5 con 1 reseña |
| 3 | US1 | `GET "$API/products?publishedFrom=<1.º del mes>&publishedTo=<último día>"` | solo novedades del mes |
| 4 | US1 | `GET $API/products?available=true` | ningún producto con stock 0; `publishedFrom > publishedTo` → 400 |
| 5 | US2 | `GET $API/products` | cada tarjeta trae `available`, coherente con `GET $API/stock-availabilities?productIds=…` |
| 6 | US2 | `GET "$API/product-facets?publisherId=<id>"` y `GET "$API/products?publisherId=<id>"` | `total` = `page.totalElements`; con `genreId` activo, los demás géneros cuentan como si se eligieran ellos |
| 7 | US3 | `GET $API/authors/<id ficha completa>`; `PUT $API/admin/authors/<id>/profile` con `imageUrl: "http://…"` | ficha con biografía, imagen y `publishedTitleCount`; la URL no https → 400 |
| 8 | US4 | `GET "$API/search-suggestions?q=one"`, `?q=o` | hasta 5 por tipo; con 1 carácter, listas vacías |
| 9 | US4 | `GET $API/products/<tomo 3>/related` | otros tomos de la serie, luego autor, luego género; un producto no publicado → 404 |
| 10 | US5 | `GET $API/products?onSale=true` | solo la oferta vigente de la semilla, con `offer.previousPrice` y `offer.endsAt`; `price` = precio de venta |
| 11 | US5 | `POST $API/admin/products/<id>/offers` solapada | 409 `offer-overlap`; `previousPrice <= salePrice` → 400 |
| 12 | US5 | añadir el producto en oferta al carrito de `cliente@` y crear el pedido | carrito y línea del pedido con el precio de venta |
| 13 | US6 | `GET $API/collections`, `GET $API/collections/coleccionismo` | orden por posición; el producto retirado no aparece; la colección en borrador → 404 |
| 14 | US7 | `POST $API/guest-carts` con una línea → guardar `guestCartToken`; `POST $API/carts/me/merges` con `$CLIENT` | carrito del cliente con cantidades sumadas y recortadas a 10; repetir la fusión → 404 |
| 15 | US7 | `GET $API/guest-carts/current` con `Guest-Cart-Token: <inventado>` y con la credencial caducada de la semilla | el mismo 404 en ambos casos |
| 16 | US8 | `GET $API/products/<producto con galería>`; `PUT $API/admin/products/<id>/images` con 11 imágenes | 3 imágenes en orden con `altText`; 11 → 400 |
| 17 | US9 | `POST $API/newsletter-subscriptions` dos veces con el mismo correo | 202 idénticos; un correo de confirmación en Mailpit con enlaces de confirmación y baja |
| 18 | US9 | confirmar con el enlace; dar de baja dos veces | 204; 204 y 204; la fila queda `UNSUBSCRIBED` sin correo |
| 19 | US9 | 6 suscripciones seguidas desde la misma IP | la 6.ª → 429 con `Retry-After` |
| 20 | US10 | `POST $API/contact-messages` con correo mal formado; válido; `PUT $API/admin/contact-messages/<id>/status` | 400 por campo; 201 `PENDING`; `HANDLED` |
| 21 | US11 | `POST $API/orders/<entregada hace < 10 días>/return-requests` | 201 `PENDING`, visible en `GET $API/orders/<id>` |
| 22 | US11 | `PUT $API/admin/return-requests/<id>/status` `ACCEPTED`; `PUT …/receipt` dos veces | `REFUNDED` una sola vez; movimiento `RETURN` en el historial de inventario; stock +N una vez |
| 23 | US11 | solicitud en `REFUND_FAILED` de la semilla → `PUT …/receipt` | `REFUNDED` sin doble reembolso |

## Rendimiento (SC-003)

Simulación Gatling de sugerencias sobre la semilla (feature 025, `load-test/`): p95 < 300 ms.

## Retención y caducidad (reloj fijo en pruebas)

Con `Clock` fijo en los IT: carrito de invitado de 31 días → borrado por la limpieza; suscripción pendiente
de 8 días → enlace 404 y fila borrada; mensaje de contacto de 25 meses → borrado; oferta que termina →
deja de aparecer con `onSale=true` en el instante exacto.
