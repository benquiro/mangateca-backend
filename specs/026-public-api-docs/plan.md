# Implementation Plan: Documentación pública de la API

**Branch**: `026-public-api-docs` | **Date**: 2026-11-13 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/026-public-api-docs/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

El contrato de las 47 operaciones anónimas y de cliente se publica como sitio estático en GitHub
Pages, con versiones inmutables `1.MENOR.PARCHE`, registro de cambios y detección de
incompatibilidades antes de publicar. Cada operación lleva descripción y ejemplos realistas de la
semilla, y la verificación habitual comprueba esquema, semilla, secretos y recorridos ejecutados
contra la API.

Decisiones clave (detalle en [research.md](research.md)):

1. **Sitio**: GitHub Pages desplegado por un workflow que solo copia versiones ya verificadas; visor
   Swagger UI 5.34.1 del webjar existente, sin "probar en vivo" (R1, R2, R11).
2. **Fuente única**: descripciones en anotaciones; ejemplos, guía y recorridos en
   `src/main/resources/openapi/`, inyectados por un `OpenApiCustomizer` en el contrato generado, que
   `OpenApiContractIT` ya compara con `docs/api/openapi.json` (R3, R6).
3. **Proyección**: el contrato público y el de administración se derivan de `docs/api/openapi.json`
   podando componentes no alcanzables (R4); `operationId` estables antes de `1.0.0` (R5) y rol de cada
   operación declarado en su requisito de seguridad (`bearerAuth: ["CUSTOMER"]`, R15).
4. **Verificación**: esquema con `json-schema-validator` (ADR-012); completitud, alcance y secretos en
   un test unitario; semilla y recorridos en IT con la semilla cargada (R7, R8).
5. **Publicación**: `scripts/publish-api-docs.sh X.Y.Z` = `verify` + `PublishApiDocsIT`; oasdiff en
   Testcontainers para incompatibilidades y registro de cambios (ADR-011); reconocimientos en
   `docs/api/acknowledgements/`; hashes en `index.json` (R9, R10).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2, springdoc-openapi 3.2.0, Swagger UI 5.34.1 (webjar ya
gestionado). **Nuevas**: `com.networknt:json-schema-validator` 2.x (scope `test`, ADR-012); imagen
`tufin/oasdiff` con etiqueta fija ≥ v1.15.0 ejecutada con Testcontainers (scope `test`, ADR-011);
acciones oficiales de GitHub Pages (`configure-pages`, `upload-pages-artifact`, `deploy-pages`)
fijadas por SHA (ADR-011). Versiones: últimas estables con más de 2 semanas, como en 025.

**Storage**: N/A. Sin migraciones ni cambios de semilla (R13). Archivos versionados en `docs/api/`
(data-model §4–§7).

**Testing**: JUnit 5 + AssertJ; `@SpringBootTest` + Testcontainers `@ServiceConnection`; IT con
`mangateca.seed.enabled=true` en contextos propios para no compartir base con `SeedDataIT` (R7).

**Target Platform**: API sin cambios (Linux/OCI); sitio estático en GitHub Pages.

**Project Type**: web-service (monolito modular) + sitio estático de documentación.

**Performance Goals**: N/A en la API. El sitio no consume cuota de la API.

**Constraints**: producción intacta (FR-005, `api-docs` desactivado); fuente única del contrato
(FR-031); textos en español, nombres sin traducir; sin secretos en ejemplos (FR-028); versiones
inmutables (FR-008); CI no ejecuta tests (ADR-008).

**Scale/Scope**: 0 rutas de API nuevas; 47 operaciones y 13 áreas públicas documentadas; ~135
ejemplos propios + 4 comunes; 5 recorridos; 8 `operationId` renombrados; roles declarados en 33
operaciones; 1 customizer; 14 archivos de ejemplos, `guide.md` y `walkthroughs.json`; 7 clases de test y 5
de apoyo (proyección, ejemplos, índice, registro de cambios, oasdiff); 1 script; 1 workflow;
3 páginas estáticas; 2 ADR; 1 documento nuevo (`docs/api-docs.md`); versión `1.0.0` publicada.

