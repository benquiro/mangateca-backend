---
description: "Task list for 012-account-recovery"
---

# Tasks: Account Recovery

**Input**: Design documents from `/specs/012-account-recovery/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/account-recovery.yaml](contracts/account-recovery.yaml),
[contracts/emails.md](contracts/emails.md), [quickstart.md](quickstart.md)

**Constitución**: v6.0.0 → **v7.0.0** (enmienda de la sección V en T001, bloqueante para los endpoints anónimos)

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan (R16):
  - Unitarios sin Spring: `PasswordRecoveryToken`, `User.resetPassword`, plantillas de correo, `RateLimiter`
    con ventana por cuota.
  - Seguridad: anónimo solo en las 2 rutas nuevas; 401/403 en la preferencia; ningún token, contraseña, hash
    ni correo solicitado en logs (SC-007).
  - Un IT con PostgreSQL por historia que cubre cada escenario Given-When-Then de `spec.md`, más migración
    `V16`, concurrencia (FR-013, edge cases), tiempos (SC-003), Mailpit real y semilla V9.
  - Sin tests de DTO, mappers ni getters. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT`, `OpenApiContractIT` y `PublicContractTests`
  **ya existen** y MUST seguir en verde en cada checkpoint. `ModularityTests` valida
  `identity → mail`, `wishlist → catalog, inventory, identity, mail`, `mail → (ninguna)`.
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que la implementación que cubren y deben
  fallar (o no compilar) hasta que exista.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient` +
  `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class, …})` + `RestTestClient`, como
  los IT existentes de `identity` (`AuthFlowIT`, `PasswordChangeIT`). Errores con `ProblemDetailsAssertions`.
  Reloj con el `MutableClock` de prueba existente (expiración de 30 min y ventana de 24 h sin `Thread.sleep`).
- **Correo en tests (R16)**: `RecordingMailSender` (T009) sustituye a `JavaMailSender` en la configuración de
  test compartida; registra cada `MimeMessage` y puede forzar un fallo. Los envíos son asíncronos tras el commit:
  esperar con Awaitility (o un `CountDownLatch` del propio `RecordingMailSender`), **nunca** `Thread.sleep`.
  Para afirmar «no se envió nada», esperar a que el executor quede sin tareas pendientes y después contar.
  `RecordingMailSender.clear()` en `@BeforeEach` de cada IT que afirma correos.
- **Asincronía de la reposición**: `RestockAlertGenerator` corre tras el commit del ajuste (024 R4). Los IT de US4
  reutilizan `WishlistTestData.awaitReplenishmentsCompleted(since)` antes de contar avisos y correos.
- **Nombres de la API** (contrato): `POST /api/v1/auth/password-recovery-requests` (`requestPasswordRecovery`,
  202 sin cuerpo), `POST /api/v1/auth/password-resets` (`resetPassword`, 204 sin cuerpo ni cookies),
  `GET|PUT /api/v1/users/me/restock-email-preference` (`getRestockEmailPreference`,
  `updateRestockEmailPreference`, cuerpo `{"enabled": boolean}`, `PUT` responde 200 con el estado resultante).
- **Error genérico del token (R12)**: `400` `ProblemDetail` con `type`
  `urn:mangateca:problem:invalid-recovery-token`, mismo título y detalle para todos los motivos (desconocido,
  malformado, longitud ≠ 43, vacío, expirado, usado, invalidado, cuenta bloqueada por administrador).
- **Campos no permitidos (R18, FR-019)**: `@JsonIgnoreProperties(ignoreUnknown = false)` solo en
  `PasswordRecoveryRequest`, `PasswordResetRequest` y `RestockEmailPreferenceDto` → 400 de validación sin efectos.
- **Sin PII en logs (FR-018, FR-024, R5)**: ningún log con token, contraseña, hash, correo solicitado,
  destinatario, asunto, cuerpo, enlace ni mensaje de excepción de Jakarta Mail. Fallo de envío: `WARN` con
  `emailType` y `exceptionClass`; correlación desde el MDC. Métricas `mangateca.mail.sent{type}` y
  `mangateca.mail.failures{type}`, `type` ∈ `password_recovery`, `password_changed`, `restock_alert`.
- **Fronteras de módulo (I)**: `wishlist` solo lee correos con `identity.CustomerEmails.findEnabled`; ninguna
  consulta de `wishlist` toca `users`. Sin claves foráneas de `restock_*` a otras tablas.
- **Archivos que no se modifican**: V1–V15, semilla V1–V8, `GlobalExceptionHandler` (salvo verificar R18),
  `PasswordChanged` (evento de 009), contratos de las operaciones existentes.
- **Fuera de alcance** (spec): reintentos o cola de correo, plantillas editables, correos de pedidos,
  aviso tras el cambio desde el perfil, SMS, MFA, CAPTCHA, límite por origen en el restablecimiento.
- **Datos semilla (feature 011)**: T052–T054 MUST completarse y `SeedDataIT` MUST pasar antes del commit final.
- **Revisión**: al cerrar cada fase, `spec-reviewer` revisa el código contra spec, plan y constitución.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una vez
  cumplidas sus dependencias. **Nunca** en tareas que tocan `PasswordRecoveryIT`, `PasswordRecoveryService`,
  `RecoveryEmails`, `SecurityConfiguration` ni `Quota` (compartidos entre historias).
- **[USn]**: historia de `spec.md` (US1 solicitar, US2 restablecer, US3 cerrar sesiones, US4 correo de
  reposición, US5 buzón local).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (NNN)**» marca un archivo existente de la feature NNN.
- Abreviaturas de ruta: `mail/`, `identity/`, `wishlist/`, `security/` =
  `src/main/java/com/mangateca/api/{mail,identity,wishlist,platform/security}/`; `tmail/`, `tidentity/`,
  `twishlist/`, `tsecurity/`, `tpersistence/` = `src/test/java/com/mangateca/api/{mail,identity,wishlist,platform/security,persistence}/`.

---

## Phase 1: Setup (enmienda, dependencia, entorno local y migración V16)

**Purpose**: gobernanza, dependencia nueva, Mailpit, configuración y esquema.

- [X] T001 [DOC] **Enmienda MAJOR v7.0.0** de la sección V: añadir `POST /api/v1/auth/password-recovery-requests`
  y `POST /api/v1/auth/password-resets` a la lista cerrada de endpoints anónimos, con Sync Impact Report y
  fecha; **PR dedicado, fusionado antes de T024 y T034** — `.specify/memory/constitution.md` — R2, plan
  «Complexity Tracking»
- [X] T002 [P] [DOC] ADR nuevo «Outgoing mail»: `spring-boot-starter-mail` (Jakarta Mail/Angus, BOM de Boot
  4.1, licencia EPL/EDL), sin interfaz propia sobre `JavaMailSender`, envío tras commit sin evento persistido,
  alternativas descartadas — `docs/adr/ADR-013-outgoing-mail.md` — R1, R4, R7
- [X] T003 [P] [DOC] **Modifica (004)** ADR-004: servicio `mailpit` (imagen de desarrollo, nunca reenvía,
  puertos fijos en loopback porque Boot 4.1 no trae conexión de servicio para SMTP) — `docs/adr/ADR-004-docker-compose-dev.md` — R6
- [X] T004 [CODE] Añadir `spring-boot-starter-mail` sin versión (la gestiona el BOM) — `pom.xml` — R7
- [X] T005 [P] [CODE] Servicio `mailpit` con `axllent/mailpit:<versión fijada>`, sin perfil, puertos
  `127.0.0.1:1025:1025` y `127.0.0.1:8025:8025` — `compose.yaml` — R6, FR-025, SC-011
- [X] T006 [CODE] Configuración: en `application.yaml`, `mangateca.mail.from: ${MANGATECA_MAIL_FROM:}`,
  `mangateca.frontend.base-url: ${MANGATECA_FRONTEND_BASE_URL:}` y
  `mangateca.rate-limit.password-recovery-requests-per-hour: 10`; en `application-dev.yaml`,
  `spring.mail.host: localhost`, `spring.mail.port: 1025`, `mangateca.mail.from: no-reply@mangateca.local`,
  `mangateca.frontend.base-url: http://localhost:5173`; en `application-test.yaml`, valores equivalentes de test
  (host no vacío). Sin credenciales versionadas — `src/main/resources/application.yaml`,
  `src/main/resources/application-dev.yaml`, `src/test/resources/application-test.yaml` — FR-022, R8, R9, R11
