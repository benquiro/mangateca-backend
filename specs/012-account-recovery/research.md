# Research: Account Recovery

**Feature**: `012-account-recovery` | **Fecha**: 2026-11-14 | **Constitución**: v6.0.0 (requiere enmienda, R2)

Cada decisión indica qué se eligió, por qué y qué se descartó. Las referencias `path:line` son del
código vigente en la rama.

## R1. Módulo del canal de correo

- **Decisión**: módulo Modulith nuevo `mail` (`com.mangateca.api.mail`) sin dependencias. Su API
  pública, en el paquete raíz, es la clase concreta `EmailSender`, el record `OutgoingEmail` y el
  enum `EmailType` (`PASSWORD_RECOVERY`, `PASSWORD_CHANGED`, `RESTOCK_ALERT`). El transporte es
  `JavaMailSender` de Spring, interno al módulo.
- **Rationale**: FR-022 pide un canal único que cualquier funcionalidad use. Los módulos de negocio
  no importan `platform` hoy (ningún `import com.mangateca.api.platform` fuera de `platform`), y
  `platform` no expone API pública a otros módulos; un módulo propio deja el límite verificable con
  `ApplicationModules.verify()`. `identity` no declara `allowedDependencies` (puede usar `mail`);
  `wishlist` añade `mail` e `identity` a las suyas.
- **Sin interfaz propia**: el puerto de salida ya existe y es del framework (`JavaMailSender`); los
  tests lo sustituyen en la frontera de I/O. Una interfaz `EmailSender` + `SmtpEmailSender` sería
  especulativa (VII: una sola implementación real).
- **Alternativas descartadas**: paquete en `platform` (rompe la convención de que ningún módulo
  depende de `platform`); evento de dominio genérico «enviar correo» escuchado por `mail` (ver R4: el
  registro de publicaciones persistiría el enlace con el token en claro).

## R2. Endpoints anónimos y enmienda de la Constitución

- **Decisión**: dos rutas anónimas bajo `/api/v1/auth/`, como sustantivos en plural:
  - `POST /api/v1/auth/password-recovery-requests` → `202 Accepted`, sin cuerpo (FR-001, FR-002).
  - `POST /api/v1/auth/password-resets` → `204 No Content` (FR-009, FR-014).
- **Rationale**: la sección V enumera de forma cerrada los endpoints anónimos y exige enmienda para
  añadir otros. Añadir acceso anónimo relaja una regla → **MAJOR (v7.0.0)** según Governance. La
  enmienda va en un PR dedicado, antes de cualquier tarea de implementación de estos endpoints
  (bloqueante; primera tarea de `tasks.md`). Los nombres en plural no necesitan la excepción de
  verbos de `/auth/`.
- `202` sin cuerpo hace trivialmente idénticas las respuestas (FR-002, SC-003): no hay texto que
  pueda variar; el frontend muestra su propio mensaje.
- **Alternativas descartadas**: `/auth/forgot-password` y `/auth/reset-password` (verbos; la
  excepción es para `login`/`refresh`/`logout`); `PUT /users/{email}/password` (expone el correo en
  la ruta y en los logs de acceso, FR-018).

## R3. Token de recuperación: generación, almacenamiento y estados

- **Decisión**: 32 bytes de `SecureRandom` en Base64 URL sin relleno (43 caracteres), igual que
  `RefreshTokenService.newPlainToken()` (`identity/application/RefreshTokenService.java:117`). Se
  persiste solo su SHA-256 (`bytea`, único). Tabla `password_recovery_tokens` con `issued_at`,
  `expires_at` (= emisión + 30 min), `used_at`, `invalidated_at`.
- **Un solo vigente por cuenta (FR-005)**: índice único parcial `(user_id) WHERE used_at IS NULL AND
  invalidated_at IS NULL`. Emitir uno nuevo invalida antes los no consumidos en la misma transacción.
  El índice ignora la expiración a propósito: un token expirado sin consumir se invalida igual al
  emitir otro, y la BD respalda la invariante.
