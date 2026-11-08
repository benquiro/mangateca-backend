# Implementation Plan: Catalog Admin

**Branch**: `004-catalog-admin` | **Date**: 2026-11-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/004-catalog-admin/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

El administrador gestiona el catálogo desde la API bajo `/api/v1/admin/**`: CRUD de autores,
editoriales, géneros y series; productos creados como borrador, reemplazo completo con control de
concurrencia optimista, publicación y despublicación, listado y detalle en cualquier estado, y
eliminación de borradores. Todo dentro del módulo `catalog` existente, sin fachada ni eventos.

Decisiones clave (detalle en [research.md](research.md)):

1. **Estados con `switch`, no patrón State**: `PublicationStatus` pasa a `DRAFT, PUBLISHED,
   UNPUBLISHED` con `canTransitionTo`. `Product.publish/unpublish` protegen la invariante y fijan
   `firstPublishedAt` solo la primera vez (R1, R3).
2. **Invariantes en el dominio**: `Product.create(ProductData, Clock)` y `replace(ProductData,
   Clock)` validan todo FR-007 en un único `apply`. Los límites son constantes de `Product` que
   reutilizan los DTO, de modo que Bean Validation (primera barrera) y dominio no divergen. Las
   clasificaciones tienen `create` y `rename` con nombre recortado (R6, R7).
3. **V4 sin relajar `NOT NULL`**: estado con `DRAFT`, `version`, `updated_at` y
   `first_published_at` con `CHECK ((status = 'DRAFT') = (first_published_at IS NULL))`; los no
   publicados existentes pasan a `DRAFT`. Índice de «novedades» sobre `first_published_at` e
   índices únicos sobre `catalog_normalize(name)`. Nombres de restricciones de V3 confirmados en
   una base real (R2).
4. **Concurrencia**: `@Version Long` + comparación explícita con la versión del cliente +
   `flush` dentro del servicio para traducir `ObjectOptimisticLockingFailureException` al mismo
   409. Versión en el cuerpo (o en `?version=` en `DELETE`), nunca en cabeceras (R4, R5).
5. **Errores**: siete `ErrorResponseException` 409 con `type` URN propio, comprobación previa con
   consultas y respaldo por nombre de restricción ante carreras; referencia inexistente = 400 con
   `errors` por campo. `GlobalExceptionHandler` no cambia (R8).
6. **Seguridad**: regla `/api/v1/admin/**` → `hasRole('ADMIN')` en la cadena por defecto de
   `platform` (403 antes de validar el cuerpo) más `@PreAuthorize` en los servicios (R9).
7. **Búsqueda compartida**: `ProductSpecifications.matching` sin estado; `from` (público) =
   `published() ∧ matching`; admin = `matching ∧ hasStatus`. El flujo de dos pasos de la 003 se
   mueve a `ProductRepository.findPage` y lo usan ambos (R10). `ProductSearchRequest` no cambia y
   se reutiliza en admin; `ProductQueryService` traduce `createdAt → firstPublishedAt` solo en el
   público, de modo que el admin ordena por la creación real y los tests de la 003 no cambian (R11).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA 4.1, Hibernate 7, Security 7),