- [X] T007 [TEST] `AccountRecoveryMigrationIT` (estilo de `WishlistMigrationIT`): rechaza `token_hash` de
  longitud ≠ 32 (`CHECK octet_length = 32`), `expires_at <= issued_at`, `used_at` e `invalidated_at` a la vez,
  un segundo token no consumido para el mismo `user_id` (índice `password_recovery_tokens_live_uk`), `token_hash`
  duplicado; acepta un segundo token si el primero está usado o invalidado; `restock_email_preferences.enabled`
  NOT NULL; PK `(customer_id, product_id)` en `restock_email_log`; **Modifica (001)** `FlywayMigrationIT` con las
  3 tablas — `tpersistence/AccountRecoveryMigrationIT.java`, `tpersistence/FlywayMigrationIT.java` — data-model
- [X] T008 [MIGRATION] `V16__account_recovery.sql` según data-model: `password_recovery_tokens` (`id` UUID PK,
  `user_id` UUID NOT NULL FK → `users(id)`, `token_hash bytea NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32)`,
  `issued_at`/`expires_at timestamptz NOT NULL CHECK (expires_at > issued_at)`, `used_at`, `invalidated_at` NULL,
  `CHECK (used_at IS NULL OR invalidated_at IS NULL)`, índice único parcial `password_recovery_tokens_live_uk (user_id)
  WHERE used_at IS NULL AND invalidated_at IS NULL`, índice `(user_id, issued_at DESC)`);
  `restock_email_preferences` (`customer_id` UUID PK, `enabled boolean NOT NULL`, `updated_at timestamptz NOT NULL`);
  `restock_email_log` (`customer_id`, `product_id` UUID, PK compuesta, `last_sent_at timestamptz NOT NULL`), sin
  FK a tablas de otros módulos — `src/main/resources/db/migration/V16__account_recovery.sql` — FR-004, FR-005, FR-007, FR-028, FR-029

**Checkpoint**: T007 en verde; `SchemaDriftIT` y `ApiApplicationTests` en verde.

---

