# Data Model: Reviews & Ratings

**Feature**: 023-reviews-ratings | **Fecha**: 2026-11-12

## Entidad `Review` (módulo `review`, tabla `reviews`)

| Campo Java | Columna | Tipo SQL | Nulable | Regla |
|------------|---------|----------|---------|-------|
| `id` | `id` | `UUID PRIMARY KEY` | no | asignado en Java (`UUID.randomUUID()`) |
| `productId` | `product_id` | `UUID` | no | producto del catálogo; sin FK (R13) |
| `authorId` | `author_id` | `UUID` | no | cuenta CUSTOMER, del `sub` del JWT; sin FK |
| `rating` | `rating` | `SMALLINT` | no | `CHECK (rating BETWEEN 1 AND 5)` |
| `comment` | `comment` | `VARCHAR(2000)` | sí | recortado; nunca vacío: `CHECK (comment IS NULL OR btrim(comment) <> '')` |
| `status` | `status` | `VARCHAR(16)` | no | `CHECK (status IN ('VISIBLE','HIDDEN'))` |
| `createdAt` | `created_at` | `TIMESTAMPTZ` | no | fijado al crear; no cambia al editar |
| `editedAt` | `edited_at` | `TIMESTAMPTZ` | sí | última edición del autor |
| `hiddenReason` | `hidden_reason` | `VARCHAR(500)` | sí | motivo de la ocultación vigente |
| `hiddenBy` | `hidden_by` | `UUID` | sí | administrador que la ocultó; sin FK |
| `hiddenAt` | `hidden_at` | `TIMESTAMPTZ` | sí | fecha de la ocultación vigente |

Restricciones de tabla:

- `reviews_author_product_uk UNIQUE (author_id, product_id)` (FR-003).
- `reviews_hidden_consistency_ck`: `status = 'HIDDEN'` ⇔ `hidden_reason`, `hidden_by` y `hidden_at`
  no nulos; `status = 'VISIBLE'` ⇔ los tres nulos.
- `reviews_edited_after_created_ck CHECK (edited_at IS NULL OR edited_at >= created_at)`.

Índices: ver research R13.

### Invariantes de dominio (Principio II)

`Review` se crea solo con `Review.create(productId, authorId, rating, comment, Instant now)`:

- `rating` en 1..5; `comment` recortado, vacío → `null`, ≤ 2000 caracteres.
- Nace `VISIBLE`, con `createdAt = now`, sin `editedAt` ni datos de ocultación (FR-006).

### Transiciones

```text
             create
               │
               ▼
         ┌──────────┐   hide(reason, adminId, now)   ┌──────────┐
         │ VISIBLE  │ ─────────────────────────────▶ │  HIDDEN  │
         │          │ ◀───────────────────────────── │          │
         └──────────┘            show()              └──────────┘
          │  ▲  edit(rating, comment, now)                │
          │  └── (solo VISIBLE)                           │
          ▼                                               ▼
       delete (autor, definitivo)                    delete (autor, definitivo)
```

| Método | Precondición | Efecto | Violación |
|--------|--------------|--------|-----------|
| `edit(rating, comment, now)` | `VISIBLE` | reemplaza `rating` y `comment`, `editedAt = now`; `createdAt` intacto | `ReviewTransitionException` |
| `hide(reason, adminId, now)` | `VISIBLE`; `reason` recortado de 1..500 | `HIDDEN`, guarda motivo, administrador y fecha | `ReviewTransitionException` |
| `show()` | `HIDDEN` | `VISIBLE`, borra motivo, administrador y fecha (FR-020) | `ReviewTransitionException` |

`ReviewTransitionException` es una excepción de dominio sin estado HTTP (convención de
`OrderTransitionException`); la capa de aplicación la traduce a `ReviewStatusConflictException` (409
`review-status-conflict`). Se lanza antes de modificar ningún campo.
| borrar | ninguna | `DELETE` físico (FR-009) | — |

El estado del producto (FR-004) y la propiedad (FR-007) se comprueban en la capa de aplicación,
no en la entidad.

## Record `catalog.ProductRating` (contrato del puerto `catalog.ProductRatings`)

| Campo | Tipo | Regla |
|-------|------|-------|
| `count` | `long` | reseñas visibles; = suma de `distribution` |
| `average` | `@Nullable BigDecimal` | `sum(stars × n) / count`, escala 1, `HALF_UP`; `null` si `count = 0` |
| `distribution` | `Map<Integer, Long>` | claves exactamente 1..5, valores ≥ 0, inmutable |

Fábricas: `ProductRating.of(Map<Integer, Long> countsByStars)` (clave ausente = 0; clave fuera de
1..5 = `IllegalArgumentException`) y `ProductRating.empty()`. Ejemplo de la spec
(US2-1): visibles 5, 4, 4 → `count = 3`, `average = 4.3`, distribución `{5:1, 4:2, 3:0, 2:0, 1:0}`.

## Tipos públicos nuevos en otros módulos (solo lectura)

| Tipo | Módulo | Firma | Fuente |
|------|--------|-------|--------|
| `ProductRatings` (interfaz, implementada por `review`) | `catalog` | `Map<UUID, ProductRating> findByProductIds(Collection<UUID>)` | `reviews` |
| `CustomerPurchases` | `order` | `boolean hasReceived(UUID customerId, UUID productId)` | `orders`, `order_lines` |
| | | `List<ReceivedProduct> findReceivedProducts(UUID customerId)` | + `order_status_changes` |
| `ReceivedProduct` (record) | `order` | `(UUID productId, Instant lastDeliveredAt)` | |
| `UserDisplayNames` | `identity` | `Map<UUID, String> findByIds(Collection<UUID>)` | `users.display_name` |

Lee sin modificar: `CatalogProducts.findAllById` (título, estado) y `findSaleInfoById` (título,
portada, estado).

## Vistas de lectura (records de aplicación)

| Record | Campos | Uso |
|--------|--------|-----|
| `PublicReview` | `id, rating, comment?, authorDisplayName, createdAt, editedAt?, verifiedPurchase=true` | FR-013 (sin `authorId` ni correo) |
| `MyReview` | `id, productId, productTitle, rating, comment?, createdAt, editedAt?, status, hiddenReason?` | FR-010 |
| `ModeratedReview` | `id, productId, productTitle, authorId, authorDisplayName, rating, comment?, createdAt, editedAt?, status, hiddenReason?, hiddenBy?, hiddenAt?` | FR-018 |
| `ReviewableProduct` | `productId, title, coverUrl, lastDeliveredAt` | FR-023 |

`?` = ausente en JSON (`@JsonInclude(NON_NULL)`, como `CartItemResponse`).

## Cambios en respuestas existentes del catálogo (aditivos)

| Respuesta | Campo nuevo | Contenido |
|-----------|-------------|-----------|
| `ProductSummaryResponse` (`GET /api/v1/products`, `GET /api/v1/series/{id}/volumes`) | `rating` | `{ average?, count }` (FR-015) |
| `ProductDetailResponse` (`GET /api/v1/products/{id}`) | `rating` | `{ average?, count, distribution: [{stars, count} ×5, de 5 a 1] }` (FR-014) |

Ningún campo existente cambia ni se elimina. Las respuestas de administración del catálogo no
cambian.
