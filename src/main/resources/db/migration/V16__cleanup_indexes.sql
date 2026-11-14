-- Feature 027: índices para trabajos programados de limpieza de refresh_tokens y carts,
-- y desvinculación automática de la autorreferencia replaced_by (FR-009, FR-012, research R5/R8).

ALTER TABLE refresh_tokens
    DROP CONSTRAINT refresh_tokens_replaced_by_fkey,
    ADD CONSTRAINT refresh_tokens_replaced_by_fkey
        FOREIGN KEY (replaced_by) REFERENCES refresh_tokens (id) ON DELETE SET NULL;

CREATE INDEX refresh_tokens_expires_at_idx ON refresh_tokens (expires_at);

CREATE INDEX carts_updated_at_idx ON carts (updated_at);