## Phase 2: Foundational (canal de correo `mail`)

**Purpose**: el canal común que usan US1, US2 y US4.

**⚠️ CRITICAL**: ninguna historia empieza hasta cerrar esta fase.

- [X] T009 [TEST] `RecordingMailSender` (implementa `JavaMailSender` sobre `JavaMailSenderImpl#createMimeMessage`;
  guarda mensajes; `failNext(RuntimeException)` / `failAlways(boolean)`; `clear()`; espera de N mensajes) y su
  `@Bean` en la configuración compartida, para que todos los contextos de test arranquen con él — `tmail/support/RecordingMailSender.java`,
  **Modifica** `src/test/java/com/mangateca/api/TestcontainersConfiguration.java` — R16
- [X] T010 [TEST] `EmailSenderIT`: dentro de transacción, envía solo tras el commit; con rollback no envía nada;
  sin transacción envía igual; un fallo de `JavaMailSender` no propaga excepción, registra `WARN` con `emailType` y
  `exceptionClass` y el id de correlación del MDC, y la salida capturada (`OutputCaptureExtension`) no contiene
  destinatario, asunto, cuerpo ni mensaje de la excepción; `mangateca.mail.sent{type}` y
  `mangateca.mail.failures{type}` aumentan; el mensaje lleva remitente `mangateca.mail.from`, texto plano y HTML;
  `OutgoingEmail.toString()` no contiene la dirección — `tmail/EmailSenderIT.java` — FR-022, FR-023, FR-024, R4, R5
- [X] T011 [CODE] Módulo `mail`: `package-info.java` con `@ApplicationModule(displayName = "Mail")` y `@NullMarked`
  (sin `allowedDependencies`, no depende de nadie); enum público `EmailType { PASSWORD_RECOVERY, PASSWORD_CHANGED,
  RESTOCK_ALERT }` con etiqueta de métrica en minúsculas; record público `OutgoingEmail(EmailType type, String to,
  String subject, String textBody, String htmlBody)` con constructor compacto (`type` no nulo; `to`, `subject`,
  `textBody`, `htmlBody` no vacíos) y `toString()` que oculta `to` — `mail/package-info.java`, `mail/EmailType.java`,
  `mail/OutgoingEmail.java` — data-model «mail»
- [X] T012 [CODE] `MailProperties` (`@ConfigurationProperties("mangateca.mail")`, record, `from` obligatorio y no
  vacío validado en el constructor) y `FrontendLinks` público en la raíz de `mail` (lee
  `mangateca.frontend.base-url`, validada como URL absoluta; métodos `resetPassword(token)` →
  `{base}/reset-password#token={token}`, `product(UUID)` → `{base}/products/{id}`, `notificationPreferences()` →
  `{base}/account/notifications`) + `MailConfiguration` que los registra; `package-info.java` `@NullMarked` en
  `mail/config` — `mail/config/MailProperties.java`, `mail/config/MailConfiguration.java`, `mail/config/package-info.java`,
  `mail/FrontendLinks.java` — R8, R9, contracts/emails.md «Rutas del frontend»
  *(nota: `FrontendLinks` concreta en un solo sitio las rutas que el plan fija en R9; no está en la lista de
  archivos del plan)*
- [X] T013 [CODE] `EmailSender` público: `send(OutgoingEmail)` registra `TransactionSynchronization.afterCommit`
  si hay transacción activa y entrega el envío al `applicationTaskExecutor` (con el `TaskDecorator` de correlación);
  sin transacción, al executor directamente; construye un `MimeMessage` multipart (texto + HTML, UTF-8) con
  remitente `MailProperties.from`; en fallo: `log.atWarn()` con `emailType` y `exceptionClass` (nunca el mensaje)
  y contador `failures`; en éxito, contador `sent` — `mail/EmailSender.java` — FR-022, FR-023, FR-024, R4, R5

**Checkpoint**: T010 en verde; `ModularityTests` en verde con el módulo `mail`.

---

## Phase 3: User Story 1 - Solicitar la recuperación (Priority: P1) 🎯 MVP

**Goal**: solicitar un enlace de recuperación con respuesta neutra, token de un solo uso de 30 min, límites por
cuenta y por origen.

**Independent Test**: solicitar para un correo registrado y uno inexistente → ambas `202` sin cuerpo; solo el
registrado recibe un correo con `…/reset-password#token=…`.

- [X] T014 [P] [US1] [TEST] `PasswordRecoveryTokenTests` (sin Spring): `issue` exige hash de 32 bytes y fija
  `expires_at = issued_at + 30 min`; `isLive` falso si usado, invalidado o `now >= expires_at`; `consume` exige
  vigente y fija `used_at`; `invalidate` idempotente y no toca un usado; `MAX_ISSUED_PER_HOUR == 3` —
  `tidentity/domain/PasswordRecoveryTokenTests.java` — FR-004, FR-005, data-model
- [X] T015 [P] [US1] [TEST] `RecoveryEmailsTests` (sin Spring), parte recuperación: asunto
  `Recupera el acceso a tu cuenta de Mangateca`; texto y HTML con el enlace `{base}/reset-password#token={token}`,
  validez de 30 minutos, un solo uso e «ignora el mensaje si no lo pediste»; valores escapados en HTML —
  `tidentity/application/RecoveryEmailsTests.java` — FR-006, contracts/emails.md «PASSWORD_RECOVERY»