No quedan «NEEDS CLARIFICATION»: la spec tiene 5 clarificaciones y research.md (R1–R15) fija destino,
visor, herramientas y formatos.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Customizer en `platform.web` (junto a `OpenApiConfiguration`); descripciones en los controladores de cada módulo; código de proyección/publicación solo en test (`com.mangateca.api.apidocs`) | ✅ |
| I | Límites verificados | Sin dependencias nuevas entre módulos; el customizer lee recursos, no tipos de otros módulos; `ModularityTests` | ✅ |
| II | Invariantes en el dominio | Sin cambios de dominio | ✅ |
| III | Dependencias nuevas con ADR; nativo primero | ADR-011 (oasdiff + Pages; comparador propio y `openapi-diff` descartados, R9) y ADR-012 (validador; Jackson estricto y validador propio descartados, R8). Swagger UI reutilizado sin dependencia nueva (R2) | ✅ |
| III | Records | Modelos de ejemplos, recorridos e índice como `record` en el código de test | ✅ |
| IV | Rutas `/api/v1`, Problem Details | Sin rutas nuevas; ejemplos de error en `ProblemDetail` validados contra su esquema | ✅ |
| IV | Contrato HTTP | Solo metadatos OpenAPI (descripciones, ejemplos, `operationId`, roles en `security`); respuestas y autorización efectiva idénticas. Renombrar 8 `operationId` y declarar roles antes de la primera publicación (R5, R15) | ✅ |
| V | Acceso anónimo; deny-by-default | Ninguna ruta nueva; docs siguen desactivadas en producción (`ApiDocsProductionIT`); el sitio es externo a la API | ✅ |
| V | Tokens | Ejemplos con marcadores, nunca tokens válidos (FR-018); detector de JWT (FR-028) | ✅ |
| VI | Tests | La spec pide explícitamente estas verificaciones (FR-025–FR-030, US5): permitidas por VI. Testcontainers para PostgreSQL y oasdiff; sin mocks | ✅ |
| VI | Cero advertencias | Código nuevo con `-Xlint:all` y `failOnWarning` | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz nueva; clases concretas | ✅ |
| VII | Sin requisitos no pedidos | Sin sandbox, SDK, "probar en vivo", buscador propio ni traducciones | ✅ |
| VII | Trade-offs | Tabla siguiente | ✅ |
| Hig. | Secretos | El despliegue usa `GITHUB_TOKEN` con permisos mínimos; ningún secreto nuevo. La contraseña de la semilla es pública (`docs/seed-data.md`) | ✅ |
| Hig. | Logs/PII | Ejemplos con datos ficticios de la semilla y dominios reservados (FR-028) | ✅ |
| DoD | OpenAPI documentado | Es el objeto de la feature; `docs/api/openapi.json` regenerado | ✅ |

**Resultado pre-Phase 0**: PASS, con dos ADR nuevos (III).

**Resultado post-Phase 1** (tras data-model y contracts): PASS. Las interfaces nuevas son archivos y
un sitio estático ([contracts/public-site.md](contracts/public-site.md)) y comandos del mantenedor
([contracts/maintainer-commands.md](contracts/maintainer-commands.md)); ningún contrato HTTP, tabla,
evento ni límite de módulo cambia.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| `OpenApiExamplesCustomizer` + archivos de ejemplos | ~135 ejemplos coherentes entre sí y reutilizados por guía y recorridos, dentro del contrato verificado (R3) | `@ExampleObject` en línea | 1 clase (~360 líneas) y 16 archivos de recursos; mover 29 ejemplos existentes |
| Proyección con poda de componentes (test) | Contrato público sin administración ni esquemas suyos (FR-013) | Dos `GroupedOpenApi`; filtrar solo `paths` | 1 clase de test |
| oasdiff vía Testcontainers | FR-010 completo, registro de cambios, excepciones (R9) | Comparador propio; `openapi-diff` | Imagen Docker fija (ADR-011) |
| `json-schema-validator` | FR-026 sobre OpenAPI 3.1 con `$ref` (R8) | Jackson estricto contra DTO | 1 dependencia de test (ADR-012) |
| `ExampleSchemas` y `ExampleComparison` (helpers de test) | Validar ejemplos y comparar respuestas reales con el ejemplo, compartidos por `ApiExamplesSchemaTests`, `ApiExamplesSeedIT` y `WalkthroughsIT` (FR-026, FR-029, FR-030) | Duplicar la lógica en cada test | 2 clases de test pequeñas; un solo punto que mantener |
| Recorridos ejecutables con capturas | FR-017 y FR-030 (R7) | Solo validación estática (descartado en clarify) | 1 IT con un intérprete pequeño de pasos |
| `PublishedVersions` (índice: records, lectura/escritura y validación de identificador) | `PublishedVersionsTests` y `PublishApiDocsIT` leen y validan el mismo `index.json` (FR-007, FR-008) | Duplicar el parseo en los dos tests | 1 clase de test; evita que las dos validaciones diverjan |
| `Changelog` (registro de cambios md/html) | `ApiCompatibilityIT` y `PublishApiDocsIT` producen el mismo registro desde los cambios de oasdiff y los reconocimientos (FR-009, FR-011) | Generarlo dentro de `PublishApiDocsIT` | 1 clase de test; el IT de compatibilidad prueba el mismo código que publica |
| Roles en `security` con `@SecurityRequirement(scopes)` | FR-010 (rol añadido) y FR-014 (rol visible) no son verificables hoy (R15) | `x-required-role` o rol solo en la descripción | Anotación en 8 controladores; posible comparación propia si oasdiff no detecta el cambio de rol |
| Publicación en dos fases (script + IT habilitado por propiedad) | Publicar solo tras `verify` completo sin escribir nada si falla (FR-006) | Publicar dentro de `verify` | 1 script bash; sigue la convención de `-Dmangateca.openapi.update` |
| GitHub Pages + workflow | Dirección estable sin cuenta (FR-001) | Hosting externo | 1 workflow; activación manual de Pages una vez |

