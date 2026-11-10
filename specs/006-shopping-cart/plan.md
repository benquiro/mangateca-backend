# Implementation Plan: Shopping Cart

**Branch**: `006-shopping-cart` | **Date**: 2026-11-10 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/006-shopping-cart/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

Carrito persistente por cliente (rol CUSTOMER) en un módulo Spring Modulith nuevo, `cart`, que lee
precio, título, portada y estado de `catalog` y el stock de `inventory` solo por APIs públicas, sin
reservar stock. Precio y disponibilidad se evalúan en cada respuesta.

Decisiones clave (detalle en [research.md](research.md)):

1. **Fronteras**: `catalog` añade `CatalogProducts.findSaleInfoById` → record público
   `ProductSaleInfo`; `inventory` expone su primera API pública, la fachada concreta
   `InventoryStock.quantitiesOf`. `cart` depende de ambos; nadie depende de `cart` (R1).
2. **Rutas**: `/api/v1/carts/me` y `/api/v1/carts/me/items[/{productId}]`; `me` es un segmento
   literal, la identidad sale del `sub` del token (R2, R4).
3. **Autorización antes que validación**: regla de URL `hasRole("CUSTOMER")` para
   `/api/v1/carts/**` en la cadena de `platform` + `@PreAuthorize` en los servicios (R3).
4. **Concurrencia sin versión**: `INSERT … ON CONFLICT DO NOTHING` para crear el carrito y
   `SELECT … FOR UPDATE` sobre la fila del carrito en cada escritura; las reglas se evalúan sobre
   el estado bloqueado (R5).
5. **Dominio**: agregado `Cart` con límites 10/50 y reglas de agregar y fijar; `CartLineStatus` y
   `CartSummary` derivan estado, subtotales y total en `BigDecimal` (R7, R9).
6. **Lectura**: 3 sentencias fijas en una instantánea `REPEATABLE_READ` (R6).
7. **Errores**: 3 tipos 409 propios (`product-out-of-stock`, `cart-insufficient-stock`,
   `cart-full`), 400 con `errors[].field = quantity` y 404 idéntico al del catálogo (R10).
8. **Discrepancia R0 (resuelta)**: los ejemplos de la spec usaban decimales; el catálogo es CLP
   entero. La spec se actualizó a valores CLP (×100).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7, MVC),
