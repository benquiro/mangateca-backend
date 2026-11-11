---
description: "Task list for 009-customer-profile"
---

# Tasks: Customer Profile

**Input**: Design documents from `/specs/009-customer-profile/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/profile.yaml](contracts/profile.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que research R13 fija:
  - Invariantes de dominio de `PhoneNumber`, `ChileanRegion`, `AddressDetails`, `AddressBook` y
    `User.updateProfile/changePassword` como tests unitarios sin Spring ni BD (VI.2).
  - Seguridad: 401 anónimo y con usuario deshabilitado en las 9 operaciones; IDOR A↔B → 404 sin
    cambios; contraseñas y hashes ausentes de respuestas y logs (VI.3, SC-006).
  - Flujo feliz de perfil, libreta y cambio de contraseña (VI.4).
  - Un test por cada escenario Given-When-Then de `spec.md` (tabla «Trazabilidad escenarios →
    tests»).
  - Lo que research R6 y R13 fijan además: migración V9 con la restricción diferida y
    `AddressConcurrencyIT` (SC-004).
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests` y `SchemaDriftIT` **ya existen** y cubren `identity` sin
  cambios: no se genera tarea; corren en cada checkpoint. `AuthFlowIT` (002) **no cambia** y MUST
  seguir en verde (contrato de `GET /api/v1/auth/me` intacto).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **Mocks**: solo `ProfileService`, `AddressService` y `PasswordChangeService` en `@WebMvcTest`.
  En los IT no se mockea nada: PostgreSQL real (Testcontainers) y el `PasswordEncoder` real.
- **Usuarios de prueba**: cada test registra e inicia sesión por HTTP con un correo único
  (`"u" + UUID.randomUUID() + "@example.com"`, como `AuthFlowIT`) mediante `IdentityTestClient`
  (T011); no se borran tablas entre tests. Para «usuario deshabilitado» se llama a
  `User.disable(now)` vía `UserRepository` dentro de una transacción de test.
- **Tiempo**: el bloqueo (5 fallos → 15 min) se produce al instante, así que los IT usan el reloj
  real; ningún IT de esta feature necesita `MutableClock`.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient`
  + `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` + `RestTestClient`,
  como `identity/AuthFlowIT.java`. El token se obtiene con login real (no `TestTokens`), porque
  el cambio de contraseña y el usuario deshabilitado necesitan una fila `users` real.
- **Nombres de la API** (contrato): perfil → `id`, `email`, `displayName`, `phone`, `role`;
  dirección → `recipient`, `phone`, `street`, `complement`, `commune`, `region`, `postalCode`,
  `makeDefault` (entrada), `isDefault` (salida), `createdAt`, `updatedAt`; predeterminada →
  `addressId`; contraseña → `currentPassword`, `newPassword`. Regiones: `AP`, `TA`, `AN`, `AT`,
  `CO`, `VS`, `RM`, `LI`, `ML`, `NB`, `BI`, `AR`, `LR`, `LL`, `AI`, `MA`.
- **Tipos de problema** (`urn:mangateca:problem:`): `invalid-current-password` (400),
  `same-password` (400, `errors[].field = newPassword`), `account-locked` (429 + `Retry-After`),
  `address-not-found` (404), `address-limit-reached` (409). Detalle constante, sin datos del
  usuario (research R11).
- **Excepciones de dominio**: `AddressBook` (dominio) no depende de `identity.application`. Lanza
  `AddressBookFullException` y `AddressNotInBookException` (dominio, `RuntimeException`), y
  `AddressService` las traduce a `AddressLimitReachedException` y `AddressNotFoundException`
  (`ErrorResponseException`), igual que `OrderTransitionException` → `OrderStatusConflictException`
  en la 007 (data-model §6; trade-off en plan.md).
- **Archivos que no se modifican** (plan): `GlobalExceptionHandler`, `RefreshToken`,
  `AuthenticationService`, `RefreshTokenService`, `PasswordPolicy`, `ValidPassword`, V1–V8,
  `pom.xml` ni los contratos de 002–008.
- **Sin PII en logs**: nunca se registran contraseñas, hashes, teléfonos ni direcciones. Los
  `toString()` de `UpdateProfileRequest`, `ChangePasswordRequest` y `AddressRequest` se
  sobrescriben y no muestran valores (como `RegisterRequest`).
- **Fuera de alcance** (spec): cambio de correo, recuperación de contraseña, catálogo de comunas,
  uso de la libreta en el checkout, gestión de perfiles ajenos por un administrador, eliminación o
  exportación de cuenta.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias**. **Nunca** en tareas que tocan `V9__customer_profile.sql`,
  `User`, `ProfileController`, `ProfileControllerTests` o `AddressService`.
- **[USn]**: historia de `spec.md` (US1–US3).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]` o `[DOC]`.
- «**Modifica (002)**» marca un archivo existente de la feature 002 («(001)» de la 001).
- Abreviaturas de ruta: `main/` = `src/main/java/com/mangateca/api/identity/`,
  `test/` = `src/test/java/com/mangateca/api/identity/`,
  `persistence/` = `src/test/java/com/mangateca/api/persistence/`. Las demás rutas son completas
  desde la raíz del repositorio.

---

## Phase 1: Setup

**Purpose**: ninguno. La feature amplía el módulo `identity` de la 002 en sus paquetes existentes
(plan «Structure Decision»): sin módulo, dependencia Maven, ADR ni configuración nuevos.

Sin tareas.

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: esquema V9, value objects del teléfono y la región, `User` ampliado, candado por
usuario, revocación masiva de sesiones, identidad desde el token, matcher de seguridad y soporte de
tests. Al cerrar la fase, ninguna ruta nueva existe todavía, pero 001–008 siguen en verde.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V9 (test-first)

