-- Feature 034 (US7): carritos de invitado. El mismo agregado admite un dueño cliente o una credencial opaca
-- (solo se guarda su SHA-256). `last_activity_at` marca la creación y cada escritura; fija la caducidad a 30 días.
ALTER TABLE carts ALTER COLUMN customer_id DROP NOT NULL;

ALTER TABLE carts ADD COLUMN guest_token_hash CHAR(64) NULL CONSTRAINT carts_guest_token_hash_uk UNIQUE;
ALTER TABLE carts ADD COLUMN last_activity_at TIMESTAMPTZ NOT NULL DEFAULT now();

-- Dueño único: cliente o invitado, nunca ambos ni ninguno. El índice único de customer_id se mantiene
-- (PostgreSQL ignora los nulos).
ALTER TABLE carts ADD CONSTRAINT carts_single_owner_ck CHECK (num_nonnulls(customer_id, guest_token_hash) = 1);

-- Respaldo de la limpieza de carritos de invitado caducados.
CREATE INDEX carts_guest_last_activity_idx ON carts (last_activity_at) WHERE guest_token_hash IS NOT NULL;
