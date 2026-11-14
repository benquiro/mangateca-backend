# Data Model: Account Recovery

Migración nueva `V16__account_recovery.sql`. V1–V15 intactas. Sin claves foráneas entre módulos
(convención de la 024, R10): `restock_*` referencian clientes y productos solo por ID.

## identity

### PasswordRecoveryToken (entidad nueva, tabla `password_recovery_tokens`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `id` | `UUID` PK | generado en la fábrica |
| `user_id` | `UUID` NOT NULL, FK → `users(id)` | mismo módulo |
| `token_hash` | `bytea` NOT NULL, único | SHA-256, 32 bytes (`CHECK octet_length = 32`) |
| `issued_at` | `timestamptz` NOT NULL | |
| `expires_at` | `timestamptz` NOT NULL | `= issued_at + 30 min` (`CHECK expires_at > issued_at`) |
| `used_at` | `timestamptz` NULL | consumo |
| `invalidated_at` | `timestamptz` NULL | reemplazo, cambio desde perfil o invalidación en restablecimiento |

- `CHECK (used_at IS NULL OR invalidated_at IS NULL)`: un token termina de una sola forma.
- Índice único parcial `password_recovery_tokens_live_uk (user_id) WHERE used_at IS NULL AND
  invalidated_at IS NULL` → como máximo un no consumido por cuenta (FR-005).
- Índice `(user_id, issued_at DESC)` → recuento de la última hora (FR-007).

**Fábrica y comportamiento** (invariantes en el dominio, II):

- `PasswordRecoveryToken.issue(userId, tokenHash, now)`: hash de 32 bytes; TTL fijo `TTL = 30 min`.
- `isLive(now)`: `used_at == null && invalidated_at == null && now < expires_at`.
- `consume(now)`: exige `isLive(now)`; fija `used_at`.
- `invalidate(now)`: idempotente sobre un no consumido; no toca uno usado.
- Constante `MAX_ISSUED_PER_HOUR = 3`.

**Estados** (derivados):

```text
            issue
              │
              ▼
          VIGENTE ──consume──▶ USADO
          │     │
 invalidate    tiempo ≥ expires_at
          ▼     ▼
   INVALIDADO  EXPIRADO ──(nuevo issue)──▶ INVALIDADO
```

Un expirado sin consumir se marca invalidado al emitir otro para la misma cuenta (lo exige el índice
parcial); sigue siendo inválido en cualquier caso.

### PasswordRecoveryTokenRepository (nuevo)

- `findUserIdByTokenHash(byte[])` (sin bloqueo), `findByTokenHashForUpdate(byte[])`.
- `countIssuedSince(userId, since)`.
- `invalidateLiveByUser(userId, now)` (`@Modifying`): usado al emitir, al restablecer y desde
  `PasswordChangeService` (FR-017).

### User (modificado)

- `resetPassword(newHash, now)`: como `changePassword` (hash, fallos a 0, `lockedUntil` nulo) y
  además `tokenVersion++` (FR-016). `changePassword` no cambia (009 conserva sus tokens de acceso).

### CustomerEmails (API pública nueva, raíz de `identity`)

- `Map<UUID, String> findEnabled(Collection<UUID> ids)`: correo de las cuentas habilitadas con rol
  `CUSTOMER` entre `ids`, en una consulta; colección vacía no consulta. Consumida por `wishlist`.
  Documentada como única vía de lectura de correos fuera de `identity`.

## wishlist

### RestockEmailPreference (entidad nueva, tabla `restock_email_preferences`)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `customer_id` | `UUID` PK | |
| `enabled` | `boolean` NOT NULL | |
| `updated_at` | `timestamptz` NOT NULL | |

Sin fila = activada (FR-028). `PUT` hace upsert; mismo valor → sin cambios observables.

### restock_email_log (tabla nueva, sin entidad)

| Campo | Tipo | Reglas |
|-------|------|--------|
| `customer_id` | `UUID` | PK compuesta |
| `product_id` | `UUID` | PK compuesta |
| `last_sent_at` | `timestamptz` NOT NULL | último correo encolado |

Solo la escribe la sentencia atómica de R13 (`INSERT … ON CONFLICT … DO UPDATE … WHERE
last_sent_at <= :now - interval '24 hours' RETURNING customer_id`), en `RestockEmailLogRepository`
(consulta nativa). Garantiza FR-029/SC-012 incluso con reposiciones concurrentes.

### RestockAlertRepository (modificado)

- `insertForWishers` pasa a devolver `List<UUID>` de clientes con aviso nuevo (`RETURNING
  customer_id`); en reintentos devuelve vacío.

## mail

### OutgoingEmail (record público)

| Campo | Reglas |
|-------|--------|
| `type` | `EmailType`, no nulo |
| `to` | dirección no vacía; `toString()` la oculta |
| `subject` | no vacío |
| `textBody` | no vacío |
| `htmlBody` | no vacío |

No se persiste (Key Entities: «no se conserva tras el envío»).

### EmailType (enum público)

`PASSWORD_RECOVERY`, `PASSWORD_CHANGED`, `RESTOCK_ALERT`. Su nombre en minúsculas es la etiqueta
`type` de las métricas.

## Dependencias entre módulos (resultado)

```text
identity ──▶ mail
wishlist ──▶ catalog, inventory, identity, mail
mail     ──▶ (ninguna)
```

Sin ciclos: ni `identity` ni `mail` dependen de `wishlist`.