- [X] T001 [TEST] **Modifica (001)** `FlywayMigrationIT`: la lista de tablas incluye `shipping_addresses`. Crea `ProfileMigrationIT` (JDBC directo, como `OrderMigrationIT`): (1) `users.phone` es `VARCHAR(16) NULL`, filas anteriores quedan en `NULL`, y `CHECK (phone ~ '^\+[0-9]{8,15}$')` rechaza `'56912345678'` y `'+5691234'` y acepta `'+56912345678'`; (2) `shipping_addresses` tiene las columnas de data-model §5 con su nulabilidad (`complement` y `postal_code` nulas; el resto `NOT NULL`); (3) los `CHECK` rechazan `phone` sin `+`, `region` fuera de los 16 códigos (`'XX'`) y `postal_code` distinto de `'^[0-9]{7}$'` (`'123456'`); (4) FK `user_id` → `users(id) ON DELETE CASCADE` (borrar el usuario borra sus direcciones); (5) `shipping_addresses_one_default_ex`: dos filas `is_default = true` del mismo usuario en una transacción → rechazo **al confirmar** (no en el `INSERT`); en una transacción que primero marca la nueva y luego desmarca la vieja → confirma; dos usuarios distintos con una predeterminada cada uno → confirma; (6) existe `shipping_addresses_user_created_idx` sobre `(user_id, created_at DESC, id DESC)`. Debe fallar hasta T002. — `persistence/FlywayMigrationIT.java`, `persistence/ProfileMigrationIT.java` — data-model §1, §5; research R6 («Verificación pendiente en tasks»); Constitución IV
- [X] T002 [MIGRATION] Crear `V9__customer_profile.sql` exactamente según data-model §1 y §5: `ALTER TABLE users ADD COLUMN phone VARCHAR(16) NULL` + `users_phone_ck CHECK (phone ~ '^\+[0-9]{8,15}$')`; tabla `shipping_addresses` (`id UUID PRIMARY KEY`, `user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE`, `recipient VARCHAR(100) NOT NULL`, `phone VARCHAR(16) NOT NULL` + `CHECK` de formato, `street VARCHAR(150) NOT NULL`, `complement VARCHAR(100) NULL`, `commune VARCHAR(100) NOT NULL`, `region VARCHAR(2) NOT NULL` + `CHECK (region IN ('AP','TA','AN','AT','CO','VS','RM','LI','ML','NB','BI','AR','LR','LL','AI','MA'))`, `postal_code CHAR(7) NULL` + `CHECK (postal_code ~ '^[0-9]{7}$')`, `is_default BOOLEAN NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`); `CONSTRAINT shipping_addresses_one_default_ex EXCLUDE USING btree (user_id WITH =) WHERE (is_default) DEFERRABLE INITIALLY DEFERRED`; `CREATE INDEX shipping_addresses_user_created_idx ON shipping_addresses (user_id, created_at DESC, id DESC)`. **Ningún `INSERT` de datos.** V1–V8 intactas. — `src/main/resources/db/migration/V9__customer_profile.sql` — data-model §1, §5; research R6, R7; Constitución IV

### Value objects (tests obligatorios VI.2, test-first)

- [X] T003 [P] [TEST] Crear `PhoneNumberTests` (`parse(" +56 9 1234-5678 ")` → `+56912345678`; `parse` quita espacios, `-`, `.`, `(` y `)`; 8 y 15 dígitos tras el `+` → válidos; 7 y 16 dígitos, sin `+`, con letras o vacío → `IllegalArgumentException`; `isValid(null)`, `isValid("")` e `isValid("   ")` → `true` (la obligatoriedad la decide `@NotBlank`; en el perfil, en blanco = eliminar), `isValid("abc")` → `false`) y `ChileanRegionTests` (16 constantes; `CODES` es exactamente la unión con `|` de los `name()` de todas las constantes, en orden; cada constante tiene un nombre visible no vacío). Deben no compilar hasta T004. — `test/domain/PhoneNumberTests.java`, `test/domain/ChileanRegionTests.java` — FR-003, FR-007; data-model §2, §3; research R4
- [X] T004 [P] [CODE] Crear `record PhoneNumber(String value)` (constructor compacto exige `^\+[0-9]{8,15}$`; `static PhoneNumber parse(String raw)` recorta y elimina espacios, `-`, `.`, `(` y `)`; `static boolean isValid(@Nullable String raw)`: `true` para `null` o en blanco; si no, `parse` sin excepción), `enum ChileanRegion` con las 16 constantes de data-model §3 (código ISO 3166-2:CL sin prefijo + nombre, p. ej. `RM("Metropolitana de Santiago")`) y `public static final String CODES = "AP|TA|AN|AT|CO|VS|RM|LI|ML|NB|BI|AR|LR|LL|AI|MA"` (constante en tiempo de compilación para `@Pattern`), y `sealed interface PhoneChange` con `record Keep()`, `record Remove()` y `record Set(PhoneNumber phone)`. — `main/domain/PhoneNumber.java`, `main/domain/ChileanRegion.java`, `main/domain/PhoneChange.java` — FR-003, FR-007; data-model §2, §3; research R3, R4; Constitución III, VII

### `User` ampliado (tests obligatorios VI.2, test-first)

- [X] T005 [TEST] Crear `UserProfileTests`: (1) `updateProfile("  Ana Pérez  ", new Keep(), now)` → `displayName = "Ana Pérez"`, `updatedAt = now`, teléfono sin cambio; (2) `displayName` `null` → se conserva; (3) `""`, `"   "` y 101 caracteres tras recortar → `IllegalArgumentException` sin cambios; 1 y 100 caracteres → válidos; (4) `Set(+56912345678)` → `getPhone()` = `Optional.of("+56912345678")`; `Remove()` → `Optional.empty()`; `Keep()` → conserva; (5) `changePassword(newHash, now)` reemplaza el hash, deja `failedLoginAttempts = 0` y `lockedUntil = null` tras 3 fallos previos; hash en blanco → `IllegalArgumentException`; (6) `email`, `role` y `enabled` no cambian con ninguna de las dos operaciones. Deben no compilar hasta T006. — `test/domain/UserProfileTests.java` — FR-002, FR-003, FR-004, FR-016, FR-017; data-model §1
- [X] T006 [CODE] **Modifica (002)** `User`: campo `@Nullable String phone` (columna `phone`), `Optional<String> getPhone()`, `updateProfile(@Nullable String displayName, PhoneChange phone, Instant now)` («`displayName` `null` conserva; otro valor se recorta y valida 1–100») con `switch` sobre `PhoneChange`, y `changePassword(String newHash, Instant now)` («hash no vacío; reinicia `failedLoginAttempts` y `lockedUntil`»). Reutilizar la misma validación de nombre que `register` (extraerla a un método privado si hoy está en línea). Sin setters de `email`, `role` ni `enabled`. — `main/domain/User.java` — FR-002, FR-003, FR-004, FR-016; data-model §1; Constitución II; depende de T002, T004

### Repositorios, identidad y seguridad

