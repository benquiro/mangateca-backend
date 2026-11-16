-- H09: internal REQUESTED state while PaymentGateway HTTP charge runs outside row locks.
-- The new CHECK constraints are added NOT VALID and validated in V33: VALIDATE in this same transaction would keep
-- the ACCESS EXCLUSIVE lock for the whole scan.
ALTER TABLE payment_attempts
    ALTER COLUMN gateway_reference DROP NOT NULL;

ALTER TABLE payment_attempts
    DROP CONSTRAINT payment_attempts_result_ck,
    ADD CONSTRAINT payment_attempts_result_ck
        CHECK (result IN ('REQUESTED', 'PENDING', 'APPROVED', 'DECLINED')) NOT VALID;

ALTER TABLE payment_attempts
    DROP CONSTRAINT payment_attempts_resolved_consistency_ck,
    ADD CONSTRAINT payment_attempts_resolved_consistency_ck
        CHECK ((result IN ('REQUESTED', 'PENDING')) = (resolved_at IS NULL)) NOT VALID;

ALTER TABLE payment_attempts
    ADD CONSTRAINT payment_attempts_gateway_reference_ck
        CHECK ((result = 'REQUESTED') = (gateway_reference IS NULL)) NOT VALID;
