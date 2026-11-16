# Implementation Plan: Descubrimiento, comercio y fidelización de la tienda

**Branch**: `034-store-discovery-commerce` | **Date**: 2026-11-15 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/034-store-discovery-commerce/spec.md`

**Constitución de referencia**: redactado contra v8.0.0. La enmienda MAJOR **v9.0.0** (principio V, rutas
anónimas nuevas; research R13) se aprobó el 2026-11-15 con ADR-020; US7, US9 y US10 quedan desbloqueadas.
Por decisión del 2026-11-15 la enmienda va en un commit propio dentro de la rama 034, no en un PR aparte
(mismo camino que v7.0.0 en la 012 y v8.0.0 en la 028); Governance pide un PR dedicado, así que la
desviación queda registrada aquí.

## Summary

Once historias sobre la API 1.1.0, todas aditivas (publicación 1.2.0). P1 amplía el listado del catálogo
(más vendidos, mejor valorados, rango de publicación, disponibilidad), añade recuentos por filtro,
sugerencias, relacionados y fichas de autor y editorial. P2 añade ofertas con precio efectivo, colecciones,
carrito sin sesión con fusión al iniciar sesión y galería de imágenes. P3 añade boletín con doble
confirmación, formulario de contacto y solicitudes de devolución con reembolso idempotente.

Decisiones clave (detalle en [research.md](research.md)):

1. **Proyección `product_metrics`** del catálogo (stock, ventas de 30 días, valoración) escrita por los
   módulos dueños del dato, para ordenar y filtrar sin cruzar módulos (R1–R4).
2. **Precio efectivo en un solo punto**: `CatalogProducts.findSaleInfoById`; carrito y pedido no cambian;
   la caché guarda ventanas de oferta y resuelve el precio al servir (R5).
3. **Recuentos** con 5 consultas Criteria que reutilizan `ProductSpecifications` (R6); **sugerencias** por
   prefijo de palabra con `tsquery` e índices GIN de expresión (R7).
4. **Carrito de invitado** en el mismo agregado `Cart`, credencial opaca hasheada en cabecera, fusión por
   `POST /carts/me/merges` (R12).
5. **Enmienda v9.0.0** para las rutas anónimas de carrito, boletín y contacto (R13).
6. **Dos módulos nuevos**, `newsletter` y `contact` (R14, R15).
7. **Devoluciones** en `order`: reembolso guardado en la solicitud, clave de idempotencia estable,
   reposición `RETURN` solo tras el reembolso (R16).
8. **Semilla** `V13__store_discovery_commerce.sql` con cada estado nuevo (R19).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Security 7 `oauth2-resource-server`, Data JPA / Hibernate
7, Validation, Cache + Caffeine, `@Scheduled` + ShedLock), Spring Modulith 2.1.2, MapStruct,
springdoc-openapi, Redis (cuotas y generaciones de caché existentes). **Sin dependencias Maven nuevas.**
Extensión PostgreSQL `btree_gist` (contrib de la imagen oficial).

**Storage**: PostgreSQL 18. Migraciones `V28`–`V32` ([data-model.md](data-model.md)); semilla `db/seed/V13`.
V1–V27 y semilla V1–V12 intactas.

**Testing**: JUnit 5 + AssertJ. Unitarios sin Spring para invariantes (oferta, precio efectivo, fusión de
carritos, transiciones de devolución y de suscripción, tope de reembolso). `@SpringBootTest` +
`RestTestClient` + Testcontainers PostgreSQL `@ServiceConnection` con `Clock` fijo para flujos felices y
seguridad. `@DataJpaTest` para órdenes, recuentos y sugerencias. `SeedDataIT`, `OpenApiContractIT`,
`ModularityTests`. Gatling para SC-003.

**Target Platform**: servidor Linux / contenedor OCI (varias instancias, ADR-016).

**Project Type**: web-service (monolito modular).

**Performance Goals**: sugerencias p95 < 300 ms con la semilla (SC-003); inicio con 4 secciones en 4
consultas (SC-001); página con marca de agotado y recuentos en 2 consultas (SC-002).

**Constraints**: aditivo sobre 1.1.0 (FR-029, SC-007); oferta exacta al segundo pese a la caché de 10 min
(SC-006); reembolso de devolución nunca doble (FR-026b); respuestas sin revelar correos ni carritos
(FR-028); sin PII en registros.

**Scale/Scope**: 41 operaciones HTTP nuevas (19 públicas o de cliente, 22 de administración) y 3
ampliadas (`listProducts`, `getProduct`, `getOrder`), 9 tablas nuevas y 3 ampliadas (`authors`,
`publishers`, `carts`), 5 migraciones, 2 módulos nuevos, 2 fachadas y 1 puerto nuevos, 3 cuotas,
3 trabajos programados, 0 dependencias nuevas, 1 enmienda MAJOR, 1 ADR.

No quedan «NEEDS CLARIFICATION».

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Redactado contra v8.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Cambios en `catalog`, `cart`, `order`, `inventory`, `review`, `platform`; módulos nuevos `newsletter` y `contact` | ✅ |
| I | Sin acceso a tipos internos de otro módulo | Proyección `product_metrics` escrita vía la fachada `catalog.ProductMetrics`; ventas vía el puerto `catalog.RecentProductSales` (como `ProductRatings`); `inventory.InventoryReturns` nueva (R1, R16) | ✅ |
| I | Límites verificados con Modulith | Dependencias nuevas solo `newsletter → mail, platform::security` (el limitador vive en ese named interface) y `contact → platform`; `ModularityTests` | ✅ |
| II | Invariantes en el dominio | `ProductOffer` (precios, periodo), `Cart.absorb`, `ReturnRequest` (transiciones, cantidades), `Order` (tope de reembolso), `NewsletterSubscription` (estados); `CHECK` y exclusión en BD como respaldo | ✅ |
| II | Dinero con `BigDecimal`/`Money` | Precios de oferta e importes de reembolso como `Money` | ✅ |
| III | Sin dependencias nuevas; APIs estables | `btree_gist` es contrib de PostgreSQL; entity join de JPA 3.2 estable | ✅ |
| III | DTO, comandos, eventos y VO como `record` | Todos los DTO, `MergeResult`, `SaleInfo` ampliado, comandos de devolución | ✅ |
| III | Lombok solo en entidades, sin `@Data` | Entidades nuevas con `@Getter` | ✅ |
| IV | Flyway versionado | `V28`–`V32` nuevas; ninguna aplicada se modifica; `stock_movements_reason_ck` se reemplaza en `V32` | ✅ |
| IV | Sin N+1 | Métricas y valoraciones por lote de ids de la página; imágenes, devoluciones y productos de colección por una consulta por agregado | ✅ |
| IV | `@Transactional` en aplicación, `readOnly` en consultas | Servicios nuevos; el reembolso usa TX1 / llamada / TX2 como `AdminOrderService` | ✅ |
| IV | Rutas plurales; propiedades únicas como sub-recurso | `/product-facets`, `/search-suggestions`, `/guest-carts`, `/carts/me/merges`, `/newsletter-subscriptions`, `/newsletter-subscription-confirmations`, `/newsletter-unsubscriptions`, `/contact-messages`, `/return-requests`; sub-recursos `profile`, `status`, `receipt`. `current` identifica un único carrito como `me` | ✅ |
| IV | `ProblemDetail` unificado (ADR-019) | Tipos nuevos: `offer-overlap`, `collection-slug-taken`, `newsletter-link-invalid`, `order-not-delivered`, `return-window-closed`, `return-units-unavailable`, `return-request-state`, `refund-failed` | ✅ |
| IV | Listados paginados con máximo | Colecciones, boletín, contacto y devoluciones paginados (máx. 100 por página, 500 páginas); relacionados ≤ 12, sugerencias ≤ 5 por tipo, productos de colección ≤ 50 | ✅ |
| IV | JSpecify | Paquetes nuevos con `package-info.java` `@NullMarked` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | Rutas de admin con `ADMIN` en la cadena y en el método; fusión con `CUSTOMER`; devolución con propiedad del pedido desde el `sub` (anti IDOR) | ✅ |
| V | Acceso anónimo solo en la lista cerrada | Fichas, recuentos, sugerencias, relacionados y colecciones son lectura de catálogo. Carrito de invitado, boletín y contacto **no están en la lista** → enmienda v9.0.0 (R13) | ✅ v9.0.0 |
| V | Solo JWT (+ recolector y pasarela) como autenticación | La credencial del carrito de invitado no crea `Authentication` ni concede rol; la enmienda lo declara explícitamente (R13) | ✅ v9.0.0 |
| VI | Tests obligatorios | (1) Modulith + arranque; (2) unitarios de oferta, precio efectivo, fusión, devolución, tope y suscripción; (3) seguridad: admin sin rol, devolución de otro cliente (404), carrito con credencial ajena (404), sin token en `/carts/me/merges`; (4) flujos felices de carrito de invitado + fusión y de pedido con oferta | ✅ |
| VI | Testcontainers; mocks solo en I/O | PostgreSQL real; pasarela simulada, `EmailSender` y `Clock` como fronteras | ✅ |
| VI | Cero advertencias | Sin cambios en el compilador | ✅ |
| VII | Sin interfaces especulativas | Única interfaz nueva: el puerto `RecentProductSales` (excepción 1: frontera de módulo). `ProductMetrics` e `InventoryReturns` son fachadas públicas concretas | ✅ |
| VII | Variantes cerradas con enum/`sealed` | Estados y motivos como enum; `MergeResult` record | ✅ |
| VII | Sin requisitos no pedidos | Sin envío de campañas, sin «también compraron», sin cupones ni preventa, sin subida de archivos, sin correo de avisos de devolución | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | Secretos por entorno | Sin secretos nuevos (credenciales generadas, guardadas como hash) | ✅ |
| Hig. | DTO con `@Valid` | Todas las entradas nuevas; cabecera `Guest-Cart-Token` validada antes de la aplicación | ✅ |
| Hig. | Sin PII en logs; métricas finitas | Ni correos, ni nombres, ni mensajes, ni credenciales en registros; `EmailType` y cuotas como dimensiones finitas | ✅ |
| DoD | OpenAPI | [contracts/](contracts/); ejemplos por `operationId`; publicación 1.2.0 (R20) | ✅ |
| Semilla | CLAUDE.md (desde la feature 011) | `V13` con cada estado y flujo nuevo, `docs/seed-data.md` ampliado, `SeedDataIT` verde antes del commit (R19) | ✅ |

**Resultado pre-Phase 0**: PASS condicionado. La única desviación (V, rutas anónimas nuevas y credencial
de carrito) la prevé la spec (US7, US9, US10, FR-017, FR-021, FR-024) y se resuelve con la enmienda MAJOR
v9.0.0 y ADR-020, no reinterpretando la regla. Hasta que la enmienda se apruebe, solo pueden
implementarse US1–US6, US8 y US11.

**Estado de la enmienda**: v9.0.0 aprobada el 2026-11-15 (ADR-020); la desviación queda resuelta y
las once historias pueden implementarse.

**Resultado post-Phase 1**: igual. El diseño no añade desviaciones. Cambios de comportamiento existente,
todos pedidos por la spec: `price` refleja la oferta vigente (FR-014a), y `minPrice`/`maxPrice` y
`sort=price` usan el precio efectivo.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Proyección `product_metrics` | Ordenar y filtrar por stock, ventas y valoración en SQL sin que `catalog` lea tablas de otros módulos (FR-001, FR-002, FR-004) | Subconsultas sobre `stock_levels`, `orders`, `reviews` (rompe I); columnas en `products` (choca con `@Version`) | 1 tabla, 1 fachada, 3 escritores por columna |
| Puerto `RecentProductSales` + trabajo horario | Ventas de 30 días sin dependencia `catalog → order` | Calcular en cada consulta (cruza módulos y es caro) | 1 interfaz, 1 trabajo; retraso ≤ 1 h permitido |
| Precio efectivo en `findSaleInfoById` | Mismo precio en catálogo, carrito y pedido (FR-014a) sin tocar carrito ni pedido | Cambiar `products.price` con un trabajo (viola FR-014) | Una consulta de oferta vigente por lectura de precio |
| Ventanas de oferta en la caché + exclusión de consultas por precio | SC-006 exacto con TTL de 10 min | Época de ofertas en la clave (estado compartido entre instancias); quitar la caché | Las consultas `onSale`, rango de precio y orden por precio van a BD |
| Exclusión `btree_gist` | Sin solapes ante altas concurrentes (edge case) | Solo comprobación en la aplicación (carrera entre dos administradores) | 1 extensión de PostgreSQL |
| Carrito de invitado en el mismo agregado | Mismas reglas sin duplicar (FR-017) | Tablas propias de invitado | `customer_id` admite nulos + `CHECK` de dueño único |
| `CartLines` y `CartSummarizer` (clases internas de `cart.application`) | Reglas de línea y cálculo del carrito compartidos entre `CartService`/`CartQueryService` (`CUSTOMER`, con `@PreAuthorize`) y `GuestCartService` (anónimo) sin duplicarlos | Copiar la lógica en `GuestCartService`; quitar `@PreAuthorize` de los servicios del cliente (debilita la feature 006) | 2 clases package-private sin autorización propia: solo se inyectan dentro del módulo |
| Endpoint de fusión en vez de campo en `login` | `identity` no depende de `cart` y `login` no publica eventos | Credencial en el cuerpo de `login`/`register` | El frontend hace una llamada más tras iniciar sesión |
| Reembolso de devolución en la propia solicitud | `refunds` solo admite un reembolso por pedido (`UNIQUE`) | Quitar las restricciones de `refunds` (debilita la feature 008) | 3 columnas en `return_requests` |
| Sub-recurso `profile` de autor y editorial | Un cliente 1.1.0 borraría la biografía con el `PUT` existente (FR-029) | Ampliar el `PUT` existente | 2 rutas más |
| Dos módulos nuevos | Boletín y contacto cambian por razones distintas y no comparten datos | Un módulo «engagement» | 2 paquetes con su cadena de seguridad |

## Project Structure

### Documentation (this feature)

```text
specs/034-store-discovery-commerce/
├── plan.md                    # Este archivo
├── research.md                # Phase 0 (R1–R20)
├── data-model.md              # Phase 1
├── quickstart.md              # Phase 1
├── contracts/
│   ├── catalog.yaml           # listado, recuentos, sugerencias, relacionados, fichas, colecciones, ofertas, galería
│   ├── guest-carts.yaml       # carrito de invitado y fusión
│   ├── newsletter-contact.yaml
│   └── returns.yaml           # solicitudes de devolución y recepción
├── checklists/requirements.md
└── tasks.md                   # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
.specify/memory/constitution.md                    # enmienda v9.0.0 (aprobada 2026-11-15)
docs/adr/ADR-020-guest-carts-and-public-forms.md   # credencial de invitado, formularios anónimos, cuotas
docs/seed-data.md                                  # + sección «Descubrimiento y comercio (034)»
docs/api/                                          # contrato regenerado; publicación 1.2.0
src/main/resources/
├── application.yaml                               # cron de ventas, limpiezas de boletín y contacto
├── db/migration/V28__catalog_discovery.sql … V32__return_requests.sql
├── db/seed/V13__store_discovery_commerce.sql
└── openapi/examples/*.json                        # ejemplos por operationId nuevos
src/main/java/com/mangateca/api/
├── catalog/
│   ├── ProductMetrics.java, RecentProductSales.java      # fachada y puerto públicos
│   ├── domain/         # ProductMetric, ProductOffer, ProductImage, Collection, CollectionProduct,
│   │                   # ProductSpecifications (+ filtros), ProductSuggestionRepository
│   ├── application/    # ProductFacetService, SearchSuggestionService, RelatedProductService,
│   │                   # OfferAdminService, CollectionService, CollectionAdminService,
│   │                   # ClassificationProfileService, ProductImageAdminService, CatalogCache (+ regiones)
│   ├── scheduling/     # ProductSalesRefreshJob
│   ├── config/         # CatalogSecurityConfiguration (+ rutas públicas)
│   └── web/            # ProductSearchRequest (+ parámetros), controladores nuevos y DTO
├── cart/
│   ├── domain/         # Cart (dueño cliente o invitado, absorb), GuestCartToken
│   ├── application/    # GuestCartService, CartMergeService
│   ├── scheduling/     # AbandonedCartCleanupJob (+ regla de invitado)
│   ├── config/         # cadena de seguridad de /guest-carts
│   └── web/            # GuestCartController, CartMergeController
├── order/
│   ├── domain/         # ReturnRequest, ReturnRequestLine, ReturnReason, ReturnStatus, Order (+ tope)
│   ├── application/    # ReturnRequestService, AdminReturnRequestService,
│   │                   # reporting/RecentProductSalesAdapter (implementa el puerto del catálogo)
│   └── web/            # ReturnRequestController, AdminReturnRequestController, OrderDetailResponse (+ returnRequests)
├── inventory/
│   ├── InventoryReturns.java                     # fachada pública
│   └── domain/MovementReason (+ RETURN); actualización de ProductMetrics en cada cambio de quantity
├── review/application/                           # actualiza ProductMetrics al cambiar reseñas
├── newsletter/        # módulo nuevo: domain, application, scheduling, config, web
├── contact/           # módulo nuevo: domain, application, scheduling, config, web
├── mail/EmailType (+ NEWSLETTER_CONFIRMATION), FrontendLinks (+ enlaces de boletín)
└── platform/security/Quota (+ GUEST_CART_CREATION, NEWSLETTER, CONTACT)
src/test/java/com/mangateca/api/...               # por módulo, ver Testing
load-test/                                        # simulación de sugerencias (SC-003)
```

**Structure Decision**: monolito modular existente; cada cambio vive en el módulo dueño del dato, y los
dos módulos nuevos siguen el layout `domain`/`application`/`scheduling`/`config`/`web` de `cart`.

## Escenarios semilla (CLAUDE.md)

`db/seed/V13__store_discovery_commerce.sql` añade los escenarios de [research.md R19](research.md#r19-datos-semilla-fr-030-claudemd):
ventas recientes y antiguas, valoraciones por encima y por debajo del mínimo, próximos lanzamientos,
ofertas vigente/futura/vencida, colecciones publicada/borrador/con producto retirado, fichas completa y
vacía, galería, carritos de invitado vigente y caducado, suscripciones pendiente/caducada/confirmada/dada
de baja, contacto pendiente/atendido y devoluciones en los cinco estados. `seed.assert_invariants()` se
amplía; `docs/seed-data.md` documenta credenciales e ids.

## Orden de entrega sugerido

1. Enmienda v9.0.0 + ADR-020: aprobadas el 2026-11-15.
2. P1: `V28` + US1, US2 → US3 → US4.
3. P2: `V29` US5 → US6, US8 → `V30` US7 (tras la enmienda).
4. P3: `V31` US9, US10 (tras la enmienda) → `V32` US11.
5. Semilla `V13`, ejemplos OpenAPI y publicación 1.2.0 al cerrar cada fase.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| Rutas anónimas fuera de la lista cerrada de V v8.0.0 (`/guest-carts`, boletín, contacto) — **resuelto por la enmienda v9.0.0 (2026-11-15)** | La spec exige carrito sin sesión, suscripción y contacto para visitantes sin cuenta (FR-017, FR-021, FR-024) | Exigir sesión contradice las historias (es la causa de abandono que US7 corrige); se resuelve con enmienda MAJOR y ADR-020, no como excepción local |
