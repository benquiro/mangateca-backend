# Implementation Plan: Account Recovery

**Branch**: `012-account-recovery` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/012-account-recovery/spec.md`

**Constitución de referencia**: v6.0.0 → requiere enmienda **v7.0.0** (sección V) antes de
implementar los endpoints anónimos (R2).

## Summary

Un canal de correo saliente común (módulo nuevo `mail`, SMTP con Mailpit en local) y dos usos:
recuperación de cuenta con token de un solo uso de 30 minutos que, al restablecer, cierra todas las
sesiones y rechaza los tokens de acceso ya emitidos; y correo del aviso de reposición de la lista de
deseos, con preferencia por cliente y límite de 1 por producto cada 24 horas.

Decisiones clave (detalle en [research.md](research.md)):

1. **Módulo `mail`** sin dependencias; API pública concreta `EmailSender` + `OutgoingEmail` +
   `EmailType`; transporte `JavaMailSender` (R1, R7).
2. **Envío tras el commit en el executor de Boot**, sin evento persistido: el token nunca queda en
   claro en `event_publication` (R4).
3. **Rutas** `POST /auth/password-recovery-requests` (202 neutro) y `POST /auth/password-resets`
   (204), anónimas tras la enmienda (R2).
4. **Token**: 32 bytes aleatorios, SHA-256 en BD, índice único parcial para un solo vigente (R3).
5. **Restablecimiento** con bloqueo usuario → token y `User.resetPassword` que incrementa
   `tokenVersion` (mecanismo de 010) y revoca los refresh tokens (R12).
6. **Límites**: 3/h por cuenta contando tokens emitidos (R10); 10/h por IP con una cuota nueva del
   limitador de 020 (R11).
7. **Reposición**: el generador de 024 obtiene los clientes con aviso nuevo y filtra preferencia,
   cuentas habilitadas (`identity.CustomerEmails`) y 24 h con un upsert atómico (R13, R14).
8. **Semilla** `V9__account_recovery.sql` y sección nueva en `docs/seed-data.md` (R17).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (MVC, Security 7 `oauth2-resource-server`, Data JPA,
Validation), Spring Modulith 2.1.2, MapStruct, springdoc-openapi. **Nueva**:
`spring-boot-starter-mail` (ADR-013). **Imagen de desarrollo nueva**: `axllent/mailpit` en
`compose.yaml` (ADR-004 ampliado).

**Storage**: PostgreSQL 18; migración `V17__account_recovery.sql` (tablas
`password_recovery_tokens`, `restock_email_preferences`, `restock_email_log`). Semilla
`db/seed/V9__account_recovery.sql`. V1–V15 y semilla V1–V8 intactas.

**Testing**: JUnit 5 + AssertJ; unitarios sin Spring (token, `User.resetPassword`, plantillas,
`RateLimiter`); `@SpringBootTest` + Testcontainers PostgreSQL `@ServiceConnection`; `JavaMailSender`
de prueba que registra mensajes (frontera de I/O); un IT con Mailpit en `GenericContainer`;
`OutputCaptureExtension` para PII en logs; `Scenario` de Modulith para el listener de reposición.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-003 (mediana de tiempos de respuesta entre tipos de cuenta < 50 ms: el
envío es asíncrono y la diferencia es una inserción); SC-002/SC-009 (95 % de correos < 1 min, 100
destinatarios por reposición: envío en el pool de Boot tras el commit).

**Constraints**: ningún token, contraseña, hash ni correo solicitado en respuestas o logs (FR-018,
SC-007); el correo nunca bloquea ni deshace la operación (FR-023); local sin salida de correo
(SC-011).

**Scale/Scope**: 4 operaciones HTTP nuevas, 1 módulo nuevo, 1 entidad nueva en `identity` y 1 en
`wishlist`, 3 tablas, 1 API pública nueva en `identity`, 1 cuota nueva en `platform`, 1 dependencia.

No quedan «NEEDS CLARIFICATION»: la spec tiene 7 clarificaciones y research.md (R1–R18) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Módulo vertical `mail`; cambios en `identity`, `wishlist`, `platform` | ✅ |
| I | Límites verificados con Modulith | `identity → mail`; `wishlist → catalog, inventory, identity, mail`; sin ciclos; `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | `mail.EmailSender`, `identity.CustomerEmails` en paquetes raíz; sin SQL sobre tablas ajenas | ✅ |
| I | Terceros como puerto | SMTP real implementado; el puerto es `JavaMailSender` del framework (R1) | ✅ |
| II | Invariantes en el dominio | `PasswordRecoveryToken.issue/consume/invalidate`, `User.resetPassword`, constructor compacto de `OutgoingEmail`; índice parcial y `CHECK` como respaldo | ✅ |
| III | APIs estables; dependencias justificadas | `spring-boot-starter-mail` con ADR-013 (R7); Mailpit solo en dev, ADR-004 | ✅ |
| III | DTO, VO y eventos como `record` | `OutgoingEmail`, peticiones y respuestas | ✅ |
| III | Lombok solo en entidades, sin `@Data` | Entidades nuevas sin `@Data` | ✅ |
| IV | Flyway versionado | `V17` nueva; ninguna aplicada se modifica | ✅ |
| IV | Sin N+1 | Correos y preferencias por lote; upsert de 24 h en una sentencia | ✅ |
| IV | `@Transactional` en aplicación | `PasswordRecoveryService` (escritura), `RestockEmailPreferenceService` (consulta `readOnly`) | ✅ |
| IV | Rutas plurales; sub-recursos singulares | `password-recovery-requests`, `password-resets`, `users/me/restock-email-preference` (R2, R14) | ✅ |
| IV | `ProblemDetail` unificado | `urn:mangateca:problem:invalid-recovery-token`; 429 existente | ✅ |
| IV | JSpecify | `package-info.java` `@NullMarked` en `mail` y paquetes nuevos | ✅ |
| V | Deny-by-default + `@PreAuthorize` | Preferencia con `hasRole('CUSTOMER')`; identidad del `sub` | ✅ |
| V | **Acceso anónimo limitado a la lista cerrada** | Dos endpoints anónimos nuevos: **requiere enmienda v7.0.0** en PR dedicado antes de implementarlos (Complexity Tracking) | ⚠️ Bloqueante |
| V | Refresh tokens hasheados y revocables; bcrypt | Token de recuperación con el mismo esquema SHA-256; contraseña con `PasswordEncoder` | ✅ |
| VI | Tests obligatorios | (1) Modulith + arranque; (2) unitarios de token y `resetPassword`; (3) anónimo solo en 2 rutas, 401/403 en preferencia; (4) flujo feliz solicitar → restablecer → login | ✅ |
| VI | Testcontainers; mocks solo en I/O | PostgreSQL y Mailpit reales; `JavaMailSender` de prueba y `Clock` fijo | ✅ |
| VI | Cero advertencias | Sin cambios en el compilador | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz propia nueva salvo repositorios Spring Data | ✅ |
| VII | Sin requisitos no pedidos | Sin reintentos, cola, plantillas editables, SMS, MFA ni baja anónima | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | Secretos por entorno | `SPRING_MAIL_*`, `MANGATECA_MAIL_FROM`; solo valores locales sin secreto en `application-dev.yaml` | ✅ |
| Hig. | DTO con `@Valid`; campos no permitidos | `@JsonIgnoreProperties(ignoreUnknown = false)` solo en los 3 DTO nuevos (R18); `@NotBlank @Size(max=254)`, `@ValidPassword`, `@NotNull` | ✅ |
| Hig. | Sin PII en logs; métricas finitas | Fallo con tipo y clase; `type` del enum (R5) | ✅ |
| DoD | OpenAPI | [contracts/account-recovery.yaml](contracts/account-recovery.yaml); ejemplos y `docs/api` regenerados (026) | ✅ |