- [X] T007 [P] [CODE] **Modifica (002)**. `UserRepository`: `@Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select u from User u where u.id = :id") Optional<User> findByIdForUpdate(UUID id)`. `RefreshTokenRepository`: `@Modifying @Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null") int revokeAllByUser(UUID userId, Instant now)` (ajustar los nombres de campo JPQL a los reales de `RefreshToken`). — `main/domain/UserRepository.java`, `main/domain/RefreshTokenRepository.java` — FR-008, FR-010, FR-018; data-model §7, §9; research R5
- [X] T008 [P] [CODE] Crear `CurrentUser` (package-private, `identity.web`) con `static UUID id(Jwt jwt)`, moviendo la conversión `sub` → `UUID` y su 401 del helper privado de `AuthController`; `AuthController` lo usa sin cambiar su contrato ni sus respuestas. — `main/web/CurrentUser.java`, `main/web/AuthController.java` — FR-013; research R9; Constitución V
- [X] T009 [P] [CODE] Crear `UserNotFoundException` (`ErrorResponseException`, 401, mismo cuerpo que el 401 de `GET /api/v1/auth/me` para usuario ausente o deshabilitado). **Modifica (002)** `SecurityConfiguration`: `.requestMatchers("/api/v1/users/**").hasAnyRole("CUSTOMER", "ADMIN")` antes de `anyRequest()`. — `main/application/UserNotFoundException.java`, `src/main/java/com/mangateca/api/platform/security/SecurityConfiguration.java` — FR-020; Edge Cases (usuario deshabilitado); research R9, R11
- [X] T010 [P] [CODE] Crear `@ValidPhone` + `ValidPhoneValidator` (delega en `PhoneNumber.isValid`; `null` y en blanco válidos, así `PATCH {"phone":""}` elimina el teléfono y en `AddressRequest` el vacío lo reporta solo `@NotBlank`), mismo patrón que `@ValidPassword`. — `main/web/ValidPhone.java`, `main/web/ValidPhoneValidator.java` — FR-003, FR-007; research R4

### Soporte de tests

- [X] T011 [P] [TEST] Crear `IdentityTestClient` (`@TestComponent` o clase con `RestTestClient` inyectado) con: `Session registerAndLogin()` (correo único, contraseña `"S3cret-pass-123"`, devuelve `userId`, `email`, `password`, `accessToken` y valor de la cookie `refresh_token`); `login(email, password)`; `refresh(cookieValue)`; y `disable(UUID userId)` (vía `UserRepository` + `TransactionTemplate`). Reutiliza la forma de `AuthFlowIT.login/refreshCookieValue` sin modificar `AuthFlowIT`. — `test/support/IdentityTestClient.java` — research R13

**Checkpoint**: `./mvnw verify` en verde: T001, T003 y T005 pasan; 001–008 siguen en verde
(`AuthFlowIT` incluido); `ModularityTests` sin violaciones.

---

## Phase 3: User Story 1 - Datos personales (Priority: P1) 🎯 MVP

**Goal**: el usuario autenticado consulta su perfil y actualiza parcialmente nombre y teléfono.

**Independent Test**: iniciar sesión, `GET /api/v1/users/me`, `PATCH` de nombre y teléfono, y
comprobar que `GET /api/v1/users/me` y `GET /api/v1/auth/me` reflejan los cambios (quickstart §3,
pasos 1–5).

### Tests for User Story 1

- [X] T012 [US1] [TEST] Crear `ProfileControllerTests` (`@WebMvcTest(ProfileController.class)`, `ProfileService` mockeado, `jwt().jwt(j -> j.subject(<uuid>)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))`): (1) `GET /api/v1/users/me` → 200 con `id`, `email`, `displayName`, `phone` (`null` presente en el JSON) y `role`, sin `passwordHash`, `failedLoginAttempts`, `lockedUntil` ni `enabled`; (2) `PATCH` con `displayName` `""`, `"   "` o 101 caracteres → 400 con `errors[].field = displayName`; (3) `phone` `"12345"` o `"+56abc"` → 400 con `errors[].field = phone`; (4) `email`, `role` o `enabled` no nulos (cada uno y los tres juntos) → 400 con un error por campo; en (2)–(4) `ProfileService.update` **no** se invoca; (5) `PATCH` `{}` → 200 e invoca `update` con `displayName = null` y `Keep`; `{"phone":""}` y `{"phone":"   "}` → `Remove`; `{"phone":"+56 9 1234 5678"}` → `Set(+56912345678)`. Deben no compilar hasta T016. — `test/web/ProfileControllerTests.java` — US1 escenarios 3, 4, 5; FR-002, FR-003, FR-004, FR-021; research R3
- [X] T013 [US1] [TEST] Crear `ProfileIT`: (1) usuario nuevo → `GET /users/me` = 200 con `phone: null` y el `role` del token (escenario 1); (2) `PATCH {"displayName":"Ana Pérez","phone":"+56912345678"}` → 200 con los valores, y `GET /users/me` y `GET /api/v1/auth/me` devuelven `"Ana Pérez"` (escenario 2, FR-005); (3) con teléfono registrado, `PATCH {"phone":""}` → `phone: null` en respuesta y BD (escenario 6); (4) con teléfono registrado, `PATCH {"displayName":"Ana"}` → teléfono conservado (escenario 7); (5) `PATCH {"displayName":"   "}` y `PATCH {"role":"ADMIN"}` → 400 y la fila `users` queda idéntica (`display_name`, `phone`, `role`, `updated_at`) (escenarios 3, 5); (6) `PATCH {}` → 200 con el perfil igual (Edge Cases «sin cambios efectivos»); (7) `PATCH {"displayName":"  Ana  "}` → `"Ana"` (Edge Cases «espacios»); (8) un usuario `ADMIN` usa el mismo flujo (FR-020): se registra con `IdentityTestClient`, se promueve con `JdbcTemplate.update("update users set role = 'ADMIN' where id = ?", userId)` (`User` no expone cambio de rol, FR-004) y **después** inicia sesión para obtener un token con rol `ADMIN`. Crear además `ProfileConcurrencyIT` (R5): con un usuario, 5 `POST /api/v1/auth/login` con contraseña incorrecta lanzados a la vez que 5 `PATCH /users/me` (`CountDownLatch`) → al terminar, `failed_login_attempts` = 5, `locked_until` no nulo y el `display_name` es el de alguno de los `PATCH` (nunca un registro mezclado); repetir 10 veces. Deben fallar hasta T016. — `test/ProfileIT.java`, `test/ProfileConcurrencyIT.java` — US1 escenarios 1–7; FR-001–FR-005, FR-020; Edge Cases (ediciones simultáneas); research R5

### Implementation for User Story 1

