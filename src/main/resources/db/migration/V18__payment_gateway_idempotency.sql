-- Feature 028-payment-gateway-idempotency: cobro asincrono, idempotencia cliente->API y notificaciones.

ALTER TABLE payment_attempts
    DROP CONSTRAINT payment_attempts_result_ck,
    ADD CONSTRAINT payment_attempts_result_ck
        CHECK (result IN ('PENDING', 'APPROVED', 'DECLINED')),
    ADD COLUMN gateway_idempotency_key VARCHAR(64) NULL,
    ADD COLUMN resolved_at             TIMESTAMPTZ NULL;

UPDATE payment_attempts
SET resolved_at = attempted_at;

ALTER TABLE payment_attempts
    ADD CONSTRAINT payment_attempts_resolved_consistency_ck
        CHECK ((result = 'PENDING') = (resolved_at IS NULL));

CREATE UNIQUE INDEX payment_attempts_one_pending_uk
    ON payment_attempts (order_id) WHERE result = 'PENDING';

CREATE UNIQUE INDEX payment_attempts_gateway_reference_uk
    ON payment_attempts (gateway_reference);

ALTER TABLE refunds
    ADD COLUMN reason VARCHAR(20) NOT NULL DEFAULT 'ADMIN_CANCELLATION';

ALTER TABLE refunds
    ALTER COLUMN reason DROP DEFAULT,
    ADD CONSTRAINT refunds_reason_ck
        CHECK (reason IN ('ADMIN_CANCELLATION', 'LATE_APPROVAL'));

CREATE TABLE payment_idempotency_keys (
    customer_id     UUID        NOT NULL,
    idempotency_key VARCHAR(64) NOT NULL,
    fingerprint     BYTEA       NOT NULL,
    status          VARCHAR(12) NOT NULL,
    response_status SMALLINT    NULL,
    response_body   TEXT        NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    locked_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT payment_idempotency_keys_pk
        PRIMARY KEY (customer_id, idempotency_key),
    CONSTRAINT payment_idempotency_keys_fingerprint_length_ck
        CHECK (octet_length(fingerprint) = 32),
    CONSTRAINT payment_idempotency_keys_status_ck
        CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    CONSTRAINT payment_idempotency_keys_completed_response_ck
        CHECK ((status = 'COMPLETED') = (response_status IS NOT NULL AND response_body IS NOT NULL))
);

CREATE INDEX payment_idempotency_keys_created_at_idx
    ON payment_idempotency_keys (created_at);

CREATE TABLE payment_notifications (
    id                 UUID        NOT NULL,
    request_id         VARCHAR(64) NOT NULL,
    gateway_payment_id VARCHAR(64) NOT NULL,
    payment_attempt_id UUID        NULL,
    outcome            VARCHAR(10) NOT NULL,
    received_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT payment_notifications_pk
        PRIMARY KEY (id),
    CONSTRAINT payment_notifications_attempt_fk
        FOREIGN KEY (payment_attempt_id) REFERENCES payment_attempts (id),
    CONSTRAINT payment_notifications_outcome_ck
        CHECK (outcome IN ('APPLIED', 'DUPLICATE', 'UNKNOWN')),
    CONSTRAINT payment_notifications_unknown_attempt_ck
        CHECK ((outcome = 'UNKNOWN') = (payment_attempt_id IS NULL))
);

CREATE INDEX payment_notifications_gateway_received_idx
    ON payment_notifications (gateway_payment_id, received_at);