Spring Modulith 2.1.2, MapStruct 1.6.3, springdoc-openapi 3.2.0, Lombok (solo entidades).
**Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V4__catalog_admin.sql` (V1–V3 intactas).

**Testing**: JUnit 5 + AssertJ; tests unitarios de dominio sin Spring; `@WebMvcTest` con
`MockMvcTester` y servicio mockeado; `@SpringBootTest` + `RestTestClient` + Testcontainers
`@ServiceConnection` para seguridad, escenarios de aceptación, concurrencia y migración;
`ApplicationModules.verify()` (`ModularityTests` existente).

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-001 (crear y publicar en < 2 min desde el panel) no depende del
backend. SC-003: la siguiente consulta pública refleja el cambio (sin caché, escritura síncrona).
Sin objetivo de latencia para el admin; el público mantiene SC-002 de la 003 con el índice nuevo.

**Constraints**: sin caché, auditoría por usuario ni eventos (VII); CORS solo admite
`Authorization` y `Content-Type` y no expone cabeceras; contrato público de la 003 inmutable
(FR-023).

**Scale/Scope**: ~10.000 productos; 26 operaciones admin en 11 rutas; 0 tablas nuevas, 3 columnas
nuevas, 4 índices nuevos y 1 eliminado.

No quedan «NEEDS CLARIFICATION»: la spec tiene 3 clarificaciones y el resto lo cierra research.md.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Todo dentro de `catalog/{domain,application,web,config}`; sin subpaquete `admin` (R17) | ✅ |
| I | Límites verificados con Modulith | `ModularityTests` existente. `catalog` sigue sin importar tipos de otros módulos: el `Clock` es de la JDK, `UnknownReferenceException` usa su propio record `{field, message}` en vez de `GlobalExceptionHandler.FieldErrorItem` (R8) | ✅ |
| I | Solo API pública o eventos entre módulos | Sin fachada ni eventos (R11 de la 003 vigente; Out of Scope de la spec). La regla de `platform` es por prefijo de ruta, no por tipo | ✅ |
| I | Terceros como puerto | N/A | — |
| II | Invariantes en el dominio; objeto inválido no puede existir | Fábricas `Product.create`, `Author/Genre/Publisher/Series.create`; `replace`, `rename`, `describe`, `publish`, `unpublish` validan. FR-007 completo en `Product.apply`. Lo que necesita BD (unicidad, existencia) en el servicio, con respaldo en índices y FK (R6–R8, R13, R14) | ✅ |
| II | Dinero `BigDecimal`/`Money` | `Money` existente; el DTO recibe `long` y el servicio construye `Money.clp` | ✅ |
| II | Identificadores de negocio como VO | `Isbn` existente; `@ValidIsbn` usa `Isbn.parse` | ✅ |
| III | Java 25, Boot 4.1.x, APIs estables | `@Version`, Specifications, `@PreAuthorize`, grupos de Bean Validation: APIs estables | ✅ |
| III | Sin dependencias nuevas sin ADR | Ninguna | ✅ |
| III | DTO, comandos, VO como `record` | `AdminProductRequest`, `AdminProductStatusRequest`, `AdminVersionParam`, `AdminNameRequest`, `AdminGenreRequest`, `AdminSeriesRequest`, `AdminProductDetailResponse`, `AdminProductSummaryResponse`, `ProductCommand`, `ProductData` | ✅ |
| III | Lombok solo en entidades, sin `@Data` | Solo el `@Getter` existente | ✅ |
| IV | Flyway versionado; migración aplicada inmutable | `V4__catalog_admin.sql` nueva; V3 no se toca (el `CHECK` sin nombre se elimina por su nombre real, R2) | ✅ |
| IV | `ddl-auto=validate`, OSIV off | Sin cambios; `SchemaDriftIT` valida las columnas nuevas. Las escrituras cargan entidades reales para mapear fuera de la transacción (R14) | ✅ |
| IV | Sin N+1 | Listado admin con el mismo flujo de 3 sentencias (`findPage`); detalle y escrituras con `findWithDetailsById` (1 sentencia con grafo) | ✅ |
| IV | `@Transactional` en aplicación; `readOnly` en consultas | `@Transactional` en `ProductAdminService` y `ClassificationAdminService`; `readOnly = true` en listados y detalles (R16) | ✅ |
| IV | Entidades no expuestas; DTO + MapStruct | `CatalogMapper` ampliado con `toAdminDetail`/`toAdminSummary` (R15) | ✅ |
| IV | `/api/v1`, colecciones en plural, sin verbos | `/api/v1/admin/{products,authors,publishers,genres,series}[/{id}]`: colecciones en plural bajo el espacio de nombres `/api/v1/admin/`, admitido por IV desde la v5.0.0. `PUT /api/v1/admin/products/{id}/status` es un sub-recurso singular que representa una propiedad única del producto (su estado de publicación), también admitido por IV v5.0.0; `PUT` reemplaza esa representación (`{status, version}`) y el verbo es el método HTTP (sin `/publish` ni `/unpublish`). No usa la excepción de verbos de `/auth` | ✅ |
| IV | Un único `@RestControllerAdvice`, `ProblemDetail` | Sin advice nuevo; `GlobalExceptionHandler` sin cambios: conserva `type` y `detail` propios y respeta `errors` (R8) | ✅ |
| IV | Todo listado paginado con máximo | 5 listados admin con `PageParams` / `ProductSearchRequest`: defecto 20, máximo 100, `page` ≤ 1.000.000, fuera de rango 400 | ✅ |
| IV | JSpecify; `Optional`; colecciones nunca `null` | Paquetes ya `@NullMarked`; `version` y `firstPublishedAt` `@Nullable`; `findWithDetailsById` devuelve `Optional` | ✅ |
| V | JWT nativo | Sin cambios | ✅ |
| V | Deny-by-default + `@PreAuthorize` | La cadena por defecto añade `/api/v1/admin/**` → `hasRole('ADMIN')` antes de `anyRequest().authenticated()`; `@PreAuthorize("hasRole('ADMIN')")` en ambos servicios admin. 403 antes que la validación (FR-021). Convención transversal reutilizable por 008, 010 y 011; no acopla `platform` a rutas de `catalog` (no contradice R8 de la 003) (R9) | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva; `CatalogSecurityConfiguration` sin cambios (rutas exactas, no cubren `/admin`) | ✅ |
| V | Anti IDOR/BOLA; identidad del token | El catálogo no es un recurso por usuario; el rol sale del token | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests` + smoke existentes; (2) invariantes de `Product` (transiciones, `firstPublishedAt` fijo, FR-007) y de clasificaciones sin Spring; (3) seguridad de las 26 operaciones (anónimo 401, CUSTOMER 403 con cuerpo válido e inválido, ADMIN permitido); (4) flujo feliz de cada endpoint admin. Más un test por escenario de aceptación, pedido explícitamente en la spec | ✅ |
| VI | Testcontainers; sin H2 | `TestcontainersConfiguration` existente; unicidad sin tildes, en uso, concurrencia, migración y visibilidad pública con PostgreSQL real | ✅ |
| VI | Mocks solo en repositorios, `Clock` y aplicación en `@WebMvcTest` | Exactamente esos; entidades reales con las fábricas nuevas y `Clock.fixed` | ✅ |
| VI | Cero advertencias | Toolchain sin cambios | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz propia salvo la marcadora `OnReplace` (exigida por Bean Validation para grupos) y las de Spring Data | ✅ |
| VII | Sin patrones GoF por defecto | Sin State (estados con `switch`), sin Strategy para el orden (dos mapas) | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| VII | Sin caché, auditoría ni eventos | Ninguno | ✅ |
| Hig. | DTO de entrada con `@Valid` | Todos los cuerpos y parámetros admin con `@Valid`/`@Validated` | ✅ |
| Hig. | CORS explícito; sin PII en logs | Sin cambios de CORS; ningún valor del usuario en `detail` ni en logs de conflicto | ✅ |
| DoD | spec/plan/tasks aprobados; OpenAPI | [contracts/openapi.yaml](contracts/openapi.yaml) a contrastar con `/v3/api-docs`; `tasks.md` pendiente | ⏳ |

**Impacto sobre la 003** (cada punto en research.md):

| Punto | Cambio | ¿Cambia el contrato público? | Research |
|-------|--------|------------------------------|----------|
| `ProductSearchRequest` | **Sin cambios**; se reutiliza en el listado admin | No | R11 |
| `ProductSpecifications` | `matching(criteria)` y `hasStatus(status)` nuevos; `from` = `published() ∧ matching`, mismo comportamiento | No | R10 |
| `ProductQueryService` | `search` traduce el orden `createdAt → firstPublishedAt` (FR-015) y delega en `ProductRepository.findPage`; `volumes` igual. Mismas sentencias | No | R10, R11 |
| `CatalogTestData` | Llena `updated_at` y `first_published_at` (igual a `createdAt` salvo en `DRAFT`) | — | R18 |
| Series | El público sigue con `findVisible`/`findVisibleById`; el admin usa `findById`/`findAll` | No | R12 |
| `products_pub_created_idx` | Sustituido por `products_pub_first_published_idx` | No | R2 |
| `ProductControllerTests:168` | Sin cambios: el `Pageable` por defecto sigue siendo `createdAt DESC, id DESC` | No | R11 |

**Resultado pre-Phase 0**: PASS, sin violaciones. SC-004 se cumple: solo cambia `CatalogTestData`.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño no añade dependencias,
interfaces propias, rutas anónimas, advice ni cambios en el handler global.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Record `ProductData` (dominio) | 14 datos compartidos por `create` y `replace` | 14 parámetros en cada método (varios `String` seguidos, fáciles de confundir) | 1 record sin lógica |
| Constantes de límites en `Product` usadas por los DTO | Que todo lo que acepta Bean Validation lo acepte el dominio (si no, 500) | Escribir los números dos veces | Los DTO dependen de constantes de `domain` (mismo módulo) |
| `ClassificationNames.require` (helper package-private) | Misma validación de nombre en 4 entidades | Copiarla 4 veces | 1 clase de ~15 líneas |
| `ProductRepository.findPage` (método `default`) | Público y admin necesitan el mismo flujo de 3 sentencias contra la paginación en memoria | Admin llama al servicio público (acopla seguridad y razones de cambio) o copia del flujo | Lógica en una interfaz de Spring Data (R10) |
| `ProductSpecifications.matching` + `hasStatus` | Mismos filtros y búsqueda con estado distinto | Duplicar `from` sin `published()` (dos copias de 8 filtros) | 2 métodos más |
| Reutilizar `ProductSearchRequest` en admin + traducción de `createdAt` en `ProductQueryService` | Mismas reglas de validación; la clave `createdAt` significa primera publicación en público y creación en admin; SC-004 exige no cambiar aserciones de la 003 | Record admin copiado (11 componentes + validador de rango); o segundo mapa en el record (rompe `ProductControllerTests:168`) | El `Pageable` de la web nombra `createdAt` y el servicio público lo reescribe; `status` va como `@RequestParam` aparte (R11) |
| Grupo de validación `OnReplace` | `version` obligatoria en `PUT` y no en `POST`, con el mismo cuerpo | Dos records de 14 campos casi idénticos | 1 interfaz marcadora (framework) y `@Validated` en un método (R15) |
| `@MaxStrippedLength` (`name` de los DTO de clasificaciones) | `@Size` mide sin recortar y el dominio recorta con `strip()`: nombres con espacios alrededor darían falsos 400 | `@Size(max=…)`; validar a mano en el controlador (segunda vía de error); `@Pattern` (difiere de `strip()` en espacios Unicode) | 1 anotación + 1 validador (mismo patrón que `@ValidIsbn`) |
| `@ValidIsbn`, `@ValidSeriesVolume` | 400 con el campo correcto antes del dominio (FR-007, Edge Cases) | Validar en el controlador y lanzar a mano (segunda vía de error) | 2 anotaciones + 2 validadores (patrón `@ValidPriceRange`) |
| 7 excepciones 409 + `UnknownReferenceException` | Un `type` distinto por conflicto (FR-022) y 400 por campo para referencias (FR-008) sin tocar el handler | Una excepción con `enum` de motivos (el requisito pide subclases); handler nuevo (IV: un único advice) | 8 clases triviales (patrón `EmailAlreadyInUseException`) |
| `ConstraintNames.of` (helper) | Traducir carreras por nombre de restricción sin leer mensajes (llevan valores) | Copiar el bucle de `AuthenticationService` en cada `catch` | 1 clase package-private |
| Comparación explícita de versión + `flush` en el servicio | `@Version` solo no detecta la versión vieja del cliente; sin `flush` el conflicto salta en el `commit` como 500 | Solo `@Version` | Un `flush` por escritura (R4) |
| `DELETE …?version=` con `@ModelAttribute` | Versión obligatoria en `DELETE` con 400 por campo, sin cabeceras | Cuerpo en `DELETE` (semántica indefinida); `@RequestParam` (400 sin `errors`) | 1 record de un campo (R5) |
| Regla `/api/v1/admin/**` en `platform` | 403 antes de validar el cuerpo para todo el espacio admin, presente y futuro | Cadena propia en `catalog` (cada módulo futuro la repetiría) o solo `@PreAuthorize` (rompe FR-021) | `platform` conoce un prefijo transversal (R9) |
| Ampliar `CatalogMapper` | Las conversiones (`Isbn`, `Money`, `toNamed`) son las mismas | `CatalogAdminMapper` que las duplica | El mapper público tiene 2 métodos admin |
| Reutilizar `NamedResponse`/`SeriesResponse` en admin | Las clasificaciones admin tienen exactamente esos campos | Records admin idénticos | Si el admin necesita más campos, se separan entonces |
| Dos servicios admin (productos y clasificaciones) | Cambian por razones distintas (ciclo de vida del producto vs. CRUD de nombres) | Un solo servicio admin de ~400 líneas | 2 clases |

## Project Structure

### Documentation (this feature)

```text
specs/004-catalog-admin/
├── plan.md              # Este archivo
├── research.md          # Phase 0
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── openapi.yaml     # Phase 1: 11 rutas, 26 operaciones
├── checklists/
│   └── requirements.md  # /speckit-specify
└── tasks.md             # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/
└── V4__catalog_admin.sql                         # nuevo

src/main/java/com/mangateca/api/
├── platform/security/
│   └── SecurityConfiguration.java                # modificado: regla /api/v1/admin/**
└── catalog/
    ├── domain/
    │   ├── Product.java                          # modificado: version, updatedAt, firstPublishedAt, create/replace/publish/unpublish/isDeletable, constantes
    │   ├── ProductData.java                      # nuevo
    │   ├── PublicationStatus.java                # modificado: DRAFT + canTransitionTo
    │   ├── Author.java, Genre.java, Publisher.java, Series.java   # modificados: create, rename (+ describe)
    │   ├── ClassificationNames.java              # nuevo (package-private)
    │   ├── ProductRepository.java                # modificado: findPage, findWithDetailsById, exists*
    │   ├── GenreRepository.java, PublisherRepository.java, SeriesRepository.java  # modificados: existsByNormalizedName
    │   └── ProductSpecifications.java            # modificado: matching, hasStatus
    ├── application/
    │   ├── ProductQueryService.java              # modificado: search traduce createdAt→firstPublishedAt y delega en findPage
    │   ├── ProductAdminService.java              # nuevo
    │   ├── ClassificationAdminService.java       # nuevo
    │   ├── ProductCommand.java                   # nuevo
    │   ├── ConstraintNames.java                  # nuevo (package-private)
    │   ├── IsbnAlreadyInUseException.java        # nuevos: 7 conflictos 409
    │   ├── VolumeAlreadyInUseException.java
    │   ├── ClassificationNameAlreadyInUseException.java
    │   ├── ClassificationInUseException.java
    │   ├── StatusTransitionNotAllowedException.java
    │   ├── ProductNotDeletableException.java
    │   ├── StaleProductVersionException.java
    │   └── UnknownReferenceException.java        # nuevo: 400 con errors
    └── web/
        ├── CatalogMapper.java                    # modificado: toAdminDetail, toAdminSummary
        ├── AdminProductController.java           # nuevo
        ├── AdminClassificationController.java    # nuevo: authors, publishers, genres
        ├── AdminSeriesController.java            # nuevo
        ├── AdminProductRequest.java              # nuevo (+ OnReplace)
        ├── AdminProductStatusRequest.java        # nuevo
        ├── AdminVersionParam.java                # nuevo
        ├── AdminNameRequest.java, AdminGenreRequest.java, AdminSeriesRequest.java   # nuevos
        ├── AdminProductDetailResponse.java, AdminProductSummaryResponse.java        # nuevos
        ├── ValidIsbn.java, ValidIsbnValidator.java                                  # nuevos
        └── ValidSeriesVolume.java, ValidSeriesVolumeValidator.java                  # nuevos

src/test/java/com/mangateca/api/catalog/
├── support/CatalogTestData.java                  # modificado: updated_at, first_published_at
├── domain/ProductTests.java                      # nuevo (unitario)
├── domain/PublicationStatusTests.java            # nuevo (unitario)
├── domain/ClassificationTests.java               # nuevo (unitario)
├── web/AdminProductControllerTests.java          # nuevo (@WebMvcTest)
├── web/AdminClassificationControllerTests.java   # nuevo (@WebMvcTest, incluye series)
├── AdminSecurityIT.java                          # nuevo
├── application/ClassificationAdminIT.java        # nuevo
├── application/ProductAdminIT.java               # nuevo
├── application/ProductConcurrencyIT.java         # nuevo
├── AdminPublicVisibilityIT.java                  # nuevo
└── persistence/CatalogAdminMigrationIT.java      # nuevo (o en com.mangateca.api.persistence)
```

**Structure Decision**: se sigue la organización por capas de `catalog`; sin subpaquete `admin`
(R17). Los nombres siguen la convención pedida: servicios `*AdminService` en `application`,
controladores y DTO con prefijo `Admin` en `web`.

## Testing

### Tests obligatorios (Constitución VI)

| # | Qué | Dónde |
|---|-----|-------|
| 1 | `ApplicationModules.verify()` y arranque | `ModularityTests`, `ApiApplicationTests` (existentes) |
| 2 | Invariantes de `Product`: transiciones permitidas y prohibidas, `firstPublishedAt` fijado al publicar y conservado al republicar, `updatedAt` en cada modificación, cada regla de FR-007, `create` en `DRAFT`, `isDeletable` | `ProductTests`, `PublicationStatusTests` (sin Spring, `Clock.fixed`/`Clock.offset`) |
| 2 | Invariantes de clasificaciones: recorte, vacío tras recortar, longitud máxima por tipo, descripción de serie | `ClassificationTests` |
| 3 | Seguridad de las 26 operaciones: anónimo 401, CUSTOMER 403 con cuerpo válido e inválido, ADMIN no 401/403 | `AdminSecurityIT` (parametrizado por ruta y método) |
| 4 | Flujo feliz de cada endpoint admin (código de éxito y forma mínima del cuerpo de las 26 operaciones) | `AdminSecurityIT` con ADMIN (T067); los escenarios de `ProductAdminIT` y `ClassificationAdminIT` cubren el detalle de cada flujo |

### Escenarios de aceptación de la spec (petición explícita)

| Historia | Escenarios | Test |
|----------|-----------|------|
| US1 | nombre repetido sin tilde; renombrar a nombre existente; autores homónimos; eliminar en uso; eliminar sin uso; serie sin volúmenes publicados en admin y no en público; listados alfabéticos ×4 | `ClassificationAdminIT` (Testcontainers) |
| US1 | serie sin descripción | `AdminClassificationControllerTests` |
| US2 | crear válido (DRAFT, id, versión, invisible en público); ISBN usado; volumen repetido; editorial inexistente | `ProductAdminIT` |
| US2 | datos inválidos ×4 (sin autores, precio 0, portada http, ISBN inválido) | `AdminProductControllerTests` |
| US3 | edición concurrente con versión obsoleta; carrera real entre dos transacciones | `ProductConcurrencyIT` |
| US3 | precio de publicado visible en público; versión y fecha cambian; no es duplicado de sí mismo | `ProductAdminIT` |
| US4 | publicar; orden de novedades por primera publicación; despublicar (detalle, listado, búsqueda, volúmenes y autor público); republicar conserva fecha; transiciones prohibidas ×4; cambio de estado con versión obsoleta | `ProductAdminIT` + `AdminPublicVisibilityIT` |
| US5 | listado con los tres estados; filtro DRAFT; orden por creación; detalle de borrador | `ProductAdminIT` |
| US6 | eliminar borrador (clasificaciones siguen); versión obsoleta; no borrador ×2 | `ProductAdminIT` |
| US7 | invitado 401; cliente 403 ×2 | `AdminSecurityIT` |
| US7 | el público no expone datos admin | `AdminPublicVisibilityIT` (JSON real) |
| Edge | dos creaciones concurrentes del mismo ISBN / volumen / género → una 201 y una 409, nunca 500 | `ProductConcurrencyIT`, `ClassificationAdminIT` |
| Datos | V4 convierte `UNPUBLISHED → DRAFT` sin fecha y `PUBLISHED` con `first_published_at = created_at` | `CatalogAdminMigrationIT`: Flyway programático con `target("3")` sobre una base nueva del contenedor, inserta filas por JDBC y migra a 4 |

### Mocks y dobles permitidos

- `@WebMvcTest`: `ProductAdminService` y `ClassificationAdminService` mockeados (VI); entidades
  reales creadas con las fábricas y `Clock.fixed`, con `version` asignada por
  `ReflectionTestUtils` (antes del `persist` es `null`, R18).
- Tests de dominio: `Clock.fixed`. Nada más.
- IT: sin mocks; `Clock` real.

### Datos de prueba

- `CatalogTestData` (único archivo de soporte de la 003 que cambia, R18).
- `CatalogFixtures` sin cambios.
- Los IT nuevos crean datos por la API admin o con `CatalogTestData`; cada uno llama a `clear()`.

### Regresión 003

Todos los tests de la 003 deben pasar sin cambiar aserciones (SC-004); solo cambia
`CatalogTestData`.

## Archivos existentes de 001–003 que se modifican

| Archivo | Feature de origen | Cambio |
|---------|-------------------|--------|
| `src/main/java/com/mangateca/api/platform/security/SecurityConfiguration.java` | 001 | `.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")` antes de `anyRequest()` |
| `src/main/java/com/mangateca/api/catalog/domain/Product.java` | 003 | Columnas nuevas, fábrica, `replace`, `publish`, `unpublish`, `isDeletable`, constantes |
| `src/main/java/com/mangateca/api/catalog/domain/PublicationStatus.java` | 003 | `DRAFT` y `canTransitionTo` |
| `src/main/java/com/mangateca/api/catalog/domain/Author.java` | 003 | `create`, `rename` |
| `src/main/java/com/mangateca/api/catalog/domain/Genre.java` | 003 | `create`, `rename` |
| `src/main/java/com/mangateca/api/catalog/domain/Publisher.java` | 003 | `create`, `rename` |
| `src/main/java/com/mangateca/api/catalog/domain/Series.java` | 003 | `create`, `rename`, `describe` |
| `src/main/java/com/mangateca/api/catalog/domain/ProductRepository.java` | 003 | `findPage` (default), `findWithDetailsById`, `exists*` |
| `src/main/java/com/mangateca/api/catalog/domain/GenreRepository.java` | 003 | `existsByNormalizedName` |
| `src/main/java/com/mangateca/api/catalog/domain/PublisherRepository.java` | 003 | `existsByNormalizedName` |
| `src/main/java/com/mangateca/api/catalog/domain/SeriesRepository.java` | 003 | `existsByNormalizedName` |
| `src/main/java/com/mangateca/api/catalog/domain/ProductSpecifications.java` | 003 | `matching`, `hasStatus`; `from` reescrito sin cambiar comportamiento |
| `src/main/java/com/mangateca/api/catalog/application/ProductQueryService.java` | 003 | `search` traduce el orden `createdAt → firstPublishedAt` y delega en `findPage` |
| `src/main/java/com/mangateca/api/catalog/web/CatalogMapper.java` | 003 | `toAdminDetail`, `toAdminSummary` |
| `src/test/java/com/mangateca/api/catalog/support/CatalogTestData.java` | 003 | `updated_at`, `first_published_at` en el `INSERT` |
| `README.md` | 001–003 | Tabla de endpoints: añadir las rutas `/api/v1/admin/**` (documentación) |

**No se modifican**: V1–V3, `GlobalExceptionHandler`, `CatalogSecurityConfiguration`,
`IdentitySecurityConfiguration` (el `Clock` se inyecta por tipo), `ClassificationQueryService`,
`AuthorRepository`, `ProductSearchCriteria`, `ProductSearchRequest`, los controladores y DTO
públicos, `CatalogFixtures` y ningún test de 001–003 (solo el soporte `CatalogTestData`).

## Orden de implementación (guía para `/speckit-tasks`)

1. V4 + campos de `Product` + `PublicationStatus` + `CatalogTestData` + traducción de orden en
   `ProductQueryService` → suite de la 003 en verde sin tocar sus tests. `CatalogAdminMigrationIT`.
2. Dominio: fábricas y métodos de `Product` y clasificaciones + tests unitarios.
3. Regla de seguridad en `platform` + `AdminSecurityIT` (rutas aún 404/405 para ADMIN; el test
   verifica 401/403 desde el primer momento).
4. Clasificaciones (US1): repositorios, `ClassificationAdminService`, excepciones, controladores.
5. Productos: `ProductSpecifications.matching`, `findPage`, servicio,
   controlador (US2 → US3 → US4 → US5 → US6).
6. Concurrencia y visibilidad pública (`ProductConcurrencyIT`, `AdminPublicVisibilityIT`).
7. OpenAPI contra el contrato, README y quickstart.

## Riesgos

| Riesgo | Mitigación |
|--------|------------|
| BD de desarrollo con nombres duplicados tras normalizar: V4 falla | Consulta de detección en [quickstart.md](quickstart.md) §1 |
| `save()` hace `merge` si `version` no es `null` en una entidad nueva | `@Version Long` envoltorio; IT de creación cuenta sentencias (R4) |
| La excepción de bloqueo optimista salta en el `commit` y llega como 500 | `flush` explícito dentro del `try` del servicio (R4) |
| Hibernate no traduce `function('catalog_normalize', …)` en JPQL | Alternativa: `@Query(nativeQuery = true)`; cubierto por `ClassificationAdminIT` |
| Valor de enum desconocido en el cuerpo responde 400 sin `errors` | Documentado en el contrato; cambiarlo exigiría tocar el handler (R8) |
| Bean Validation y dominio divergen y una entrada válida da 500 | Constantes compartidas; tests de controlador con los límites exactos |

## Complexity Tracking

Sin violaciones de la Constitución ni de la spec que justificar. La duda sobre SC-004 se resolvió
con la opción B de R11 (2026-11-07): ningún test de la 003 cambia.