- [X] T014 [US1] [CODE] Crear `ProfileService` (`@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")` en la clase): `@Transactional(readOnly = true) User get(UUID userId)` (usuario ausente o deshabilitado → `UserNotFoundException`) y `@Transactional User update(UUID userId, @Nullable String displayName, PhoneChange phone)` (`findByIdForUpdate` → 401 si ausente o deshabilitado → `user.updateProfile(displayName, phone, clock.instant())`; `IllegalArgumentException` del dominio no debería ocurrir tras Bean Validation, pero si ocurre se deja propagar al handler existente como 400). Nunca registra nombre ni teléfono en logs. — `main/application/ProfileService.java` — FR-001, FR-002, FR-005, FR-020; Edge Cases (deshabilitado, concurrencia); research R5, R9; depende de T006, T007, T009
- [X] T015 [US1] [CODE] Crear `UpdateProfileRequest(@Nullable @Size(min = 1, max = 100) String displayName, @Nullable String phone, @Null String email, @Null String role, @Null Boolean enabled)`: constructor compacto recorta `displayName` con `strip()`; `phone` con `@ValidPhone` (que acepta `null` y en blanco: vacío = eliminar); método `PhoneChange phoneChange()` (`null` → `Keep`, en blanco → `Remove`, otro → `Set(PhoneNumber.parse(phone))`); `toString()` sin valores. `ProfileResponse(UUID id, String email, String displayName, @Nullable String phone, Role role)` y `ProfileMapper` (MapStruct, `phone` desde `getPhone().orElse(null)`). — `main/web/UpdateProfileRequest.java`, `main/web/ProfileResponse.java`, `main/web/ProfileMapper.java` — FR-001–FR-004, FR-019; contrato `UpdateProfileRequest`, `ProfileResponse`; research R3; depende de T010
- [X] T016 [US1] [CODE] Crear `ProfileController` (`@RequestMapping("/api/v1/users/me")`): `GET` → 200 `ProfileResponse`; `PATCH` (`consumes = application/json`, `@Valid UpdateProfileRequest`) → 200 `ProfileResponse`. Usuario desde `CurrentUser.id(@AuthenticationPrincipal Jwt jwt)`. Anotaciones de springdoc acordes a [contracts/profile.yaml](contracts/profile.yaml). — `main/web/ProfileController.java` — FR-001, FR-002, FR-013, FR-020; contrato `GET/PATCH /users/me`; research R2; depende de T008, T014, T015

**Checkpoint**: T012 y T013 en verde; `AuthFlowIT` sigue en verde. MVP entregable.

---

## Phase 4: User Story 2 - Direcciones de envío (Priority: P1)

**Goal**: libreta de hasta 10 direcciones chilenas con exactamente una predeterminada, aislada por
usuario.

**Independent Test**: crear varias direcciones, cambiar la predeterminada, editar y eliminar una, y
verificar que otro usuario recibe 404 sobre ellas (quickstart §3, pasos 6–12).

### Tests for User Story 2

- [X] T017 [P] [US2] [TEST] Crear `AddressDetailsTests`: recorta todos los textos; `recipient` y `commune` 1–100, `street` 1–150 (0 y máximo + 1 → `IllegalArgumentException`; 1 y máximo → válidos); `complement` ≤ 100 y `""`/`"   "` → `null`; `postalCode` «`^[0-9]{7}$`», `""` → `null`, `"123456"` y `"12345678"` → `IllegalArgumentException`; `phone` y `region` no nulos. Debe no compilar hasta T019. — `test/domain/AddressDetailsTests.java` — FR-007; data-model §4
- [X] T018 [P] [US2] [TEST] Crear `AddressBookTests` (sin Spring; `ShippingAddress` creadas con `create` y `createdAt` distintos): (1) libreta vacía + `add(details, false, t)` → predeterminada (FR-009); (2) `add(..., true, t)` con una predeterminada previa → la nueva lo es y la anterior no (FR-010); (3) con 10 → `AddressBookFullException` y la libreta no cambia (FR-008); (4) `update(id, details, false, t)` sobre la predeterminada → sigue siéndolo; `update(..., true, t)` sobre otra → cambia la predeterminada; (5) `makeDefault` sobre la ya predeterminada → sin cambios ni `updatedAt` nuevo; sobre otra → cambia; (6) `remove` de una no predeterminada → la predeterminada no cambia; (7) `remove` de la predeterminada con otras → hereda la de mayor `(createdAt, id)`, con desempate por `id` cuando `createdAt` coincide (FR-011, research R7); (8) `remove` de la única → libreta vacía; (9) `update`/`makeDefault`/`remove` con id desconocido → `AddressNotInBookException`; (10) tras cada operación: `size ≤ 10` y exactamente una predeterminada si `size ≥ 1`. Debe no compilar hasta T020. — `test/domain/AddressBookTests.java` — FR-008–FR-011; data-model §6; research R6, R7

### Implementation for User Story 2 (dominio)

- [X] T019 [US2] [CODE] Crear `record AddressDetails(String recipient, PhoneNumber phone, String street, @Nullable String complement, String commune, ChileanRegion region, @Nullable String postalCode)` (constructor compacto recorta y valida según data-model §4), entidad `ShippingAddress` (`@Getter` Lombok, sin `@Data`; tabla `shipping_addresses`; columnas de data-model §5; `phone` y `region` mapeados como `String`/`@Enumerated(STRING)`; `static create(UUID userId, AddressDetails, Instant)`; `replaceDetails(AddressDetails, Instant)`; `markDefault(Instant)`/`unmarkDefault(Instant)` package-private; `AddressDetails details()`) y `ShippingAddressRepository extends JpaRepository<ShippingAddress, UUID>` con `List<ShippingAddress> findAllByUserId(UUID)`, `Optional<ShippingAddress> findByIdAndUserId(UUID, UUID)` y `Page<ShippingAddress> findPageByUserId(UUID, Pageable)` con `@Query` y `order by a.isDefault desc, a.createdAt desc, a.id desc` fijo (el `Sort` del `Pageable` se ignora). — `main/domain/AddressDetails.java`, `main/domain/ShippingAddress.java`, `main/domain/ShippingAddressRepository.java` — FR-007, FR-012, FR-013; data-model §4, §5, §9; research R7; Constitución III, IV; depende de T002, T004
- [X] T020 [US2] [CODE] Crear `AddressBook` (dominio, no JPA): constructor `(UUID userId, List<ShippingAddress>)`, `MAX_ADDRESSES = 10`, `add`, `update`, `makeDefault`, `remove` con las reglas de data-model §6; es la única clase que llama a `markDefault`/`unmarkDefault`. Excepciones de dominio `AddressBookFullException` y `AddressNotInBookException` (`RuntimeException`, sin datos del usuario en el mensaje). — `main/domain/AddressBook.java`, `main/domain/AddressBookFullException.java`, `main/domain/AddressNotInBookException.java` — FR-008–FR-011; data-model §6; research R6; Constitución II; depende de T019

