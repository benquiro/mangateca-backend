# Implementation Plan: Higiene operacional e integración continua

**Branch**: `027-operational-hygiene-ci` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/027-operational-hygiene-ci/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

Cierra las tres brechas operacionales entre los módulos `platform`, `identity` y `cart` sin alterar ningún contrato HTTP público (`/api/v1/**`) ni relajar las reglas de seguridad de producción:

1. **Integración continua completa (`.github/workflows/ci.yml`)**: verifica compilación sin advertencias (`-Xlint:all,-processing` + `failOnWarning`), límites modulares (`ModularityTests`), pruebas unitarias y de integración con Testcontainers PostgreSQL 18, contrato OpenAPI y semilla en cada pull request hacia `main`, cada push a `main` y bajo demanda (`workflow_dispatch`), con acciones fijadas por SHA completo, permisos de solo lectura y cancelación de corridas previas en curso en la misma rama de un PR (R1).
2. **Perfil `dev` completo, sin fricción manual y aislado**: añade exclusivamente en `application-dev.yaml` la contraseña local por defecto del recolector de métricas (`mangateca-local`, coherente con el stack local de Prometheus) y cuotas holgadas de límite de peticiones (`60/min` en `auth`, `600/min` en `general`), mantiene intactos los valores estrictos en `application.yaml` (incluyendo `HttpOnly=true`, `Secure=true` y `SameSite=Strict` en la cookie de renovación en todos los entornos), e impide en el arranque combinar el perfil `dev` con cualquier otro perfil (`DevProfileIsolationValidator`) (R2, R3).
3. **Trabajos programados de limpieza de tokens de renovación y carritos obsoletos**:
   - En `identity`: purga diaria (`0 30 3 * * *`) de filas en `refresh_tokens` con `expires_at < now - retention` (`P7D` por defecto), desvinculando previamente `replaced_by = NULL` para no fallar por integridad referencial ni borrar tokens dentro de su ventana de retención y preservando al 100 % la detección de robo de sesión por reutilización (R4, R5, R7).
   - En `cart`: purga diaria (`0 45 3 * * *`) de filas en `carts` con `updated_at < now - retention` (`P30D` por defecto, con o sin líneas, en cascada con `cart_items`), preservando los carritos activos y todos los escenarios de la semilla de demostración (R6, R7).
   - Ambos trabajos se desactivan por propiedad booleana en `application-test.yaml`, corren con `requestId` propio en el MDC y exponen los contadores `mangateca_identity_refresh_tokens_cleaned_total` y `mangateca_cart_abandoned_carts_cleaned_total` en `/actuator/prometheus` sin PII (R7).
   - Nueva migración `V16__cleanup_indexes.sql` con `ON DELETE SET NULL` en `refresh_tokens_replaced_by_fkey` y los índices `refresh_tokens_expires_at_idx` y `carts_updated_at_idx` (R8).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Data JPA, Security 7, Actuator con Micrometer Prometheus), Spring Modulith 2.1.2, Flyway, Testcontainers PostgreSQL 18. **Nuevas dependencias**: ninguna (cero cambios en `pom.xml`, no requiere ADR nuevo).

**Storage**: PostgreSQL 18. Nueva migración `src/main/resources/db/migration/V16__cleanup_indexes.sql` (solo restricción FK `ON DELETE SET NULL` e índices B-tree `refresh_tokens_expires_at_idx` y `carts_updated_at_idx`). Migraciones `V1`–`V15` y semilla `V1`–`V8` intactas.

**Testing**: JUnit 5 + AssertJ; `@SpringBootTest` + Testcontainers PostgreSQL 18 (`@ServiceConnection`); `@JdbcTest` en `IndexReviewMigrationIT`. Unitarios sin Spring para validación del workflow CI (`CiWorkflowTests`), aislamiento del perfil `dev` (`DevProfileIsolationTests`) y propiedades/servicios de limpieza (`IdentityPropertiesTests`, `CartCleanupPropertiesTests`). Integración con PostgreSQL real para `RefreshTokenCleanupIT`, `AbandonedCartCleanupIT` e `IndexReviewMigrationIT`.

**Target Platform**: servidor Linux / contenedor OCI; integración continua en GitHub Actions (`ubuntu-latest` con soporte de contenedores Docker preinstalado).

**Project Type**: web-service (monolito modular).

