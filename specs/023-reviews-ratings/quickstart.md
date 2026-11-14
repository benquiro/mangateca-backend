# Quickstart: Reviews & Ratings

**Feature**: `023-reviews-ratings` | Contrato: [contracts/reviews.yaml](contracts/reviews.yaml)
| Modelo: [data-model.md](data-model.md)

## Prerrequisitos

- Java 25, Docker (PostgreSQL 18 con `docker compose` y Testcontainers).
- Rama `023-reviews-ratings`.

## 1. Build y tests

```bash
./mvnw verify
```

Esperado: compila sin advertencias; pasan `ModularityTests` (módulo `review` con dependencias
`catalog`, `order`, `identity`), los unitarios de `Review` y `ProductRating`, los IT de reseñas
(creación, lectura pública, edición y borrado, moderación, productos por reseñar), la seguridad
(401/403/404 ajeno), `ReviewMigrationIT`, `SeedDataIT` y `ReviewPerformanceIT`.

## 2. Arrancar con semilla

La feature añade la migración `V13` y la versión semilla `V7__reviews.sql`. Una base local que ya
tenía la semilla la recibe al arrancar; si `SeedDataIT` o el arranque fallan por datos previos,
recrear la base (`docs/seed-data.md`, «Restablecer»).

```bash
./mvnw spring-boot:run
login() { curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d "{\"email\":\"$1\",\"password\":\"Mangateca2026!\"}" | jq -r .access_token; }
ADMIN="Authorization: Bearer $(login admin@mangateca.com)"
```

Los IDs y clientes concretos de cada escenario están en `docs/seed-data.md`, sección «Reseñas»
(`P` = producto con varias reseñas, `Q` = producto publicado sin reseñas, `R` = producto recibido
sin reseñar, `S` = producto pagado o enviado sin entregar).

## 3. Escenarios

| # | Petición | Esperado |
|---|----------|----------|
| 1 | `GET /api/v1/products/{P}` (sin token) | `rating` con `count`, `average` (1 decimal) y 5 elementos en `distribution`; la reseña oculta no cuenta. |
| 2 | `GET /api/v1/products?size=100` (sin token) | El elemento de `P` trae `rating.average` y `rating.count` iguales al detalle; `Q` trae `count: 0` sin `average`. |
| 3 | `GET /api/v1/products/{P}/reviews` (sin token) | Solo visibles, más recientes primero, con `authorDisplayName` y `verifiedPurchase: true`, sin `authorId` ni correo; la editada trae `editedAt`. |
| 4 | `GET /api/v1/products/{P}/reviews?sort=rating,asc` | Menor calificación primero; empates por fecha descendente. |
| 5 | Cliente de `R`: `GET /api/v1/users/me/reviewable-products` | Contiene `R` con título, portada y fecha de entrega; no contiene `S` ni productos ya reseñados. |
| 6 | Cliente de `R`: `POST /api/v1/users/me/reviews` `{productId: R, rating: 4, comment: "  Muy buena edición  "}` | 201, `status: VISIBLE`, comentario recortado. `R` sale de «por reseñar» y el `rating.count` de `R` sube a 1. |
| 7 | Repetir el paso 6 | 409 `review-already-exists`. |
| 8 | Cliente de `S`: `POST /api/v1/users/me/reviews` `{productId: S, rating: 5}` | 409 `review-product-not-received`. |
| 9 | `POST /api/v1/users/me/reviews` con `rating: 6` o comentario de 2001 caracteres | 400 con `errors[rating]` o `errors[comment]`. |
| 10 | Cliente de `R`: `PUT /api/v1/users/me/reviews/{id}` `{rating: 5}` | 200 con `editedAt`; `createdAt` igual; el promedio de `R` cambia a 5.0. |
| 11 | Otro cliente: `PUT` o `DELETE /api/v1/users/me/reviews/{id}` del paso 6 | 404. |
| 12 | `$ADMIN`: `PUT /api/v1/admin/reviews/{id}/status` `{status: HIDDEN, reason: "Lenguaje ofensivo"}` | 200 con `hiddenReason`, `hiddenBy`, `hiddenAt`; desaparece de la lista pública y del resumen. |
| 13 | Repetir el paso 12 | 409 `review-status-conflict`. `{status: VISIBLE, reason: "x"}` => 400 en `reason`. |
| 14 | Autor: `GET /api/v1/users/me/reviews` | La reseña aparece `HIDDEN` con `hiddenReason`. `PUT` sobre ella => 409 `review-status-conflict`. |
| 15 | `$ADMIN`: `GET /api/v1/admin/reviews?status=HIDDEN&productId={R}` | Solo esa reseña, con autor (ID y nombre). |
| 16 | `$ADMIN`: `PUT …/status` `{status: VISIBLE}` | 200 sin datos de ocultación; vuelve a la lista pública y al resumen. |
| 17 | Autor: `DELETE /api/v1/users/me/reviews/{id}` | 204; `R` vuelve a «por reseñar» y su `rating.count` baja a 0. |
| 18 | `$ADMIN`: `POST /api/v1/users/me/reviews` · cliente: `GET /api/v1/admin/reviews` · sin token: `GET /api/v1/users/me/reviews` | 403 · 403 · 401. |
| 19 | `GET /api/v1/products/{id-borrador}/reviews` (sin token) | 404. |

## 4. Semilla

```bash
./mvnw verify -Dit.test=SeedDataIT
```

Esperado: la carga completa de la semilla (V1–V7) pasa con `seed.assert_invariants()` ampliado, y
los resúmenes de calificación de la semilla coinciden con un cálculo SQL independiente (SC-003).
