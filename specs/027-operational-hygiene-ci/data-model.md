# Data Model: Higiene operacional e integración continua

**Feature**: `027-operational-hygiene-ci`  
**Date**: 2026-11-14  
**Spec**: [spec.md](spec.md) | **Research**: [research.md](research.md)

## Resumen

Esta feature no introduce tablas de negocio nuevas ni modifica las columnas de las entidades JPA existentes (`RefreshToken`, `Cart`, `CartItem`). Añade una migración Flyway (`V16__cleanup_indexes.sql`) para optimizar las consultas de purga y asegurar la desvinculación de la autorreferencia `replaced_by`, e introduce records de configuración fuertemente validados en `identity` y `cart`.

---

## 1. Entidades existentes sujetas a limpieza periódica

### 1.1 `RefreshToken` (`com.mangateca.api.identity.domain.RefreshToken` — tabla `refresh_tokens`)

| Columna SQL | Campo Java | Tipo | Nulabilidad | Rol en la limpieza |
|-------------|------------|------|-------------|--------------------|
| `id` | `id` | `UUID` | `NOT NULL` (PK) | Identificador del token; destino de `replaced_by`. |
| `user_id` | `userId` | `UUID` | `NOT NULL` (FK `users.id ON DELETE CASCADE`) | Propietario de la sesión. Nunca se expone en logs ni métricas. |
| `token_hash` | `tokenHash` | `byte[]` (`BYTEA`) | `NOT NULL` (`UNIQUE`) | Hash SHA-256 del token opaco. Nunca se expone en logs ni métricas. |
| `family_id` | `familyId` | `UUID` | `NOT NULL` | Agrupa la cadena de rotación para detección de robo por reutilización (FR-008). |
| `expires_at` | `expiresAt` | `Instant` (`TIMESTAMPTZ`) | `NOT NULL` | **Predicado de corte**: elegible para borrado si y solo si `expires_at < now - retention` (`P7D` por defecto). |
| `revoked_at` | `revokedAt` | `@Nullable Instant` | `NULL` | Un token revocado o rotado con `expires_at >= now - retention` **se conserva** para detectar reutilización maliciosa durante toda la vigencia de la generación más el margen de retención. |
| `replaced_by` | `replacedBy` | `@Nullable UUID` | `NULL` (FK `refresh_tokens.id ON DELETE SET NULL`) | Apunta al nuevo token emitido al rotar. Antes o durante el borrado de un token antiguo, cualquier fila sobreviviente que lo referencie pasa a `replaced_by = NULL` (FR-009). |
| `created_at` | `createdAt` | `Instant` (`TIMESTAMPTZ`) | `NOT NULL` | Marca de creación. |

**Reglas e invariantes de limpieza (`identity`)**:
- **Corte de elegibilidad**: `cutoff = clock.instant().minus(retention)`, donde `retention` (`mangateca.identity.refresh-tokens.retention`, por defecto `P7D`) MUST ser estrictamente positivo (`!retention.isZero() && !retention.isNegative()`).
- **Condición de borrado**: `expires_at < cutoff` (estrictamente menor; un token con `expires_at == cutoff` o posterior se conserva).
- **Resolución de cadena `replaced_by`**: ninguna fila con `expires_at >= cutoff` puede borrarse por cascada ni impedir el borrado de su predecesor o sucesor vencido; cualquier referencia `replaced_by` que apunte a un token con `expires_at < cutoff` se pone en `NULL`.

---

### 1.2 `Cart` y `CartItem` (`com.mangateca.api.cart.domain.Cart`, `CartItem` — tablas `carts`, `cart_items`)

| Tabla | Columna SQL | Campo Java | Tipo | Nulabilidad | Rol en la limpieza |
|-------|-------------|------------|------|-------------|--------------------|
| `carts` | `id` | `id` | `UUID` | `NOT NULL` (PK) | Identificador del carrito; referenciado por `cart_items.cart_id ON DELETE CASCADE`. |
| `carts` | `customer_id` | `customerId` | `UUID` | `NOT NULL` (`UNIQUE`) | Cliente dueño del carrito. Nunca se expone en logs ni métricas. |
| `carts` | `created_at` | `createdAt` | `Instant` (`TIMESTAMPTZ`) | `NOT NULL` | Creación inicial de la fila del carrito. |
| `carts` | `updated_at` | `updatedAt` | `Instant` (`TIMESTAMPTZ`) | `NOT NULL` | **Predicado de corte**: se actualiza en cada alta, cambio de cantidad, eliminación de línea, vaciado (`DELETE /api/v1/carts/me`) y checkout (`CartCheckout.drain`). Elegible para borrado si y solo si `updated_at < now - retention` (`P30D` por defecto). |
| `cart_items` | `id` | `id` | `UUID` | `NOT NULL` (PK) | Identificador de línea. |
| `cart_items` | `cart_id` | `cart` | `UUID` | `NOT NULL` (FK `carts.id ON DELETE CASCADE`) | Se elimina automáticamente en cascada al eliminarse la fila padre en `carts`. |