- [X] T016 [P] [US1] [TEST] **Modifica (020)** `RateLimiterTests`, `QuotaTests`, `RateLimitPropertiesTests`:
  ventana por cuota (`AUTH` sigue en 60 s; `PASSWORD_RECOVERY` 1 h), `Retry-After` calculado con la ventana de la
  cuota; las 2 rutas nuevas clasifican como `AUTH`; `password-recovery-requests-per-hour` > 0 —
  `tsecurity/RateLimiterTests.java`, `tsecurity/QuotaTests.java`, `tsecurity/RateLimitPropertiesTests.java` — R11
- [X] T017 [US1] [TEST] `PasswordRecoveryIT`, escenarios US1: (1) cuenta habilitada → `202` sin cuerpo, un correo
  con enlace cuyo token tiene 43 caracteres Base64 URL y en BD solo su SHA-256 con `expires_at = now + 30 min`;
  (2) correo sin cuenta → misma respuesta (código, cabeceras relevantes y cuerpo vacío), ningún correo;
  (3) bloqueada por administrador → misma respuesta, sin token ni correo; (4) bloqueada temporalmente → token y
  correo; (5) segunda solicitud → token nuevo y el anterior con `invalidated_at`; (6) `"  Cliente@Mangateca.com "`
  → misma cuenta; (7) sin `email`, formato inválido o > 254 → 400 de validación, sin correo; (8) 4.ª solicitud en
  la hora → `202`, sin correo, el token vigente sigue vigente; campo extra (`role`) → 400 sin efectos (FR-019);
  `RecordingMailSender` en fallo → misma `202` (edge case) — `tidentity/PasswordRecoveryIT.java` — US1-1…8,
  FR-001…FR-008, FR-019
- [X] T018 [US1] [TEST] **Modifica (020)** `RateLimitIT`: desde un mismo origen, la 11.ª solicitud de recuperación
  de la hora (con correos distintos, existentes o no) → `429` Problem Details con `Retry-After`, sin token emitido
  ni correo; la respuesta es la misma exista o no la cuenta — `tsecurity/RateLimitIT.java` — US1-9, FR-021, SC-008
- [X] T019 [US1] [CODE] Entidad `PasswordRecoveryToken` (sin `@Data`; fábrica `issue(userId, tokenHash, now)`,
  `TTL = 30 min`, `isLive`, `consume`, `invalidate`, `MAX_ISSUED_PER_HOUR = 3`) y `PasswordRecoveryTokenRepository`
  (`findUserIdByTokenHash(byte[])`, `findByTokenHashForUpdate(byte[])` con `PESSIMISTIC_WRITE`,
  `countIssuedSince(userId, since)`, `@Modifying invalidateLiveByUser(userId, now)`) —
  `identity/domain/PasswordRecoveryToken.java`, `identity/domain/PasswordRecoveryTokenRepository.java` — R3, data-model
- [X] T020 [US1] [CODE] `RecoveryEmails.passwordRecovery(to, token)` → `OutgoingEmail` `PASSWORD_RECOVERY` con
  `FrontendLinks.resetPassword`; text blocks + `formatted`, HTML escapado con `HtmlUtils.htmlEscape` —
  `identity/application/RecoveryEmails.java` — R15, contracts/emails.md
- [X] T021 [US1] [CODE] `PasswordRecoveryService.request(rawEmail)` `@Transactional`: normaliza con `Email` como el
  login; `UserRepository.findByEmailForUpdate`; si no existe o está bloqueada por administrador, termina sin efectos;
  si `countIssuedSince(userId, now - 1h) >= 3`, termina sin tocar el vigente; si no,
  `invalidateLiveByUser` → token de 32 bytes `SecureRandom` Base64 URL sin relleno (como
  `RefreshTokenService.newPlainToken()`) → guarda SHA-256 → `EmailSender.send`. Mismo camino de código y sin logs
  con el correo — `identity/application/PasswordRecoveryService.java` — FR-002…FR-007, R3, R10
- [X] T022 [US1] [CODE] `PasswordRecoveryRequest` record (`email` con las mismas anotaciones que `LoginRequest`,
  `@NotBlank @Size(max = 254)`; `@JsonIgnoreProperties(ignoreUnknown = false)`) y `PasswordRecoveryController`
  `POST /api/v1/auth/password-recovery-requests` → `202` sin cuerpo; verificar que `HttpMessageNotReadableException`
  responde 400 `ProblemDetail` en el advice común — `identity/web/PasswordRecoveryRequest.java`,
  `identity/web/PasswordRecoveryController.java` — FR-001, FR-008, FR-019, R18
- [X] T023 [US1] [CODE] Limitador: `Quota.PASSWORD_RECOVERY` y las 2 rutas nuevas en `AUTH_PATHS`; la ventana
  pasa de `WINDOW_MS` a propiedad de la cuota; `RateLimitProperties.passwordRecoveryRequestsPerHour`;
  `RateLimitFilter` evalúa `AUTH` y después `PASSWORD_RECOVERY` por IP en
  `POST /api/v1/auth/password-recovery-requests`, antes del controlador — `security/Quota.java`,
  `security/RateLimiter.java`, `security/RateLimitProperties.java`, `security/RateLimitFilter.java` — FR-021, R11
