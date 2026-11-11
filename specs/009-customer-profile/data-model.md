# Data Model: Customer Profile

**Feature**: 009-customer-profile | **Migración**: `V9__customer_profile.sql` (V1–V8 intactas)

Todo pertenece al módulo `identity` ([research R1](research.md#r1-módulo-ampliar-identity-no-crear-un-módulo-nuevo)).

## 1. `User` (entidad existente, ampliada)

| Campo | Tipo Java | Columna | Regla |
|-------|-----------|---------|-------|
| `phone` | `@Nullable String` | `phone VARCHAR(16) NULL` | Normalizado por `PhoneNumber`; `CHECK (phone ~ '^\+[0-9]{8,15}$')` |
| `displayName` | `String` | (existe) | Ahora editable; 1–100 tras recortar (misma regla que `register`) |

Métodos nuevos (invariantes en el dominio, II):

- `updateProfile(@Nullable String displayName, PhoneChange phone, Instant now)`: `displayName` `null`
  conserva; otro valor se recorta y valida 1–100 o lanza `IllegalArgumentException`. `PhoneChange` es
  un `sealed interface` con `Keep`, `Remove` y `Set(PhoneNumber)` (R3).
- `changePassword(String newHash, Instant now)`: hash no vacío; reinicia `failedLoginAttempts` y
  `lockedUntil` (FR-016).
- `registerFailedLogin(now)` y `isLocked(now)`: sin cambios; los reutiliza el cambio de contraseña.
- `getPhone()`: `Optional<String>`.

`email`, `role` y `enabled` no ganan setters (FR-004).

## 2. `PhoneNumber` (VO record, nuevo)

- `PhoneNumber(String value)`: el constructor compacto exige `^\+[0-9]{8,15}$`.
- `static PhoneNumber parse(String raw)`: recorta, elimina espacios, `-`, `.`, `(` y `)`, y construye.
- `static boolean isValid(@Nullable String raw)`: usado por `@ValidPhone`.

Ejemplo: `" +56 9 1234-5678 "` → `+56912345678`.

## 3. `ChileanRegion` (enum, nuevo)

16 constantes con código ISO 3166-2:CL sin prefijo y nombre: `AP` Arica y Parinacota, `TA` Tarapacá,
`AN` Antofagasta, `AT` Atacama, `CO` Coquimbo, `VS` Valparaíso, `RM` Metropolitana de Santiago, `LI`
Libertador General Bernardo O'Higgins, `ML` Maule, `NB` Ñuble, `BI` Biobío, `AR` La Araucanía, `LR`
Los Ríos, `LL` Los Lagos, `AI` Aysén del General Carlos Ibáñez del Campo, `MA` Magallanes y de la
Antártica Chilena. Constante `CODES` (`"AP|TA|…|MA"`) para `@Pattern` (R4).

## 4. `AddressDetails` (VO record, nuevo)

| Campo | Tipo | Regla (tras recortar) |
|-------|------|-----------------------|
| `recipient` | `String` | 1–100 |
| `phone` | `PhoneNumber` | FR-003 |
| `street` | `String` | 1–150 (calle y número) |
| `complement` | `@Nullable String` | ≤ 100; vacío → `null` |
| `commune` | `String` | 1–100 |
| `region` | `ChileanRegion` | no nulo |
| `postalCode` | `@Nullable String` | `^[0-9]{7}$`; vacío → `null` |

El constructor compacto recorta y valida; un `AddressDetails` inválido no puede existir.

## 5. `ShippingAddress` (entidad JPA, nueva) → tabla `shipping_addresses`

| Campo | Columna | Tipo SQL | Nulo |
|-------|---------|----------|------|
| `id` | `id` | `UUID` PK | no |
| `userId` | `user_id` | `UUID` FK `users(id) ON DELETE CASCADE` | no |
| `recipient` | `recipient` | `VARCHAR(100)` | no |
| `phone` | `phone` | `VARCHAR(16)` + `CHECK` de formato | no |
| `street` | `street` | `VARCHAR(150)` | no |
| `complement` | `complement` | `VARCHAR(100)` | sí |
| `commune` | `commune` | `VARCHAR(100)` | no |
| `region` | `region` | `VARCHAR(2)` + `CHECK (region IN (…16 códigos…))` | no |
| `postalCode` | `postal_code` | `CHAR(7)` + `CHECK (postal_code ~ '^[0-9]{7}$')` | sí |
| `isDefault` | `is_default` | `BOOLEAN` | no |
| `createdAt` | `created_at` | `TIMESTAMPTZ` | no |
| `updatedAt` | `updated_at` | `TIMESTAMPTZ` | no |

Restricciones e índices:

- `shipping_addresses_one_default_ex`: `EXCLUDE USING btree (user_id WITH =) WHERE (is_default)
  DEFERRABLE INITIALLY DEFERRED` (R6).
- `shipping_addresses_user_created_idx ON (user_id, created_at DESC, id DESC)`: listado y herencia
  de la predeterminada (R7).

Lombok MAY usarse (`@Getter`); sin `@Data`. Fábrica `static create(UUID userId, AddressDetails,
Instant)` y `replaceDetails(AddressDetails, Instant)`; `markDefault(Instant)` / `unmarkDefault(Instant)`
son package-private y solo los invoca `AddressBook`.

## 6. `AddressBook` (dominio, no JPA, nuevo)

Se construye con `(UUID userId, List<ShippingAddress> addresses)` cargadas bajo el candado del
usuario (R5).

| Método | Regla |
|--------|-------|
| `add(AddressDetails, boolean makeDefault, Instant)` → `ShippingAddress` | 10 existentes → `AddressBookFullException` (FR-008). La primera es predeterminada aunque `makeDefault` sea falso (FR-009). Con `makeDefault`, la anterior deja de serlo (FR-010). |
| `update(UUID id, AddressDetails, boolean makeDefault, Instant)` | No encontrada → `AddressNotInBookException` (igual en `makeDefault` y `remove`). `makeDefault = false` no desmarca la actual predeterminada (siempre debe haber una). |
| `makeDefault(UUID id, Instant)` | Idempotente si ya lo es; desmarca la anterior. |
| `remove(UUID id, Instant)` → `ShippingAddress` eliminada | Si era la predeterminada y quedan otras, hereda la de mayor `(createdAt, id)` (FR-011). La única → libreta vacía. |

Invariante tras cada operación: `size ≤ 10` y, si `size ≥ 1`, exactamente una predeterminada.

`AddressBookFullException` y `AddressNotInBookException` son excepciones de dominio
(`RuntimeException`, sin datos del usuario): el dominio no depende de `identity.application`.
`AddressService` las traduce a `AddressLimitReachedException` (409) y `AddressNotFoundException`
(404), como `OrderTransitionException` → `OrderStatusConflictException` en la 007.

## 7. `RefreshToken` (entidad existente)

Sin cambios de esquema. `RefreshTokenRepository` gana:

```text
@Modifying update RefreshToken t set t.revokedAt = :now
  where t.userId = :userId and t.revokedAt is null      → revokeAllByUser(userId, now)
```

Usa `refresh_tokens_user_idx` existente.

## 8. `PasswordChanged` (evento público, nuevo)

`record PasswordChanged(UUID userId, Instant occurredAt)` en `com.mangateca.api.identity`; campos no
nulos. Sin correo, nombre, contraseña ni hashes (FR-019, FR-022).

## 9. Repositorios

- `UserRepository.findByIdForUpdate(UUID)`: `@Lock(PESSIMISTIC_WRITE)` (R5).
- `ShippingAddressRepository extends JpaRepository<ShippingAddress, UUID>`:
  - `findAllByUserId(UUID)` → `List` (≤ 10; para construir `AddressBook`).
  - `findByIdAndUserId(UUID, UUID)` → `Optional` (lectura individual; ajena = vacía).
  - `findPageByUserId(UUID, Pageable)` con orden fijo `isDefault desc, createdAt desc, id desc`.
  - Sin colecciones ni asociaciones: sin riesgo de N+1.

## 10. Transiciones y flujos de estado

```text
Libreta:  vacía ──add──▶ 1 (predeterminada) ──add──▶ n ≤ 10
             ▲                                   │
             └──────── remove de la única ◀──────┘   remove predeterminada (n>1) → hereda la más reciente

Cambio de contraseña:
  bloqueada? ──sí──▶ 429
      │no
  actual ok? ──no──▶ registerFailedLogin (5 → bloqueo 15 min) ──▶ 400
      │sí
  nueva = actual? ──sí──▶ 400
      │no
  changePassword + revokeAllByUser + PasswordChanged ──▶ 204
```