## Project Structure

### Documentation (this feature)

```text
specs/026-public-api-docs/
├── plan.md                         # Este archivo
├── research.md                     # Phase 0 (R1–R14)
├── data-model.md                   # Phase 1: ejemplos, recorridos, versiones, índice, changelog
├── quickstart.md                   # Phase 1
├── contracts/
│   ├── public-site.md              # Rutas y garantías del sitio
│   └── maintainer-commands.md      # Comandos y mensajes de fallo
├── checklists/
│   └── requirements.md             # /speckit-specify
└── tasks.md                        # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
pom.xml                                                  # + json-schema-validator (test); dependency:copy del webjar documentado
docs/adr/ADR-011-api-docs-publication.md                 # nuevo: oasdiff, GitHub Pages y acciones
docs/adr/ADR-012-json-schema-validation.md               # nuevo
docs/api-docs.md                                         # nuevo: dónde consultar, publicar, regenerar, alinear con la semilla (FR-032)
docs/seed-data.md                                        # + nota: cambiar la semilla exige alinear ejemplos
README.md                                                # + enlace al sitio y a docs/api-docs.md
docs/api/openapi.json                                    # regenerado (ejemplos, guía, descripciones, operationId)
docs/api/published/index.json                            # nuevo
docs/api/published/1.0.0/{openapi.json,changelog.md,changelog.html}   # nuevo (publicación)
docs/api/admin/1.0.0/openapi.json                        # nuevo (publicación)
docs/api/acknowledgements/.gitkeep                       # nuevo
docs/api/site/{index.html,version.html,404.html,site.css,site.js}     # nuevo
scripts/publish-api-docs.sh                              # nuevo
.github/workflows/api-docs.yml                           # nuevo

src/main/resources/openapi/
├── examples/{common,auth,profile,addresses,classifications,products,series,
│            stock-availability,cart,orders,reviews,my-reviews,wishlist,restock-alerts}.json
├── guide.md
└── walkthroughs.json

src/main/java/com/mangateca/api/
├── platform/web/OpenApiExamplesCustomizer.java          # nuevo: ejemplos, comunes, guía y recorridos (@Order(3))
├── identity/web/AuthController.java, ProfileController.java, AddressController.java   # descripciones, @Tag, operationId; @ExampleObject movidos
├── catalog/web/ProductController.java, SeriesController.java, ClassificationController.java
├── inventory/web/StockAvailabilityController.java
├── cart/web/…Cart…Controller.java
├── order/web/…Order…Controller.java (cliente)
├── review/web/ProductReviewController.java, MyReviewController.java
└── wishlist/web/WishlistController.java, RestockAlertController.java   # descripciones y @Tag

src/test/java/com/mangateca/api/
├── platform/web/OpenApiContractIT.java                  # ANONYMOUS igual; una aserción admite security propio con bearerAuth y roles (R15)
└── apidocs/
    ├── ContractProjection.java                          # proyección pública/admin con poda (R4)
    ├── ContractExamples.java                            # recorre ejemplos del contrato (ubicación + valor)
    ├── PublicContractTests.java                         # FR-012–FR-016, FR-023, FR-024, FR-027, FR-028, operationId estables
    ├── ApiExamplesSchemaTests.java                      # FR-026
    ├── ApiExamplesSeedIT.java                           # FR-020, FR-029 (semilla)
    ├── WalkthroughsIT.java                              # FR-022, FR-030 (semilla, contexto propio)
    ├── Oasdiff.java                                     # contenedor oasdiff + clasificación (R9, R15)
    ├── Changelog.java                                   # registro de cambios md/html (FR-009, FR-011)
    ├── ApiCompatibilityIT.java                          # SC-005 con fixtures
    ├── PublishedVersions.java                           # índice de versiones: records, lectura/escritura, validación
    ├── PublishedVersionsTests.java                      # FR-007, FR-008 (índice y hashes)
    └── PublishApiDocsIT.java                            # publicación; solo con -Dmangateca.apidocs.publish
src/test/resources/apidocs/compatibility/*.json          # fixtures base + una revisión por caso de FR-010
```