- **Token de longitud distinta de 43 o con caracteres fuera de Base64 URL**: el servicio responde el
  error genérico sin consultar la BD (FR-010, edge case de longitud anómala). No se usa `@Size` en el
  DTO porque daría un error de validación distinguible.
- **Alternativas descartadas**: bcrypt del token (innecesario con 256 bits de entropía; SHA-256 es lo
  que ya usa el refresh token, FR-004 «igual que»); JWT firmado como token (no es de un solo uso sin
  estado en servidor).

## R4. Envío fuera de la operación, sin token en reposo

- **Decisión**: `EmailSender.send(OutgoingEmail)` registra, si hay transacción activa, una
  `TransactionSynchronization.afterCommit` que entrega el envío al `applicationTaskExecutor` de Spring
  Boot; sin transacción lo entrega directamente al executor. Si la transacción se revierte, no se
  envía nada.
- **Rationale**: FR-023 (la respuesta no espera al SMTP; un fallo no deshace la operación) y FR-004
  (token nunca en claro). Un `@ApplicationModuleListener` haría persistir el evento en
  `event_publication` en JSON: el enlace con el token quedaría en claro en la BD. La pérdida del
  correo si el proceso cae tras el commit es aceptable: la spec excluye reintentos y cola persistente
  (Assumptions) y el usuario puede volver a pedirlo.
- El executor ya lleva el `TaskDecorator` de correlación (`ObservabilityConfiguration.java:47`), así
  que el fallo se registra con el identificador de correlación de la petición (FR-024).
- **Alternativas descartadas**: envío síncrono (viola FR-023 y SC-003); cola en BD con reintentos
  (fuera de alcance); `@Async` en un método del propio `EmailSender` (se ejecutaría antes del commit
  si se llama dentro de la transacción).

## R5. Registro y métricas de fallos

- **Decisión**: en fallo, `log.atWarn()` con `emailType` y la clase de la excepción; nunca su
  mensaje (las excepciones de Jakarta Mail incluyen direcciones), ni destinatario, asunto, cuerpo o
  enlaces (FR-024, FR-018). La correlación sale del MDC. Contadores
  `mangateca.mail.sent{type}` y `mangateca.mail.failures{type}` con `type` del enum (dimensión
  finita, sin PII; Higiene Operacional).
- **Alternativas descartadas**: registrar el `MailException` completo (fuga de PII).

## R6. Buzón de pruebas local (Mailpit)

- **Decisión**: servicio `mailpit` (`axllent/mailpit`, versión fijada) en `compose.yaml`, sin perfil,
  para que `spring-boot-docker-compose` lo arranque con Postgres. Puertos fijos en loopback:
  `127.0.0.1:1025:1025` (SMTP) y `127.0.0.1:8025:8025` (web). `application-dev.yaml` fija
  `spring.mail.host: localhost`, `port: 1025`.
- **Rationale**: Spring Boot 4.1 no trae conexión de servicio para servidores de correo (la lista de
  Docker Compose cubre bases de datos, colas, LDAP, etc.; verificado en la documentación de 4.1.0),
  así que hacen falta puertos fijos. Mailpit nunca reenvía (SC-011) y su interfaz muestra remitente,
  destinatario, asunto y cuerpo en texto y HTML (US5).
- **Alternativas descartadas**: MailHog (sin mantenimiento); GreenMail embebido (dependencia nueva y
  sin interfaz web estable).
- ADR: se amplía `ADR-004-docker-compose-dev.md` con el servicio nuevo (imagen de desarrollo, no
  dependencia del artefacto).

## R7. Dependencia `spring-boot-starter-mail`

- **Decisión**: añadir `spring-boot-starter-mail` (Jakarta Mail vía Eclipse Angus) con ADR nuevo
  `ADR-013-outgoing-mail.md`.
- **Rationale**: III exige ADR para toda dependencia nueva. No hay cliente SMTP nativo en el JDK; el
  starter es el soporte nativo de Spring, gestionado por el BOM de Boot 4.1, licencia EPL/EDL
  compatible, estable en Java 25.