**Performance Goals**: consultas de limpieza indexadas en `refresh_tokens (expires_at)`, `refresh_tokens (replaced_by)` y `carts (updated_at)` sin recorridos secuenciales ni bloqueo de sesiones o carritos activos; ejecución de `./mvnw -B verify` en CI acotada a `timeout-minutes: 25`.

**Constraints**: cero cambios en el contrato HTTP (`/api/v1/**`) y OpenAPI (`docs/api/openapi.json` idéntico); cumplimiento estricto de la Constitución V (`HttpOnly`, `Secure` y `SameSite` explícito siempre activos en la cookie de renovación); cero PII o tokens en logs y métricas; cero advertencias de compilación (`-Xlint:all,-processing` y `failOnWarning`).

**Scale/Scope**: 1 workflow de GitHub Actions (`.github/workflows/ci.yml`), 1 migración Flyway (`V16__cleanup_indexes.sql`), 1 validador de aislamiento de perfil en `platform.security`, 3 clases nuevas y 2 adaptadas en `identity`, 3 clases nuevas y 1 adaptada en `cart`, 2 ficheros YAML de configuración (`application-dev.yaml`, `application-test.yaml`), actualización de `README.md`, `docs/observability.md` y `docs/security.md`.

No quedan «NEEDS CLARIFICATION»: las 6 preguntas de alcance se cerraron en `spec.md` y [research.md](research.md) (R1–R9) detalla las decisiones técnicas.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Cada trabajo de limpieza vive dentro de su propio módulo (`identity.{application,config,domain}`, `cart.{application,config,domain}`); el aislamiento de `dev` vive en `platform.security`. Sin paquetes horizontales globales. | ✅ |
| I | Límites verificados con Modulith | Cero dependencias nuevas entre módulos: `identity` sigue con cero dependencias y `cart` solo depende de `catalog` e `inventory`. La correlación de tareas programadas (`ScheduledTaskCorrelationHandler` en `platform.observability`) actúa vía `ObservationRegistry` sin que `identity` ni `cart` importen `platform`. Verificado por `ModularityTests`. | ✅ |
| II | Integridad del dominio | `IdentityProperties.RefreshTokens` y `CartCleanupProperties` son `record` con validación en su constructor compacto (`retention` estrictamente positivo, `cron` no vacío). | ✅ |
| III | Stack estable; cero dependencias nuevas sin ADR | Solo APIs nativas de Java 25, Spring Boot 4.1.2, Spring Data JPA, Micrometer y GitHub Actions. No se añade ninguna dependencia en `pom.xml`. | ✅ |
| III | Records para configuración y DTOs | `IdentityProperties.RefreshTokens` y `CartCleanupProperties` son `record`. | ✅ |
| IV | Flyway versionado; migraciones aplicadas intactas | Se añade únicamente `V16__cleanup_indexes.sql`; `V1`–`V15` permanecen inmutables (`SchemaDriftIT`). | ✅ |
| IV | `ddl-auto=validate`, `open-in-view=false`, `@Transactional` en aplicación | Los servicios `RefreshTokenCleanupService` y `AbandonedCartCleanupService` declaran `@Transactional` en la capa de aplicación y ejecutan sentencias `UPDATE`/`DELETE` acotadas por predicado temporal sin N+1. | ✅ |
| IV | Contrato HTTP y JSpecify | Ningún endpoint cambia; paquetes ya anotados con `@NullMarked`. | ✅ |
| V | Seguridad por defecto y cookie `refresh_token` | `RefreshCookieFactory` mantiene `httpOnly(true)`, `secure(true)` y `sameSite` explícito en todos los entornos (clarificación Q1, FR-007). `/actuator/prometheus` sigue cerrado en producción sin variable de entorno y protegido con HTTP Basic (`metrics:mangateca-local`) en `dev`. | ✅ |
| VI | Calidad verificable y Testcontainers | Tests unitarios rápidos para reglas de configuración, aislamiento de perfil `dev` y contrato de `ci.yml`; ITs con Testcontainers PostgreSQL real para la limpieza de `refresh_tokens` (incluyendo cadenas `replaced_by` y preservación de detección de robo), limpieza de `carts` y verificación de índices en `V16`. Cero advertencias con `-Xlint:all,-processing` y `failOnWarning`. | ✅ |
| VII | KISS / YAGNI y trade-offs documentados | Sin interfaces especulativas; clases concretas cohesivas siguiendo el patrón existente de `OrderSchedulingConfiguration` y `EventPublicationCleanupJob`. Trade-offs documentados en la tabla siguiente. | ✅ |
| Hig. | Secretos por entorno, métricas sin PII, logs estructurados | La contraseña `mangateca-local` existe solo en `application-dev.yaml` (y `DevProfileIsolationValidator` impide combinar `dev` con cualquier otro perfil); los contadores de limpieza no tienen etiquetas dinámicas y los logs solo registran conteos y duración de retención con `requestId`. | ✅ |
| DoD | Compila sin advertencias, tests pasan, OpenAPI intacto | `./mvnw -B verify` valida todo el repositorio en local y en `.github/workflows/ci.yml`. | ✅ |