### Tests for User Story 2 (web e integración)

- [X] T021 [US2] [TEST] Crear `AddressControllerTests` (`@WebMvcTest(AddressController.class)`, `AddressService` mockeado): (1) `POST` sin `recipient`, `street`, `commune`, `phone` o `region` → 400 con un error por cada campo ausente; (2) `recipient` de 101, `street` de 151, `complement` de 101 y `commune` de 101 caracteres → 400 por campo; (3) `region: "XX"` → 400 con `errors[].field = region` (no error de deserialización); (4) `postalCode: "123456"` → 400 en `postalCode`; `phone: "123"` → 400 en `phone`; en (1)–(4) el servicio no se invoca; (5) `POST` válido → 201 con `Location: /api/v1/users/me/addresses/{id}`; (6) `GET /addresses?size=101` → 400 y `?size=0` → 400 (como `PageParams` de `order.web`); (7) `{addressId}` mal formado → 400; (8) `PUT /default-address` sin `addressId` → 400. Debe no compilar hasta T025. — `test/web/AddressControllerTests.java` — US2 escenario 9; FR-007, FR-012, FR-021; research R4, R12
- [X] T022 [US2] [TEST] Crear `AddressBookIT`: (1) primera dirección con `makeDefault: false` → 201 e `isDefault: true` (escenario 1); (2) segunda con `makeDefault: true` → la nueva predeterminada, la primera no (escenario 2); (3) con 3 direcciones, `GET /addresses` → solo las del usuario, predeterminada primero y resto por `createdAt` descendente, con `page.totalElements = 3` (escenario 3); (4) `PUT /addresses/{id}` válido → 200 y BD actualizada (escenario 4); (5) `PUT /default-address` → exactamente una fila `is_default` en BD (escenario 5); (6) `DELETE` de una no predeterminada → 204, ausente del listado, predeterminada sin cambio (escenario 6); (7) `DELETE` de la predeterminada con otras → la más reciente restante lo es (escenario 7); (8) con 10, `POST` → 409 `address-limit-reached` y siguen 10 filas (escenario 8); (9) `POST` con `recipient: ""` → 400 y 0 filas nuevas (escenario 9); (10) usuarios A y B: A hace `GET`, `PUT`, `DELETE` y `PUT /default-address` sobre una dirección de B → 404 `address-not-found` con cuerpo idéntico (salvo `instance`) al de un UUID inexistente, y la fila de B no cambia (escenario 10, SC-003); (11) eliminar la única → listado vacío (Edge Cases); (12) textos con espacios se guardan recortados (Edge Cases); (13) `complement` y `postalCode` ausentes → `null` en la respuesta (FR-007). Debe fallar hasta T026. — `test/AddressBookIT.java` — US2 escenarios 1–10; FR-006–FR-014; SC-003
- [X] T023 [US2] [TEST] Crear `AddressConcurrencyIT` (dos hilos con `CountDownLatch`, cada uno con su propia petición HTTP del mismo usuario): (1) con 9 direcciones, 2 `POST` simultáneos → uno 201 y otro 409, y 10 filas en BD; (2) con 3 direcciones, 2 `PUT /default-address` simultáneos a direcciones distintas → ambos 200 y exactamente una `is_default` al terminar; (3) un `PUT /addresses/{id}` y un `DELETE` de la predeterminada simultáneos → al terminar exactamente una predeterminada. Repetir cada caso 10 veces. Debe fallar hasta T026. — `test/AddressConcurrencyIT.java` — FR-008, FR-009, FR-010; Edge Cases (concurrencia); SC-004; research R5, R6

### Implementation for User Story 2 (aplicación y web)

- [X] T024 [US2] [CODE] Crear `AddressNotFoundException` (404 `address-not-found`, detalle constante «Dirección no encontrada.») y `AddressLimitReachedException` (409 `address-limit-reached`, detalle constante). Crear `AddressService` (`@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")`): `@Transactional(readOnly = true) Page<ShippingAddress> list(UUID userId, Pageable)` y `ShippingAddress get(UUID userId, UUID addressId)` (`findByIdAndUserId`; vacío → 404); mutaciones `@Transactional` `create(userId, AddressDetails, boolean makeDefault)`, `update(userId, addressId, AddressDetails, boolean makeDefault)`, `makeDefault(userId, addressId)` y `delete(userId, addressId)`: `findByIdForUpdate(userId)` (ausente o deshabilitado → `UserNotFoundException`), `new AddressBook(userId, findAllByUserId(userId))`, operación, `save`/`delete`; traduce `AddressBookFullException` → 409 y `AddressNotInBookException` → 404. Las lecturas también rechazan al usuario deshabilitado (Edge Cases). — `main/application/AddressService.java`, `main/application/AddressNotFoundException.java`, `main/application/AddressLimitReachedException.java` — FR-006, FR-008–FR-014, FR-020; research R5, R11; depende de T007, T009, T020
- [X] T025 [US2] [CODE] Crear `AddressRequest(@NotBlank @Size(max = 100) String recipient, @NotBlank @ValidPhone String phone, @NotBlank @Size(max = 150) String street, @Nullable @Size(max = 100) String complement, @NotBlank @Size(max = 100) String commune, @NotBlank @Pattern(regexp = ChileanRegion.CODES) String region, @Nullable @Pattern(regexp = "^[0-9]{7}$") String postalCode, boolean makeDefault)` (constructor compacto recorta con `strip()` y convierte `complement`/`postalCode` vacíos en `null`; `AddressDetails toDetails()`; `toString()` sin valores), `DefaultAddressRequest(@NotNull UUID addressId)`, `AddressResponse` según el contrato (`complement` y `postalCode` siempre presentes, `null` si no hay), `AddressMapper` (MapStruct) y copias de `PageParams` (20 por defecto, máximo 100) y `PageResponse` de `order.web` en `identity.web`. — `main/web/AddressRequest.java`, `main/web/DefaultAddressRequest.java`, `main/web/AddressResponse.java`, `main/web/AddressMapper.java`, `main/web/PageParams.java`, `main/web/PageResponse.java` — FR-007, FR-012, FR-019; contrato `AddressRequest`, `DefaultAddressRequest`, `AddressResponse`, `AddressPage`; research R4, R12; depende de T010, T019
- [X] T026 [US2] [CODE] Crear `AddressController`: `GET /api/v1/users/me/addresses` (paginado) → 200 `PageResponse<AddressResponse>`; `POST` → 201 + `Location`; `GET`, `PUT` y `DELETE /api/v1/users/me/addresses/{addressId}` → 200, 200, 204; `PUT /api/v1/users/me/default-address` → 200 `AddressResponse` de la nueva predeterminada. Usuario desde `CurrentUser.id(jwt)`. Anotaciones springdoc acordes al contrato. — `main/web/AddressController.java` — FR-006, FR-010, FR-012, FR-013; contrato `/users/me/addresses`, `/users/me/addresses/{addressId}`, `/users/me/default-address`; research R2; depende de T008, T024, T025