Spring Modulith 2.1.2, MapStruct, springdoc-openapi, Lombok (solo entidades). **Sin dependencias
nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V6__create_cart.sql` (V1–V5 intactas).

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring; `@WebMvcTest` con la capa de
aplicación mockeada; `@SpringBootTest` + Testcontainers `@ServiceConnection` para seguridad,
escenarios y concurrencia; `ModularityTests` existente.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: consultar el carrito con 50 líneas en 3 sentencias SQL fijas; cada
escritura añade 1 `FOR UPDATE` y la carga de líneas.

**Constraints**: sin reservas, caché, impuestos ni carrito de invitado (VII, Out of Scope);
contratos de 003, 004 y 005 inmutables (FR-018); CORS ya admite `PUT` y `DELETE`.

**Scale/Scope**: ~10 000 productos; ≤ 50 líneas por carrito; 5 operaciones en 3 rutas; 2 tablas
nuevas; 1 módulo nuevo.

No quedan «NEEDS CLARIFICATION»: la spec tiene 6 clarificaciones y research.md resuelve el resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Módulo vertical `cart/{domain,application,web}` (R1) | ✅ |
| I | Límites verificados con Modulith | `ModularityTests`; `allowedDependencies = {"catalog", "inventory"}`; ni `catalog` ni `inventory` importan `cart` | ✅ |
| I | Solo API pública o eventos entre módulos | `cart` usa `catalog.{CatalogProducts, ProductSaleInfo, ProductStatus}` e `inventory.InventoryStock`. FK a `products` solo en BD (R11) | ✅ |
| I | Terceros como puerto | N/A | — |
| II | Invariantes en el dominio | `Cart` (1..10 por línea, ≤ 50 líneas, sin duplicados, stock al agregar/aumentar), `CartItem` sin setters; respaldo con `CHECK` y únicos en V6 (R7, R11) | ✅ |
| II | Dinero `BigDecimal`/`Money` | `ProductSaleInfo.price`, subtotales y total en `BigDecimal`; `long` solo en el DTO (R9) | ✅ |
| II | Identificadores como VO | IDs como `UUID`, igual que 004/005 | ✅ |
| III | Java 25, Boot 4.1.x, APIs estables | `@Lock(PESSIMISTIC_WRITE)`, `@Modifying @Query(nativeQuery)`, `@EntityGraph`, `@PreAuthorize`: APIs estables | ✅ |
| III | Sin dependencias nuevas sin ADR | Ninguna | ✅ |
| III | DTO, comandos, eventos y VO como `record` | `ProductSaleInfo`, `CartLine`, `CartSummary`, comandos y DTO | ✅ |
| III | Lombok solo en entidades, sin `@Data` | `@Getter` en `Cart` y `CartItem` | ✅ |
| IV | Flyway versionado; migración aplicada inmutable | `V6__create_cart.sql` nueva | ✅ |
| IV | `ddl-auto=validate`, OSIV off | Sin cambios; `SchemaDriftIT` valida las tablas nuevas | ✅ |
| IV | Sin N+1 | Lectura: 3 sentencias fijas; escritura: bloqueo + líneas + 2 lotes (R5, R6) | ✅ |
| IV | `@Transactional` en aplicación; `readOnly` en consultas | `CartQueryService` `readOnly` + `REPEATABLE_READ`; `CartService` `@Transactional`; fachadas nuevas `readOnly` | ✅ |
| IV | Entidades no expuestas; DTO + MapStruct | `CartMapper` (MapStruct) de `CartSummary` a `CartResponse` | ✅ |
| IV | `/api/v1`, colecciones en plural, sin verbos | `carts` e `items` en plural; `me` ocupa la posición del identificador; vaciar = `DELETE` de la colección `items` (R2) | ✅ |
| IV | Un único `@RestControllerAdvice`, `ProblemDetail` | 5 `ErrorResponseException` + 1 de 401; `GlobalExceptionHandler` sin cambios (R10) | ✅ |
| IV | Todo listado paginado con máximo | El carrito no es un listado: es un recurso acotado a 50 líneas (FR-007, Assumptions) | ✅ |
| IV | JSpecify; `Optional`; colecciones nunca `null` | `@NullMarked` en los paquetes nuevos; `unitPrice`/`subtotal` `@Nullable`; repos con `Optional` | ✅ |
| V | JWT nativo | Sin cambios de mecanismo | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/carts/**` `hasRole("CUSTOMER")` en el filtro (403 antes del cuerpo) + `@PreAuthorize` en servicios (R3) | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva; el invitado recibe 401 | ✅ |
| V | Anti IDOR/BOLA; identidad del token | `customerId = sub`; ninguna ruta ni cuerpo acepta ID de carrito o usuario (R4) | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests`; (2) `CartTests`, `CartLineStatusTests`, `CartSummaryTests` sin Spring; (3) 401/403 y aislamiento entre clientes; (4) flujo feliz de cada endpoint (carrito es endpoint crítico). Más un test por escenario de la spec (R12) | ✅ |
| VI | Testcontainers; sin H2 | `TestcontainersConfiguration` existente | ✅ |
| VI | Mocks solo en I/O y aplicación en `@WebMvcTest` | Servicios mockeados en `CartControllerTests`; dominio y records reales | ✅ |
| VI | Cero advertencias | Toolchain sin cambios | ✅ |
| VII | Sin interfaces especulativas | `InventoryStock` y `CatalogProducts` clases concretas; interfaces solo de Spring Data | ✅ |
| VII | Sin patrones GoF por defecto | `enum` con fábrica estática para el estado de línea | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| VII | Sin requisitos no pedidos | Sin reservas, expiración, fusión de carritos, impuestos ni avisos | ✅ |
| Hig. | DTO de entrada con `@Valid` | `AddCartItemRequest` y `SetCartItemQuantityRequest` con `@Valid` | ✅ |
| Hig. | CORS explícito; sin PII en logs | CORS sin cambios; ningún log con `sub` ni cuerpos | ✅ |
| DoD | spec/plan/tasks aprobados; OpenAPI | [contracts/openapi.yaml](contracts/openapi.yaml) a contrastar con `/v3/api-docs` (T039); [tasks.md](tasks.md) generado | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade una API pública
mínima a `catalog` y la primera de `inventory`, una línea de autorización en `platform`, ninguna
dependencia, ningún advice y ninguna ruta anónima.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| `ProductSaleInfo` + `findSaleInfoById` | `cart` necesita precio y portada sin tocar repositorios de `catalog` (I) | Ampliar `ProductSnapshot` (engorda la consulta del listado de stocks de la 005) | 1 record público + 1 proyección + 1 consulta |
| Fachada `InventoryStock` (clase concreta) | Cantidad de stock por producto para AGOTADO vs STOCK_INSUFICIENTE (FR-009) | Reusar `StockAvailabilityService` (booleano, interno) | 1 clase, 1 método |
| Regla de URL en `platform` | 403 a ADMIN antes de validar el cuerpo (FR-016) | Cadena propia en `cart` (duplica resource server e importa internos de `platform`) | `platform` conoce un prefijo de ruta (R3) |
| `INSERT … ON CONFLICT` + `FOR UPDATE` | Atomicidad sin versión (Clarify 3); límites sobre el estado vigente; primera creación concurrente sin 500 | `@Version` (conflictos que la spec prohíbe); `UPSERT` aritmético (no evalúa límites) | 1 consulta nativa; escrituras del mismo cliente serializadas (R5) |
| Columna `position` | Orden estable del primer agregado aun con `Clock` fijo (FR-008) | Solo `added_at` (empates) | 1 columna `INTEGER` + único (R8) |
| `REPEATABLE_READ` en la lectura | Catálogo + stock + líneas en una instantánea | `READ COMMITTED` (respuestas mezcladas ante cambios concurrentes) | Ninguno en PostgreSQL para solo lectura |
| `CartQueryService` + `CartService` | Lectura `readOnly`/`REPEATABLE_READ` vs escritura con bloqueo | Un servicio con dos políticas transaccionales por método | 2 clases |
| 5 `ErrorResponseException` + `CartTokenException` | Tipos 409 distintos (FR-017), 400 de dominio con `errors`, 404 idéntico, 401 por `sub` inválido | Reusar excepciones de `catalog`/`inventory` (internas; tipo repetido) | 6 clases triviales (R10) |
| Errores de dominio + traducción en el servicio | El dominio no conoce HTTP | Que `Cart` lance `ErrorResponseException` | 1 `sealed` de excepciones de dominio + 1 `switch` |
| `CartTokenException` copiada de `AdminTokenException` | 401 limpio con `sub` inválido sin importar internos de `inventory` | Importar la de `inventory.web` | ~20 líneas duplicadas |

## Project Structure

### Documentation (this feature)

```text
specs/006-shopping-cart/
├── plan.md              # Este archivo
├── research.md          # Phase 0 (R0: discrepancia de decimales)
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── openapi.yaml     # Phase 1: 3 rutas, 5 operaciones
├── checklists/
│   └── requirements.md  # /speckit-specify
└── tasks.md             # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V6__create_cart.sql    # nuevo

