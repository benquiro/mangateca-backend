# Data Model: User Administration

**Feature**: `010-user-administration` | **Fecha**: 2026-11-11

Amplía entidades de la feature 002 (`User`, `RefreshToken`). Solo cambia el esquema de `users`.

## Migración `V10__user_administration.sql`

```sql
ALTER TABLE users ADD COLUMN token_version INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD CONSTRAINT users_token_version_ck CHECK (token_version >= 0);
```

V1–V9 intactas. Sin índices nuevos (research R7).

## User (entidad JPA, `identity.domain`) — cambios

| Campo | Columna | Tipo | Notas |
|-------|---------|------|-------|
| `tokenVersion` | `token_version` | `int` | Nuevo. `0` al registrar; solo crece. Viaja como claim `token_version` en el token de acceso (R3). |

Campos existentes que esta feature gestiona: `role`, `enabled`, `failedLoginAttempts`, `lockedUntil`,
`updatedAt`. Estado administrativo derivado: `enabled = true` → `ENABLED`, `false` → `BLOCKED`.

### Métodos de dominio nuevos

| Método | Precondición | Efecto | Retorno |
|--------|--------------|--------|---------|
| `block(Instant now)` | — | Si `enabled`: `enabled = false`, `tokenVersion++`, `updatedAt = now`. Si ya bloqueada: nada. | `boolean` cambió |
| `unblock(Instant now)` | — | Si `!enabled`: `enabled = true`. En ambos casos, si `failedLoginAttempts > 0` o `lockedUntil != null`: reiniciarlos. `updatedAt = now` solo si algo cambió. No toca `tokenVersion`. | `boolean` cambió el **estado** (`BLOCKED → ENABLED`) |
| `changeRole(Role role, Instant now)` | `role != null` (si no, `IllegalArgumentException`) | Si distinto: asignar, `tokenVersion++`, `updatedAt = now`. Si igual: nada. No toca `enabled` (FR-013). | `boolean` cambió |
| `status()` | — | `enabled ? ENABLED : BLOCKED` | `AccountStatus` |
| `isEnabledAdmin()` | — | `enabled && role == ADMIN` | `boolean` |

`disable(Instant)` existente se conserva sin cambios: lo usan `IdentityTestClient`,
`AuthenticationServiceTests` y `RefreshTokenServiceTests`. `block` es la operación administrativa
(además incrementa la versión).

### Invariantes

- `tokenVersion >= 0` y monótona (dominio + `CHECK`).
- Un cambio de rol nunca altera `enabled`; un bloqueo nunca altera `role`.
- Las salvaguardas FR-014/FR-015 dependen de más de una cuenta y viven en
  `UserAdministrationService` (research R4).

## UserRepository — consultas nuevas

| Método | Consulta | Uso |
|--------|----------|-----|
| `findEnabledAdminsForUpdate()` | `@Lock(PESSIMISTIC_WRITE)` `select u from User u where u.role = ADMIN and u.enabled = true order by u.id` | Serializar FR-015 (R4) |
| `findTokenStateById(UUID id)` | `select new ...TokenState(u.enabled, u.tokenVersion) from User u where u.id = :id` → `Optional<TokenState>` | `AccessTokenStateValidator` (R3) |
| `findAll(Specification<User>, Pageable)` | vía `JpaSpecificationExecutor<User>` | Listado (R7) |

Existentes reutilizados: `findByIdForUpdate`, `RefreshTokenRepository.revokeAllByUser`.

`TokenState(boolean enabled, int tokenVersion)`: record en `identity.domain`.

## Tipos públicos nuevos (paquete raíz `identity`)

| Tipo | Forma | Notas |
|------|-------|-------|
| `AccountStatus` | `enum { ENABLED, BLOCKED }` | Estado administrativo |
| `UserStatusChanged` | `record(UUID userId, UUID changedBy, AccountStatus previous, AccountStatus current, Instant occurredAt)` | Constructor compacto: no nulos y `previous != current` |
| `UserRoleChanged` | `record(UUID userId, UUID changedBy, Role previous, Role current, Instant occurredAt)` | Ídem |

Sin correo, nombre ni datos sensibles (FR-020, SC-006).

## Vistas y DTO (`identity.application` / `identity.web`)

| Tipo | Campos |
|------|--------|
| `ManagedUser` (application, record) | `id`, `email`, `displayName`, `role`, `status`, `temporarilyLocked`, `createdAt`, `updatedAt` — `temporarilyLocked = user.isLocked(clock.instant())` |
| `AdminUserResponse` | `id`, `email`, `displayName`, `role`, `status`, `temporarilyLocked`, `createdAt` |
| `AdminUserDetailResponse` | lo anterior + `updatedAt` |
| `AdminUserSearchParams` | `role: Role?`, `status: AccountStatus?`, `q: String?` (`@Size(max = 100)` tras recortar) |
| `AdminUserPageParams` | `page` (0..1 000 000, def. 0), `size` (≥ 1, def. 20, recortado a 100) |
| `AdminUserStatusRequest` | `status` (`@NotNull`, `@Pattern("ENABLED|BLOCKED")`), `email`, `password`, `role`, `enabled` (`@Null`) |
| `AdminUserRoleRequest` | `role` (`@NotNull`, `@Pattern("CUSTOMER|ADMIN")`), `email`, `password`, `status`, `enabled` (`@Null`) |

Mapeo `ManagedUser` → respuestas con MapStruct (`AdminUserMapper`).

## Transiciones de estado

```text
              PUT status=BLOCKED (versión+1, sesiones revocadas, evento)
  ENABLED ───────────────────────────────────────────────▶ BLOCKED
     ▲                                                        │
     └────────────────────────────────────────────────────────┘
              PUT status=ENABLED (reinicia fallos/bloqueo temporal, evento)

  ENABLED + bloqueo temporal ── PUT status=ENABLED ──▶ ENABLED (reinicio, sin evento)
  Mismo estado ── PUT ──▶ sin cambios, sin evento

  CUSTOMER ◀──── PUT role (versión+1, sesiones revocadas, evento) ────▶ ADMIN
```

Rechazos previos a cualquier cambio: actor = objetivo → `409 self-administration`; dejaría 0
administradores habilitados → `409 last-admin`.