**Checkpoint**: T017, T018, T021, T022 y T023 en verde.

---

## Phase 5: User Story 3 - Cambio de contraseña (Priority: P2)

**Goal**: cambiar la contraseña con la actual, con bloqueo compartido con el login, revocación de
todas las sesiones de renovación y evento `PasswordChanged`.

**Independent Test**: cambiar la contraseña y comprobar que solo la nueva inicia sesión y que el
token de renovación anterior responde 401 (quickstart §3, pasos 13–16).

### Tests for User Story 3

- [X] T027 [US3] [TEST] **Modifica** `ProfileControllerTests` (T012) con `PasswordChangeService` mockeado: `PUT /api/v1/users/me/password` (1) sin `currentPassword` o sin `newPassword` → 400 por campo; (2) `newPassword` de 7 y de 65 caracteres → 400 en `newPassword` (política de la 002, `@ValidPassword`); en (1)–(2) el servicio no se invoca; (3) válido → 204 sin cuerpo; (4) servicio lanza `InvalidCurrentPasswordException` → 400 `invalid-current-password`; `SamePasswordException` → 400 `same-password` con `errors[].field = newPassword`; `AccountLockedException` → 429 `account-locked` con cabecera `Retry-After`; (5) ningún cuerpo de respuesta contiene las contraseñas enviadas. Debe no compilar hasta T031. — `test/web/ProfileControllerTests.java` — US3 escenarios 3, 4; FR-017, FR-019, FR-021; research R8, R11
- [X] T028 [US3] [TEST] Crear `PasswordChangeIT`: (1) cambio válido → 204; login con la nueva → 200 y con la vieja → 401 (escenario 1, SC-005); (2) `currentPassword` incorrecta → 400 `invalid-current-password`, el hash en BD no cambia y `failed_login_attempts` sube en 1 (escenario 2, FR-016); (3) `newPassword` de 7 caracteres → 400 y hash sin cambio (escenario 3); (4) `newPassword` igual a la actual → 400 `same-password` y hash sin cambio (escenario 4); (5) con dos sesiones (dos logins), tras el cambio los dos `refresh_token`, incluido el de la sesión que hizo el cambio, → `POST /api/v1/auth/refresh` 401, y todas las filas `refresh_tokens` del usuario tienen `revoked_at` no nulo (escenario 5, FR-018, SC-005); (6) 5 cambios con la actual incorrecta → el sexto, **incluso con la actual correcta**, → 429 `account-locked` con `Retry-After` > 0 y hash sin cambio; `POST /api/v1/auth/login` con la contraseña correcta → 401 de credenciales inválidas, igual que la 002 con cuenta bloqueada (`AuthenticationService`) (escenario 6, Edge Cases «bloqueada sin evaluar»); (7) 2 fallos y luego un cambio válido → `failed_login_attempts = 0` (FR-016). Crear además `PasswordChangedIT` (`@ApplicationModuleTest`, como `UserRegisteredIT`): `Scenario.stimulate(() -> passwordChangeService.change(...)).andWaitForEventOfType(PasswordChanged.class)` con `userId` correcto y `occurredAt` no nulo, y el record no tiene más componentes que esos dos (FR-022). Deben fallar hasta T031. — `test/PasswordChangeIT.java`, `test/PasswordChangedIT.java` — US3 escenarios 1–6; FR-015–FR-018, FR-022; SC-005

### Implementation for User Story 3

- [X] T029 [P] [US3] [CODE] Crear `record PasswordChanged(UUID userId, Instant occurredAt)` público en `com.mangateca.api.identity` (campos no nulos; sin correo, nombre ni hashes) y las excepciones `InvalidCurrentPasswordException` (400 `invalid-current-password`), `SamePasswordException` (400 `same-password`, con propiedad `errors` = `[{field: "newPassword", message: …}]` en el formato del handler existente) y `AccountLockedException` (429 `account-locked`, constructor con `Duration` restante que fija la cabecera `Retry-After` en segundos, redondeando hacia arriba y como mínimo 1). Detalles constantes. — `main/PasswordChanged.java`, `main/application/InvalidCurrentPasswordException.java`, `main/application/SamePasswordException.java`, `main/application/AccountLockedException.java` — FR-016, FR-017, FR-019, FR-022; data-model §8; research R8, R10, R11
- [X] T030 [US3] [CODE] Crear `PasswordChangeService` (`@PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")`), `@Transactional(noRollbackFor = InvalidCurrentPasswordException.class) void change(UUID userId, String currentPassword, String newPassword)` en el orden exacto de research R8: (1) `findByIdForUpdate` → ausente o deshabilitado → `UserNotFoundException`; (2) `user.isLocked(now)` → `AccountLockedException(Duration.between(now, lockedUntil))` sin llamar a `matches`; (3) `!passwordEncoder.matches(current, hash)` → `user.registerFailedLogin(now)` y `InvalidCurrentPasswordException`; (4) `newPassword.equals(currentPassword)` → `SamePasswordException`; (5) `PasswordPolicy` sobre `newPassword` (defensa en profundidad); (6) `user.changePassword(passwordEncoder.encode(newPassword), now)`; (7) `refreshTokenRepository.revokeAllByUser(userId, now)`; (8) `events.publishEvent(new PasswordChanged(userId, now))`. Nunca registra contraseñas ni hashes. — `main/application/PasswordChangeService.java` — FR-015–FR-019, FR-022; data-model §10; research R5, R8, R10; depende de T006, T007, T009, T029
- [X] T031 [US3] [CODE] Crear `ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @ValidPassword String newPassword)` con `toString()` sin valores. **Modifica** `ProfileController` (T016): `PUT /api/v1/users/me/password` (`@Valid ChangePasswordRequest`) → 204. Anotaciones springdoc acordes al contrato (400, 401, 429 con `Retry-After`). — `main/web/ChangePasswordRequest.java`, `main/web/ProfileController.java` — FR-015, FR-017, FR-019; contrato `PUT /users/me/password`; research R2; depende de T016, T030