**Resultado pre-Phase 0**: PASS.

**Resultado post-Phase 1** (tras `research.md`, `data-model.md`, `contracts/operations.md` y `quickstart.md`): PASS. Ninguna regla de la Constitución v6.0.0 se viola ni requiere excepción.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Separar `RefreshTokenCleanupJob` / `AbandonedCartCleanupJob` (en `config`) de `RefreshTokenCleanupService` / `AbandonedCartCleanupService` (en `application`) | Permitir que en el perfil `test` el bean `@Scheduled` no se registre (`cleanup-enabled=false`) mientras que el servicio transaccional de aplicación sigue disponible para ser invocado de forma determinista desde los ITs (mismo patrón que `OrderSchedulingConfiguration` + `OrderExpirationJob` + `OrderExpirationService`). | Poner `@Scheduled` directamente en el `@Service`: en el perfil `test` correría en segundo plano o, si se desactivara el servicio con `@ConditionalOnProperty`, no podría inyectarse en los ITs. | 1 clase de configuración y 1 clase job liviana por módulo, sin interfaces. |
| `DevProfileIsolationValidator` en `platform.security` + comprobación de perfil en `SecurityConfiguration` y `JwtKeyConfiguration` | Impedir que `SPRING_PROFILES_ACTIVE=dev,prod` active simultáneamente datos semilla, claves JWT efímeras, orígenes HTTP o la contraseña local de métricas junto con un perfil no local (FR-006). | Confiar en `environment.matchesProfiles("dev \| test")`: devuelve `true` aunque `prod` también esté activo. | 1 clase concreta de validación invocada durante la creación del contexto. |
| `UPDATE` de desvinculación + `ON DELETE SET NULL` en `V16__cleanup_indexes.sql` | Evitar fallos de clave foránea en `refresh_tokens.replaced_by` cuando se purgan tokens expirados sin borrar nunca tokens más recientes cuya expiración aún está dentro de la ventana de retención (FR-009). | `ON DELETE CASCADE` (borraría tokens vigentes o en ventana de retención si apuntaran al eliminado) o cargar entidades en memoria (N consultas). | 1 sentencia `UPDATE` indexada previa al `DELETE` en la misma transacción y 1 `ALTER TABLE` en `V16`. |
| Flujo `.github/workflows/ci.yml` separado de `dependency-scan.yml` | Ejecutar `./mvnw -B verify` rápido en cada PR y push a `main` sin depender de la descarga y disponibilidad de la base externa NVD de OWASP. | Ejecutar `./mvnw verify dependency-check:check` en un único job: acoplaría cada PR a tiempos de hasta 60 min y posibles caídas de la API de NVD. | 1 fichero de workflow adicional en `.github/workflows/`. |

## Project Structure

### Documentation (this feature)

```text
specs/027-operational-hygiene-ci/
├── plan.md              # Este documento (/speckit-plan)
├── research.md          # Phase 0: decisiones R1–R9 (/speckit-plan)
├── data-model.md        # Phase 1: entidades, migración V16 y propiedades (/speckit-plan)
├── quickstart.md        # Phase 1: escenarios ejecutables de validación (/speckit-plan)
├── contracts/
│   └── operations.md    # Phase 1: contrato de CI, perfiles, métricas y logs (/speckit-plan)
└── tasks.md             # Phase 2 (/speckit-tasks - NO creado por /speckit-plan)
```

### Source Code (repository root)

