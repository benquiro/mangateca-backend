-- Feature 029-order-shipping-tracking: costo de envío, despacho con transportista y guía, historial de
-- correcciones y auditoría ORDER_SHIPMENT (data-model §2, §3, §5, §6; research R3, R5, R8, R10).

ALTER TABLE orders
    ADD COLUMN shipping_cost            NUMERIC(12,0) NOT NULL DEFAULT 0
        CONSTRAINT orders_shipping_cost_ck CHECK (shipping_cost >= 0 AND shipping_cost < total),
    ADD COLUMN products_subtotal        NUMERIC(12,0) GENERATED ALWAYS AS (total - shipping_cost) STORED,
    ADD COLUMN shipment_carrier         VARCHAR(20)   NULL,
    ADD COLUMN shipment_tracking_number VARCHAR(40)   NULL,
    ADD COLUMN shipped_at               TIMESTAMPTZ   NULL,
    ADD CONSTRAINT orders_shipment_ck CHECK (
        (shipment_carrier IS NULL AND shipment_tracking_number IS NULL AND shipped_at IS NULL)
     OR (shipment_carrier IS NOT NULL
         AND shipment_tracking_number IS NOT NULL
         AND shipped_at IS NOT NULL
         AND status IN ('SHIPPED', 'DELIVERED')
         AND shipment_carrier IN ('CHILEXPRESS', 'STARKEN', 'CORREOS_CHILE', 'BLUE_EXPRESS')
         AND shipment_tracking_number ~ '^[A-Za-z0-9-]{4,40}$'));

CREATE TABLE shipment_corrections (
    id                       UUID         NOT NULL,
    order_id                 UUID         NOT NULL
        CONSTRAINT shipment_corrections_order_id_fkey REFERENCES orders (id) ON DELETE CASCADE,
    sequence                 INTEGER      NOT NULL,
    admin_id                 UUID         NOT NULL,
    admin_email              VARCHAR(254) NOT NULL,
    previous_carrier         VARCHAR(20)  NULL,
    previous_tracking_number VARCHAR(40)  NULL,
    carrier                  VARCHAR(20)  NOT NULL,
    tracking_number          VARCHAR(40)  NOT NULL,
    corrected_at             TIMESTAMPTZ  NOT NULL,
    CONSTRAINT shipment_corrections_pk PRIMARY KEY (id),
    CONSTRAINT shipment_corrections_order_sequence_uk UNIQUE (order_id, sequence),
    CONSTRAINT shipment_corrections_sequence_ck CHECK (sequence > 0),
    CONSTRAINT shipment_corrections_previous_carrier_ck CHECK (
        previous_carrier IS NULL OR previous_carrier IN ('CHILEXPRESS', 'STARKEN', 'CORREOS_CHILE', 'BLUE_EXPRESS')),
    CONSTRAINT shipment_corrections_previous_tracking_ck CHECK (
        previous_tracking_number IS NULL OR previous_tracking_number ~ '^[A-Za-z0-9-]{4,40}$'),
    CONSTRAINT shipment_corrections_carrier_ck CHECK (
        carrier IN ('CHILEXPRESS', 'STARKEN', 'CORREOS_CHILE', 'BLUE_EXPRESS')),
    CONSTRAINT shipment_corrections_tracking_ck CHECK (
        tracking_number ~ '^[A-Za-z0-9-]{4,40}$'),
    CONSTRAINT shipment_corrections_previous_ck CHECK (
        (previous_carrier IS NULL) = (previous_tracking_number IS NULL)),
    CONSTRAINT shipment_corrections_diff_ck CHECK (
        (previous_carrier, previous_tracking_number) IS DISTINCT FROM (carrier, tracking_number))
);

ALTER TABLE admin_audit_entries
    DROP CONSTRAINT admin_audit_entries_change_type_ck,
    ADD CONSTRAINT admin_audit_entries_change_type_ck CHECK (change_type IN
        ('PRODUCT_PRICE', 'STOCK_ADJUSTMENT', 'ORDER_STATUS', 'ORDER_SHIPMENT', 'ACCOUNT_ROLE', 'ACCOUNT_STATUS')),
    DROP CONSTRAINT admin_audit_entries_previous_ck,
    ADD CONSTRAINT admin_audit_entries_previous_ck CHECK
        (previous_value IS NOT NULL OR change_type IN ('PRODUCT_PRICE', 'ORDER_SHIPMENT')),
    DROP CONSTRAINT admin_audit_entries_resource_match_ck,
    ADD CONSTRAINT admin_audit_entries_resource_match_ck CHECK (
        (change_type IN ('PRODUCT_PRICE', 'STOCK_ADJUSTMENT') AND resource_type = 'PRODUCT')
        OR (change_type IN ('ORDER_STATUS', 'ORDER_SHIPMENT') AND resource_type = 'ORDER')
        OR (change_type IN ('ACCOUNT_ROLE', 'ACCOUNT_STATUS') AND resource_type = 'ACCOUNT'));