**Reglas e invariantes de limpieza (`cart`)**:
- **Corte de elegibilidad**: `cutoff = clock.instant().minus(retention)`, donde `retention` (`mangateca.cart.cleanup.retention`, por defecto `P30D`) MUST ser estrictamente positivo (`!retention.isZero() && !retention.isNegative()`).
- **Condición uniforme de borrado**: `updated_at < cutoff` tanto para carritos con productos abandonados como para carritos vacíos (clarificación Q3, FR-010).
- **Preservación de la semilla `dev`**: los carritos sembrados en `V6__seed_carts_and_orders.sql` tienen `updated_at` de hasta 13 días de antigüedad (`now() - interval '13 days'`, `'10 days'`, `'3 days'`), por lo que con el valor por defecto `P30D` nunca son eliminados tras sembrar (SC-004).

---

## 2. Migración de esquema (`V16__cleanup_indexes.sql`)

```sql
-- Feature 027: índices para trabajos programados de limpieza de refresh_tokens y carts,
-- y desvinculación automática de la autorreferencia replaced_by (FR-009, FR-012, research R5/R8).

ALTER TABLE refresh_tokens
    DROP CONSTRAINT refresh_tokens_replaced_by_fkey,
    ADD CONSTRAINT refresh_tokens_replaced_by_fkey
        FOREIGN KEY (replaced_by) REFERENCES refresh_tokens (id) ON DELETE SET NULL;

CREATE INDEX refresh_tokens_expires_at_idx ON refresh_tokens (expires_at);

CREATE INDEX carts_updated_at_idx ON carts (updated_at);
```

**Verificación de no redundancia de índices (`IndexReviewMigrationIT`)**:
- En `refresh_tokens`, los índices existentes son `refresh_tokens_pkey (id)`, `refresh_tokens_token_hash_uk (token_hash)`, `refresh_tokens_family_idx (family_id)`, `refresh_tokens_user_idx (user_id)` y `refresh_tokens_replaced_by_idx (replaced_by) WHERE replaced_by IS NOT NULL`. El nuevo índice `refresh_tokens_expires_at_idx (expires_at)` indexa una columna distinta sin cubrir ni ser cubierto por ningún otro.
- En `carts`, los índices existentes son `carts_pkey (id)` y `carts_customer_id_uk (customer_id)`. El nuevo índice `carts_updated_at_idx (updated_at)` indexa una columna distinta sin solaparse.

---

## 3. Tipos de configuración (`record`) y validación de invariantes

### 3.1 `IdentityProperties.RefreshTokens` (en `com.mangateca.api.identity.config.IdentityProperties`)

Se amplía el record `IdentityProperties` con un componente anidado `@DefaultValue RefreshTokens refreshTokens`:

| Propiedad | Campo Java | Tipo | Valor por defecto | Validación en constructor compacto |
|-----------|------------|------|-------------------|------------------------------------|
| `mangateca.identity.refresh-tokens.cleanup-enabled` | `cleanupEnabled` | `boolean` | `true` (`false` en `application-test.yaml`) | Booleano primitivo. |
| `mangateca.identity.refresh-tokens.retention` | `retention` | `Duration` | `P7D` | `requirePositive(retention, "refresh-tokens.retention")` → lanza `IllegalArgumentException` si `retention == null \|\| isZero() \|\| isNegative()`. |
| `mangateca.identity.refresh-tokens.cleanup-cron` | `cleanupCron` | `String` | `"0 30 3 * * *"` | No nulo ni en blanco (`isBlank()` → `IllegalArgumentException`). |

### 3.2 `CartCleanupProperties` (en `com.mangateca.api.cart.config.CartCleanupProperties`)

Nuevo `@ConfigurationProperties("mangateca.cart.cleanup")` record:

| Propiedad | Campo Java | Tipo | Valor por defecto | Validación en constructor compacto |
|-----------|------------|------|-------------------|------------------------------------|
| `mangateca.cart.cleanup.enabled` | `enabled` | `boolean` | `true` (`false` en `application-test.yaml`) | Booleano primitivo. |
| `mangateca.cart.cleanup.retention` | `retention` | `Duration` | `P30D` | Lanza `IllegalArgumentException("mangateca.cart.cleanup.retention debe ser positivo")` si `retention == null \|\| retention.isZero() \|\| retention.isNegative()`. |
| `mangateca.cart.cleanup.cron` | `cron` | `String` | `"0 45 3 * * *"` | Lanza `IllegalArgumentException` si `cron == null \|\| cron.isBlank()`. |