- **Alternativas descartadas**: cliente HTTP de un proveedor (SendGrid, SES): ata a un proveedor; el
  SMTP lo da la infraestructura (Assumptions).

## R8. Arranque sin servidor de correo (FR-025)

- **Decisión**: `MailProperties` propio `mangateca.mail` (`from`, obligatorio) validado en el
  constructor del record, y una comprobación al arrancar en `mail` que falla si `spring.mail.host`
  está vacío con el mensaje `mangateca.mail: spring.mail.host no está configurado`. Valores en dev
  (`application-dev.yaml`) y test (`application-test.yaml`); en otros entornos llegan por variables
  de entorno (`SPRING_MAIL_HOST`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`,
  `MANGATECA_MAIL_FROM`); nada se versiona salvo los valores locales sin secreto.
- **Alternativa descartada**: dejar que falle por «required a bean of type JavaMailSender» (no nombra
  la configuración que falta).

## R9. Enlaces al frontend

- **Decisión**: `mangateca.frontend.base-url` (dev `http://localhost:5173`), validada como URL
  absoluta. Rutas fijas, documentadas en [contracts/emails.md](contracts/emails.md):
  - restablecimiento: `{base}/reset-password#token={token}`;
  - producto: `{base}/products/{productId}`;
  - preferencia: `{base}/account/notifications`.
- **Token en el fragmento** (`#`): el navegador no lo envía al servidor del frontend, ni en `Referer`
  ni en logs de acceso o proxies (FR-018). El frontend lo lee y lo envía en el cuerpo del `POST`.
- **Alternativa descartada**: parámetro de consulta `?token=` (queda en logs y en `Referer`).

## R10. Límite por cuenta (FR-007) y concurrencia de solicitudes

- **Decisión**: dentro de la transacción, `UserRepository.findByEmailForUpdate` (ya existe) bloquea
  la fila de la cuenta; se cuentan los tokens emitidos para ella con `issued_at > now - 1h`. Con 3 o
  más, no se emite ni se envía y el vigente no se toca. Cada token emitido = un mensaje, así que la
  tabla de tokens es el registro del límite; no hay tabla extra.
- El bloqueo de fila serializa solicitudes simultáneas de la misma cuenta (edge case: como máximo un
  vigente) junto con el índice único parcial (R3).
- **Alternativa descartada**: contador en memoria (se pierde al reiniciar y no ve otros tokens).

## R11. Límite por origen (FR-021)

- **Decisión**: extender el limitador de la feature 020 (`platform/security/RateLimiter.java`) con una
  cuota nueva `Quota.PASSWORD_RECOVERY` de ventana 1 h y límite configurable
  `mangateca.rate-limit.password-recovery-requests-per-hour: 10`. La ventana pasa de constante
  (`WINDOW_MS`) a propiedad de la cuota. En `POST /api/v1/auth/password-recovery-requests` el filtro
  evalúa `AUTH` y después `PASSWORD_RECOVERY`, ambas por IP (`request.getRemoteAddr()`, que respeta
  la estrategia de cabeceras reenviadas configurada en 020). El rechazo es el 429 existente con
  `Retry-After` en Problem Details, antes de llegar al controlador (evaluado antes de buscar la cuenta).
- **Origen detrás de proxy**: se reutiliza la decisión de 020 (`server.forward-headers-strategy: none`
  por defecto; `native` + `internal-proxies` solo tras proxy de confianza). No se añade otra.
- **Quota.AUTH**: las dos rutas nuevas se añaden a `AUTH_PATHS` (anónimas de autenticación; la de
  restablecimiento ejecuta bcrypt). No es un límite propio del restablecimiento, solo la cuota común
  de 020 (Assumptions).
- **Alternativas descartadas**: tabla en BD por IP (guarda datos de red, retención extra); limitador
  aparte en `identity` (duplica la ventana deslizante).

## R12. Restablecimiento: orden de bloqueo y efectos (FR-010 a FR-016)

- **Decisión**: mismo orden usuario → token que `RefreshTokenService.rotate`:
  1. `findUserIdByTokenHash` (sin bloqueo) → error genérico si no existe;
  2. `UserRepository.findByIdForUpdate(userId)`;
  3. `findByTokenHashForUpdate` → comprobar vigente (no usado, no invalidado, no expirado) y cuenta
     habilitada; si no, error genérico sin cambios;
  4. `User.resetPassword(hash, now)` (nuevo): cambia el hash, reinicia fallos y bloqueo temporal e
     incrementa `tokenVersion` (rechazo inmediato de JWT, mecanismo de 010 en
     `AccessTokenStateValidator`);
  5. `token.consume(now)` + invalidar otros vigentes de la cuenta;
  6. `RefreshTokenRepository.revokeAllByUser(userId, now)` (ya existe);
  7. `EmailSender.send(PASSWORD_CHANGED)` tras el commit (FR-020).
- Concurrencia (FR-013): el segundo uso espera el bloqueo de la fila del usuario y luego ve el token
  consumido → error genérico.
- **Política de contraseña**: `@ValidPassword` en el DTO (400 de validación antes del servicio, sin
  consumir el token, FR-011) y `PasswordPolicy.isValid` como defensa en profundidad.
- **Error genérico**: `400` con `type` `urn:mangateca:problem:invalid-recovery-token`, mismo título y
  detalle para todos los motivos.
- **FR-017**: `PasswordChangeService.change` invalida los tokens vigentes de la cuenta en la misma
  transacción (repositorio del mismo módulo). No envía aviso (FR-020).

## R13. Correo de aviso de reposición (FR-026 a FR-031)

- **Decisión**: el generador existente (`RestockAlertGenerator.on`, listener asíncrono tras el
  commit del ajuste) cambia su inserción a `INSERT … RETURNING customer_id` y, en la misma
  transacción, llama a `RestockEmailNotifier.notify(productId, title, customerIds, occurredAt)`:
  1. descarta clientes con preferencia desactivada (tabla `restock_email_preferences`, ausencia =
     activada);
  2. pide a `identity` los correos de las cuentas **habilitadas** de rol `CUSTOMER` entre esos IDs,
     por lote (API pública nueva `identity.CustomerEmails.findEnabled(ids)`) → descarta bloqueadas
     (FR-031);
  3. aplica el límite de 24 h con una única sentencia sobre `restock_email_log` (PK
     `(customer_id, product_id)`):
     `INSERT … ON CONFLICT DO UPDATE SET last_sent_at = :now WHERE last_sent_at <= :now - 24h
     RETURNING customer_id`. Solo los devueltos reciben correo; es atómico frente a reposiciones
     concurrentes;
  4. `EmailSender.send(RESTOCK_ALERT)` por cliente, tras el commit del listener.
- **Reintento del evento**: si el listener se reintenta, `ON CONFLICT DO NOTHING` de los avisos no
  devuelve filas → no hay segundos correos. Los avisos generados mientras la preferencia estaba
  desactivada nunca se envían después (FR-028, US4-6): no hay cola.
- **El intento cuenta para las 24 h** aunque el SMTP falle después: garantiza SC-012 sin acoplar el
  límite al resultado del envío; el aviso sigue en la tienda.
- **Contenido**: título del producto (ya leído de `CatalogProducts.findSaleInfoById` en el generador),
  enlace al producto y enlace a la preferencia; sin precio ni unidades (FR-027). Título escapado con
  `HtmlUtils.htmlEscape` en el HTML.
- **Alternativas descartadas**: listener nuevo sobre un evento «aviso generado» (otra publicación
  persistida por cliente; el generador ya tiene todo); guardar el último envío en `restock_alerts`
  (necesita buscar el último por cliente y producto y no es atómico).

## R14. Preferencia de correos (FR-028)

- **Decisión**: `GET` y `PUT /api/v1/users/me/restock-email-preference` con `{"enabled": boolean}`;
  sub-recurso singular (propiedad única del usuario, IV). `PUT` idempotente (upsert); responde `200`
  con el estado resultante. `@PreAuthorize("hasRole('CUSTOMER')")` en el servicio; identidad del
  `sub` (V, anti IDOR). Sin fila = activada.
- **Alternativa descartada**: columna en `users` (tabla de `identity`; la preferencia es de
  `wishlist`).

## R15. Plantillas de correo

- **Decisión**: plantillas en código (text blocks + `formatted`) en `identity` y `wishlist`, en
  español, con versión texto plano y HTML mínima; valores interpolados escapados para HTML.
- **Alternativa descartada**: Thymeleaf/FreeMarker (dependencia nueva para 3 plantillas fijas; las
  editables por administrador están fuera de alcance).

## R16. Tests

- Unitarios sin Spring: `PasswordRecoveryToken` (estados, expiración, consumo, invalidación),
  `User.resetPassword` (tokenVersion, fallos), plantillas (sin precio/stock, token solo en el de
  recuperación), `RateLimiter` con ventana por cuota.
- IT con Testcontainers PostgreSQL y un `JavaMailSender` de prueba que registra los mensajes
  (frontera de I/O), declarado en la configuración de test compartida para que todo el contexto
  arranque con `spring.mail.host` de test.
- Un IT del adaptador real contra Mailpit en Testcontainers (`GenericContainer`, sin dependencia
  nueva), consultando su API HTTP `/api/v1/messages`: verifica entrega SMTP real y que el fallo
  (contenedor detenido) no altera la respuesta (US5-2, SC-010).
- Seguridad: anónimo permitido solo en las dos rutas nuevas; 401/403 en la preferencia; ningún
  token, contraseña ni correo en la salida capturada de logs (`OutputCaptureExtension`, SC-007).
- Tiempo (SC-003): IT que compara medianas de 100 solicitudes por tipo con margen de 50 ms.
- Docs públicas (feature 026): las operaciones nuevas necesitan ejemplos y regenerar
  `docs/api/openapi` para que pasen `PublicContractTests` y los tests de completitud.

## R18. Campos no permitidos (FR-019)

- **Decisión**: `@JsonIgnoreProperties(ignoreUnknown = false)` en `PasswordRecoveryRequest`,
  `PasswordResetRequest` y `RestockEmailPreferenceDto`. Un campo desconocido (`role`, `status`,
  `userId`…) produce un cuerpo ilegible → 400 de validación del advice común, antes del servicio y
  sin efectos. Verificar en la implementación que el advice responde 400 `ProblemDetail` a
  `HttpMessageNotReadableException`.
- **Rationale**: Jackson ignora por defecto las propiedades desconocidas (002, research R11); FR-019
  pide rechazar cualquier campo no permitido, no una lista fija.
- **Alternativas descartadas**: `fail-on-unknown-properties=true` global (cambia el contrato de toda
  la API, descartado ya en 002); `@Null` por campo como `RegisterRequest` (solo cubre los nombres
  enumerados).

## R17. Datos semilla

- Versión nueva `db/seed/V9__account_recovery.sql`:
  - tokens con hash aleatorio (sin valor en claro conocido) en estado usado, expirado e invalidado
    para `cliente@mangateca.com` y `otaku@example.com`;
  - `cliente02@example.com` (desea *Saga, Vol. 2*, agotado) con la preferencia desactivada;
    `cliente01@example.com` sin fila (activada) → al reponer X, solo `cliente01@` recibe correo;
  - sin filas en `restock_email_log`.
- `seed.assert_invariants()` añade: como máximo un token vigente por cuenta y ningún token de
  cuenta inexistente.
- `docs/seed-data.md`: sección «Recuperación de cuenta y correos» con Mailpit
  (`http://localhost:8025`), cómo provocar un correo de recuperación (`cliente@mangateca.com`), uno
  de aviso de reposición (reponer *Saga, Vol. 2*) y la cuenta con preferencia desactivada.