**Structure Decision**: el contenido de la documentación vive junto al contrato que genera la API
(anotaciones en cada módulo y recursos en `openapi/`), de modo que `docs/api/openapi.json` es la única
fuente. Todo lo que transforma, verifica o publica ese contrato es código de test en el paquete
`apidocs`, que no forma parte del artefacto de la API. Los controladores de `cart` y `order` son
`CartController` y `OrderController`. `OpenApiExamplesCustomizer` es un `@Component` propio;
`OpenApiConfiguration` no cambia.

### Archivos existentes que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| Controladores públicos de 8 módulos | 002–024 | `description`, `@Tag(description)`; `operationId` explícito en Profile/Addresses; `@SecurityRequirement(scopes)` con el rol en las operaciones de cliente; `@ExampleObject` → recursos | Solo metadatos OpenAPI (8 `operationId` y roles en `security`, antes de `1.0.0`) |
| `platform/web/OpenApiConfiguration.java` | 001/016/020 | Sin cambios; el nuevo customizer corre después (`@Order(3)`) | No |
| `docs/api/openapi.json` | 011 | Regenerado | Sí, solo documentación |
| `src/test/.../platform/web/OpenApiContractIT.java` | 011 | La aserción «no debería declarar security propio» admite `bearerAuth` con roles `CUSTOMER`/`ADMIN` (R15); el resto de aserciones no cambia | No |
| `docs/seed-data.md`, `README.md` | 011 | Notas y enlaces (FR-032) | No |
| `pom.xml` | 001 | Dependencia de test (ADR-012) | No |

## Orden de implementación (R14)

1. `operationId` estables + roles en `security` + proyección + `PublicContractTests` (alcance,
   infraestructura).
2. Customizer, formato de ejemplos, comunes, `ApiExamplesSchemaTests`, reglas de completitud y
   secretos.
3. Descripciones y ejemplos por área (13 áreas, independientes entre sí).
4. Guía, recorridos, `WalkthroughsIT`, `ApiExamplesSeedIT`.
5. Oasdiff, `ApiCompatibilityIT`, publicador, índice y `PublishedVersionsTests`, script.
6. Sitio, workflow, ADR, documentación; verificación final, publicación de prueba en un directorio
   temporal con su sitio, prueba de integrador (SC-001) y `spec-reviewer`, todo **antes** de publicar
   `1.0.0` (inmutable).

**Riesgo**: el paso 6 añade un workflow de despliegue (CI/deploy) y el paso 1 cambia `operationId` y
añade roles a un contrato que consume el frontend; ninguno toca datos ni la autorización efectiva de la
API.

## Escenarios semilla (CLAUDE.md, desde la feature 011)

**Sin escenarios nuevos ni modificados**: la feature no añade entidades, estados, motivos ni
invariantes (R13); solo lee la semilla como fuente de ejemplos. `ApiExamplesSeedIT` y
`WalkthroughsIT` fallan si la semilla deja de respaldar un ejemplo. La carga completa de la semilla
(`SeedDataIT`) MUST pasar antes del commit. `docs/seed-data.md` añade la regla de alineación.

## Complexity Tracking

| Desviación | Por qué hace falta | Alternativa más simple rechazada porque |
|------------|--------------------|-----------------------------------------|
| Dos herramientas nuevas de test (oasdiff, json-schema-validator) | FR-010 y FR-026 | Un comparador o validador propio reimplementa reglas mantenidas por terceros (R8, R9); ADR-011 y ADR-012 |
| Workflow de despliegue nuevo | FR-001 (dirección estable) | Sin workflow, el mantenedor subiría archivos a mano: no reproducible (FR-006) |
