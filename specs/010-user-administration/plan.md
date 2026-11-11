# Implementation Plan: User Administration

**Branch**: `010-user-administration` | **Date**: 2026-11-11 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/010-user-administration/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

Amplía el módulo `identity` de las features 002 y 009, sin módulos nuevos: el administrador lista y
consulta cuentas (filtros por rol y estado, búsqueda en correo o nombre), las bloquea o desbloquea y
cambia su rol. Bloquear y cambiar de rol revocan las sesiones de renovación e invalidan de inmediato
los tokens de acceso vigentes; siempre queda al menos un administrador habilitado, incluso ante
operaciones simultáneas.

Decisiones clave (detalle en [research.md](research.md)):

1. **Módulo**: todo en `identity` (R1).
2. **Rutas**: `GET /api/v1/admin/users[/{id}]` y sub-recursos singulares `PUT .../{id}/status` y
   `PUT .../{id}/role`; sin verbos (R2).
3. **Invalidación inmediata (FR-016)**: columna `token_version` + claim `token_version` en el JWT +
   `OAuth2TokenValidator<Jwt>` nativo encadenado al `JwtDecoder`; claim ausente = 0 (R3).
4. **Último administrador (FR-015)**: candado pesimista sobre el conjunto de administradores
   habilitados en orden de `id`, luego sobre la cuenta objetivo; 409 `last-admin` (R4).
5. **Desbloqueo**: reinicia fallos y bloqueo temporal; evento solo si cambia el estado
   administrativo (R5).
6. **Listado**: `Specification` como en 007/008; `size > 100` se recorta (escenario US1-5) con un
   record de paginación propio (R7, R8).
7. **Eventos**: `UserStatusChanged` y `UserRoleChanged` públicos con valor anterior y nuevo (R12).
8. **Errores**: `user-not-found` (404), `self-administration` y `last-admin` (409); advice sin
   cambios (R11).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7 con
