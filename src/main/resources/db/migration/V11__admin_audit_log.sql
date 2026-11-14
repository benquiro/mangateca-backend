-- Auditoría de cambios administrativos (feature 019). Tabla de solo inserción: sin FK, para que las
-- entradas sobrevivan a productos borrados y a cuentas modificadas.
CREATE TABLE admin_audit_entries (
    id               UUID         NOT NULL,
    change_type      VARCHAR(20)  NOT NULL,
    actor_id         UUID         NOT NULL,
    actor_email      VARCHAR(254) NOT NULL,
    resource_type    VARCHAR(10)  NOT NULL,
    resource_id      UUID         NOT NULL,
    previous_value   VARCHAR(64),
    new_value        VARCHAR(64)  NOT NULL,
    reason           VARCHAR(10),
    note             VARCHAR(500),
    refund_reference VARCHAR(64),
    occurred_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT admin_audit_entries_pk PRIMARY KEY (id),
    CONSTRAINT admin_audit_entries_change_type_ck CHECK (change_type IN
        ('PRODUCT_PRICE', 'STOCK_ADJUSTMENT', 'ORDER_STATUS', 'ACCOUNT_ROLE', 'ACCOUNT_STATUS')),
    CONSTRAINT admin_audit_entries_resource_type_ck CHECK (resource_type IN
        ('PRODUCT', 'ORDER', 'ACCOUNT')),
    CONSTRAINT admin_audit_entries_values_ck CHECK (previous_value IS DISTINCT FROM new_value),
    CONSTRAINT admin_audit_entries_previous_ck CHECK
        (previous_value IS NOT NULL OR change_type = 'PRODUCT_PRICE'),
    CONSTRAINT admin_audit_entries_resource_match_ck CHECK (
        (change_type IN ('PRODUCT_PRICE', 'STOCK_ADJUSTMENT') AND resource_type = 'PRODUCT')
        OR (change_type = 'ORDER_STATUS' AND resource_type = 'ORDER')
        OR (change_type IN ('ACCOUNT_ROLE', 'ACCOUNT_STATUS') AND resource_type = 'ACCOUNT'))
);

CREATE INDEX admin_audit_entries_occurred_idx
    ON admin_audit_entries (occurred_at DESC, id DESC);
CREATE INDEX admin_audit_entries_resource_idx
    ON admin_audit_entries (resource_type, resource_id, occurred_at DESC);
CREATE INDEX admin_audit_entries_actor_idx
    ON admin_audit_entries (actor_id, occurred_at DESC);
CREATE INDEX admin_audit_entries_change_type_idx
    ON admin_audit_entries (change_type, occurred_at DESC);
