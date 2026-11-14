-- Feature 012: recuperacion de cuenta y correo de reposicion (data-model, research R3/R13/R14).
-- R3: solo se guarda el SHA-256 del token (32 bytes); el indice unico parcial deja como maximo un token
--     no consumido ni invalidado por cuenta (FR-005).
CREATE TABLE password_recovery_tokens (
    id             UUID        NOT NULL,
    user_id        UUID        NOT NULL,
    token_hash     BYTEA       NOT NULL,
    issued_at      TIMESTAMPTZ NOT NULL,
    expires_at     TIMESTAMPTZ NOT NULL,
    used_at        TIMESTAMPTZ,
    invalidated_at TIMESTAMPTZ,
    CONSTRAINT password_recovery_tokens_pk PRIMARY KEY (id),
    CONSTRAINT password_recovery_tokens_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT password_recovery_tokens_token_hash_uk UNIQUE (token_hash),
    CONSTRAINT password_recovery_tokens_hash_length_ck CHECK (octet_length(token_hash) = 32),
    CONSTRAINT password_recovery_tokens_expiry_ck CHECK (expires_at > issued_at),
    CONSTRAINT password_recovery_tokens_single_end_ck CHECK (used_at IS NULL OR invalidated_at IS NULL)
);

CREATE UNIQUE INDEX password_recovery_tokens_live_uk ON password_recovery_tokens (user_id)
    WHERE used_at IS NULL AND invalidated_at IS NULL;
-- Recuento de tokens emitidos en la ultima hora (FR-007).
CREATE INDEX password_recovery_tokens_user_issued_idx ON password_recovery_tokens (user_id, issued_at DESC);

-- FR-028: sin fila = correos de reposicion activados. Sin claves foraneas: el cliente es de identity (024 R10).
CREATE TABLE restock_email_preferences (
    customer_id UUID        NOT NULL,
    enabled     BOOLEAN     NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL,
    CONSTRAINT restock_email_preferences_pk PRIMARY KEY (customer_id)
);

-- FR-029 / R13: ultimo correo de reposicion encolado por cliente y producto (maximo uno cada 24 h).
CREATE TABLE restock_email_log (
    customer_id  UUID        NOT NULL,
    product_id   UUID        NOT NULL,
    last_sent_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT restock_email_log_pk PRIMARY KEY (customer_id, product_id)
);