`oauth2-resource-server`, MVC, Bean Validation), Spring Modulith 2.1.2, MapStruct, springdoc-openapi,
Lombok (solo entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V10__user_administration.sql` (1 columna y 1 `CHECK` en
`users`; V1–V9 intactas).

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring; `@SpringBootTest` + Testcontainers
`@ServiceConnection` para escenarios, seguridad y concurrencia; `MutableClock` existente para el
bloqueo temporal; `TestTokens` existente para tokens de rol arbitrario.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: listado = 1 consulta + 1 `count`; cada mutación ≤ 5 sentencias (candado del
conjunto de administradores, candado del objetivo, `UPDATE` del usuario, `UPDATE` de revocación y
lectura del detalle en memoria). Validación de token: +1 consulta por clave primaria con proyección por
petición autenticada (R3). SC-001 es de experiencia de usuario: cualquier respuesta < 1 s basta.

**Constraints**: contratos de 002–009 sin cambios; tokens emitidos sin claim siguen válidos mientras
la cuenta no se bloquee ni cambie de rol; sin PII ni secretos en logs; identidad solo del token.

**Scale/Scope**: 4 operaciones nuevas en 1 controlador; 1 columna nueva; 0 tablas, módulos ni
dependencias nuevos.

No quedan «NEEDS CLARIFICATION»: la spec tiene 1 clarificación y research.md (R1–R14) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Todo dentro de `identity/{domain,application,web,config}` | ✅ |
| I | Límites verificados con Modulith | `identity` sin dependencias nuevas hacia otros módulos; `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | Ningún otro módulo cambia; `AccountStatus`, `UserStatusChanged`, `UserRoleChanged` en el paquete raíz | ✅ |
| I | Terceros como puerto | No hay integraciones de terceros | N/A |
| II | Invariantes en el dominio | `User.block/unblock/changeRole` (idempotentes, versión monótona); eventos con constructor compacto (`previous != current`); `CHECK token_version >= 0` | ✅ |
| II | Dinero | Sin importes | N/A |
| III | APIs estables; sin dependencias nuevas | `OAuth2TokenValidator`, `DelegatingOAuth2TokenValidator`, `@Lock`, `JpaSpecificationExecutor`: estables y nativas | ✅ |
| III | DTO, comandos, eventos y VO como `record` | `AdminUserResponse`, `AdminUserDetailResponse`, `AdminUserSearchParams`, `AdminUserPageParams`, `AdminUserStatusRequest`, `AdminUserRoleRequest`, `ManagedUser`, `TokenState`, `UserStatusChanged`, `UserRoleChanged` | ✅ |
| III | Lombok solo en entidades | Sin Lombok nuevo | ✅ |
| IV | Flyway versionado | `V10__user_administration.sql` nueva; V2 y V9 intactas | ✅ |
| IV | Sin N+1 | `User` sin asociaciones; listado = 1 consulta + 1 `count` | ✅ |
| IV | `@Transactional` en aplicación | `list`/`get` con `readOnly = true`; `changeStatus`/`changeRole` transaccionales en `UserAdministrationService` | ✅ |
| IV | DTO + MapStruct | `AdminUserMapper` en `identity.web` | ✅ |
| IV | Rutas: `/admin/` + plural; sub-recurso singular por propiedad | `users` en plural bajo `/api/v1/admin/`; `status` y `role` son propiedades únicas manipuladas con `PUT`; ninguna acción como sub-recurso (R2) | ✅ |
| IV | Un único advice; `ProblemDetail` | Excepciones `ErrorResponseException` con tipo constante; advice sin cambios (R11) | ✅ |
| IV | Listados paginados con máximo | `AdminUserPageParams`: máximo 100, recortado (R8) | ✅ |
| IV | JSpecify | Filtros `@Nullable`; `findTokenStateById` y búsquedas individuales `Optional` | ✅ |
| V | JWT nativo; sin filtros manuales | Validador encadenado al `NimbusJwtDecoder` existente; claim añadido en `AccessTokenIssuer` (R3) | ✅ |
| V | Refresh tokens revocables | `revokeAllByUser` al bloquear y al cambiar de rol (FR-008, FR-012) | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/admin/**` ya exige `ADMIN` en la cadena + `@PreAuthorize("hasRole('ADMIN')")` en el servicio (R13) | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva | ✅ |
| V | Identidad del token | Actor = `sub` vía `CurrentUser.id`; nunca de la petición (FR-018) | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests`; (2) unitarios de `User`; (3) 401/403, token previo rechazado, login y refresh bloqueados; (4) flujo feliz de las 4 operaciones; concurrencia de FR-015 (R14) | ✅ |
| VI | Testcontainers; mocks solo en I/O | IT con PostgreSQL real; servicio mockeado solo en `@WebMvcTest` opcional | ✅ |
| VI | Cero advertencias | Sin cambios en la configuración del compilador | ✅ |
| VII | Sin interfaces especulativas | Solo `OAuth2TokenValidator<Jwt>` (exigida por el framework) | ✅ |
| VII | Sin requisitos no pedidos | Sin auditoría consultable, notificaciones, motivo de bloqueo, CRUD de cuentas, búsqueda sin acentos ni caché de estado de tokens | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO de entrada con `@Valid` | Filtros, paginación y los 2 cuerpos; `@Pattern`, `@Size`, `@Null` | ✅ |
| Hig. | Sin PII en logs | Solo identificadores; nunca correo, nombre ni tokens (R13) | ✅ |
| DoD | OpenAPI | [contracts/admin-users.yaml](contracts/admin-users.yaml) a contrastar con `/v3/api-docs` | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade 1 columna, 1 enum,
2 eventos, 1 validador de tokens, 1 servicio, 1 controlador y sus DTO; ninguna dependencia, tabla,
módulo ni advice nuevo.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| `token_version` + `AccessTokenStateValidator` | FR-016: rechazar al instante tokens previos al bloqueo o cambio de rol (R3) | Esperar la expiración (contradice la clarificación) o umbral por `iat` (precisión de segundos) | +1 consulta PK por petición autenticada; 1 columna; firma de `AccessTokenIssuer.issue` con versión |
| Candado del conjunto de administradores | FR-015 bajo concurrencia: dos administradores que se bloquean a la vez (R4) | Contar sin candado (ambos ven 2 y quedan 0) | Las mutaciones administrativas se serializan entre sí (son poco frecuentes) |
| Salvaguardas en `UserAdministrationService` y no en el dominio | Involucran varias cuentas; `User` solo conoce su propio estado | Clase de dominio `AdminRoster` (indirección sin segunda regla de conjunto) | Reglas FR-014/FR-015 en la capa de aplicación, cubiertas por IT |
| `AdminUserPageParams` separado de `PageParams` | US1-5 exige recortar `size`; `PageParams` de la 009 rechaza con 400 (R8) | Cambiar `PageParams` (rompe el contrato de la 009) | 1 record casi duplicado |
| Dos eventos (`UserStatusChanged`, `UserRoleChanged`) | FR-020: valor anterior y nuevo tipados por hecho (R12) | Un evento genérico (sin tipado) o tres eventos (anterior/nuevo implícitos) | 2 records + 1 enum públicos |
| `ManagedUser` (vista de aplicación) | Calcular `temporarilyLocked` con el `Clock` sin exponer `User` a `web` | Calcularlo en el mapper (MapStruct sin acceso al reloj) | 1 record |
| `ObjectProvider<AccessTokenStateValidator>` en `jwtDecoder` | 14 `@WebMvcTest` importan `JwtKeyConfiguration` sin repositorios; con dependencia obligatoria no arrancarían (R3 «Cableado») | Dependencia obligatoria (rompe los slices) o un `JwtDecoder` de pruebas (duplica la configuración) | El validador es opcional en tiempo de cableado; `AccessTokenRevocationIT` prueba que en el contexto completo sí se encadena |
| `ManagedUserNotFoundException` nueva | El 404 administrativo no es el 401 de `me` (`UserNotFoundException`) | Reutilizar la existente (semántica y estado HTTP distintos) | 1 clase |

## Project Structure

### Documentation (this feature)

```text
specs/010-user-administration/
├── plan.md              # Este archivo
├── research.md          # Phase 0 (R1–R14)
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── admin-users.yaml # Phase 1: 4 operaciones nuevas
├── checklists/
│   └── requirements.md  # /speckit-specify
└── tasks.md             # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V10__user_administration.sql      # nuevo

src/main/java/com/mangateca/api/identity/
├── AccountStatus.java                              # nuevo (enum público)
├── UserStatusChanged.java, UserRoleChanged.java    # nuevos (eventos públicos)
├── domain/
│   ├── User.java                                   # modificado: tokenVersion, block, unblock, changeRole, status
│   ├── UserRepository.java                         # modificado: JpaSpecificationExecutor, findEnabledAdminsForUpdate, findTokenStateById
│   ├── TokenState.java                             # nuevo (proyección record)
│   └── UserSpecifications.java                     # nuevo (role, enabled, q)
├── application/
│   ├── UserAdministrationService.java              # nuevo: list, get, changeStatus, changeRole
│   ├── ManagedUser.java                            # nuevo (vista record)
│   ├── AccessTokenStateValidator.java              # nuevo (OAuth2TokenValidator<Jwt>)
│   ├── AccessTokenIssuer.java                      # modificado: claim token_version
│   ├── AuthenticationService.java, RefreshTokenService.java  # modificados: pasan la versión al emisor
│   ├── ManagedUserNotFoundException.java           # nuevo (404)
│   └── SelfAdministrationException.java, LastAdminException.java  # nuevos (409)
├── config/
│   └── JwtKeyConfiguration.java                    # modificado: DelegatingOAuth2TokenValidator
└── web/
    ├── AdminUserController.java                    # nuevo: /api/v1/admin/users
    ├── AdminUserSearchParams.java, AdminUserPageParams.java  # nuevos
    ├── AdminUserStatusRequest.java, AdminUserRoleRequest.java  # nuevos
    ├── AdminUserResponse.java, AdminUserDetailResponse.java    # nuevos
    └── AdminUserMapper.java                        # nuevo (MapStruct)

src/test/java/com/mangateca/api/
├── persistence/FlywayMigrationIT.java              # modificado: columna de V10
└── identity/
    ├── domain/UserAdministrationTests.java         # nuevo (block, unblock, changeRole)
    ├── application/AccessTokenIssuerTests.java, AuthenticationServiceTests.java,
    │   RefreshTokenServiceTests.java               # modificados: claim/firma con versión
    └── UserAdministrationIT, UserAdministrationSecurityIT,
        UserAdministrationConcurrencyIT             # nuevos
```

**Structure Decision**: sin estructura nueva; se amplía el módulo vertical `identity` en sus paquetes
existentes. `SecurityConfiguration` no cambia: `/api/v1/admin/**` ya exige `ADMIN`.

### Archivos existentes de 001–009 que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `identity/domain/User.java` | 002/009 | `tokenVersion`, `block`, `unblock`, `changeRole`, `status`; `disable` se conserva | No (dominio) |
| `identity/domain/UserRepository.java` | 002/009 | `JpaSpecificationExecutor`, 2 consultas | No |
| `identity/application/AccessTokenIssuer.java` | 002 | Claim `token_version` | Aditivo (nuevo claim; los consumidores lo ignoran) |
| `identity/application/AuthenticationService.java`, `RefreshTokenService.java` | 002 | Pasan `user.getTokenVersion()` al emitir | No |
| `identity/config/JwtKeyConfiguration.java` | 002 | Validador encadenado vía `ObjectProvider` (opcional en slices `@WebMvcTest`) | Sí, deliberado (FR-016): tokens de cuentas bloqueadas o con rol cambiado → 401 |
| Tests de 002 (`AccessTokenIssuerTests`, `AuthenticationServiceTests`, `RefreshTokenServiceTests`) | 002 | Nueva firma de `issue` | No (test) |
| `persistence/FlywayMigrationIT.java` | 001 | Columna de V10 | No (test) |

## Complexity Tracking

Sin violaciones de la Constitución; no aplica.
