---
description: "Task list for 010-user-administration"
---

# Tasks: User Administration

**Input**: Design documents from `/specs/010-user-administration/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/admin-users.yaml](contracts/admin-users.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que research R14 fija:
  - Invariantes de dominio de `User.block/unblock/changeRole` y de los eventos como tests unitarios
    sin Spring ni BD (VI.2).
  - Seguridad: 401 sin token, 403 para `CUSTOMER` en las 4 operaciones; tokens previos al bloqueo
    o al cambio de rol rechazados; login y refresh rechazados tras bloquear; sin contraseñas,
    hashes ni tokens en respuestas y logs (VI.3, SC-006).
  - Flujo feliz de las 4 operaciones (VI.4) y un test por cada escenario Given-When-Then de
    `spec.md` (tabla «Trazabilidad escenarios → tests»).
  - Concurrencia de FR-015 (`UserAdministrationConcurrencyIT`, SC-004).
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests` y `SchemaDriftIT` **ya existen**: no se genera tarea;
  corren en cada checkpoint. Los IT de 002–009 (`AuthFlowIT`, `ProfileIT`, `ProfileSecurityIT`,
  ...) **no cambian** y MUST seguir en verde: sus tokens no traen `token_version` (= 0, research R3).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient`
  + `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` + `RestTestClient`
  + `IdentityTestClient`, como `identity/ProfileIT.java`. Los tokens se obtienen con login real (no
  `TestTokens`): la validación de `token_version` necesita una fila `users` real.
- **Administradores de prueba**: `IdentityTestClient.registerAdminAndLogin()` (T009) registra un
  usuario, lo promueve con `User.changeRole(ADMIN, now)` vía repositorio y **después** inicia sesión.
  La BD se comparte entre tests: los escenarios que necesitan «únicos administradores habilitados»
  (US2-7, FR-015, concurrencia) llaman antes a `IdentityTestClient.blockOtherEnabledAdmins(keep...)`
  (T009), que bloquea por dominio a todos los administradores habilitados salvo los indicados. Ningún
  otro test depende de administradores creados por otro test.
- **Tiempo**: el bloqueo temporal (5 fallos → 15 min) se provoca con 5 logins fallidos y el reloj
  real; ningún IT necesita `MutableClock`.
- **Nombres de la API** (contrato): respuesta → `id`, `email`, `displayName`, `role`, `status`,
  `temporarilyLocked`, `createdAt` y, en el detalle, `updatedAt`; filtros → `role`, `status`, `q`,
  `page`, `size`; cuerpos → `{"status": "ENABLED"|"BLOCKED"}` y `{"role": "CUSTOMER"|"ADMIN"}`.
- **Tipos de problema** (`urn:mangateca:problem:`): `user-not-found` (404, detalle «La cuenta no
  existe.»), `self-administration` (409, «Un administrador no puede bloquear su cuenta ni cambiar su
  rol.»), `last-admin` (409, «Debe quedar al menos un administrador habilitado.»). Detalle constante,
  sin datos de la cuenta (research R11).
- **Orden de comprobación de los `PUT`** (contrato, research R4): cuerpo (400) → `actorId ==
  userId` (409 `self-administration`) → candado del conjunto de administradores habilitados; actor
  fuera del conjunto (403) → candado de la cuenta (404) → último administrador (409 `last-admin`) →
  efecto.
- **Archivos que no se modifican** (plan): `GlobalExceptionHandler`, `SecurityConfiguration`,
  `RefreshToken`, `RefreshTokenRepository`, `PageParams`, `PageResponse`, `BootstrapAdminRunner`,
  V1–V9, `pom.xml` ni los contratos de 002–009. `User.disable` se conserva (data-model).
- **Sin PII en logs**: solo `userId` y `changedBy`; nunca correo, nombre, contraseñas ni tokens.
- **Fuera de alcance** (spec): auditoría consultable, notificaciones al usuario afectado, motivo o
  duración del bloqueo, crear/editar/eliminar cuentas, restablecer contraseñas ajenas, suplantación,
  búsqueda sin acentos, caché del estado de tokens.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias**. **Nunca** en tareas que tocan `User`,
  `UserAdministrationService`, `AdminUserController` o `IdentityTestClient`.
- **[USn]**: historia de `spec.md` (US1–US3).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]` o `[DOC]`.
- «**Modifica (002)**» marca un archivo existente de la feature 002 («(001)», «(009)» análogos).
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/identity/`,
  `test/` = `src/test/java/com/mangateca/api/identity/`,
  `persistence/` = `src/test/java/com/mangateca/api/persistence/`. Las demás rutas son completas
  desde la raíz del repositorio.

---

## Phase 1: Setup

**Purpose**: ninguno. La feature amplía el módulo `identity` en sus paquetes existentes (plan
«Structure Decision»): sin módulo, dependencia Maven, ADR ni configuración nuevos.

Sin tareas.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: columna `token_version`, operaciones de dominio de `User`, tipos públicos, consultas,
claim en el token, validador de revocación inmediata (FR-016) y soporte de tests. Al cerrar la fase
no existe ninguna ruta nueva, pero 001–009 siguen en verde.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V10 (test-first)

- [X] T001 [TEST] **Modifica (001)** `FlywayMigrationIT`: verifica que V10 está aplicada y que `users.token_version` es `INTEGER NOT NULL DEFAULT 0` (filas existentes quedan en `0`) y que `users_token_version_ck CHECK (token_version >= 0)` rechaza `-1` (JDBC directo, como en la 009). Debe fallar hasta T002. — `persistence/FlywayMigrationIT.java` — data-model «Migración»; Constitución IV
- [X] T002 [MIGRATION] Crear `V10__user_administration.sql` exactamente: `ALTER TABLE users ADD COLUMN token_version INTEGER NOT NULL DEFAULT 0;` y `ALTER TABLE users ADD CONSTRAINT users_token_version_ck CHECK (token_version >= 0);`. Sin índices ni datos. V1–V9 intactas. — `src/main/resources/db/migration/V10__user_administration.sql` — data-model «Migración»; research R3, R7

### Dominio (tests obligatorios VI.2, test-first)

- [X] T003 [TEST] Crear `UserAdministrationTests` (sin Spring ni BD; `User.register(...)` con `Clock.fixed`): (1) `block(now)` sobre cuenta habilitada → `true`, `isEnabled() == false`, `getTokenVersion()` +1, `updatedAt = now`, `role` intacto; segunda llamada → `false` sin cambios (versión y `updatedAt` iguales); (2) `unblock(now)` sobre cuenta bloqueada → `true`, habilitada, `failedLoginAttempts = 0`, `lockedUntil = null`, versión **sin cambio**; sobre cuenta habilitada sin fallos → `false` y `updatedAt` intacto; (3) cuenta habilitada con 5 `registerFailedLogin` (bloqueo temporal vigente): `unblock(now)` → `false` (el estado no cambió) pero `failedLoginAttempts = 0`, `lockedUntil = null` e `isLocked(now) == false`; (4) `changeRole(ADMIN, now)` sobre `CUSTOMER` → `true`, rol `ADMIN`, versión +1, `enabled` intacto (también sobre una cuenta bloqueada: sigue bloqueada, FR-013); mismo rol → `false` sin cambios; `changeRole(null, now)` → `IllegalArgumentException`; (5) `status()` → `ENABLED`/`BLOCKED`; `isEnabledAdmin()` solo para `ADMIN` habilitado; (6) `UserStatusChanged` y `UserRoleChanged` rechazan nulos y `previous == current` con `NullPointerException`/`IllegalArgumentException`. Debe no compilar hasta T004–T005. — `test/domain/UserAdministrationTests.java` — FR-007, FR-009–FR-013, FR-020; data-model «Métodos de dominio nuevos», «Invariantes»
- [X] T004 [P] [CODE] Crear en el paquete raíz `identity` (públicos): `enum AccountStatus { ENABLED, BLOCKED }`; `record UserStatusChanged(UUID userId, UUID changedBy, AccountStatus previous, AccountStatus current, Instant occurredAt)` y `record UserRoleChanged(UUID userId, UUID changedBy, Role previous, Role current, Instant occurredAt)`, ambos con constructor compacto: `Objects.requireNonNull` en cada campo y `IllegalArgumentException` si `previous == current`. Javadoc: sin correo, nombre ni datos sensibles (como `PasswordChanged`). — `main/AccountStatus.java`, `main/UserStatusChanged.java`, `main/UserRoleChanged.java` — FR-020; research R12
- [X] T005 [CODE] **Modifica (002)** `User`: campo `int tokenVersion` (`@Column(name = "token_version", nullable = false)`, `0` en el constructor de `register`), `getTokenVersion()`, y los métodos de data-model: `boolean block(Instant now)` («si `enabled`: `enabled = false`, `tokenVersion++`, `updatedAt = now`; si no, nada»), `boolean unblock(Instant now)` («si `!enabled`: `enabled = true`; si `failedLoginAttempts > 0` o `lockedUntil != null`: reiniciarlos; `updatedAt = now` solo si algo cambió; no toca `tokenVersion`; retorna `true` solo si el estado pasó de `BLOCKED` a `ENABLED`»), `boolean changeRole(Role role, Instant now)` («`null` → `IllegalArgumentException`; distinto: asignar, `tokenVersion++`, `updatedAt = now`; igual: nada; no toca `enabled`»), `AccountStatus status()` y `boolean isEnabledAdmin()`. `disable(Instant)` **no cambia**. — `main/domain/User.java` — FR-007, FR-009–FR-013; data-model; Constitución II; depende de T002, T004

### Repositorio, token y validador (FR-016)

- [X] T006 [CODE] Crear `record TokenState(boolean enabled, int tokenVersion)` en `identity.domain`. **Modifica (002)** `UserRepository`: extender `JpaSpecificationExecutor<User>`; `@Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select u from User u where u.role = com.mangateca.api.identity.Role.ADMIN and u.enabled = true order by u.id") List<User> findEnabledAdminsForUpdate()`; `@Query("select new com.mangateca.api.identity.domain.TokenState(u.enabled, u.tokenVersion) from User u where u.id = :id") Optional<TokenState> findTokenStateById(@Param("id") UUID id)`. Javadoc de `findEnabledAdminsForUpdate`: candado en orden de `id` para serializar FR-015 (research R4). — `main/domain/TokenState.java`, `main/domain/UserRepository.java` — FR-015, FR-016; data-model «UserRepository»; research R3, R4; depende de T005
- [X] T007 [CODE] **Modifica (002)** `AccessTokenIssuer.issue(UUID userId, Role role, String email, int tokenVersion)`: añade `.claim("token_version", tokenVersion)`. **Modifica (002)** `AuthenticationService.login` y `RefreshTokenService.rotate`: pasan `user.getTokenVersion()`. **Modifica (002)** `AccessTokenIssuerTests` (verifica además el claim `token_version` = valor pasado), `AuthenticationServiceTests` y `RefreshTokenServiceTests` (nueva firma; sin cambiar lo que verifican). — `main/application/AccessTokenIssuer.java`, `main/application/AuthenticationService.java`, `main/application/RefreshTokenService.java`, `test/application/AccessTokenIssuerTests.java`, `test/application/AuthenticationServiceTests.java`, `test/application/RefreshTokenServiceTests.java` — FR-016; research R3; depende de T005
- [X] T008 [CODE] Crear `AccessTokenStateValidator` (`@Component`, `implements OAuth2TokenValidator<Jwt>`): si `sub` no es un UUID o `findTokenStateById` está vacío → `OAuth2TokenValidatorResult.success()` (comportamiento previo, research R3); si la cuenta está deshabilitada o el claim `token_version` (ausente = `0`; leer como `Number`) difiere de `tokenVersion` → `failure(new OAuth2Error("invalid_token", "The access token is no longer valid", null))`; si no, `success()`. Sin logs del token ni del correo. **Modifica (002)** `JwtKeyConfiguration.jwtDecoder(ObjectProvider<AccessTokenStateValidator> stateValidator)`: `DelegatingOAuth2TokenValidator` con `JwtValidators.createDefaultWithIssuer(issuer)` y, **solo si** `stateValidator.getIfAvailable()` no es `null`, el validador (los 14 `@WebMvcTest` que importan `JwtKeyConfiguration` no tienen repositorios, research R3 «Cableado»). — `main/application/AccessTokenStateValidator.java`, `main/config/JwtKeyConfiguration.java` — FR-016; research R3; Constitución V; depende de T006, T007

