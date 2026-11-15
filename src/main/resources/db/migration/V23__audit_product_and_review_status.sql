-- H15: auditar cambios de estado y eliminación de productos y moderación de reseñas.
ALTER TABLE admin_audit_entries
    DROP CONSTRAINT admin_audit_entries_change_type_ck,
    DROP CONSTRAINT admin_audit_entries_resource_type_ck,
    DROP CONSTRAINT admin_audit_entries_resource_match_ck;

ALTER TABLE admin_audit_entries
    ADD CONSTRAINT admin_audit_entries_change_type_ck CHECK (change_type IN
        ('PRODUCT_PRICE', 'PRODUCT_STATUS', 'STOCK_ADJUSTMENT', 'ORDER_STATUS', 'ORDER_SHIPMENT',
         'REVIEW_STATUS', 'ACCOUNT_ROLE', 'ACCOUNT_STATUS')) NOT VALID,
    ADD CONSTRAINT admin_audit_entries_resource_type_ck CHECK (resource_type IN
        ('PRODUCT', 'ORDER', 'REVIEW', 'ACCOUNT')) NOT VALID,
    ADD CONSTRAINT admin_audit_entries_resource_match_ck CHECK (
        (change_type IN ('PRODUCT_PRICE', 'PRODUCT_STATUS', 'STOCK_ADJUSTMENT') AND resource_type = 'PRODUCT')
        OR (change_type IN ('ORDER_STATUS', 'ORDER_SHIPMENT') AND resource_type = 'ORDER')
        OR (change_type = 'REVIEW_STATUS' AND resource_type = 'REVIEW')
        OR (change_type IN ('ACCOUNT_ROLE', 'ACCOUNT_STATUS') AND resource_type = 'ACCOUNT')) NOT VALID;

ALTER TABLE admin_audit_entries VALIDATE CONSTRAINT admin_audit_entries_change_type_ck;
ALTER TABLE admin_audit_entries VALIDATE CONSTRAINT admin_audit_entries_resource_type_ck;
ALTER TABLE admin_audit_entries VALIDATE CONSTRAINT admin_audit_entries_resource_match_ck;
