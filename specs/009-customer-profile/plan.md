# Implementation Plan: Customer Profile

**Branch**: `009-customer-profile` | **Date**: 2026-11-11 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/009-customer-profile/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

Amplía el módulo `identity` de la feature 002, sin módulos nuevos: el usuario autenticado (CUSTOMER o
ADMIN) consulta y edita parcialmente sus datos personales (nombre y teléfono), administra una libreta
de hasta 10 direcciones chilenas con exactamente una predeterminada y cambia su contraseña, lo que
revoca todas sus sesiones de renovación y publica `PasswordChanged`.

Decisiones clave (detalle en [research.md](research.md)):

1. **Módulo**: todo en `identity`, dueño de `User` y `RefreshToken` y de la fila que sirve de candado
   (R1).
2. **Rutas**: `/api/v1/users/me` (`GET`, `PATCH`), `/users/me/addresses[/{id}]`, y los sub-recursos
   singulares `/users/me/default-address` y `/users/me/password` con `PUT`; sin verbos (R2).
3. **PATCH**: ausente o `null` conserva, `phone: ""` elimina; `email`/`role`/`enabled` con `@Null`
   (R3).
4. **Concurrencia**: `findByIdForUpdate` sobre `users` en toda mutación; serializa límite,
   predeterminada y evita perder `failed_login_attempts` (R5).
5. **Predeterminada única**: regla en `AddressBook` (dominio) + `EXCLUDE ... DEFERRABLE INITIALLY
   DEFERRED` como respaldo (R6).
6. **Contraseña**: bloqueada → 429 sin evaluar; actual incorrecta → contador de la 002 + 400; igual a
   la actual → 400; éxito → `revokeAllByUser` + evento (R8).
7. **Errores**: tipos constantes nuevos (`invalid-current-password`, `same-password`,
   `account-locked`, `address-not-found`, `address-limit-reached`); `GlobalExceptionHandler` sin
   cambios (R11).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7 con