### Soporte de tests

- [X] T009 [TEST] **Modifica (009)** `IdentityTestClient`: `Session registerAdminAndLogin()` (registra, `changeRole(ADMIN, now)` por dominio vía `UserRepository` + `TransactionTemplate`, luego login, de modo que el token ya trae el rol y la versión vigentes); `void block(UUID userId)` (`User.block` por dominio); `void blockOtherEnabledAdmins(UUID... keep)` (bloquea por dominio a todo `ADMIN` habilitado cuyo id no esté en `keep`); `int tokenVersion(UUID userId)`; `void failLogins(String email, int times)` (logins con contraseña incorrecta). Sin cambiar los métodos existentes. — `test/support/IdentityTestClient.java` — research R14; depende de T005
- [X] T010 [TEST] Crear `AccessTokenRevocationIT` (sobre `GET /api/v1/users/me` de la 009, que ya existe): (1) token de login de una cuenta sin cambios → 200; (2) tras `identity.block(userId)` el mismo token → 401 con `WWW-Authenticate: Bearer` y `ProblemDetail` (el `ProblemDetailsAuthenticationEntryPoint` no distingue `invalid_token`); (3) tras `changeRole` por dominio (versión +1) el token previo → 401 y un login nuevo → 200; (4) token de `TestTokens` (sin claim) para una cuenta real con versión 0 → 200; (5) token de `TestTokens` con `sub` UUID inexistente → 401 en `GET /users/me` (comportamiento previo). Como el 401 del validador y el de `UserNotFoundException` son idénticos por HTTP, crear además `AccessTokenStateValidatorTests` (unitario; `UserRepository` mockeado como frontera de I/O): `sub` no UUID → `success()` sin consultar; `findTokenStateById` vacío → `success()`; cuenta deshabilitada → `failure` con `invalid_token`; claim `token_version` distinto → `failure`; igual → `success()`; claim ausente con versión 0 → `success()` y con versión 1 → `failure`. — `test/AccessTokenRevocationIT.java`, `test/application/AccessTokenStateValidatorTests.java` — FR-016; SC-002, SC-003; Edge Cases (token vigente); research R3; depende de T008, T009