**Resultado pre-Phase 0**: PASS condicionado. La única desviación (V, acceso anónimo) la prevé la
spec (Assumptions, «Dependencia») y se resuelve con la enmienda, no reinterpretando la regla.

**Resultado post-Phase 1**: igual. El diseño no añade otras desviaciones; ningún contrato existente
cambia salvo: FR-013 de la 024 queda reemplazada (correo permitido) y `Quota.AUTH` cubre 6 rutas.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Módulo `mail` | Canal único para `identity` y `wishlist` con límite verificable (FR-022) | Paquete en `platform` (ningún módulo depende de `platform`) o copia en cada módulo | 1 módulo más |
| Envío tras commit en executor | FR-023 sin persistir el token en claro (R4) | `@ApplicationModuleListener` (token en `event_publication`) o envío síncrono | Un correo se pierde si el proceso cae tras el commit (aceptado por la spec) |
| Cuota `PASSWORD_RECOVERY` en el limitador existente | FR-021 por IP y hora | Limitador propio en `identity` (duplica la ventana) | Ventana por cuota en `RateLimiter` |
| `identity.CustomerEmails` | FR-031 y destinatario por lote sin exponer `UserRepository` | Correo en el evento `StockReplenished` (no lo conoce `inventory`) | 1 clase pública |
| Tabla `restock_email_log` + upsert | FR-029 atómico ante reposiciones concurrentes | Buscar el último aviso enviado en `restock_alerts` (no atómico) | 1 tabla, 1 consulta nativa |
| Plantillas en código | 3 correos fijos en español | Motor de plantillas (dependencia nueva) | Texto en Java con escape manual |

## Project Structure

### Documentation (this feature)

