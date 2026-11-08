# Implementation Plan: Inventory

**Branch**: `005-inventory` | **Date**: 2026-11-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/005-inventory/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

Stock por producto con ajustes trazables, historial, stock bajo y disponibilidad pública sin
cantidades, en un módulo Spring Modulith nuevo, `inventory`, que depende de `catalog` solo por una
API pública mínima (primera de `catalog`). La spec y sus Clarifications prevalecen sobre el plan
pedido; los 4 conflictos se resolvieron con el usuario (research R0).

Decisiones clave (detalle en [research.md](research.md)):

1. **Frontera de módulo**: `catalog` publica `ProductCreated(productId, occurredAt)` al crear un
   producto y expone la fachada concreta `CatalogProducts` (`findAllById` → `ProductSnapshot` con
   id, título, estado y `createdAt`; `findIdsByStatus`) más el `enum` público `ProductStatus`.
   `catalog` no conoce `inventory` (R1, R2).
2. **Fila de stock**: un `@ApplicationModuleListener` asíncrono crea la fila con
   `INSERT … ON CONFLICT DO NOTHING` en una transacción propia y `updated_at = createdAt` del
   producto; si el borrador ya se eliminó, el evento se completa sin error. Mientras no exista,
   las lecturas responden stock 0 y el primer ajuste la crea. V5 crea las de los productos
   existentes (R3, R4).
3. **FK con cascada hacia `products`**: cumple FR-012 (stock e historial desaparecen con el
   borrador, en la misma sentencia) sin que `catalog` cambie su borrado y sin acceso Java a
   `catalog` (R4).
4. **Dominio**: `StockLevel.adjust` valida signo por motivo, límite ±100 000 y resultado ≥ 0, y
   devuelve el `StockMovement` inmutable. Motivos en un `enum` con `switch` (R5).
5. **Concurrencia**: `@Version` + comparación explícita + `flush` en el servicio, como la 004; la
   versión se comprueba antes que el stock suficiente. `stock_movements.stock_version` con
   `UNIQUE (product_id, stock_version)` da el orden estricto del historial y prueba que no se
   pierde ningún ajuste (R6, R7).
6. **Listado de stocks**: filtro por estado con los IDs que da la fachada, ligados como un solo
   parámetro de texto convertido a `uuid[]` en una consulta nativa, y página por `(quantity, product_id)`; título y estado en
   una sola lectura en lote; todo en una instantánea `REPEATABLE_READ` (R8, R14).
7. **Disponibilidad**: `GET /api/v1/stock-availabilities?productIds=…` anónimo en una cadena propia
   `@Order(3)`, solo productos publicados, en el orden de la petición, sin cantidades (R9).
8. **Quién ajusta**: `sub` y el claim nuevo `email` del access token (cambio pequeño en `identity`)
   (R10).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7, MVC),