**Checkpoint**: `./mvnw verify` en verde: T001, T003 y T010 pasan; 001–009 siguen en verde (los 14
`@WebMvcTest` incluidos); `ModularityTests` sin violaciones.

---

## Phase 3: User Story 1 - Listar y consultar usuarios (Priority: P1) 🎯 MVP

**Goal**: el administrador lista cuentas paginadas, filtra por rol y estado, busca por correo o
nombre y consulta el detalle.

**Independent Test**: con varias cuentas de distintos roles y estados, listar sin filtros, con cada
filtro y con búsqueda, abrir un detalle y comprobar que un cliente recibe 403.

### Tests for User Story 1

- [X] T011 [US1] [TEST] Crear `AdminUserListIT` (administrador vía `registerAdminAndLogin`; cuentas propias con correos únicos con un prefijo aleatorio del test para aislar la búsqueda): (1) `GET /api/v1/admin/users` → 200, orden `createdAt` descendente, cada elemento con exactamente `id`, `email`, `displayName`, `role`, `status`, `temporarilyLocked`, `createdAt` y **sin** `passwordHash`, `failedLoginAttempts`, `tokenVersion`, `phone` ni `updatedAt` (US1-1, FR-004, FR-005); (2) `?role=ADMIN` → solo `ADMIN` (US1-2); (3) `?status=BLOCKED` → solo bloqueadas (US1-3); combinación `role` + `status` + `q` → intersección (FR-002); (4) cuenta `"<prefijo>ana.perez@mail.cl"` / `"Ana Pérez"`: `?q=PEREZ` y `?q=ana.p` la encuentran; `?q=%20%20PEREZ%20%20` igual; `?q=` sin filtro; `?q=%25` no devuelve todas (escape de `%`) (US1-4, FR-003, Edge Cases); (5) `?size=500` → `page.size = 100` (US1-5); `?size=0` y `?page=-1` → 400 con su campo (R8); (6) `?role=ROOT`, `?status=FOO` → 400 con `errors[].field` `role`/`status`; `q` de 101 caracteres → 400 en `q` (Edge Cases); (7) cuenta temporalmente bloqueada (`failLogins(email, 5)`) → `temporarilyLocked = true` y `status = ENABLED`; (8) `GET /api/v1/admin/users/{id}` → 200 con los mismos campos más `updatedAt` (US1-6); id inexistente → 404 `user-not-found` (US1-7, FR-006); id mal formado → 400; (9) token de `CUSTOMER` → 403 en listado y detalle; sin token → 401 (US1-8, FR-017). Debe fallar hasta T017. — `test/AdminUserListIT.java` — US1 escenarios 1–8; FR-001–FR-006, FR-017

