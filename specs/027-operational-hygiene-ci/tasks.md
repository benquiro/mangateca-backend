---
description: "Task list for 027-operational-hygiene-ci"
---

# Tasks: Higiene operacional e integración continua

**Input**: Design documents from `/specs/027-operational-hygiene-ci/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/operations.md](contracts/operations.md),
[quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo se escriben los tests unitarios e IT que fija el plan:
  - Unitarios sin Spring ni BD: `CiWorkflowTests`, `DevProfileIsolationTests`, `ProductionCorsStartupTests`, `IdentityPropertiesTests` y `CartCleanupPropertiesTests`.
  - Integración con Testcontainers PostgreSQL 18 (`@ServiceConnection`): `IndexReviewMigrationIT` (`@JdbcTest`), `RefreshTokenCleanupIT` y `AbandonedCartCleanupIT` (`@SpringBootTest`).
  - Sin tests de getters ni de records sin validación; sin mocks de entidades, records ni VOs.
- **Test-first**: dentro de cada fase de historia de usuario, las tareas de prueba van antes de la implementación que cubren y deben fallar (o no compilar) hasta que dicha implementación exista.
- **Ya existen y MUST seguir en verde**: `ModularityTests`, `SchemaDriftIT`, `OpenApiContractIT`, `PublicContractTests`, `ApiCompatibilityIT`, `SeedDataIT`, `MetricsEndpointIT` y `RateLimitIT`.
- **Fronteras modulares (Principio I)**:
  - `identity` mantiene cero dependencias hacia otros módulos; `cart` solo depende de `catalog` e `inventory`.
  - Ni `identity` ni `cart` importan tipos de `platform`. La correlación `requestId` en ejecuciones programadas la aporta `ScheduledTaskCorrelationHandler` vía `ObservationRegistry`, y cada job asegura `MDC.get("requestId")` / `UUID.randomUUID().toString()` en el MDC de SLF4J si se invoca directamente fuera del scheduler.
- **Contrato HTTP intacto**: ningún endpoint bajo `/api/v1/**` ni `docs/api/openapi.json` cambia.
- **Privacidad (Higiene Operacional / SC-005)**: ningún log ni métrica incluye `userId`, `customerId`, correos electrónicos, valores en claro ni hashes de tokens. Los contadores `mangateca.identity.refresh.tokens.cleaned` (`mangateca_identity_refresh_tokens_cleaned_total`) y `mangateca.cart.abandoned.carts.cleaned` (`mangateca_cart_abandoned_carts_cleaned_total`) se registran al arrancar en `0.0` sin etiquetas dinámicas.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: puede ejecutarse en paralelo (archivos distintos, sin dependencias de tareas incompletas).
- **[Story]**: historia de usuario a la que pertenece (`[US1]`, `[US2]`, `[US3]`).
- Cada tarea incluye la ruta exacta del archivo que crea o modifica y las restricciones literales de `data-model.md` y `contracts/operations.md`.

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Configuración base de propiedades por entorno (`application.yaml`, `application-dev.yaml`, `application-test.yaml`) necesaria para el perfil `dev`, el perfil `test` y los trabajos de limpieza, sin alterar el comportamiento de los tests existentes.

- [X] T001 Actualizar `src/main/resources/application.yaml` añadiendo las propiedades por defecto de limpieza: `mangateca.identity.refresh-tokens.cleanup-enabled: true`, `mangateca.identity.refresh-tokens.retention: P7D`, `mangateca.identity.refresh-tokens.cleanup-cron: "0 30 3 * * *"`, `mangateca.cart.cleanup.enabled: true`, `mangateca.cart.cleanup.retention: P30D` y `mangateca.cart.cleanup.cron: "0 45 3 * * *"`, manteniendo intactos `mangateca.rate-limit.auth-requests-per-minute: 10`, `mangateca.rate-limit.general-requests-per-minute: 120`, `mangateca.identity.refresh-cookie.same-site: Strict` y la ausencia de `mangateca.observability.metrics.password` (FR-005, FR-007, FR-008, FR-010, FR-011)
- [X] T002 [P] Actualizar `src/main/resources/application-dev.yaml` añadiendo exclusivamente para el perfil `dev`: `mangateca.observability.metrics.password: mangateca-local`, `mangateca.rate-limit.auth-requests-per-minute: 60` y `mangateca.rate-limit.general-requests-per-minute: 600` (FR-005, R3)
- [X] T003 [P] Actualizar `src/test/resources/application-test.yaml` desactivando los jobs programados en segundo plano durante las pruebas mediante `mangateca.identity.refresh-tokens.cleanup-enabled: false` y `mangateca.cart.cleanup.enabled: false` (FR-011, R7)

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Migración Flyway `V16__cleanup_indexes.sql` y records de configuración validados (`IdentityProperties.RefreshTokens` y `CartCleanupProperties`) que fundamentan la integridad del esquema y la configuración de los módulos.

**⚠️ CRITICAL**: Completar antes de iniciar las fases de las historias de usuario.

- [X] T004 Crear la migración `src/main/resources/db/migration/V16__cleanup_indexes.sql` que reemplaza la restricción `refresh_tokens_replaced_by_fkey` por `FOREIGN KEY (replaced_by) REFERENCES refresh_tokens (id) ON DELETE SET NULL` y crea los índices B-tree `refresh_tokens_expires_at_idx ON refresh_tokens (expires_at)` y `carts_updated_at_idx ON carts (updated_at)` sin modificar migraciones `V1`–`V15` (FR-009, FR-012, R5, R8)
- [X] T005 [P] Actualizar `src/test/java/com/mangateca/api/persistence/IndexReviewMigrationIT.java` para verificar que la versión `'16'` figura con `success = true` en `flyway_schema_history`, que existen `refresh_tokens_expires_at_idx` (`ON public.refresh_tokens USING btree (expires_at)` sin `WHERE`) y `carts_updated_at_idx` (`ON public.carts USING btree (updated_at)` sin `WHERE`), que `refresh_tokens_replaced_by_fkey` tiene `confdeltype = 'n'` (`ON DELETE SET NULL`) en `pg_constraint` y que `hasNoRedundantIndexes()` sigue pasando sin redundancias (FR-009, FR-012, data-model §2)
- [X] T006 [P] Crear `src/test/java/com/mangateca/api/identity/IdentityPropertiesTests.java` (test unitario sin Spring) verificando los valores por defecto de `IdentityProperties.RefreshTokens` (`cleanupEnabled = true`, `retention = Duration.ofDays(7)`, `cleanupCron = "0 30 3 * * *"`) y que el constructor compacto lanza `IllegalArgumentException` cuando `retention` es `Duration.ZERO` o negativo (`requirePositive(retention, "refresh-tokens.retention")`) o cuando `cleanupCron` es nulo o en blanco (`isBlank()`) (FR-008, data-model §3.1)
- [X] T007 [P] Crear `src/test/java/com/mangateca/api/cart/CartCleanupPropertiesTests.java` (test unitario sin Spring) verificando los valores por defecto de `CartCleanupProperties` (`enabled = true`, `retention = Duration.ofDays(30)`, `cron = "0 45 3 * * *"`) y que el constructor compacto lanza `IllegalArgumentException("mangateca.cart.cleanup.retention debe ser positivo")` si `retention == null || retention.isZero() || retention.isNegative()`, y lanza `IllegalArgumentException` si `cron == null || cron.isBlank()` (FR-010, data-model §3.2)
- [X] T008 Ampliar `src/main/java/com/mangateca/api/identity/config/IdentityProperties.java` añadiendo el componente `@DefaultValue RefreshTokens refreshTokens` y el record anidado `RefreshTokens(@DefaultValue("true") boolean cleanupEnabled, @DefaultValue("P7D") Duration retention, @DefaultValue("0 30 3 * * *") String cleanupCron)` cuyo constructor compacto valida `requirePositive(retention, "refresh-tokens.retention")` (lanza `IllegalArgumentException` si `retention == null || retention.isZero() || retention.isNegative()`) y valida que `cleanupCron` no sea nulo ni en blanco (`cleanupCron == null || cleanupCron.isBlank()` → `IllegalArgumentException`) (FR-008, FR-011, data-model §3.1)
- [X] T009 [P] Crear `src/main/java/com/mangateca/api/cart/config/CartCleanupProperties.java` como record `@ConfigurationProperties("mangateca.cart.cleanup")` con `@DefaultValue("true") boolean enabled`, `@DefaultValue("P30D") Duration retention` y `@DefaultValue("0 45 3 * * *") String cron`, cuyo constructor compacto lanza `IllegalArgumentException("mangateca.cart.cleanup.retention debe ser positivo")` si `retention == null || retention.isZero() || retention.isNegative()` y lanza `IllegalArgumentException` si `cron == null || cron.isBlank()` (FR-010, FR-011, data-model §3.2)

**Checkpoint**: `IndexReviewMigrationIT`, `IdentityPropertiesTests` y `CartCleanupPropertiesTests` pasan en verde.

---

## Phase 3: User Story 1 - Verificación automática de compilación, arquitectura y pruebas en integración continua (Priority: P1) 🎯 MVP

**Goal**: Ejecutar automáticamente `./mvnw -B verify` (compilación sin advertencias con `-Xlint:all,-processing` y `failOnWarning`, `ModularityTests`, tests unitarios e ITs con Testcontainers PostgreSQL 18, contrato OpenAPI y semilla) en cada pull request hacia `main`, cada push a `main` y mediante `workflow_dispatch`, con acciones fijadas por SHA completo, permisos de solo lectura y cancelación de corridas previas en curso solo para PRs.

**Independent Test**: Ejecutar `./mvnw -B test -Dtest=CiWorkflowTests` para validar la estructura y restricciones de seguridad/concurrencia de `.github/workflows/ci.yml`, y ejecutar `./mvnw -B verify` comprobando que el comando exacto del workflow completa toda la suite sin errores ni advertencias.

### Tests for User Story 1

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T010 [US1] Crear `src/test/java/com/mangateca/api/build/CiWorkflowTests.java` (test unitario sin Spring) que lea `.github/workflows/ci.yml` y verifique: (1) disparadores `pull_request` (`branches: [main]`), `push` (`branches: [main]`) y `workflow_dispatch`; (2) `permissions` con `contents: read` como único permiso; (3) `concurrency` con `group: ci-${{ github.workflow }}-${{ github.event.pull_request.number || github.ref }}` y `cancel-in-progress: ${{ github.event_name == 'pull_request' }}`; (4) `runs-on: ubuntu-latest` y `timeout-minutes: 25`; (5) todos los pasos `uses:` fijados por SHA hexadecimal completo de 40 caracteres (`actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1` y `actions/setup-java@77dd5b2ce225ea11469928ac317850245a74ae78` con `distribution: temurin`, `java-version: '25'`, `cache: maven`); y (6) ejecución del comando `./mvnw -B verify` sin `-DskipTests` ni `-Dmaven.test.skip` (FR-001..FR-004, contracts/operations.md §1)

### Implementation for User Story 1

- [X] T011 [US1] Crear `.github/workflows/ci.yml` con nombre `ci`, disparadores `pull_request` (`branches: [main]`), `push` (`branches: [main]`) y `workflow_dispatch`, `permissions: { contents: read }`, bloque `concurrency` (`group: ci-${{ github.workflow }}-${{ github.event.pull_request.number || github.ref }}`, `cancel-in-progress: ${{ github.event_name == 'pull_request' }}`), job `verify` en `ubuntu-latest` con `timeout-minutes: 25`, `actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1`, `actions/setup-java@77dd5b2ce225ea11469928ac317850245a74ae78` (Temurin 25, caché `maven`) y paso `./mvnw -B verify` (FR-001..FR-004, R1)

**Checkpoint**: `./mvnw -B test -Dtest=CiWorkflowTests` pasa en verde y `.github/workflows/ci.yml` cumple todos los requisitos de US1.

---

## Phase 4: User Story 2 - Perfil de desarrollo local completo, aislado y sin fricción manual (Priority: P1)

**Goal**: Permitir arrancar en el perfil `dev` con un solo comando disponiendo de credencial local por defecto para `/actuator/prometheus` (`mangateca-local`) y cuotas de desarrollo holgadas (`60/min` en `auth`, `600/min` en `general`), preservando intactas las exigencias de producción fuera de `dev` y `test` (incluyendo cookies `HttpOnly`, `Secure` y `SameSite=Strict` en todos los entornos) y abortando el arranque con `IllegalStateException` si `dev` se combina con cualquier otro perfil.

**Independent Test**: Ejecutar `./mvnw -B test -Dtest=DevProfileIsolationTests,ProductionCorsStartupTests` para comprobar el rechazo inmediato de combinaciones como `dev,prod`, `dev,staging` o `dev,test`, la carga de los valores por defecto en `application-dev.yaml` sin contaminar `application.yaml`, y la preservación de `HttpOnly=true`, `Secure=true` y `SameSite=Strict` en `RefreshCookieFactory`.

### Tests for User Story 2

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T012 [P] [US2] Crear `src/test/java/com/mangateca/api/platform/security/DevProfileIsolationTests.java` (test unitario sin BD) que verifique: (1) `DevProfileIsolationValidator` acepta sin perfiles, `dev` en solitario, `test` en solitario o `prod` en solitario (e ignora duplicados como `dev,dev`), pero lanza `IllegalStateException` descriptiva cuando `dev` se combina con cualquier otro perfil (`dev,prod`, `prod,dev`, `dev,staging`, `dev,test`); (2) `JwtKeyConfiguration` rechaza generar claves RSA efímeras y lanza `IllegalStateException` si `dev` está combinado con otro perfil (`dev,prod`); (3) `application-dev.yaml` define `mangateca.observability.metrics.password=mangateca-local`, `mangateca.rate-limit.auth-requests-per-minute=60` y `mangateca.rate-limit.general-requests-per-minute=600`, mientras que `application.yaml` mantiene `auth-requests-per-minute=10`, `general-requests-per-minute=120` y no define `mangateca.observability.metrics.password`; y (4) `RefreshCookieFactory` emite y limpia la cookie `refresh_token` siempre con `HttpOnly=true`, `Secure=true` y `SameSite=Strict` (US2-1..US2-5, FR-005..FR-007)
- [X] T013 [P] [US2] Ampliar `src/test/java/com/mangateca/api/platform/security/ProductionCorsStartupTests.java` con un caso de prueba que verifique que invocar `SecurityConfiguration.corsFilter(...)` con perfiles activos `"dev", "prod"` o `"dev", "staging"` lanza `IllegalStateException` indicando que el perfil `dev` no puede combinarse con otros perfiles (US2-4, FR-006)

### Implementation for User Story 2

- [X] T014 [US2] Crear `src/main/java/com/mangateca/api/platform/security/DevProfileIsolationValidator.java` con validación estática sobre `Environment` que normalice `environment.getActiveProfiles()` (ignorando blancos y duplicados) y lance `IllegalStateException` si el conjunto contiene `"dev"` y su tamaño es mayor que 1, indicando los perfiles activos detectados y que el perfil `dev` es exclusivo de desarrollo local (FR-006, R2)
- [X] T015 [US2] Actualizar `src/main/java/com/mangateca/api/platform/security/SecurityConfiguration.java` para registrar/invocar `DevProfileIsolationValidator.validate(environment)` en el arranque de seguridad y en `corsFilter`, garantizando que cualquier combinación de `dev` con otro perfil falle durante la creación del contexto antes de servir tráfico o ejecutar `SeedDataRunner` (FR-006, FR-007, R2)
- [X] T016 [US2] Actualizar `src/main/java/com/mangateca/api/identity/config/JwtKeyConfiguration.java` para comprobar en `resolveKeyPair` que si `dev` figura entre los perfiles activos junto con cualquier otro perfil distinto se lance `IllegalStateException` en lugar de generar un par RSA efímero en memoria, sin importar tipos internos de `platform` (FR-006, FR-007, R2)

**Checkpoint**: `./mvnw -B test -Dtest=DevProfileIsolationTests,ProductionCorsStartupTests,ModularityTests` pasa en verde.

---

## Phase 5: User Story 3 - Limpieza periódica de tokens de renovación y carritos obsoletos (Priority: P2)

**Goal**: Eliminar diariamente los tokens de renovación con `expires_at < now - retention` (`P7D` por defecto, desvinculando `replaced_by = NULL` sin fallar por FK y conservando los tokens dentro de la ventana de retención para detección de robo de sesión) y los carritos con `updated_at < now - retention` (`P30D` por defecto, con o sin líneas, en cascada con `cart_items`), exponiendo los contadores `mangateca_identity_refresh_tokens_cleaned_total` y `mangateca_cart_abandoned_carts_cleaned_total` y registrando logs estructurados con `requestId` sin PII.

**Independent Test**: Ejecutar `./mvnw -B verify -Dit.test=RefreshTokenCleanupIT,AbandonedCartCleanupIT,IndexReviewMigrationIT` contra PostgreSQL 18 en Testcontainers.

### Tests for User Story 3

> **NOTE: Write these tests FIRST, ensure they FAIL before implementation**

- [X] T017 [P] [US3] Crear `src/test/java/com/mangateca/api/identity/RefreshTokenCleanupIT.java` (`@SpringBootTest` + Testcontainers PostgreSQL 18 + `@AutoConfigureMetrics` + `OutputCaptureExtension`) que verifique: (1) `RefreshTokenCleanupService.purgeExpired()` elimina únicamente los tokens con `expires_at < now - P7D` (tanto activos expirados como revocados o rotados cuya expiración superó los 7 días) y conserva intactos los tokens vigentes y los revocados/rotados con `expires_at >= now - P7D` (incluyendo en el borde exacto `expires_at == cutoff`); (2) resuelve cadenas de rotación `replaced_by`: cuando un token antiguo elegible (`expires_at < cutoff`) es referenciado por otro o referencia a un token más reciente con `expires_at >= cutoff`, la purga pone `replaced_by = NULL` sin error de FK y conserva el token más reciente; (3) un token rotado/revocado reciente (`expires_at >= cutoff`) se conserva tras la limpieza y presentar ese token en `/api/v1/auth/refresh` sigue disparando la detección de robo y revocando toda la familia (`family_id`, US3-2); (4) el contador `mangateca.identity.refresh.tokens.cleaned` existe inicializado en `/actuator/prometheus` (`mangateca_identity_refresh_tokens_cleaned_total`) y se incrementa en el número exacto de tokens eliminados; (5) la ejecución de `RefreshTokenCleanupJob` emite una línea de log estructurado `INFO` con `requestId` no vacío, conteo de eliminados y retención, sin exponer `userId`, correos ni hashes/tokens; y (6) en el perfil `test` por defecto (`mangateca.identity.refresh-tokens.cleanup-enabled=false`) el bean `RefreshTokenCleanupJob` no está registrado en el contexto (US3-1, US3-2, US3-4, FR-008, FR-009, FR-011, SC-004, SC-005)
- [X] T018 [P] [US3] Crear `src/test/java/com/mangateca/api/cart/AbandonedCartCleanupIT.java` (`@SpringBootTest` + Testcontainers PostgreSQL 18 + `@AutoConfigureMetrics` + `OutputCaptureExtension`) que verifique: (1) `AbandonedCartCleanupService.purgeAbandoned()` elimina todos los carritos (tanto con líneas en `cart_items` como vacíos) con `updated_at < now - P30D` junto con sus `cart_items` en cascada; (2) conserva intactos los carritos con `updated_at >= now - P30D` (incluido el borde exacto `updated_at == cutoff` y carritos con antigüedad de 13, 10 y 3 días como los de la semilla de demostración); (3) el contador `mangateca.cart.abandoned.carts.cleaned` existe inicializado en `/actuator/prometheus` (`mangateca_cart_abandoned_carts_cleaned_total`) y se incrementa en el número exacto de carritos eliminados; (4) la ejecución de `AbandonedCartCleanupJob` emite una línea de log estructurado `INFO` con `requestId` no vacío, conteo de eliminados y retención, sin exponer `customerId` ni datos personales; y (5) en el perfil `test` por defecto (`mangateca.cart.cleanup.enabled=false`) el bean `AbandonedCartCleanupJob` no está registrado en el contexto (US3-3, US3-4, FR-010, FR-011, SC-004, SC-005)

### Implementation for User Story 3

- [X] T019 [P] [US3] Ampliar `src/main/java/com/mangateca/api/identity/domain/RefreshTokenRepository.java` añadiendo las consultas `@Modifying`: `unlinkReplacedByForExpiredBefore(@Param("cutoff") Instant cutoff)` (`UPDATE refresh_tokens SET replaced_by = NULL WHERE replaced_by IS NOT NULL AND replaced_by IN (SELECT id FROM refresh_tokens WHERE expires_at < :cutoff) AND expires_at >= :cutoff`) y `deleteExpiredBefore(@Param("cutoff") Instant cutoff)` (`DELETE FROM refresh_tokens WHERE expires_at < :cutoff`) (FR-008, FR-009, R4, R5)
- [X] T020 [P] [US3] Ampliar `src/main/java/com/mangateca/api/cart/domain/CartRepository.java` añadiendo la consulta `@Modifying` `deleteInactiveBefore(@Param("cutoff") Instant cutoff)` (`DELETE FROM carts WHERE updated_at < :cutoff`) que borra los carritos inactivos y sus `cart_items` en cascada (FR-010, R6)
- [X] T021 [US3] Crear `src/main/java/com/mangateca/api/identity/application/RefreshTokenCleanupService.java` anotada con `@Service`, que pre-registre al arrancar el contador `Counter.builder("mangateca.identity.refresh.tokens.cleaned").description("Tokens de renovacion expirados eliminados por el trabajo de limpieza").register(registry)` (con `ObjectProvider<MeterRegistry>`) y exponga `@Transactional public int purgeExpired()` calculando `Instant cutoff = clock.instant().minus(properties.refreshTokens().retention())`, ejecutando `unlinkReplacedByForExpiredBefore(cutoff)` seguido de `int deleted = repository.deleteExpiredBefore(cutoff)`, incrementando el contador tras el commit de la transacción (`deleted > 0`) y registrando en `INFO` `"Limpieza de tokens de renovación expirados terminada: eliminados={}, retención={}"` sin PII ni tokens (FR-008, FR-009, FR-011, contracts/operations.md §3)
- [X] T022 [P] [US3] Crear `src/main/java/com/mangateca/api/cart/application/AbandonedCartCleanupService.java` anotada con `@Service`, que pre-registre al arrancar el contador `Counter.builder("mangateca.cart.abandoned.carts.cleaned").description("Carritos inactivos eliminados por el trabajo de limpieza").register(registry)` (con `ObjectProvider<MeterRegistry>` y `ObjectProvider<Clock>`) y exponga `@Transactional public int purgeAbandoned()` calculando `Instant cutoff = clock.instant().minus(properties.retention())`, ejecutando `int deleted = repository.deleteInactiveBefore(cutoff)`, incrementando el contador tras el commit de la transacción (`deleted > 0`) y registrando en `INFO` `"Limpieza de carritos inactivos terminada: eliminados={}, retención={}"` sin PII (FR-010, FR-011, contracts/operations.md §3)
- [X] T023 [P] [US3] Crear `src/main/java/com/mangateca/api/identity/config/RefreshTokenCleanupJob.java` y `src/main/java/com/mangateca/api/identity/config/IdentityCleanupSchedulingConfiguration.java` (`@Configuration(proxyBeanMethods = false)`, `@EnableScheduling`, `@ConditionalOnBooleanProperty(name = "mangateca.identity.refresh-tokens.cleanup-enabled", havingValue = true, matchIfMissing = true)`) que ejecute `@Scheduled(cron = "${mangateca.identity.refresh-tokens.cleanup-cron:0 30 3 * * *}")` delegando en `RefreshTokenCleanupService.purgeExpired()` y asegurando que `MDC.get("requestId")` tenga un UUIDv4 generado si aún no estaba presente en el MDC (restaurándolo al finalizar, sin importar paquetes de `platform`) (FR-008, FR-011, R7)
- [X] T024 [P] [US3] Crear `src/main/java/com/mangateca/api/cart/config/AbandonedCartCleanupJob.java` y `src/main/java/com/mangateca/api/cart/config/CartCleanupSchedulingConfiguration.java` (`@Configuration(proxyBeanMethods = false)`, `@EnableConfigurationProperties(CartCleanupProperties.class)`, `@EnableScheduling` en subconfiguración condicional con `@ConditionalOnBooleanProperty(name = "mangateca.cart.cleanup.enabled", havingValue = true, matchIfMissing = true)`) que ejecute `@Scheduled(cron = "${mangateca.cart.cleanup.cron:0 45 3 * * *}")` delegando en `AbandonedCartCleanupService.purgeAbandoned()` y asegurando que `MDC.get("requestId")` tenga un UUIDv4 generado si aún no estaba presente en el MDC (restaurándolo al finalizar, sin importar paquetes de `platform`) (FR-010, FR-011, R7)

**Checkpoint**: `./mvnw -B verify -Dit.test=RefreshTokenCleanupIT,AbandonedCartCleanupIT,IndexReviewMigrationIT` y `./mvnw -B test -Dtest=ModularityTests` pasan en verde.

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: Documentación operativa en `README.md`, `docs/observability.md` y `docs/security.md` (FR-013) y verificación integral del repositorio (`quickstart.md`).

- [X] T025 [P] Actualizar `README.md` documentando el flujo de integración continua (`.github/workflows/ci.yml`), los valores por defecto del perfil `dev` (`mangateca-local` para `/actuator/prometheus` y cuotas `60/min` y `600/min`), la regla de aislamiento exclusivo del perfil `dev` y los trabajos programados de limpieza de tokens de renovación y carritos inactivos (FR-013)
- [X] T026 [P] Actualizar `docs/observability.md` documentando la credencial por defecto en `dev` (`metrics:mangateca-local`), las nuevas métricas `mangateca_identity_refresh_tokens_cleaned_total` y `mangateca_cart_abandoned_carts_cleaned_total`, los logs estructurados con `requestId` de ambos jobs y sus propiedades de configuración (FR-011, FR-013)
- [X] T027 [P] Actualizar `docs/security.md` documentando el aislamiento del perfil `dev` (`DevProfileIsolationValidator`), las cuotas de límite de peticiones en `dev` (`60/min` y `600/min`) frente a producción (`10/min` y `120/min`), la preservación de `HttpOnly`, `Secure` y `SameSite=Strict` en la cookie `refresh_token`, y la política de retención y limpieza de `refresh_tokens` (`P7D` tras `expires_at` preservando la detección de robo de familia) (FR-005..FR-009, FR-013)
- [X] T028 Ejecutar la validación completa de `specs/027-operational-hygiene-ci/quickstart.md` corriendo `./mvnw -B verify` y comprobando cero advertencias de compilación, `ModularityTests`, `SchemaDriftIT`, `OpenApiContractIT`, `SeedDataIT` y todos los tests nuevos en verde (SC-001..SC-005)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: Sin dependencias; puede comenzar de inmediato (`T001`–`T003`).
- **Foundational (Phase 2)**: Depende de Phase 1; bloquea las historias de usuario (`T004`–`T009`).
- **User Story 1 (Phase 3 - P1 🎯 MVP)**: Depende de Phase 2 (`T010`–`T011`). Independiente de US2 y US3.
- **User Story 2 (Phase 4 - P1)**: Depende de Phase 1 y Phase 2 (`T012`–`T016`). Independiente de US1 y US3.
- **User Story 3 (Phase 5 - P2)**: Depende de Phase 1 y Phase 2 (`T017`–`T024`). Independiente de US1 y US2.
- **Polish (Phase 6)**: Depende de que US1, US2 y US3 estén completadas (`T025`–`T028`).

### User Story Completion Graph

```text
Phase 1: Setup (T001–T003)
    │
    ▼
Phase 2: Foundational (T004–T009)
    ├──► Phase 3: US1 - Integración continua CI (P1, MVP) (T010–T011) ────────┐
    ├──► Phase 4: US2 - Perfil dev aislado y sin fricción (P1) (T012–T016) ───┼──► Phase 6: Polish & Verify (T025–T028)
    └──► Phase 5: US3 - Limpieza de refresh_tokens y carts (P2) (T017–T024) ──┘
```

### Within Each User Story

- Tests (`T010` en US1; `T012`–`T013` en US2; `T017`–`T018` en US3) se escriben PRIMERO y deben fallar antes de implementar el código de producción correspondiente.
- En US3: repositorios (`T019`, `T020`) → servicios transaccionales con métricas (`T021`, `T022`) → jobs y configuraciones de scheduling (`T023`, `T024`).

---

## Parallel Opportunities & Examples

### Parallel Example: Phase 2 (Foundational)

```bash
# Tras crear V16__cleanup_indexes.sql (T004), lanzar en paralelo los tests de migración y propiedades:
Task T005: "Actualizar src/test/java/com/mangateca/api/persistence/IndexReviewMigrationIT.java"
Task T006: "Crear src/test/java/com/mangateca/api/identity/IdentityPropertiesTests.java"
Task T007: "Crear src/test/java/com/mangateca/api/cart/CartCleanupPropertiesTests.java"

# E implementar en paralelo los records de propiedades de identity y cart:
Task T008: "Ampliar src/main/java/com/mangateca/api/identity/config/IdentityProperties.java"
Task T009: "Crear src/main/java/com/mangateca/api/cart/config/CartCleanupProperties.java"
```

### Parallel Example: User Story 2 (Perfil `dev`)

```bash
# Escribir los tests unitarios de aislamiento en paralelo:
Task T012: "Crear src/test/java/com/mangateca/api/platform/security/DevProfileIsolationTests.java"
Task T013: "Ampliar src/test/java/com/mangateca/api/platform/security/ProductionCorsStartupTests.java"
```

### Parallel Example: User Story 3 (Trabajos programados de limpieza en `identity` y `cart`)

```bash
# 1. Escribir en paralelo los IT de limpieza de identity y cart:
Task T017: "Crear src/test/java/com/mangateca/api/identity/RefreshTokenCleanupIT.java"
Task T018: "Crear src/test/java/com/mangateca/api/cart/AbandonedCartCleanupIT.java"

# 2. Implementar en paralelo las consultas de repositorio en identity y cart:
Task T019: "Ampliar src/main/java/com/mangateca/api/identity/domain/RefreshTokenRepository.java"
Task T020: "Ampliar src/main/java/com/mangateca/api/cart/domain/CartRepository.java"

# 3. Implementar en paralelo los servicios y jobs de cada módulo (sin dependencias cruzadas):
Task T021 + T023 (módulo identity) || Task T022 + T024 (módulo cart)
```

---

## Implementation Strategy

### MVP First (User Story 1 + User Story 2 — Priority P1)

1. Completar **Phase 1: Setup** (`T001`–`T003`) y **Phase 2: Foundational** (`T004`–`T009`).
2. Completar **Phase 3: User Story 1** (`T010`–`T011`) y validar con `./mvnw -B test -Dtest=CiWorkflowTests` — puerta de calidad automatizada lista.
3. Completar **Phase 4: User Story 2** (`T012`–`T016`) y validar con `./mvnw -B test -Dtest=DevProfileIsolationTests,ProductionCorsStartupTests` — perfil `dev` listo y aislado.

### Incremental Delivery

1. Setup + Foundational → Esquema `V16` y propiedades validados.
2. Añadir US1 (CI workflow) → Verificación automática en cada PR/push.
3. Añadir US2 (Perfil `dev` aislado) → Experiencia local sin fricción manual y blindada frente a mezclas de perfiles.
4. Añadir US3 (Limpieza de `refresh_tokens` y `carts`) → Higiene de tablas transitorias con observabilidad completa (`RefreshTokenCleanupIT`, `AbandonedCartCleanupIT`).
5. Completar Polish (`T025`–`T028`) → Documentación sincronizada y `./mvnw -B verify` en verde.