- [X] T024 [US1] [CODE] `permitAll` de `POST /api/v1/auth/password-recovery-requests` (requiere T001 fusionada) —
  `security/SecurityConfiguration.java` — R2

**Checkpoint**: T014–T018 en verde; MVP de solicitud verificable con Mailpit (quickstart §2).

---

## Phase 4: User Story 2 - Restablecer la contraseña con el token (Priority: P1)

**Goal**: con un token vigente, fijar una contraseña nueva; token consumido; aviso de contraseña cambiada.

**Independent Test**: con un token recién emitido, restablecer, iniciar sesión con la nueva, comprobar que la
antigua falla y que el mismo token devuelve el error genérico.

- [X] T025 [P] [US2] [TEST] `UserResetPasswordTests` (sin Spring): `resetPassword(newHash, now)` cambia el hash,
  pone los intentos fallidos a 0 y `lockedUntil` a nulo — `tidentity/domain/UserResetPasswordTests.java` — FR-012
- [X] T026 [US2] [TEST] **Modifica** `RecoveryEmailsTests`, parte contraseña cambiada: asunto
  `Tu contraseña de Mangateca ha cambiado`; instante en `America/Santiago` con `dd-MM-yyyy HH:mm`; menciona que se
  cerraron todas las sesiones y qué hacer si no fue el titular; **sin** enlaces ni tokens —
  `tidentity/application/RecoveryEmailsTests.java` — FR-020
- [X] T027 [US2] [TEST] **Modifica** `PasswordRecoveryIT`, escenarios US2 (token obtenido del correo registrado):
  (1) `204` sin cuerpo ni `Set-Cookie`, login con la nueva `200` y con la antigua falla, token con `used_at`;
  (2) token usado → 400 `urn:mangateca:problem:invalid-recovery-token`; (3) `MutableClock` +30 min → mismo error;
  (4) desconocido, de 42/44 caracteres, vacío, con caracteres fuera de Base64 URL o reemplazado → mismo error,
  mismo título y detalle; (5) contraseña de 7 o 65 caracteres → 400 de validación y el token sigue vigente;
  (6) cuenta bloqueada por administrador tras emitir → mismo error, contraseña intacta; (7) cuenta bloqueada
  temporalmente → tras restablecer inicia sesión de inmediato; (8) respuesta sin tokens; (9) un correo
  `PASSWORD_CHANGED` sin enlace ni token; contraseña nueva igual a la actual → `204`; campo extra (`userId`) → 400
  sin efectos; fallo del correo `PASSWORD_CHANGED` → igual `204` y contraseña cambiada — `tidentity/PasswordRecoveryIT.java` —
  US2-1…9, FR-009…FR-014, FR-019, FR-020, SC-004
- [X] T028 [US2] [CODE] `User.resetPassword(newHash, now)`: como `changePassword` (hash, fallos a 0, `lockedUntil`
  nulo); `changePassword` no cambia — `identity/domain/User.java` — FR-012
- [X] T029 [US2] [CODE] `InvalidRecoveryTokenException` y su mapeo a 400 `urn:mangateca:problem:invalid-recovery-token`
  en el advice de `identity` que mapea `InvalidRefreshTokenException` — `identity/application/InvalidRecoveryTokenException.java`,
  advice existente de `identity/web` — FR-010, R12
- [X] T030 [US2] [CODE] `RecoveryEmails.passwordChanged(to, changedAt)` → `OutgoingEmail` `PASSWORD_CHANGED` —
  `identity/application/RecoveryEmails.java` — FR-020
- [X] T031 [US2] [CODE] `PasswordRecoveryService.reset(token, newPassword)` `@Transactional`, orden de R12:
  formato inválido (longitud ≠ 43 o fuera de Base64 URL) → excepción genérica sin consultar BD;
  `findUserIdByTokenHash` → `findByIdForUpdate(userId)` → `findByTokenHashForUpdate`; no vigente o cuenta bloqueada
  por administrador → excepción genérica sin cambios; `PasswordPolicy.isValid` (defensa en profundidad);
  `user.resetPassword(encoder.encode(…), now)`; `token.consume(now)` + `invalidateLiveByUser`;
  `EmailSender.send(PASSWORD_CHANGED)` — `identity/application/PasswordRecoveryService.java` — FR-010…FR-013, FR-020
- [X] T032 [US2] [CODE] `PasswordResetRequest` record (`token` `@NotNull` sin `@Size` (R3), `newPassword`
  `@ValidPassword`, `@JsonIgnoreProperties(ignoreUnknown = false)`) y endpoint
  `POST /api/v1/auth/password-resets` → `204` sin cuerpo — `identity/web/PasswordResetRequest.java`,
  `identity/web/PasswordRecoveryController.java` — FR-009, FR-011, FR-014, R18
- [X] T033 [US2] [CODE] `permitAll` de `POST /api/v1/auth/password-resets` (requiere T001 fusionada) —
  `security/SecurityConfiguration.java` — R2

**Checkpoint**: flujo mínimo solicitar → restablecer → login (quickstart §3, pasos 1–3 y 5).

---

## Phase 5: User Story 3 - Cerrar todas las sesiones al restablecer (Priority: P2)