### Implementation for User Story 1

- [X] T012 [P] [US1] [CODE] Crear `UserSpecifications.of(@Nullable Role role, @Nullable Boolean enabled, @Nullable String q)` (mismo estilo que `OrderSpecifications`): cada criterio presente se combina con `and`; `q` (ya recortado y no vacío) → `lower(email) like :p escape '\'` `or` `lower(displayName) like :p escape '\'` con `p = "%" + escape(q.toLowerCase(Locale.ROOT)) + "%"`, escapando `\`, `%` y `_`. — `main/domain/UserSpecifications.java` — FR-002, FR-003; research R7
- [X] T013 [P] [US1] [CODE] Crear `AdminUserSearchParams` (`@ParameterObject`, record): `@Nullable Role role`, `@Nullable AccountStatus status`, `@Nullable String q` recortado en el constructor compacto (vacío → `null`) y `@Size(max = 100, message = "q debe tener como máximo 100 caracteres")` aplicado al valor recortado; y `AdminUserPageParams` (`@ParameterObject`, record): `page` `@Min(0) @Max(1_000_000)` por defecto `0`, `size` `@Min(1)` por defecto `20`, **`> 100` recortado a `100`** en el constructor (sin `@Max`), `toPageRequest()` con `Sort.by(DESC, "createdAt").and(Sort.by(DESC, "id"))`. Mensajes como `PageParams`. Javadoc: diferencia con `PageParams` (research R8). — `main/web/AdminUserSearchParams.java`, `main/web/AdminUserPageParams.java` — FR-001–FR-003; US1 escenario 5; research R7, R8
- [X] T014 [P] [US1] [CODE] Crear `ManagedUser` (record en `identity.application`: `id`, `email`, `displayName`, `role`, `AccountStatus status`, `boolean temporarilyLocked`, `createdAt`, `updatedAt`, con `static ManagedUser of(User user, Instant now)` y `temporarilyLocked = user.isLocked(now)`) y `ManagedUserNotFoundException` (`ErrorResponseException` 404, tipo `urn:mangateca:problem:user-not-found`, detalle «La cuenta no existe.», patrón de `OrderStatusConflictException`). — `main/application/ManagedUser.java`, `main/application/ManagedUserNotFoundException.java` — FR-004, FR-006; research R9, R11
- [X] T015 [US1] [CODE] Crear `UserAdministrationService` (`@Service`, `@PreAuthorize("hasRole('ADMIN')")` a nivel de clase; `UserRepository`, `RefreshTokenRepository`, `ApplicationEventPublisher`, `Clock`): `@Transactional(readOnly = true) Page<ManagedUser> list(@Nullable Role role, @Nullable AccountStatus status, @Nullable String q, Pageable pageable)` (1 consulta + 1 `count` vía `findAll(UserSpecifications.of(...), pageable)`; `status` → `enabled`) y `@Transactional(readOnly = true) ManagedUser get(UUID userId)` (`ManagedUserNotFoundException` si no existe). — `main/application/UserAdministrationService.java` — FR-001–FR-006, FR-017; research R7, R13; depende de T012, T014
- [X] T016 [P] [US1] [CODE] Crear `AdminUserResponse` (`id`, `email`, `displayName`, `role`, `status`, `temporarilyLocked`, `createdAt`) y `AdminUserDetailResponse` (lo anterior + `updatedAt`), records con `@Schema` según el contrato, y `AdminUserMapper` (MapStruct, `ManagedUser` → ambos). — `main/web/AdminUserResponse.java`, `main/web/AdminUserDetailResponse.java`, `main/web/AdminUserMapper.java` — FR-004, FR-005; research R9
- [X] T017 [US1] [CODE] Crear `AdminUserController` (`@RestController`, `@RequestMapping("/api/v1/admin/users")`, `@Tag(name = "Admin Users")`): `GET` (`adminListUsers`, `@Valid @ModelAttribute AdminUserSearchParams` + `@Valid @ModelAttribute AdminUserPageParams` → `PageResponse.from(...)` de `identity.web`) y `GET /{userId}` (`adminGetUser`), con `@Operation`/`@ApiResponse` (200, 400, 401, 403, 404) como `AdminOrderController`. — `main/web/AdminUserController.java` — FR-001–FR-006, FR-017; contrato `adminListUsers`, `adminGetUser`; depende de T013, T015, T016

**Checkpoint**: T011 en verde; US1 usable desde el panel.

---

## Phase 4: User Story 2 - Bloquear y desbloquear cuentas (Priority: P1)

**Goal**: el administrador bloquea una cuenta (sin login, refresh ni tokens previos) y la
desbloquea, con salvaguardas de cuenta propia y último administrador.

**Independent Test**: bloquear una cuenta con sesiones abiertas y comprobar que no puede iniciar
sesión, renovar ni usar su token; desbloquearla y comprobar que vuelve a iniciar sesión.

### Tests for User Story 2

- [X] T018 [US2] [TEST] Crear `AdminUserStatusIT` (`PUT /api/v1/admin/users/{id}/status`): (1) bloquear una cuenta habilitada → 200 con `status = BLOCKED`; su login con la contraseña correcta → misma respuesta que credenciales inválidas (comparar estado y cuerpo con un login de contraseña errónea) (US2-1, FR-007); (2) cuenta con dos sesiones (2 logins): tras bloquear, `refresh` de ambas cookies → 401 y su token de acceso en `GET /api/v1/users/me` → 401 (US2-2, FR-008, FR-016); (3) desbloquear → 200 `status = ENABLED`; login → 200; las cookies previas siguen dando 401 (US2-3, Edge Cases); (4) cuenta con `failLogins(email, 5)`: desbloquear → 200, `temporarilyLocked = false` y login inmediato → 200 (US2-4, FR-009); (5) bloquear dos veces → ambas 200; `tokenVersion` y `updatedAt` iguales tras la segunda; desbloquear una habilitada sin fallos → 200 sin cambio de `updatedAt` (US2-5, FR-010); (6) el administrador sobre sí mismo → 409 `self-administration` y sigue habilitado (US2-6, FR-014); (7) con `blockOtherEnabledAdmins(a, b)`: A bloquea a B → 200 y A sigue `ADMIN` habilitado; B, con su token previo, intenta bloquear a A → 401; A, ahora único habilitado, intenta bloquearse → 409 `self-administration` (la parte simultánea está en T019) (US2-7, FR-015); (8) id inexistente → 404 `user-not-found` (US2-8); (9) cuerpo `{"status":"FOO"}`, `{}`, `{"status":"BLOCKED","password":"x"}` y `{"status":"BLOCKED","email":"a@b.cl"}` → 400 con el campo y sin cambios (Edge Cases); (10) se publican `UserStatusChanged(ENABLED → BLOCKED)` y `(BLOCKED → ENABLED)` con `changedBy` = id del administrador, y **ninguno** en las operaciones idempotentes ni en el desbloqueo de (4) (`@RecordApplicationEvents`) (FR-020). Debe fallar hasta T023. — `test/AdminUserStatusIT.java` — US2 escenarios 1–8; FR-007–FR-010, FR-014–FR-016, FR-018–FR-020
- [X] T019 [US2] [TEST] Crear `UserAdministrationConcurrencyIT`: A y B administradores con `blockOtherEnabledAdmins(a, b)`; con un `CountDownLatch` lanzar a la vez «A bloquea a B» y «B bloquea a A» (2 hilos, `RestTestClient`), repetido 10 veces restaurando el estado por dominio entre rondas (desbloquear ambos y re-login): en cada ronda exactamente una respuesta es 200 y la otra 409 `last-admin`, 403 o 401; al final queda **exactamente un** `ADMIN` habilitado entre A y B (US2-7, FR-015, SC-004); ninguna respuesta es 500. — `test/UserAdministrationConcurrencyIT.java` — FR-015; SC-004; research R4

### Implementation for User Story 2

- [X] T020 [P] [US2] [CODE] Crear `SelfAdministrationException` (409, `urn:mangateca:problem:self-administration`, «Un administrador no puede bloquear su cuenta ni cambiar su rol.») y `LastAdminException` (409, `urn:mangateca:problem:last-admin`, «Debe quedar al menos un administrador habilitado.»), patrón de `OrderStatusConflictException`. — `main/application/SelfAdministrationException.java`, `main/application/LastAdminException.java` — FR-014, FR-015; research R11
- [X] T021 [US2] [CODE] **Modifica** `UserAdministrationService`: record privado `Locked(User target, int enabledAdmins)` y método privado `Locked lockForAdministration(UUID actorId, UUID userId)` con el orden de research R4 (`actorId.equals(userId)` → `SelfAdministrationException`; `findEnabledAdminsForUpdate()`; actor ausente del conjunto → `AccessDeniedException`; `findByIdForUpdate(userId)` → `ManagedUserNotFoundException`) que devuelve `new Locked(cuenta, tamañoDelConjunto)`; y `@Transactional ManagedUser changeStatus(UUID actorId, UUID userId, AccountStatus target)`: `BLOCKED` → si `target().isEnabledAdmin()` y `enabledAdmins() == 1` → `LastAdminException`; `block(now)` y, si cambió, `refreshTokenRepository.revokeAllByUser(userId, now)` + `UserStatusChanged(userId, actorId, ENABLED, BLOCKED, now)`; `ENABLED` → `unblock(now)` y, si el estado cambió, `UserStatusChanged(..., BLOCKED, ENABLED, now)`. Log `info` solo con `userId` y `actorId`. — `main/application/UserAdministrationService.java` — FR-007–FR-010, FR-014, FR-015, FR-018, FR-020; research R4, R5; depende de T015, T020
- [X] T022 [P] [US2] [CODE] Crear `AdminUserStatusRequest` (record): `status` `@NotNull @Pattern(regexp = "ENABLED|BLOCKED")` (`String`, valor desconocido → 400 en `status`, convención de la 007 R9); `email`, `password`, `role` (`String`) y `enabled` (`Boolean`) `@Null @Nullable` con `@Schema(description = "Debe estar ausente o ser null.")`; `toString()` sin valores; `AccountStatus target()`. — `main/web/AdminUserStatusRequest.java` — Edge Cases (campos no permitidos); research R10
- [X] T023 [US2] [CODE] **Modifica** `AdminUserController`: `PUT /{userId}/status` (`adminChangeUserStatus`; `@AuthenticationPrincipal Jwt jwt`, `@PathVariable UUID userId`, `@Valid @RequestBody AdminUserStatusRequest request`; actor = `CurrentUser.id(jwt)`, nunca de la petición) → `AdminUserDetailResponse`, con `@ApiResponse` 200, 400, 401, 403, 404, 409 y la descripción del orden de comprobación del contrato. — `main/web/AdminUserController.java` — FR-007–FR-010, FR-014, FR-015, FR-018; contrato `adminChangeUserStatus`; depende de T021, T022

**Checkpoint**: T018 y T019 en verde; US1 sigue en verde.

---

## Phase 5: User Story 3 - Cambiar el rol de una cuenta (Priority: P2)

**Goal**: el administrador promueve o degrada cuentas; el nuevo rol rige desde el próximo login.

**Independent Test**: promover un cliente y comprobar que tras volver a iniciar sesión accede a
`/api/v1/admin/users`; degradarlo y comprobar que pierde el acceso de inmediato.

### Tests for User Story 3

- [X] T024 [US3] [TEST] Crear `AdminUserRoleIT` (`PUT /api/v1/admin/users/{id}/role`): (1) `CUSTOMER` → `{"role":"ADMIN"}` → 200 `role = ADMIN`; su token previo → 401; tras login nuevo, `GET /api/v1/admin/users` → 200 (US3-1, US3-3); (2) otro `ADMIN` → `CUSTOMER` → 200; su token previo en `GET /api/v1/admin/users` → 401 y tras login nuevo → 403 (US3-2); (3) tras un cambio efectivo, `refresh` con la cookie previa → 401 (US3-3, FR-012); (4) mismo rol → 200; `tokenVersion` igual, su token previo sigue → 200 y `refresh` previo → 200 (US3-4); (5) sobre sí mismo → 409 `self-administration` (US3-5, FR-014); (6) `{"role":"ROOT"}`, `{}` y `{"role":"ADMIN","password":"x"}` → 400 con el campo y sin cambios (US3-6, FR-011, Edge Cases); (7) cuenta bloqueada → cambio de rol 200, sigue `BLOCKED` (US3-7, FR-013); (8) con A único `ADMIN` habilitado (`blockOtherEnabledAdmins(a)`) y B administrador **bloqueado**: degradar a B → 200 (no cuenta como habilitado); id inexistente → 404 (FR-015); (9) `UserRoleChanged(previous, current)` con `changedBy` del actor solo en cambios efectivos (FR-020). Debe fallar hasta T027. — `test/AdminUserRoleIT.java` — US3 escenarios 1–7; FR-011–FR-016, FR-020

### Implementation for User Story 3

- [X] T025 [US3] [CODE] **Modifica** `UserAdministrationService`: `@Transactional ManagedUser changeRole(UUID actorId, UUID userId, Role target)` con `lockForAdministration`; si `locked.target().isEnabledAdmin()`, `target == CUSTOMER` y `locked.enabledAdmins() == 1` → `LastAdminException`; `changeRole(target, now)` y, si cambió, `revokeAllByUser` + `UserRoleChanged(userId, actorId, previous, target, now)`. — `main/application/UserAdministrationService.java` — FR-011–FR-015, FR-020; research R4, R6; depende de T021
- [X] T026 [P] [US3] [CODE] Crear `AdminUserRoleRequest` (record): `role` `@NotNull @Pattern(regexp = "CUSTOMER|ADMIN")`; `email`, `password`, `status` (`String`) y `enabled` (`Boolean`) `@Null @Nullable`; `toString()` sin valores; `Role target()`. — `main/web/AdminUserRoleRequest.java` — FR-011; research R10
- [X] T027 [US3] [CODE] **Modifica** `AdminUserController`: `PUT /{userId}/role` (`adminChangeUserRole`; `@AuthenticationPrincipal Jwt jwt`, `@PathVariable UUID userId`, `@Valid @RequestBody AdminUserRoleRequest request`; actor = `CurrentUser.id(jwt)`) → `AdminUserDetailResponse`, mismas `@ApiResponse` que `status`. — `main/web/AdminUserController.java` — FR-011–FR-014, FR-018; contrato `adminChangeUserRole`; depende de T025, T026

**Checkpoint**: T024 en verde; US1 y US2 siguen en verde.

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T028 [TEST] Crear `UserAdministrationSecurityIT`: (1) sin token, las 4 operaciones → 401 `ProblemDetail`; (2) token de `CUSTOMER` → 403 y nada cambia en BD (FR-017, SC-005); (3) con `@ExtendWith(OutputCaptureExtension.class)`: tras listar, consultar, bloquear, desbloquear y cambiar rol, la salida capturada y los cuerpos de respuesta **no** contienen la contraseña de las cuentas, el prefijo `"{bcrypt}"`/`"$2"`, ni ningún token de acceso o cookie de refresco usados, y los logs de `UserAdministrationService` no contienen correos (FR-005, SC-006, Higiene). — `test/UserAdministrationSecurityIT.java` — FR-005, FR-017, FR-019; SC-005, SC-006; Constitución V, VI.3
- [X] T029 [DOC] Contrastar `/v3/api-docs` con [contracts/admin-users.yaml](contracts/admin-users.yaml): 4 operaciones, `operationId`, parámetros, códigos de estado y `required` de `AdminUserResponse`/`AdminUserDetailResponse`; corregir anotaciones springdoc (no el contrato) ante discrepancias, salvo error real del contrato, que se documenta en el Log de la spec. — `main/web/AdminUserController.java`, `specs/010-user-administration/contracts/admin-users.yaml` — DoD OpenAPI
- [X] T030 [DOC] Ejecutar [quickstart.md](quickstart.md) §1 (`./mvnw -q verify` sin advertencias) y §3 pasos 1–14; marcar tareas completadas y anotar desviaciones. — `specs/010-user-administration/tasks.md` — SC-001–SC-006

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 2 (Foundational: T001–T010)
   └─▶ Phase 3 US1 (T011–T017)  🎯 MVP
          └─▶ Phase 4 US2 (T018–T023)   (reutiliza servicio, controlador, respuestas y 404 de US1)
                 └─▶ Phase 5 US3 (T024–T027)   (reutiliza lockForAdministration y LastAdminException)
                        └─▶ Phase 6 Polish (T028–T030)
```