**Checkpoint**: T027 y T028 en verde; `AuthFlowIT` sigue en verde.

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T032 [TEST] Crear `ProfileSecurityIT`: (1) sin token, las 9 operaciones del contrato → 401 con `WWW-Authenticate: Bearer` y `ProblemDetail` (US1 escenario 8, FR-020); (2) usuario deshabilitado con token vigente → 401 en las 9 operaciones y nada cambia en BD (Edge Cases); (3) token con un rol distinto de `CUSTOMER`/`ADMIN` (vía `TestTokens` con rol inventado) → 403 en `GET /users/me` (FR-020, research R9); (4) con `@ExtendWith(OutputCaptureExtension.class)`: tras ejecutar perfil, alta de dirección, cambio de contraseña válido, con la actual incorrecta e igual a la actual, la salida capturada y todos los cuerpos de respuesta **no** contienen la contraseña actual, la nueva, ni el prefijo de hash `"{bcrypt}"`/`"$2"`, el teléfono ni la calle enviados (FR-019, SC-006, Higiene). — `test/ProfileSecurityIT.java` — US1 escenario 8; FR-019, FR-020, FR-021; SC-006; Constitución V, VI.3
- [X] T033 [DOC] Contrastar `/v3/api-docs` (app levantada o `MockMvc` en un test temporal no commiteado) con [contracts/profile.yaml](contracts/profile.yaml): 9 operaciones, rutas, métodos, códigos de estado, `required` de `ProfileResponse` y `AddressResponse`, `Retry-After` en el 429; corregir anotaciones springdoc (no el contrato) ante discrepancias, salvo error real del contrato, que se documenta en el Log de la spec. — `main/web/ProfileController.java`, `main/web/AddressController.java`, `specs/009-customer-profile/contracts/profile.yaml` — DoD OpenAPI
- [X] T034 [DOC] Ejecutar [quickstart.md](quickstart.md) §1 (`./mvnw -q verify` sin advertencias) y §3 pasos 1–17 de forma manual; marcar las tareas completadas y anotar cualquier desviación. — `specs/009-customer-profile/tasks.md` — SC-001–SC-006

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 (vacía)
   │
Phase 2 Foundational (T001–T011)
   ├──▶ Phase 3 US1 (T012–T016)  🎯 MVP
   │        │
   │        └──▶ Phase 5 US3 (T027–T031)   (comparte ProfileController y ProfileControllerTests)
   └──▶ Phase 4 US2 (T017–T026)            (independiente de US1 y US3)
                       │
          US1 + US2 + US3 ──▶ Phase 6 Polish (T032–T034)
```

- US2 no depende de US1: puede ir en paralelo tras la Foundational.
- US3 depende de US1 solo por archivo (`ProfileController`, `ProfileControllerTests`); su lógica es
  independiente.

### Dentro de cada fase

- Foundational: T001 → T002; T003 → T004; T005 → T006 (tras T002, T004); T007–T011 en paralelo
  tras T002 (T010 tras T004).
- US1: T012, T013 → T014 → T015 → T016.
- US2: T017, T018 → T019 → T020 → T021, T022, T023 → T024 → T025 → T026.
- US3: T027, T028 → T029 → T030 → T031.

## Parallel Opportunities (por fase)

- Foundational: T003 mientras se escriben T001 y T005; luego T004; luego {T007, T008, T009, T010, T011}.
- US2: {T017, T018}; una vez cerrada la Foundational, toda US2 puede avanzar en paralelo con US1.
- US3: T029 en paralelo con la redacción de T027/T028.

### Parallel Example: Foundational

```text
Task: "T007 findByIdForUpdate + revokeAllByUser en main/domain/UserRepository.java, RefreshTokenRepository.java"
Task: "T008 CurrentUser en main/web/CurrentUser.java + AuthController"
Task: "T009 UserNotFoundException + matcher /api/v1/users/** en SecurityConfiguration"
Task: "T010 @ValidPhone en main/web/ValidPhone.java, ValidPhoneValidator.java"
Task: "T011 IdentityTestClient en test/support/IdentityTestClient.java"
```

### Parallel Example: User Story 2

```text
Task: "T017 AddressDetailsTests en test/domain/AddressDetailsTests.java"
Task: "T018 AddressBookTests en test/domain/AddressBookTests.java"
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T014, T015, T016 | T012, T013 |
| FR-002 | T006, T014, T015 | T005, T012, T013 |
| FR-003 | T004, T006, T010, T015 | T003, T005, T012, T013 |
| FR-004 | T006, T015 | T005, T012, T013 |
| FR-005 | T014 | T013 |
| FR-006 | T024, T026 | T022 |
| FR-007 | T004, T019, T025 | T003, T017, T021, T022 |
| FR-008 | T007, T020, T024 | T018, T022, T023 |
| FR-009 | T020 | T018, T022, T023 |
| FR-010 | T020, T024, T026 | T018, T022, T023 |
| FR-011 | T020 | T018, T022 |
| FR-012 | T019, T025, T026 | T021, T022 |
| FR-013 | T008, T019, T024 | T022 |
| FR-014 | T002 (sin FK desde `orders`), T024 | T022 |
| FR-015 | T030, T031 | T028 |
| FR-016 | T006, T030 | T005, T028 |
| FR-017 | T006, T030, T031 | T027, T028 |
| FR-018 | T007, T030 | T028 |
| FR-019 | T015, T025, T029, T031 | T027, T032 |
| FR-020 | T009, T014, T024, T030 | T013, T032 |
| FR-021 | T024, T029 (handler existente) | T012, T021, T027, T032 |
| FR-022 | T029, T030 | T028 |

## Trazabilidad escenarios → tests

| Historia | Escenario | Test |
|----------|-----------|------|
| US1 | 1, 2, 6, 7 | `ProfileIT` (T013) |
| US1 | 3, 4, 5 | `ProfileControllerTests` (T012); BD sin cambios en `ProfileIT` (T013) |
| US1 | 8 | `ProfileSecurityIT` (T032) |
| US2 | 1–8, 10 | `AddressBookIT` (T022) |
| US2 | 9 | `AddressControllerTests` (T021); BD sin cambios en `AddressBookIT` (T022) |
| US3 | 1, 2, 5, 6 | `PasswordChangeIT` (T028) |
| US3 | 3, 4 | `ProfileControllerTests` (T027), `PasswordChangeIT` (T028) |
| Edge Cases | usuario deshabilitado | `ProfileSecurityIT` (T032) |
| Edge Cases | ediciones, marcas y altas simultáneas | `AddressConcurrencyIT` (T023) |
| Edge Cases | eliminar la única; espacios en direcciones | `AddressBookIT` (T022), `AddressBookTests` (T018) |
| Edge Cases | perfil sin cambios efectivos; espacios en el nombre | `ProfileIT` (T013) |
| Edge Cases | ediciones simultáneas del perfil (contador de bloqueo, R5) | `ProfileConcurrencyIT` (T013) |
| Edge Cases | cambio de contraseña con cuenta bloqueada | `PasswordChangeIT` (T028) |
| FR-022 | evento `PasswordChanged` | `PasswordChangedIT` (T028) |