**Goal**: el restablecimiento revoca todas las sesiones de renovación y rechaza los JWT previos; el cambio desde
el perfil invalida el token de recuperación.

**Independent Test**: login en dos «dispositivos», restablecer, comprobar que ninguno renueva ni usa su token de
acceso.

- [X] T034 [P] [US3] [TEST] **Modifica** `UserResetPasswordTests`: `resetPassword` incrementa `tokenVersion`;
  `changePassword` no lo cambia — `tidentity/domain/UserResetPasswordTests.java` — FR-016
- [X] T035 [US3] [TEST] `PasswordResetSessionsIT`: (1) dos logins, restablecer → ambas cookies de renovación
  rechazadas; (2) token de acceso previo en `GET /api/v1/users/me` → `401`; (3) login con la nueva → sesión nueva
  que renueva y accede; (4) token vigente + cambio de contraseña desde el perfil (009) → el token de recuperación
  da el error genérico y **no** se envía `PASSWORD_CHANGED` — `tidentity/PasswordResetSessionsIT.java` —
  US3-1…4, FR-015…FR-017, FR-020, SC-005
- [X] T036 [US3] [CODE] `User.resetPassword` incrementa `tokenVersion` (mecanismo de 010 en
  `AccessTokenStateValidator`) — `identity/domain/User.java` — FR-016
- [X] T037 [US3] [CODE] `PasswordRecoveryService.reset` llama a `RefreshTokenRepository.revokeAllByUser(userId, now)`
  en la misma transacción — `identity/application/PasswordRecoveryService.java` — FR-015
- [X] T038 [US3] [CODE] **Modifica (009)** `PasswordChangeService.change` llama a
  `PasswordRecoveryTokenRepository.invalidateLiveByUser(userId, now)` en la misma transacción, sin enviar correo —
  `identity/application/PasswordChangeService.java` — FR-017

**Checkpoint**: T035 en verde; `PasswordChangeIT` y `AccessTokenRevocationIT` siguen en verde.

---

## Phase 6: User Story 5 - Ver los correos en el entorno local (Priority: P2)

**Goal**: Mailpit captura los correos en local; fallo de SMTP no altera respuestas; fuera de local no arranca sin
servidor de correo.

**Independent Test**: entorno local levantado, solicitar la recuperación de una cuenta semilla y abrir el
mensaje en <http://localhost:8025>.

- [X] T039 [P] [US5] [TEST] `MailStartupTests` (`ApplicationContextRunner`, sin BD): sin `spring.mail.host` el
  contexto falla con el mensaje exacto `mangateca.mail: spring.mail.host no está configurado`; sin
  `mangateca.mail.from` falla nombrando `mangateca.mail.from`; con ambos arranca — `tmail/MailStartupTests.java` —
  US5-3, FR-025, R8
- [X] T040 [US5] [TEST] `MailpitDeliveryIT`: `GenericContainer` con la misma imagen y versión que `compose.yaml`;
  un `@TestConfiguration` con `@Primary JavaMailSenderImpl` al puerto SMTP del contenedor; solicitar la recuperación
  de una cuenta → el mensaje aparece en `GET /api/v1/messages` de Mailpit con remitente, destinatario, asunto,
  texto y HTML; con el contenedor detenido → la solicitud sigue respondiendo `202` y se registra el `WARN` —
  `tmail/MailpitDeliveryIT.java` — US5-1, US5-2, SC-010, R16
- [X] T041 [US5] [CODE] Comprobación al arrancar en `MailConfiguration`: falla con
  `mangateca.mail: spring.mail.host no está configurado` si `spring.mail.host` está vacío —
  `mail/config/MailConfiguration.java` — FR-025, R8

**Checkpoint**: quickstart §1, §6 y §7 reproducibles.

---

## Phase 7: User Story 4 - Recibir por correo el aviso de reposición (Priority: P3)

**Goal**: correo de aviso de reposición con preferencia por cliente, sin cuentas bloqueadas y máximo 1 por
producto cada 24 h.

**Independent Test**: dos clientes con un producto agotado en su lista, reponer → cada uno recibe un correo; un
cliente sin ese producto no recibe nada.

- [X] T042 [P] [US4] [TEST] `RestockEmailsTests` (sin Spring): asunto `{título} vuelve a estar disponible`;
  enlaces `{base}/products/{productId}` y `{base}/account/notifications` (sin tokens); sin precio ni unidades;
  título escapado en HTML — `twishlist/application/RestockEmailsTests.java` — FR-026, FR-027, FR-030
- [X] T043 [P] [US4] [TEST] `RestockEmailPreferenceIT`: `GET` sin fila → `{"enabled": true}`; `PUT false` → `200`
  `{"enabled": false}` y `GET` lo refleja; `PUT` del valor actual → `200` sin cambiar `updated_at`; cada cliente lee y
  cambia solo la suya; sin token → `401`; `ADMIN` → `403`; `enabled` ausente o campo extra → 400 —
  `twishlist/RestockEmailPreferenceIT.java` — US4-5, FR-028, FR-019