US2 y US3 dependen de US1 porque los `PUT` responden con el detalle (`AdminUserDetailResponse`) y
comparten `UserAdministrationService` y `AdminUserController`; US3 depende de US2 por el protocolo
de candados (T021).

### Dentro de cada fase

- T001 → T002 → T005; T003 → (T004, T005); T005 → T006, T007, T009; (T006, T007) → T008;
  (T008, T009) → T010.
- US1: T011 → (T012, T013, T014, T016 en paralelo) → T015 → T017.
- US2: (T018, T019) → (T020, T022 en paralelo) → T021 → T023.
- US3: T024 → (T025, T026) → T027.

## Parallel Opportunities (por fase)

- Phase 2: T004 junto con T003 (archivos distintos); T006 y T007 tras T005 tocan archivos distintos
  pero T008 los necesita a ambos.
- US1: T012, T013, T014 y T016.
- US2: T020 y T022.
- US3: T026 junto con T025.

### Parallel Example: User Story 1

```text
Tras T011:
  T012 UserSpecifications              (main/domain/UserSpecifications.java)
  T013 AdminUserSearchParams/PageParams (main/web/AdminUser*Params.java)
  T014 ManagedUser + 404               (main/application/ManagedUser*.java)
  T016 respuestas + mapper              (main/web/AdminUser*Response.java, AdminUserMapper.java)
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T013, T015, T017 | T011 |
| FR-002 | T012, T013, T015 | T011 |
| FR-003 | T012, T013 | T011 |
| FR-004 | T014, T016 | T011 |
| FR-005 | T016 | T011, T028 |
| FR-006 | T014, T015 | T011 |
| FR-007 | T005, T021 | T003, T018 |
| FR-008 | T021 | T018 |
| FR-009 | T005, T021 | T003, T018 |
| FR-010 | T005, T021 | T003, T018 |
| FR-011 | T005, T025, T026 | T003, T024 |
| FR-012 | T025 | T024 |
| FR-013 | T005 | T003, T024 |
| FR-014 | T020, T021, T025 | T018, T024 |
| FR-015 | T006, T021, T025 | T018, T019, T024 |
| FR-016 | T002, T005–T008 | T010 (IT + `AccessTokenStateValidatorTests`), T018, T024 |
| FR-017 | T015, T017 | T011, T028 |
| FR-018 | T023, T027 | T018, T024 |
| FR-019 | T014, T020 (ProblemDetail) | T011, T018, T024, T028 |
| FR-020 | T004, T021, T025 | T003, T018, T024 |

## Trazabilidad escenarios → tests

| Escenario | Test |
|-----------|------|
| US1-1 … US1-8 | T011 (1)–(9) |
| US2-1, US2-2 | T018 (1), (2) |
| US2-3, US2-4 | T018 (3), (4) |
| US2-5, US2-6 | T018 (5), (6) |
| US2-7 | T018 (7), T019 |
| US2-8 | T018 (8) |
| US3-1 … US3-7 | T024 (1)–(7) |
| Edge Cases (concurrencia, token vigente, sesiones no recuperadas, búsqueda, filtros, campos extra) | T019, T010, T018 (3), T011 (4)(6), T018 (9), T024 (6) |

## Implementation Strategy

### MVP (Foundational + US1)

Phase 2 + Phase 3: el panel ya puede listar y consultar cuentas; FR-016 ya está activo en la
infraestructura de tokens.

### Entrega incremental

1. Foundational → `./mvnw verify` (todo 001–009 en verde).
2. US1 → MVP de consulta.
3. US2 → moderación (bloqueo) con salvaguardas.
4. US3 → gestión de roles.
5. Polish.

## Notes

- Commits sugeridos (agrupados por fase, Conventional Commits con IDs):
  1. `feat(identity): add token version revocation and admin domain operations (T001–T010)`
  2. `feat(identity): add admin user listing and detail (T011–T017)`
  3. `feat(identity): add admin user block/unblock and role change with last-admin guard (T018–T027)`
  4. `test(identity): add user administration security coverage and contract check (T028–T030)`
- `409 last-admin` en un flujo secuencial es inalcanzable por HTTP: el único administrador
  habilitado solo podría bloquearse o degradarse a sí mismo, y eso responde antes con
  `self-administration`. Bajo concurrencia, el perdedor cae en 401 (token ya invalidado) o 403
  (actor fuera del conjunto tras el candado). `LastAdminException` queda como defensa en
  profundidad del invariante; T019 verifica el invariante (exactamente un administrador
  habilitado), no un código concreto.

## Notas de implementación (desviaciones)

- T007: `AuthenticationServiceTests` y `RefreshTokenServiceTests` no requirieron cambios: construyen el
  `AccessTokenIssuer` real y nunca llaman a `issue` directamente; solo `AccessTokenIssuerTests` cambió.
- T010/T018/T024: los eventos se capturan con `AdminEventRecorder` (`@EventListener` importado) y no con
  `@RecordApplicationEvents`, porque los IT con `RANDOM_PORT` publican desde hilos del servidor.
- T011: `RestTestClient.uri(String)` trata la URL como plantilla y re-codifica `%`; los IT de búsqueda
  pasan `q` como variable de URI (`?q={q}`).
- T029: `/v3/api-docs` coincide con el contrato (4 operaciones, `operationId`, parámetros, códigos,
  `required`). Los esquemas de petición publican además los campos `@Null` (`email`, `password`, ...),
  igual que `UpdateProfileRequest` de la 009; no figuran en el contrato y no se corrige.
- T030: `./mvnw verify` sin advertencias ni fallos (1618 tests). Los escenarios 1–14 de §3 se
  validaron con los IT (T011, T018, T019, T024, T028), no con `curl` manual contra la app arrancada.
