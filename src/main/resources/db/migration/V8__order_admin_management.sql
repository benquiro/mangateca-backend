-- Feature 008: administrative order management (data-model §7).
-- Admin cancellation reason, author and note on status changes, and refunds of paid orders.

ALTER TABLE orders
    DROP CONSTRAINT orders_cancellation_reason_ck,
    ADD CONSTRAINT orders_cancellation_reason_ck
        CHECK (cancellation_reason IN ('CUSTOMER', 'EXPIRED', 'ADMIN'));

ALTER TABLE order_status_changes
    ADD COLUMN admin_id    UUID         NULL,
    ADD COLUMN admin_email VARCHAR(254) NULL,
    ADD COLUMN note        VARCHAR(500) NULL,
    DROP CONSTRAINT order_status_changes_cancellation_reason_ck,
    ADD CONSTRAINT order_status_changes_cancellation_reason_ck
        CHECK (cancellation_reason IN ('CUSTOMER', 'EXPIRED', 'ADMIN')),
    ADD CONSTRAINT order_status_changes_admin_ck
        CHECK ((admin_id IS NULL) = (admin_email IS NULL)),
    ADD CONSTRAINT order_status_changes_note_ck
        CHECK (note IS NULL OR (admin_id IS NOT NULL AND char_length(note) BETWEEN 1 AND 500));

CREATE TABLE refunds (
    id                 UUID          PRIMARY KEY,
    order_id           UUID          NOT NULL
        CONSTRAINT refunds_order_id_fkey REFERENCES orders (id) ON DELETE CASCADE,
    payment_attempt_id UUID          NOT NULL
        CONSTRAINT refunds_payment_attempt_id_fkey REFERENCES payment_attempts (id),
    amount             NUMERIC(12,0) NOT NULL CONSTRAINT refunds_amount_ck CHECK (amount > 0),
    gateway_reference  VARCHAR(64)   NOT NULL,
    refunded_at        TIMESTAMPTZ   NOT NULL,
    CONSTRAINT refunds_order_uk UNIQUE (order_id),
    CONSTRAINT refunds_payment_attempt_uk UNIQUE (payment_attempt_id)
);