Spring Modulith 2.1.2 (`spring-modulith-starter-jdbc`, eventos en `event_publication` de V1),
MapStruct, springdoc-openapi, Lombok (solo entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V5__create_inventory.sql` (V1–V4 intactas).

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring; `@WebMvcTest` con la capa de
aplicación mockeada; `@SpringBootTest` + Testcontainers `@ServiceConnection` para seguridad,
escenarios, concurrencia, cascada, migración y listener (espera con `Scenario` de
`spring-modulith-starter-test`, ya en el `pom.xml`); `ModularityTests` existente.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-004: la disponibilidad de 100 productos en 1 petición con 2 sentencias
SQL fijas. SC-001: la siguiente consulta refleja el ajuste (sin caché, escritura síncrona).

**Constraints**: sin caché, reservas, notificaciones ni bodegas (VII); contratos de 003 y 004
inmutables (FR-021); CORS solo admite `Authorization` y `Content-Type`; versión en el cuerpo.

**Scale/Scope**: ~10 000 productos (escala de la 004); 5 operaciones en 4 rutas; 2 tablas nuevas,
1 índice nuevo (`stock_levels_quantity_idx`) además de PK y único; 1 módulo nuevo.

No quedan «NEEDS CLARIFICATION»: la spec tiene 5 clarificaciones, R0 cierra los 4 conflictos con el
usuario y el resto lo resuelve research.md.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Módulo vertical `inventory/{domain,application,web,config}` (R1) | ✅ |
| I | Límites verificados con Modulith | `ModularityTests` existente; `allowedDependencies = "catalog"`; `catalog` no importa `inventory` (sin ciclos) | ✅ |
| I | Solo API pública o eventos entre módulos | `inventory` usa solo `catalog.{ProductCreated, ProductStatus, ProductSnapshot, CatalogProducts}`. La FK a `products` es una restricción de la BD, sin tipos ni SQL de `catalog` en Java (R4) | ✅ |
| I | Terceros como puerto | N/A | — |
| II | Invariantes en el dominio | `StockLevel.adjust` (≥ 0, signo por motivo, ≠ 0, ±100 000), `StockMovement` sin setters con nota normalizada, `AdminRef` y `InventoryProperties` validados en el constructor; respaldo con `CHECK` en V5 (R5, R13) | ✅ |
| II | Dinero `BigDecimal`/`Money` | N/A: cantidades enteras de unidades | — |
| II | Identificadores como VO | IDs de producto como `UUID`, igual que la 004; ningún identificador de negocio nuevo | ✅ |
| III | Java 25, Boot 4.1.x, APIs estables | `@ApplicationModuleListener`, `@EnableScenarios`/`Scenario`, `@Version`, `@Query(nativeQuery)`, `@ConfigurationProperties` de record: APIs estables. Revisado con `javap -v`: ninguna lleva `@Incubating` ni `@Deprecated`; se descartó `HibernateCriteriaBuilder.arrayContains` por ser `@Incubating` (R8) | ✅ |
| III | Sin dependencias nuevas sin ADR | Ninguna | ✅ |
| III | DTO, comandos, eventos y VO como `record` | `ProductCreated`, `ProductSnapshot`, `ProductHeader`, `AdminRef`, `StockAdjustmentCommand`, vistas de aplicación, todos los DTO, `InventoryProperties` | ✅ |
| III | Lombok solo en entidades, sin `@Data` | `@Getter` en `StockLevel` y `StockMovement` | ✅ |
| IV | Flyway versionado; migración aplicada inmutable | `V5__create_inventory.sql` nueva; V1–V4 sin tocar | ✅ |
| IV | `ddl-auto=validate`, OSIV off | Sin cambios; `SchemaDriftIT` valida las tablas nuevas | ✅ |
| IV | Sin N+1 | Listado: página + `count` + 1 lote de la fachada (+1 por estado); disponibilidad: 2 sentencias; historial: 2 (R8, R9) | ✅ |
| IV | `@Transactional` en aplicación; `readOnly` en consultas | Lecturas `readOnly` con `REPEATABLE_READ` (una instantánea para fachada + stock); ajuste `@Transactional`; `StockLevelCreator` con `REQUIRES_NEW`; listener con la transacción de Modulith. Ningún `@Transactional` en repositorios (R3, R14) | ✅ |
| IV | Entidades no expuestas; DTO + MapStruct | `InventoryMapper` (MapStruct) de vistas y `StockMovement` a DTO; la fachada devuelve records, nunca entidades | ✅ |
| IV | `/api/v1`, colecciones en plural, sin verbos | `/api/v1/admin/products/{id}/stock` (sub-recurso singular: propiedad única del producto, admitido por IV v5.0.0); `/api/v1/admin/products/{id}/stock-movements`, `/api/v1/admin/stock-levels` y `/api/v1/stock-availabilities` (colecciones en plural). Registrar un ajuste es `POST` de un movimiento a su colección; sin verbos | ✅ |
| IV | Un único `@RestControllerAdvice`, `ProblemDetail` | Sin advice nuevo; 3 `ErrorResponseException` en `inventory.application` y 1 de 401 en `inventory.web`; `GlobalExceptionHandler` sin cambios (R11) | ✅ |
| IV | Todo listado paginado con máximo | Historial y listado de stocks: defecto 20, máximo 100. La disponibilidad no es un listado paginado: es una lectura por lote acotada a 100 IDs (FR-017) | ✅ |
| IV | JSpecify; `Optional`; colecciones nunca `null` | `@NullMarked` en todos los paquetes nuevos; `note` `@Nullable`; repos con `Optional` y listas vacías | ✅ |
| V | JWT nativo | Sin cambios de mecanismo; `AccessTokenIssuer` añade un claim con el `JwtEncoder` nativo (R10) | ✅ |
| V | Deny-by-default + `@PreAuthorize` | Rutas admin bajo `/api/v1/admin/**` (regla existente de `platform`: 403 antes de validar el cuerpo) + `@PreAuthorize("hasRole('ADMIN')")` en `StockQueryService` y `StockAdjustmentService`. La cadena `@Order(3)` solo cubre `GET/HEAD/OPTIONS` de una ruta exacta; el resto cae en la cadena por defecto | ✅ |
| V | Acceso anónimo limitado a lectura de catálogo | `GET /api/v1/stock-availabilities` es **lectura del catálogo**: solo productos publicados (los mismos del catálogo público), solo «disponible/agotado» (lo que la tienda muestra junto al producto), sin cantidades, sin escritura, sin datos de usuario. Que la ruta no cuelgue de `/products` responde a la frontera de módulo. Cabe en el texto vigente; no requiere enmienda (R9) | ✅ |
| V | Anti IDOR/BOLA; identidad del token | `admin_id` = `sub` y `admin_email` = claim `email` del token; el cuerpo no lleva identidad (R10). El stock no es un recurso por usuario | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests` + smoke; (2) invariantes de `StockLevel`/`AdjustmentReason`/`StockMovement` sin Spring; (3) seguridad: admin anónimo 401 y CUSTOMER 403 con cuerpo válido e inválido, disponibilidad anónima permitida y `POST` anónimo denegado; (4) flujo feliz de cada endpoint. Más un test por escenario de la spec (R15) | ✅ |
| VI | Testcontainers; sin H2 | `TestcontainersConfiguration` existente | ✅ |
| VI | Mocks solo en I/O y aplicación en `@WebMvcTest` | Repositorios (incluido `ProductRepository` en los unitarios de servicio, con `CatalogProducts` real), `Clock` y la capa de aplicación en `@WebMvcTest`; entidades y records reales | ✅ |
| VI | Cero advertencias | Toolchain sin cambios | ✅ |
| VII | Sin interfaces especulativas | `CatalogProducts` es clase concreta (fachada de módulo; una sola implementación). Interfaces solo de Spring Data | ✅ |
| VII | Sin patrones GoF por defecto | Motivos con `enum` + `switch`; sin Strategy ni State | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| VII | Sin requisitos no pedidos | Sin caché, reservas, notificaciones, bodegas, umbral por producto ni re-publicación de eventos | ✅ |
| Hig. | DTO de entrada con `@Valid` | Cuerpo del ajuste, `PageParams`, filtros del listado y `StockAvailabilityQuery` con `@Valid` | ✅ |
| Hig. | CORS explícito; sin PII en logs | CORS sin cambios (`GET`/`POST` ya admitidos). El correo va en el token y en `stock_movements`; nunca en logs ni en `detail` | ✅ |
| DoD | spec/plan/tasks aprobados; OpenAPI | [contracts/openapi.yaml](contracts/openapi.yaml) a contrastar con `/v3/api-docs`; `tasks.md` pendiente | ⏳ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade una API pública a
`catalog` justificada por su consumidor, ninguna dependencia, ningún advice y una sola ruta anónima
que cabe en V.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Fachada `CatalogProducts` (clase concreta) | `inventory` necesita título, estado y `createdAt` de productos sin tocar repositorios de `catalog` (I) | Interfaz + implementación (una sola implementación); SQL nativo contra `products` (viola I) | 1 clase + 2 consultas en `ProductRepository` (R2) |
| `findIdsByStatus` en la fachada + consulta nativa con `ANY (CAST(:ids AS uuid[]))` | Filtrar por estado **antes** de paginar por cantidad (FR-014, R0-2), con los IDs en un solo parámetro (sin el límite de 65 535 parámetros de un `IN`) | Copiar el estado en `stock_levels` con eventos (más eventos y cambios en la 004, desfase); `JOIN` SQL a `products` (viola I); `IN (:ids)` (falla con catálogos grandes); `HibernateCriteriaBuilder.arrayContains` (`@Incubating`: lo prohíbe III) | Memoria proporcional a los productos de un estado (~1 MB con 70 000); 1 consulta nativa sobre la tabla propia con su `countQuery` (R8) |
| `enum ProductStatus` público + `ProductSnapshot` | Que otros módulos vean el estado sin tipos internos | Mover `PublicationStatus` al paquete raíz (imports en 20+ archivos de 003/004) | 1 `enum` de 3 valores y un `switch` exhaustivo |
| Evento `ProductCreated` + listener asíncrono | Crear la fila sin que `catalog` conozca `inventory` | Listener síncrono (acopla la creación del producto a `inventory`); fila solo en el primer ajuste (el listado no mostraría productos nunca ajustados) | Milisegundos sin fila: las lecturas responden stock 0 (R3) |
| `insertIfAbsent` (`ON CONFLICT DO NOTHING`) en `StockLevelCreator` con `REQUIRES_NEW` | Idempotencia ante re-entregas y carrera listener ↔ primer ajuste; que una FK violada (borrador ya eliminado) no aborte la transacción del listener ni la del ajuste, para completar el evento o responder 404 limpiamente | Comprobar y luego insertar (carrera → violación de PK → 500); insertar en la misma transacción (PostgreSQL la aborta: evento `FAILED`, ajuste 500) | 1 consulta nativa + 1 bean con un método; una segunda conexión durante el `INSERT` (R3) |
| `REPEATABLE_READ` en las lecturas | Cada lectura combina la fachada de `catalog` y `stock_levels`; una sola instantánea evita respuestas mezcladas ante un borrado o publicación concurrente | `READ COMMITTED` por defecto (cada sentencia con su instantánea) | Ninguno en PostgreSQL para transacciones de solo lectura (R14) |
| FK `ON DELETE CASCADE` hacia `products` | FR-012 en la misma operación sin cambiar `ProductAdminService.delete` | Evento `ProductDeleted` (asíncrono: no es la misma operación; síncrono: acopla) | Restricción que cruza tablas de dos módulos, sin tipos Java (R4) |
| Columna `stock_version` + único | Orden estricto «posterior primero» (Edge Cases) y prueba de no pérdida (SC-003) | `(created_at DESC, id)` (desempate no cronológico); `BIGSERIAL` (no prueba nada más) | 1 columna `BIGINT` (R7) |
| Comparación explícita de versión + `flush` | `@Version` solo no detecta la versión vieja del cliente; sin `flush` el conflicto saldría como 500 | Solo `@Version` | Un `flush` por ajuste; tras un fallo optimista, una lectura de existencia en una transacción nueva (`TransactionTemplate` `REQUIRES_NEW`, solo lectura), porque la sesión de Hibernate que lanzó la excepción ya no es fiable (R6) |
| `InsufficientStockException` de dominio + la de aplicación | El dominio no conoce HTTP y el 409 tiene `type` propio | Que el dominio lance `ErrorResponseException` (mezcla capas) | 2 clases triviales |
| 3 `ErrorResponseException` + `AdminTokenException` | `type` distinto por conflicto (FR-020), 404 idéntico al del catálogo, 401 sin claim | Usar `CatalogNotFoundException` (interna de `catalog`); un segundo advice (IV) | 4 clases triviales (R11) |
| `ConstraintNames` copiado en `inventory` | Traducir carreras por nombre de restricción sin leer mensajes | Importar el de `catalog` (package-private e interno) | ~20 líneas duplicadas |
| `PageParams` / `PageResponse` replicados | `inventory` pagina con las mismas reglas que `catalog` sin importar tipos internos | Moverlos a `platform` (cambia imports en 7 controladores de 003/004) | 2 records duplicados; disparador: el tercer módulo que pagine (R12) |
| Claim `email` en el access token | Clarify 2 (correo del admin) sin dependencia `inventory → identity` | Fachada en `identity` (dependencia y consulta por ajuste); solo `admin_id` (contradice Clarify 2) | 1 claim más; 3 archivos de 002 (R10) |
| `reason` como `String` con `@Pattern` | Motivo desconocido → 400 con `errors` (FR-020) | `enum` en el DTO (Jackson da 400 sin detalle) | El DTO convierte a `AdjustmentReason` en el mapeo (R16) |
| `@ValidStockAdjustment` (validador de clase) | Signo según motivo, ≠ 0, ±100 000 y nota recortada con el campo correcto | Validar en el controlador (segunda vía de error) | 1 anotación + 1 validador (patrón `@ValidPriceRange`) |
| Cadena `@Order(3)` en `inventory.config` | Ruta anónima sin que `platform` conozca rutas de `inventory` (R8 de la 003) | `permitAll` en `platform` (acopla) | 1 clase de configuración (R9) |
| Tres servicios (`StockQueryService`, `StockAdjustmentService`, `StockAvailabilityService`) + listener | Seguridad distinta (admin lectura, admin escritura, público) y transacción distinta | Un servicio con `@PreAuthorize` por método (mezcla lo público con lo admin en una clase) | 4 clases |

## Project Structure

### Documentation (this feature)

```text
specs/005-inventory/
├── plan.md              # Este archivo
├── research.md          # Phase 0 (R0: conflictos resueltos con el usuario)
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── openapi.yaml     # Phase 1: 4 rutas, 5 operaciones
├── checklists/
│   └── requirements.md  # /speckit-specify
└── tasks.md             # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/
├── application.yaml                                   # modificado: mangateca.inventory.low-stock-threshold: 5
└── db/migration/V5__create_inventory.sql              # nuevo

src/main/java/com/mangateca/api/
├── identity/
│   ├── application/AccessTokenIssuer.java             # modificado: issue(userId, role, email) + claim email
│   ├── application/AuthenticationService.java         # modificado: pasa user.getEmail()
│   ├── application/RefreshTokenService.java           # modificado: pasa user.getEmail()
│   └── web/TokenResponse.java                         # modificado: @Schema menciona el claim email
├── catalog/
│   ├── ProductCreated.java                            # nuevo (API pública)
│   ├── ProductStatus.java                             # nuevo (API pública)
│   ├── ProductSnapshot.java                           # nuevo (API pública)
│   ├── CatalogProducts.java                           # nuevo (fachada)
│   ├── domain/ProductHeader.java                      # nuevo (proyección interna)
│   ├── domain/ProductRepository.java                  # modificado: findHeadersByIdIn, findIdsByStatus
│   └── application/ProductAdminService.java           # modificado: publica ProductCreated en create
└── inventory/
    ├── package-info.java                              # @ApplicationModule(allowedDependencies = "catalog")
    ├── domain/
    │   ├── StockLevel.java, StockMovement.java, AdjustmentReason.java, AdminRef.java
    │   ├── InsufficientStockException.java
    │   ├── StockLevelRepository.java, StockMovementRepository.java
    │   └── package-info.java
    ├── application/
    │   ├── StockQueryService.java, StockAdjustmentService.java, StockAvailabilityService.java
    │   ├── StockLevelInitializer.java                 # @ApplicationModuleListener(ProductCreated)
    │   ├── StockLevelCreator.java                     # createIfAbsent en REQUIRES_NEW
    │   ├── StockAdjustmentCommand.java, StockView.java, StockAdjustmentResult.java,
    │   │   StockLevelItem.java, StockAvailability.java
    │   ├── InsufficientStockException.java, StaleStockVersionException.java,
    │   │   InventoryNotFoundException.java, ConstraintNames.java
    │   └── package-info.java
    ├── web/
    │   ├── AdminStockController.java                  # /admin/products/{id}/stock, /stock-movements
    │   ├── AdminStockLevelController.java             # /admin/stock-levels
    │   ├── StockAvailabilityController.java           # /stock-availabilities
    │   ├── StockAdjustmentRequest.java, ValidStockAdjustment.java, ValidStockAdjustmentValidator.java
    │   ├── StockLevelFilter.java, StockAvailabilityQuery.java, PageParams.java, PageResponse.java
    │   ├── StockResponse.java, StockMovementResponse.java, StockAdjustmentResponse.java,
    │   │   StockLevelItemResponse.java, StockAvailabilityResponse.java
    │   ├── InventoryMapper.java, AdminTokenException.java
    │   └── package-info.java
    └── config/
        ├── InventoryProperties.java, InventoryConfiguration.java
        ├── InventorySecurityConfiguration.java        # @Order(3)
        └── package-info.java

src/test/java/com/mangateca/api/
├── TestSecurityConfiguration.java                     # modificado: TestTokens.token(subject, roles, email)
├── identity/application/AccessTokenIssuerTests.java   # nuevo: claim email del token (R10, R15)
├── persistence/InventoryMigrationIT.java              # nuevo (junto a CatalogAdminMigrationIT)
└── inventory/
    ├── support/InventoryTestData.java                 # nuevo
    ├── domain/  (StockLevelTests, AdjustmentReasonTests, StockMovementTests)
    ├── config/  (InventoryPropertiesTests)
    ├── web/     (AdminStockControllerTests, AdminStockLevelControllerTests, StockAvailabilityControllerTests)
    └── *IT      (InventorySecurityIT, StockLevelInitializerIT, StockQueryIT, StockAdjustmentIT,
                  StockConcurrencyIT, StockHistoryIT, StockLevelListIT, StockLevelLargeStatusFilterIT,
                  DraftDeletionCascadeIT,
                  StockAvailabilityIT, InventoryNotFoundIT)
```

**Structure Decision**: módulo vertical nuevo con la misma organización por capas que `catalog`
(R17 de la 004). La API pública de `catalog` vive en su paquete raíz, como `identity` expone
`Role` y `UserRegistered`.

### Archivos existentes de 001–004 que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `src/main/resources/application.yaml` | 001 | Propiedad `mangateca.inventory.low-stock-threshold: 5` | No |
| `identity/application/AccessTokenIssuer.java` | 002 | `issue(userId, role, email)`; claim `email` | El token lleva un claim más; el cuerpo HTTP no cambia |
| `identity/application/AuthenticationService.java` | 002 | Pasa `user.getEmail()` al emisor | No |
| `identity/application/RefreshTokenService.java` | 002 | Pasa `user.getEmail()` al emisor | No |
| `identity/web/TokenResponse.java` | 002 | Descripción `@Schema` del token incluye `email` | Solo documentación |
| `catalog/domain/ProductRepository.java` | 003/004 | 2 consultas nuevas de solo lectura | No |
| `catalog/application/ProductAdminService.java` | 004 | Inyecta `ApplicationEventPublisher`; publica `ProductCreated` en `create` | No |
| `src/test/java/com/mangateca/api/TestSecurityConfiguration.java` | 001 | Sobrecarga `TestTokens.token(subject, roles, email)` | — (soporte de tests; ninguna aserción cambia) |
| `specs/002-identity-access/contracts/openapi.yaml` | 002 | Descripción del token incluye `email` | Solo documentación |
| `specs/003-catalog-public-read/research.md` | 003 | Nota de actualización en R11 | — |

No cambian: `SecurityConfiguration` (la regla `/api/v1/admin/**` ya existe),
`CatalogSecurityConfiguration`, `GlobalExceptionHandler`, `CatalogTestData` (la cascada limpia las
tablas nuevas), V1–V4 y ningún test de 001–004 en sus aserciones.

## Complexity Tracking

Sin violaciones de la Constitución que justificar. La API pública nueva de `catalog`, la FK que
cruza tablas de dos módulos y la copia de `PageParams`/`PageResponse` están en la tabla de
trade-offs y en research (R2, R4, R12).