src/main/java/com/mangateca/api/
├── platform/security/SecurityConfiguration.java       # modificado: /api/v1/carts/** hasRole CUSTOMER
├── catalog/
│   ├── ProductSaleInfo.java                           # nuevo (API pública)
│   ├── CatalogProducts.java                           # modificado: findSaleInfoById
│   ├── domain/ProductSaleHeader.java                  # nuevo (proyección interna)
│   └── domain/ProductRepository.java                  # modificado: findSaleInfoByIdIn
├── inventory/
│   └── InventoryStock.java                            # nuevo (fachada pública)
└── cart/
    ├── package-info.java                              # @ApplicationModule(allowedDependencies = {"catalog", "inventory"})
    ├── domain/
    │   ├── Cart.java, CartItem.java, CartLineStatus.java
    │   ├── CartRuleViolation.java                     # sealed: LineQuantityExceeded, OutOfStock, InsufficientStock, CartFull, LineNotFound
    │   ├── CartRepository.java                        # insertIfAbsent, findByCustomerId (FOR UPDATE), findWithItemsByCustomerId
    │   └── package-info.java
    ├── application/
    │   ├── CartQueryService.java, CartService.java
    │   ├── CartLine.java, CartSummary.java, AddCartItemCommand.java
    │   ├── CartNotFoundException.java, ProductOutOfStockException.java,
    │   │   CartInsufficientStockException.java, CartFullException.java, CartLineQuantityException.java
    │   └── package-info.java
    └── web/
        ├── CartController.java                        # /api/v1/carts/me, /items, /items/{productId}
        ├── AddCartItemRequest.java, SetCartItemQuantityRequest.java
        ├── CartResponse.java, CartItemResponse.java, CartMapper.java
        ├── CartTokenException.java
        └── package-info.java

src/test/java/com/mangateca/api/
├── persistence/CartMigrationIT.java                   # nuevo
└── cart/
    ├── support/CartTestData.java                      # nuevo: productos publicados con precio y stock
    ├── domain/  (CartTests, CartLineStatusTests, CartSummaryTests)
    ├── web/     (CartControllerTests)
    └── *IT      (CartSecurityIT, CartAddIT, CartViewIT, CartModifyIT, CartPersistenceIT,
                  CartConcurrencyIT)
```

**Structure Decision**: módulo vertical nuevo con la organización de `inventory`. Sin `cart.config`:
no hay propiedades ni cadena de seguridad propias (R3).

### Archivos existentes de 001–005 que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `platform/security/SecurityConfiguration.java` | 001 | `.requestMatchers("/api/v1/carts/**").hasRole("CUSTOMER")` antes de `anyRequest()` | No (rutas nuevas) |
| `catalog/CatalogProducts.java` | 005 | Método `findSaleInfoById` | No |
| `catalog/domain/ProductRepository.java` | 003/004 | 1 consulta nueva de solo lectura | No |
| `src/test/.../persistence/FlywayMigrationIT.java` | 001 | Añade `carts` y `cart_items` a la lista exacta de tablas y actualiza su `@DisplayName` | No (excepción de SC-007) |

No cambian: `GlobalExceptionHandler`, `CatalogSecurityConfiguration`,
`InventorySecurityConfiguration`, V1–V5, los servicios de `inventory` y ningún otro test de 001–005
en sus aserciones (SC-007).

## Complexity Tracking

Sin violaciones de la Constitución que justificar. La regla de URL en `platform`, las dos APIs
públicas nuevas y el bloqueo pesimista están en la tabla de trade-offs y en research (R1, R3, R5).
