-- Validates the CHECK constraints that V23, V24 and V32 added NOT VALID. VALIDATE CONSTRAINT only takes
-- SHARE UPDATE EXCLUSIVE, so reads and writes continue while the existing rows are scanned.
ALTER TABLE admin_audit_entries VALIDATE CONSTRAINT admin_audit_entries_change_type_ck;
ALTER TABLE admin_audit_entries VALIDATE CONSTRAINT admin_audit_entries_resource_type_ck;
ALTER TABLE admin_audit_entries VALIDATE CONSTRAINT admin_audit_entries_resource_match_ck;

ALTER TABLE payment_attempts VALIDATE CONSTRAINT payment_attempts_result_ck;
ALTER TABLE payment_attempts VALIDATE CONSTRAINT payment_attempts_resolved_consistency_ck;
ALTER TABLE payment_attempts VALIDATE CONSTRAINT payment_attempts_gateway_reference_ck;

ALTER TABLE stock_movements VALIDATE CONSTRAINT stock_movements_reason_ck;
ALTER TABLE stock_movements VALIDATE CONSTRAINT stock_movements_origin_ck;