```text
.github/workflows/
└── ci.yml                                                          # nuevo (FR-001..FR-004)

src/main/resources/
├── application.yaml                                                # + propiedades por defecto de limpieza (identity y cart)
├── application-dev.yaml                                            # + metrics.password=mangateca-local y rate-limit 60/600 (FR-005)
└── db/migration/
    └── V16__cleanup_indexes.sql                                    # nuevo: FK ON DELETE SET NULL + índices expires_at y updated_at (FR-009, FR-012)

src/test/resources/
└── application-test.yaml                                           # + cleanup-enabled=false en identity y cart (FR-011)

src/main/java/com/mangateca/api/
├── platform/security/
│   ├── DevProfileIsolationValidator.java                           # nuevo: rechaza combinar dev con cualquier otro perfil (FR-006)
│   └── SecurityConfiguration.java                                  # cambia: registra/invoca validación de aislamiento del perfil dev
├── identity/
│   ├── application/
│   │   └── RefreshTokenCleanupService.java                         # nuevo: purga transaccional por expires_at < cutoff + contador + log (FR-008, FR-009, FR-011)
│   ├── config/
│   │   ├── IdentityProperties.java                                 # cambia: añade record RefreshTokens (cleanupEnabled, retention P7D, cleanupCron)
│   │   ├── JwtKeyConfiguration.java                                # cambia: valida que dev no esté combinado con otros perfiles antes de generar claves efímeras
│   │   ├── IdentityCleanupSchedulingConfiguration.java             # nuevo: @ConditionalOnBooleanProperty + registro del job y métrica
│   │   └── RefreshTokenCleanupJob.java                             # nuevo: @Scheduled(cron = "0 30 3 * * *") con correlación MDC
│   └── domain/
│       └── RefreshTokenRepository.java                             # cambia: + unlinkReplacedByForExpiredBefore(cutoff) y deleteExpiredBefore(cutoff)
└── cart/
    ├── application/
    │   └── AbandonedCartCleanupService.java                        # nuevo: purga transaccional por updated_at < cutoff + contador + log (FR-010, FR-011)
    ├── config/
    │   ├── CartCleanupProperties.java                              # nuevo: record @ConfigurationProperties("mangateca.cart.cleanup") (enabled, retention P30D, cron)
    │   ├── CartCleanupSchedulingConfiguration.java                 # nuevo: @EnableConfigurationProperties + subconfiguración @ConditionalOnBooleanProperty con @EnableScheduling + job
    │   └── AbandonedCartCleanupJob.java                            # nuevo: @Scheduled(cron = "0 45 3 * * *") con correlación MDC
    └── domain/
        └── CartRepository.java                                     # cambia: + deleteInactiveBefore(cutoff)

src/test/java/com/mangateca/api/
├── build/
│   └── CiWorkflowTests.java                                        # nuevo: verifica disparadores, SHAs inmutables, permisos, concurrencia y comando de ci.yml
├── persistence/
│   └── IndexReviewMigrationIT.java                                 # cambia: verifica V16 aplicada, índices nuevos, FK ON DELETE SET NULL y 0 redundancias
├── platform/security/
│   ├── DevProfileIsolationTests.java                               # nuevo: verifica aislamiento de dev, propiedades de application-dev.yaml y cookies Secure
│   └── ProductionCorsStartupTests.java                             # cambia/amplía: verifica que dev,prod es rechazado
├── identity/
│   ├── IdentityPropertiesTests.java                                # cambia/nuevo: valida retention positivo y valores por defecto de RefreshTokens
│   └── RefreshTokenCleanupIT.java                                  # nuevo: US3-1, US3-2, US3-4, cadenas replaced_by, métrica, log con requestId sin PII, job desactivado en test
└── cart/
    ├── CartCleanupPropertiesTests.java                             # nuevo: valida retention positivo y valores por defecto de CartCleanupProperties
    └── AbandonedCartCleanupIT.java                                 # nuevo: US3-3, US3-4, carritos con líneas y vacíos, preservación de semilla, métrica y log con requestId sin PII

README.md                                                           # cambia: documenta flujo CI, valores de dev y limpieza automática (FR-013)
docs/
├── observability.md                                                # cambia: documenta contadores y logs de limpieza de tokens y carritos y credencial dev (FR-013)
└── security.md                                                     # cambia: documenta cuotas de dev, aislamiento del perfil dev y retención de refresh_tokens (FR-013)
```

**Structure Decision**: Todo el código sigue la estructura modular vertical existente bajo `com.mangateca.api.{platform,identity,cart}` sin introducir módulos ni paquetes horizontales nuevos.

## Complexity Tracking

Sin violaciones de la Constitución que justificar.