- [X] T044 [US4] [TEST] `RestockEmailIT`: (1) A y B con P agotado → aviso en tienda y un correo cada uno con título
  y enlace; (2) P no agotado, no `PUBLISHED` o fuera de la lista → sin correo; (3) envío a A falla → reposición y
  aviso intactos, `WARN` sin el correo de A; (4) A desactivado → aviso sin correo; (6) A reactiva → el siguiente
  aviso sí envía y los anteriores no; (7) correo hace 3 h → aviso nuevo sin correo; tras 24 h (`MutableClock`) → correo;
  (8) enlace a `/account/notifications`; (9) A bloqueado por administrador → aviso sin correo; reintento del evento →
  sin segundo correo — `twishlist/RestockEmailIT.java` — US4-1…4, US4-6…9, FR-026…FR-031, SC-012
- [X] T045 [US4] [CODE] API pública `CustomerEmails.findEnabled(Collection<UUID> ids)` → `Map<UUID, String>` de cuentas
  habilitadas con rol `CUSTOMER`, en una consulta; colección vacía no consulta; Javadoc: única vía de lectura de
  correos fuera de `identity` — `identity/CustomerEmails.java`, `identity/domain/UserRepository.java` — FR-031, R13
- [X] T046 [US4] [CODE] **Modifica (024)** `allowedDependencies` de `wishlist` añade `identity` y `mail` —
  `wishlist/package-info.java` — R1
- [X] T047 [US4] [CODE] Entidad `RestockEmailPreference` (`customer_id` PK, `enabled`, `updated_at`; sin `@Data`) y
  `RestockEmailPreferenceRepository` (`findDisabledAmong(ids)` por lote); `RestockEmailLogRepository` con la
  sentencia nativa `INSERT … ON CONFLICT (customer_id, product_id) DO UPDATE SET last_sent_at = :now WHERE
  restock_email_log.last_sent_at <= :now - interval '24 hours' RETURNING customer_id` —
  `wishlist/domain/RestockEmailPreference.java`, `wishlist/domain/RestockEmailPreferenceRepository.java`,
  `wishlist/domain/RestockEmailLogRepository.java` — FR-028, FR-029, R13
- [X] T048 [US4] [CODE] **Modifica (024)** `RestockAlertRepository.insertForWishers` devuelve `List<UUID>`
  (`RETURNING customer_id`; vacío en reintentos) — `wishlist/domain/RestockAlertRepository.java` — R13
- [X] T049 [US4] [CODE] `RestockEmails` (plantilla) y `RestockEmailNotifier.notify(productId, title, customerIds,
  occurredAt)`: descarta preferencia desactivada → `CustomerEmails.findEnabled` → upsert de 24 h → `EmailSender.send`
  por cliente devuelto; log solo con ID de producto y número de correos — `wishlist/application/RestockEmails.java`,
  `wishlist/application/RestockEmailNotifier.java` — FR-026…FR-031, R13
- [X] T050 [US4] [CODE] **Modifica (024)** `RestockAlertGenerator` pasa a `notify` los IDs devueltos, en su
  transacción — `wishlist/application/RestockAlertGenerator.java` — FR-026
- [X] T051 [US4] [CODE] `RestockEmailPreferenceService` (`@PreAuthorize("hasRole('CUSTOMER')")`, `@Transactional`,
  consulta `readOnly`, upsert idempotente), `RestockEmailPreferenceDto` record (`@NotNull Boolean enabled`,
  `@JsonIgnoreProperties(ignoreUnknown = false)`) y `RestockEmailPreferenceController`
  `GET|PUT /api/v1/users/me/restock-email-preference` con la identidad del `sub` —
  `wishlist/application/RestockEmailPreferenceService.java`, `wishlist/web/RestockEmailPreferenceDto.java`,
  `wishlist/web/RestockEmailPreferenceController.java` — FR-028, R14

**Checkpoint**: T042–T044 en verde; `RestockAlertGenerationIT` y `ModularityTests` siguen en verde.

---

## Phase 8: Polish & Cross-Cutting (concurrencia, seguridad, semilla, docs)

- [X] T052 [SEED] `V9__account_recovery.sql`: tokens con hash aleatorio (`gen_random_bytes(32)`, sin valor en claro)
  usado, expirado e invalidado para `cliente@mangateca.com` y `otaku@example.com`; preferencia desactivada para
  `cliente02@example.com`; sin filas en `restock_email_log`; `CREATE OR REPLACE` de `seed.assert_invariants()`
  añadiendo «como máximo un token vigente por cuenta» y «ningún token de cuenta inexistente» —
  `src/main/resources/db/seed/V9__account_recovery.sql` — R17, plan «Escenarios semilla»
- [X] T053 [TEST] **Modifica (011)** `SeedDataIT`: escenarios V9 (3 estados de token por cuenta, preferencia de
  `cliente02@`, invariantes) — `src/test/java/com/mangateca/api/platform/seed/SeedDataIT.java` — R17
- [X] T054 [DOC] **Modifica (011)** sección «Recuperación de cuenta y correos»: Mailpit `http://localhost:8025`,
  cómo provocar un correo de recuperación (`cliente@mangateca.com`), uno de reposición (reponer *Saga, Vol. 2*:
  correo solo para `cliente01@example.com`) y la cuenta con preferencia desactivada — `docs/seed-data.md` — R17
- [X] T055 [TEST] `PasswordRecoveryConcurrencyIT`: dos `POST /password-resets` simultáneos con el mismo token →
  exactamente un `204` y un 400 genérico; solicitudes simultáneas para la misma cuenta → como máximo un token
  vigente — `tidentity/PasswordRecoveryConcurrencyIT.java` — FR-013, edge cases