`oauth2-resource-server`, MVC, Bean Validation), Spring Modulith 2.1.2, MapStruct, springdoc-openapi,
Lombok (solo entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V9__customer_profile.sql` (1 columna en `users`, 1 tabla
`shipping_addresses` con 1 restricción de exclusión diferida y 1 índice; V1–V8 intactas).

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring; `@WebMvcTest` de los controladores
con servicios mockeados; `@SpringBootTest` + Testcontainers `@ServiceConnection` para escenarios,
seguridad, concurrencia y migración; `MutableClock` existente para el bloqueo y su vencimiento.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: cada operación ≤ 4 consultas fijas (carga de `users`, con candado en las
mutaciones y sin candado en las lecturas para rechazar al usuario deshabilitado; carga de ≤ 10
direcciones; escritura; y `count` en el listado); cambio de contraseña dominado por 1 `matches` + 1
`encode` de bcrypt. SC-001/SC-002 son de experiencia de usuario: cualquier respuesta < 1 s basta.

**Constraints**: contratos de 002–008 sin cambios (`GET /api/v1/auth/me` incluido); misma política de
contraseñas y de bloqueo que la 002; sin PII ni secretos en logs; identidad solo del token.

**Scale/Scope**: ≤ 10 direcciones por usuario; 9 operaciones nuevas en 2 controladores; 1 tabla
nueva; 0 módulos nuevos.

No quedan «NEEDS CLARIFICATION»: la spec tiene 2 clarificaciones y research.md (R1–R13) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | Todo dentro de `identity/{domain,application,web}` | ✅ |
| I | Límites verificados con Modulith | `identity` sigue sin `allowedDependencies` hacia otros módulos; `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | Ningún otro módulo cambia; `PasswordChanged` en el paquete raíz (público) | ✅ |
| I | Terceros como puerto | No hay integraciones de terceros | N/A |
| II | Invariantes en el dominio | `PhoneNumber`, `AddressDetails` (constructores compactos), `User.updateProfile/changePassword`, `AddressBook` (límite, predeterminada única, herencia); respaldo con `CHECK` y `EXCLUDE` en V9 | ✅ |
| II | Dinero | Sin importes | N/A |
| III | APIs estables; sin dependencias nuevas | `@Lock`, `@Modifying`, Bean Validation, restricción `EXCLUDE` de PostgreSQL: estables y nativas | ✅ |
| III | DTO, comandos, eventos y VO como `record` | `ProfileResponse`, `UpdateProfileRequest`, `ChangePasswordRequest`, `AddressRequest`, `AddressResponse`, `DefaultAddressRequest`, `PhoneNumber`, `AddressDetails`, `PasswordChanged`, `PhoneChange.*` | ✅ |
| III | Lombok solo en entidades | `@Getter` en `ShippingAddress`; `User` no cambia de estilo | ✅ |
| IV | Flyway versionado | `V9__customer_profile.sql` nueva; V2 intacta | ✅ |
| IV | Sin N+1 | `ShippingAddress` sin asociaciones; listado = 1 consulta + 1 `count` | ✅ |
| IV | `@Transactional` en aplicación | Consultas `readOnly = true`; `PasswordChangeService.change` con `noRollbackFor = InvalidCurrentPasswordException.class` (R8) | ✅ |
| IV | DTO + MapStruct | `ProfileMapper`, `AddressMapper` en `identity.web` | ✅ |
| IV | Rutas: plural, sin verbos; sub-recurso singular por propiedad | `users`, `addresses` en plural; `default-address` y `password` son propiedades únicas del usuario manipuladas con `PUT`; ninguna acción como sub-recurso (R2) | ✅ |
| IV | Un único advice; `ProblemDetail` | Excepciones `ErrorResponseException` con tipo constante; advice sin cambios (R11) | ✅ |
| IV | Listados paginados con máximo | `PageParams` de `identity.web` (20 por defecto, máximo 100) (R12) | ✅ |
| IV | JSpecify | `phone`, `complement`, `postalCode`, campos del PATCH `@Nullable`; `getPhone()` y búsquedas individuales `Optional` | ✅ |
| V | JWT nativo | Sin cambios en la emisión/validación de tokens | ✅ |
| V | Refresh tokens revocables | `revokeAllByUser` al cambiar la contraseña (FR-018) | ✅ |
| V | `PasswordEncoder` delegante | El mismo bean de la 002 para `matches` y `encode` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/users/**` con `hasAnyRole("CUSTOMER","ADMIN")` en la cadena + `@PreAuthorize` en los 3 servicios (R9) | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva | ✅ |
| V | Anti IDOR/BOLA; identidad del token | `me` resuelto desde `sub`; direcciones buscadas por `(id, userId)`; ajena = inexistente (FR-013) | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests`; (2) unitarios de `PhoneNumber`, `AddressDetails`, `AddressBook`, `User`; (3) 401, usuario deshabilitado e IDOR; (4) flujo feliz del cambio de contraseña (auth) y de perfil y libreta (R13) | ✅ |
| VI | Testcontainers; mocks solo en I/O | IT con PostgreSQL real; servicios mockeados solo en `@WebMvcTest` | ✅ |
| VI | Cero advertencias | Sin cambios en la configuración del compilador | ✅ |
| VII | Sin interfaces especulativas | Ninguna interfaz nueva salvo el repositorio Spring Data y `PhoneChange` (`sealed`, variantes cerradas) | ✅ |
| VII | `sealed` antes que patrones | `PhoneChange` (`Keep`/`Remove`/`Set`) con `switch` | ✅ |
| VII | Sin requisitos no pedidos | Sin cambio de correo, recuperación de contraseña, catálogo de comunas, uso en checkout ni gestión admin de perfiles | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO de entrada con `@Valid` | Los 4 DTO de entrada; `@ValidPhone`, `@ValidPassword`, `@Pattern` de región y código postal | ✅ |
| Hig. | Sin PII en logs | `toString()` de los DTO de entrada vacío (como `RegisterRequest`); nunca se registran contraseñas, teléfonos ni direcciones | ✅ |
| DoD | OpenAPI | [contracts/profile.yaml](contracts/profile.yaml) a contrastar con `/v3/api-docs` | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade 1 entidad, 2 VO, 1
enum, 1 clase de dominio de conjunto, 1 `sealed interface`, 1 evento, 3 servicios y 2 controladores;
ninguna dependencia, módulo ni advice nuevo.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Direcciones en `identity` y no en un módulo propio | Rechazar al usuario deshabilitado y serializar por usuario con la fila `users` (R1, R5) | Módulo `customer` (fachada nueva de `identity` + candado propio) | `identity` crece en 2 controladores y 2 servicios |
| `AddressBook` (dominio no JPA) | Límite de 10, predeterminada única y herencia al borrar son invariantes del conjunto (II, FR-008–FR-011) | Reglas en `AddressService` (invariantes fuera del dominio) | 1 clase; carga de ≤ 10 filas por mutación |
| Excepciones de dominio de `AddressBook` traducidas en `AddressService` | El dominio no depende de `identity.application` (I, II); mismo patrón que `OrderTransitionException` en la 007 | Lanzar desde el dominio las `ErrorResponseException` de aplicación | 2 clases más |
| `EXCLUDE ... DEFERRABLE` | Respaldo de la predeterminada única independiente del orden de flush de Hibernate (R6) | Índice único parcial (no diferible: falla según el orden de los `UPDATE`) | Violación detectada al confirmar, no en la sentencia |
| `findByIdForUpdate` en toda mutación | Límite y predeterminada bajo concurrencia; evitar perder el contador de bloqueo (R5) | `@Version` (409 que la spec no pide) o sin candado (pérdida de actualización) | Las operaciones del mismo usuario se serializan |
| `PhoneNumber` VO + `@ValidPhone` | Normalización y formato idénticos en perfil y direcciones (FR-003, FR-007) | `@Pattern` (no normaliza separadores) | 1 record + 1 anotación + 1 validador |
| `PhoneChange` `sealed` | PATCH distingue conservar, eliminar y cambiar el teléfono (Clarifications) | `@Nullable String` + bandera booleana | 1 `sealed` + 3 records |
| `PasswordChangeService` separado de `ProfileService` | Cambia por una razón distinta (credenciales, sesiones, bloqueo, evento) y con `noRollbackFor` propio | Un único servicio con transacciones heterogéneas | 1 clase más |
| `CurrentUser` en `identity.web` | `sub` → `UUID` con el mismo 401 en 3 controladores | Duplicar el helper privado de `AuthController` | 1 clase package-private; `AuthController` lo reutiliza sin cambio de contrato |
| `PageParams`/`PageResponse` copiados en `identity.web` | Paginar el listado (IV) sin depender de tipos internos de otro módulo | Moverlos a `platform` (refactor de 3 módulos) | 2 records duplicados (convención existente) |

## Project Structure

### Documentation (this feature)

```text
specs/009-customer-profile/
├── plan.md              # Este archivo
├── research.md          # Phase 0 (R1–R13)
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── profile.yaml     # Phase 1: 9 operaciones nuevas
├── checklists/
│   └── requirements.md  # /speckit-specify
└── tasks.md             # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V9__customer_profile.sql          # nuevo

src/main/java/com/mangateca/api/
├── platform/security/SecurityConfiguration.java   # modificado: /api/v1/users/** CUSTOMER|ADMIN
└── identity/
    ├── PasswordChanged.java                        # nuevo (evento público)
    ├── domain/
    │   ├── User.java                               # modificado: phone, updateProfile, changePassword
    │   ├── UserRepository.java                     # modificado: findByIdForUpdate
    │   ├── RefreshTokenRepository.java             # modificado: revokeAllByUser
    │   ├── PhoneNumber.java, PhoneChange.java      # nuevos (VO record; sealed Keep/Remove/Set)
    │   ├── ChileanRegion.java                      # nuevo (enum + CODES)
    │   ├── AddressDetails.java                     # nuevo (VO record)
    │   ├── ShippingAddress.java                    # nuevo (entidad)
    │   ├── ShippingAddressRepository.java          # nuevo
    │   ├── AddressBook.java                        # nuevo (reglas del conjunto)
    │   └── AddressBookFullException.java, AddressNotInBookException.java  # nuevas (dominio)
    ├── application/
    │   ├── ProfileService.java                     # nuevo: get, update
    │   ├── AddressService.java                     # nuevo: list, get, create, update, delete, makeDefault
    │   ├── PasswordChangeService.java              # nuevo
    │   ├── UserNotFoundException.java              # nuevo (401: ausente o deshabilitado)
    │   ├── AddressNotFoundException.java, AddressLimitReachedException.java          # nuevas
    │   └── InvalidCurrentPasswordException.java, SamePasswordException.java,
    │       AccountLockedException.java              # nuevas
    └── web/
        ├── ProfileController.java                  # nuevo: GET/PATCH /users/me, PUT /users/me/password
        ├── AddressController.java                  # nuevo: /users/me/addresses, /users/me/default-address
        ├── CurrentUser.java                        # nuevo (sub → UUID; extraído de AuthController)
        ├── AuthController.java                     # modificado: usa CurrentUser (sin cambio de contrato)
        ├── UpdateProfileRequest.java, ChangePasswordRequest.java,
        │   AddressRequest.java, DefaultAddressRequest.java                            # nuevos
        ├── ProfileResponse.java, AddressResponse.java                                 # nuevos
        ├── ValidPhone.java, ValidPhoneValidator.java                                  # nuevos
        ├── PageParams.java, PageResponse.java      # nuevos (copia de order.web)
        └── ProfileMapper.java, AddressMapper.java  # nuevos (MapStruct)

src/test/java/com/mangateca/api/
├── persistence/FlywayMigrationIT.java              # modificado: tabla de V9
├── persistence/ProfileMigrationIT.java             # nuevo: columnas, CHECK y restricción diferida
└── identity/
    ├── domain/   (PhoneNumberTests, AddressDetailsTests, AddressBookTests, UserProfileTests,
    │              ChileanRegionTests)
    ├── web/      (ProfileControllerTests, AddressControllerTests)
    ├── support/  (IdentityTestClient: registro, login, refresh y deshabilitar por HTTP/repositorio)
    └── *IT       (ProfileIT, ProfileConcurrencyIT, AddressBookIT, AddressConcurrencyIT,
                   PasswordChangeIT, PasswordChangedIT, ProfileSecurityIT; AuthFlowIT de la 002
                   no cambia)
```

**Structure Decision**: sin estructura nueva; se amplía el módulo vertical `identity` en sus paquetes
existentes.

### Archivos existentes de 001–008 que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `identity/domain/User.java` | 002 | `phone`, `updateProfile`, `changePassword` | No (dominio) |
| `identity/domain/UserRepository.java`, `RefreshTokenRepository.java` | 002 | `findByIdForUpdate`, `revokeAllByUser`, `findUserIdByTokenHash` | No |
| `identity/application/RefreshTokenService.java` | 002 | `rotate` bloquea la fila del usuario antes que la del token (orden usuario → token, el mismo que el cambio de contraseña), para que ninguna rotación concurrente escape a `revokeAllByUser` (FR-018; enmienda por convergencia, T035) | No |
| `identity/application/RefreshTokenServiceTests.java` | 002 | Stubs de `findUserIdByTokenHash` y `findByIdForUpdate` | No (test) |
| `identity/web/AuthController.java` | 002 | Usa `CurrentUser` | No |
| `platform/security/SecurityConfiguration.java` | 002 | Matcher `/api/v1/users/**` | No (antes ya exigía autenticación) |
| `persistence/FlywayMigrationIT.java` | 001 | Tabla y restricción de V9 | No (test) |

## Complexity Tracking

Sin violaciones de la Constitución; no aplica.