```text
specs/012-account-recovery/
├── plan.md                       # Este archivo
├── research.md                   # Phase 0 (R1–R18)
├── data-model.md                 # Phase 1
├── quickstart.md                 # Phase 1
├── contracts/
│   ├── account-recovery.yaml     # 4 operaciones nuevas
│   └── emails.md                 # correos, enlaces al frontend, registro y métricas
├── checklists/requirements.md
└── tasks.md                      # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
.specify/memory/constitution.md                      # enmienda v7.0.0 (PR dedicado, primero)
docs/adr/ADR-013-outgoing-mail.md                    # nuevo
docs/adr/ADR-004-docker-compose-dev.md               # modificado: Mailpit
docs/seed-data.md                                    # modificado: «Recuperación de cuenta y correos»
docs/api/                                            # regenerado (026)
compose.yaml                                         # + servicio mailpit
pom.xml                                              # + spring-boot-starter-mail
src/main/resources/application.yaml                  # + mangateca.mail, frontend, cuota por hora
src/main/resources/application-dev.yaml              # + spring.mail localhost:1025, from, frontend
src/main/resources/db/migration/V17__account_recovery.sql
src/main/resources/db/seed/V9__account_recovery.sql

src/main/java/com/mangateca/api/
├── mail/                                    # módulo nuevo
│   ├── package-info.java                    # @ApplicationModule(displayName = "Mail")
│   ├── EmailSender.java                     # público: send(OutgoingEmail) tras commit
│   ├── OutgoingEmail.java, EmailType.java   # públicos
│   └── config/MailProperties.java, MailConfiguration.java   # from, comprobación de host
├── identity/
│   ├── CustomerEmails.java                  # público nuevo
│   ├── domain/PasswordRecoveryToken.java, PasswordRecoveryTokenRepository.java   # nuevos
│   ├── domain/User.java                     # + resetPassword
│   ├── application/PasswordRecoveryService.java       # request, reset
│   ├── application/RecoveryEmails.java      # plantillas recuperación y contraseña cambiada
│   ├── application/InvalidRecoveryTokenException.java
│   ├── application/PasswordChangeService.java          # + invalida tokens (FR-017)
│   └── web/PasswordRecoveryController.java, PasswordRecoveryRequest.java, PasswordResetRequest.java
├── wishlist/
│   ├── package-info.java                    # + identity, mail
│   ├── domain/RestockEmailPreference.java, RestockEmailPreferenceRepository.java,
│   │   RestockEmailLogRepository.java       # nuevos
│   ├── domain/RestockAlertRepository.java   # insertForWishers → List<UUID>
│   ├── application/RestockAlertGenerator.java          # llama al notificador
│   ├── application/RestockEmailNotifier.java           # preferencia, cuentas, 24 h, envío
│   ├── application/RestockEmailPreferenceService.java
│   └── web/RestockEmailPreferenceController.java, RestockEmailPreferenceDto.java
└── platform/security/
    ├── Quota.java                           # + PASSWORD_RECOVERY; AUTH_PATHS + 2 rutas
    ├── RateLimiter.java, RateLimitProperties.java       # ventana por cuota; por hora
    ├── RateLimitFilter.java                 # doble cuota en la solicitud
    └── SecurityConfiguration.java           # permitAll de las 2 rutas

src/test/java/com/mangateca/api/
├── mail/EmailSenderIT.java, MailpitDeliveryIT.java, MailStartupTests.java
├── identity/domain/PasswordRecoveryTokenTests.java, UserResetPasswordTests.java
├── identity/PasswordRecoveryIT.java         # US1, US2, límites, normalización, neutralidad
├── identity/PasswordResetSessionsIT.java    # US3: refresh, JWT previos, perfil invalida token
├── identity/PasswordRecoveryConcurrencyIT.java   # reset doble, solicitudes simultáneas
├── identity/PasswordRecoverySecurityIT.java # anónimo, campos extra, PII en logs, SC-003
├── wishlist/RestockEmailIT.java             # US4: preferencia, 24 h, bloqueados, fallo de envío
├── wishlist/RestockEmailPreferenceIT.java   # GET/PUT, 401/403, idempotencia
├── platform/security/RateLimiterTests.java  # ventana por cuota
├── persistence/AccountRecoveryMigrationIT.java
└── platform/seed/SeedDataIT.java            # + escenarios V9
```

**Structure Decision**: monolito modular existente; un módulo vertical nuevo (`mail`) y cambios
localizados en `identity`, `wishlist` y `platform/security`.

## Escenarios semilla (feature 011)

- Añade `V9__account_recovery.sql`: tokens usado, expirado e invalidado (hash aleatorio, sin valor
  en claro) para `cliente@mangateca.com` y `otaku@example.com`; preferencia desactivada para
  `cliente02@example.com`.
- Modifica `seed.assert_invariants()`: como máximo un token vigente por cuenta.
- `docs/seed-data.md`: Mailpit, cómo provocar un correo de recuperación y uno de reposición (reponer
  *Saga, Vol. 2*: correo solo para `cliente01@`), y la cuenta con preferencia desactivada.
- La verificación que carga la semilla completa (`SeedDataIT`) MUST pasar antes del commit.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| Dos endpoints anónimos fuera de la lista cerrada de V | Quien olvidó la contraseña no tiene token de acceso; la recuperación es imposible sin ellos | Exigir sesión (contradice el propósito) o reutilizar `login` (mezcla contratos). Se resuelve con enmienda MAJOR v7.0.0 en PR dedicado antes de implementar, no como excepción local |