## Implementation Strategy

### MVP (Foundational + US1)

Foundational → US1: el usuario ya consulta y corrige nombre y teléfono, reflejados en
`GET /api/v1/auth/me`. Validar con `ProfileIT`, `ProfileControllerTests` y quickstart §3 pasos 1–5.

### Entrega incremental

1. US2: libreta de direcciones con predeterminada única y aislamiento por usuario.
2. US3: cambio de contraseña con revocación de sesiones y evento.
3. Polish: seguridad transversal, contraste de OpenAPI y verificación final.

## Notes

- Commits agrupados por fase (Conventional Commits con IDs de tarea, sin trailers):
  1. `feat(identity): add V9 schema, phone and region value objects and profile-ready user (T001–T011)`
  2. `feat(identity): add personal data profile endpoints (T012–T016)`
  3. `feat(identity): add shipping address book with single default (T017–T026)`
  4. `feat(identity): add password change with session revocation, security coverage and docs (T027–T034)`
- Al cerrar cada fase: `spec-reviewer` contra spec, plan y Constitución antes del commit.
- `[P]` = archivos distintos y sin dependencias pendientes; nunca dos `[P]` sobre el mismo archivo.
- Riesgo: el commit 1 cambia el esquema persistido (V9) y la cadena de seguridad; el commit 3
  contiene el candado pesimista y la restricción diferida; el commit 4 toca credenciales y
  revocación de sesiones. Los tres merecen revisión aislada.

## Desviaciones de la implementación (fases 4–6)

- T025: `AddressRequest.makeDefault` es `Boolean` (no `boolean`); el constructor compacto convierte
  `null` en `false`. Con Jackson 3 un primitivo ausente produce un 400 sin `errors[]`, contrario al
  contrato (`makeDefault` opcional, por defecto `false`).
- T019: `ShippingAddress` implementa `Persistable<UUID>` (como `StockMovement`) y mapea
  `postal_code` con `@JdbcTypeCode(SqlTypes.CHAR)` para que la validación del esquema acepte `CHAR(7)`.
- T029: `AccountLockedException` es `final` (evita el aviso *this-escape* con `-Werror`);
  `SamePasswordException` construye `errors[]` con un `record FieldError` propio, con la misma forma
  JSON que el handler, para no depender de `platform.web`.
- T033: `/v3/api-docs` documenta 400 en `GET` y `DELETE /users/me/addresses/{addressId}` (un
  `addressId` mal formado responde 400, T021 caso 7). Era una omisión del contrato:
  `contracts/profile.yaml` añade `'400': ValidationError` a ambas operaciones. El resto coincide
  (9 operaciones, códigos, `required` de `ProfileResponse`/`AddressResponse`, `Retry-After` en el 429).
- Revisión (`spec-reviewer`), riesgo conocido y no bloqueante: `RefreshTokenService.rotate` (002)
  bloquea solo la fila del token. Una renovación confirmada mientras `revokeAllByUser` espera ese
  candado inserta un token nuevo que la revocación no ve (READ COMMITTED), y esa sesión sobrevive al
  cambio de contraseña. La ventana es de milisegundos y el origen está en el diseño de la 002.
  Seguimiento: hacer que `rotate` tome el candado del usuario, o validar `issuedAt` contra la fecha
  del último cambio de contraseña.
- T034: `./mvnw -q verify` pasa con 1552 tests, 0 fallos y sin avisos del compilador (`-Werror`).
  Los pasos 1–17 de quickstart §3 quedan cubiertos por los IT (`ProfileIT`, `AddressBookIT`,
  `PasswordChangeIT`, `ProfileSecurityIT`). La ejecución manual con la app levantada no se hizo.

## Phase 7: Convergence

- [X] T035 Close the refresh-rotation vs password-change race so no refresh token issued concurrently with a password change survives it (e.g. `RefreshTokenService.rotate` takes `UserRepository.findByIdForUpdate` before reading the user, keeping a consistent lock order, or rejects tokens issued before the last password change), amend plan.md's "files not modified" rule for `RefreshTokenService`, and add an IT that runs `POST /auth/refresh` and `PUT /users/me/password` concurrently (repeat 10 times) asserting every refresh token of the user is revoked afterwards per FR-018, SC-005 (partial)
- [X] T036 Add coverage proving a real ADMIN token is admitted on the address book (`POST /users/me/addresses`) and on `PUT /users/me/password` per FR-020, Constitution VI.3 (partial)
- [X] T037 Run quickstart.md §3 steps 1–17 manually against the running app (`./mvnw spring-boot:run`) and record the outcome or any deviation in tasks.md per T034 (partial)

### Registro de la Phase 7

- T035: RED observado antes del arreglo: `PasswordChangeConcurrencyIT` falló en 9 de 10 repeticiones
  (`expected: 0` tokens vigentes). Tras el arreglo pasa 10/10. Enmienda del plan: `RefreshTokenService`
  sale de «Archivos que no se modifican» y entra en la tabla de archivos de la 002 modificados (plan.md).
  La regla de «Reglas de esta lista» queda superada en ese punto.
- T036: `ProfileSecurityIT.shouldAdmitAdminOnAddressBookAndPasswordChange` (ADMIN real, promovido por
  JDBC y con login): alta de dirección 201 y cambio de contraseña 204.
- T037: quickstart §3, pasos 1–17, ejecutado a mano con `./mvnw spring-boot:run` y curl contra la
  base de compose (2026-11-11). Los 17 pasos dieron el resultado esperado. En el paso 16,
  `Retry-After` fue `900`, y en el 12 el cuerpo de la dirección ajena coincidió con el de un UUID
  inexistente en `GET`, `PUT` y `DELETE`. Desviación del quickstart: §2 extraía `.accessToken`, pero
  el login de la 002 devuelve `access_token`. Se corrigió en quickstart.md.