- [X] T056 [TEST] `PasswordRecoverySecurityIT`: las 2 rutas responden sin token; el resto de rutas protegidas sigue
  en `401`; con sesión abierta la solicitud se procesa igual; en la salida capturada de todos los flujos (solicitud,
  restablecimiento, fallos de envío) no aparecen token, contraseña, hashes ni el correo solicitado; medianas de 100
  solicitudes por tipo (registrado, inexistente, bloqueado, por encima del límite) difieren < 50 ms —
  `tidentity/PasswordRecoverySecurityIT.java` — FR-018, SC-003, SC-007
- [X] T057 [DOC] Anotaciones OpenAPI (tags, `@SecurityRequirement` en la preferencia, respuestas 202/204/400/429) y
  ejemplos de las 4 operaciones en `src/main/resources/openapi/examples/auth.json` y
  `src/main/resources/openapi/examples/restock-alerts.json`; regenerar el contrato con
  `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true` y `docs/api/`; `PublicContractTests`,
  `ApiExamplesSchemaTests` y `ApiExamplesSeedIT` en verde — controladores de T022, T032, T051, `docs/api/` —
  contracts/account-recovery.yaml, DoD
- [X] T058 [P] [DOC] **Modifica (024)** nota en FR-013: reemplazada por 012 FR-026 (correo permitido) —
  `specs/024-wishlist-stock-alerts/spec.md` — plan «post-Phase 1»
- [X] T059 Validación final: `./mvnw verify` sin advertencias y quickstart §1–§8 — `specs/012-account-recovery/quickstart.md`

---

## Dependencies & Execution Order

- **Phase 1**: T001 es un PR aparte; solo bloquea T024 y T033 (no el resto). T004 → T006; T007 → T008.
- **Phase 2** depende de T004–T006. Bloquea US1, US2, US4.
- **US1 (Phase 3)** depende de Phase 2 y T008. **US2** depende de US1 (necesita tokens emitidos y
  `PasswordRecoveryService`). **US3** depende de US2. **US5** depende solo de Phase 2 + T022 (para T040).
  **US4** depende de Phase 2 y T008; es independiente de US1–US3.
- **Phase 8**: T052–T054 tras T008 y T051; T055–T056 tras US3; T057 tras T051; T059 al final.

```text
T001 (PR enmienda) ─────────────────────┐
Setup ─▶ Foundational ─▶ US1 ─▶ US2 ─▶ US3 ─┴▶ Polish
                     ├─▶ US5 (tras T022)
                     └─▶ US4 ──────────────▶ Polish
```

## Parallel Opportunities

- Phase 1: T002, T003, T005 en paralelo.
- US1: T014, T015, T016 en paralelo; después T017/T018.
- US2: T025 en paralelo con T026.
- US4: T042 y T043 en paralelo; US4 completa puede ir en paralelo con US1–US3 (archivos disjuntos salvo
  `TestcontainersConfiguration`, ya cerrada en Phase 2).
- Polish: T058 en paralelo con cualquiera.

```text
# US1, tests en paralelo
T014 PasswordRecoveryTokenTests | T015 RecoveryEmailsTests | T016 RateLimiterTests/QuotaTests
# US4, tests en paralelo
T042 RestockEmailsTests | T043 RestockEmailPreferenceIT
```

## Implementation Strategy

- **MVP**: Phase 1 + Phase 2 + US1 + US2 (solicitar y restablecer). US3 añade la garantía de seguridad y conviene
  entregarla en el mismo PR que el MVP, porque la recuperación suele indicar una cuenta comprometida.
- Después US5 (verificación local y arranque) y US4 (correo de reposición), y Phase 8.
- **Commits sugeridos** (agrupados por fase, Conventional Commits con IDs de tarea):
  1. `docs(constitution): allow anonymous account recovery endpoints (T001)` — PR propio.
  2. `feat(mail): outgoing mail channel with Mailpit (T002-T013, T039-T041)`.
  3. `feat(identity): password recovery and reset (T014-T038)`.
  4. `feat(wishlist): restock alert emails and preference (T042-T051)` +
     `chore(seed): account recovery seed scenarios and api docs (T052-T059)`.

## Trazabilidad escenarios → tests

| Escenarios | Test |
|-----------|------|
| US1-1…8, FR-019 (solicitud) | T017 `PasswordRecoveryIT` |
| US1-9, FR-021 | T018 `RateLimitIT` |
| US2-1…9 | T027 `PasswordRecoveryIT` |
| US3-1…4 | T035 `PasswordResetSessionsIT` |
| US4-1…4, 6…9 | T044 `RestockEmailIT` |
| US4-5, FR-028 | T043 `RestockEmailPreferenceIT` |
| US5-1, US5-2 | T040 `MailpitDeliveryIT` |
| US5-3 | T039 `MailStartupTests` |
| Edge: concurrencia | T055 `PasswordRecoveryConcurrencyIT` |
| FR-018, SC-003, SC-007 | T056 `PasswordRecoverySecurityIT` |
| FR-022…FR-024 | T010 `EmailSenderIT` |
| Migración V16 | T007 `AccountRecoveryMigrationIT` |
| Semilla V9 | T053 `SeedDataIT` |
