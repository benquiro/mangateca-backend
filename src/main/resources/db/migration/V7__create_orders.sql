-- Feature 007-checkout-orders: ordenes, lineas congeladas, historial de estados, intentos de pago y
-- movimientos de stock originados por ordenes (data-model §1–§5, research R7, R8, R12).
-- Sin datos.

-- customer_id sin FK a users: no acopla order con identity (research R4).
CREATE TABLE orders (
    id                   UUID PRIMARY KEY,
    customer_id          UUID          NOT NULL,
    customer_email       VARCHAR(254)  NOT NULL,
    status               VARCHAR(16)   NOT NULL
        CONSTRAINT orders_status_ck
            CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'SHIPPED', 'DELIVERED', 'CANCELLED')),
    cancellation_reason  VARCHAR(10)
        CONSTRAINT orders_cancellation_reason_ck CHECK (cancellation_reason IN ('CUSTOMER', 'EXPIRED')),
    total                NUMERIC(12,0) NOT NULL CONSTRAINT orders_total_ck CHECK (total > 0),
    total_quantity       INTEGER       NOT NULL CONSTRAINT orders_total_quantity_ck CHECK (total_quantity > 0),
    ship_recipient       VARCHAR(100)  NOT NULL,
    ship_street          VARCHAR(150)  NOT NULL,
    ship_additional_info VARCHAR(150),
    ship_commune         VARCHAR(80)   NOT NULL,
    ship_region          VARCHAR(80)   NOT NULL,
    ship_phone           VARCHAR(20)   NOT NULL,
    created_at           TIMESTAMPTZ   NOT NULL,
    payment_deadline     TIMESTAMPTZ   NOT NULL,
    updated_at           TIMESTAMPTZ   NOT NULL,
    CONSTRAINT orders_cancellation_consistency_ck
        CHECK ((status = 'CANCELLED') = (cancellation_reason IS NOT NULL)),
    CONSTRAINT orders_payment_deadline_ck CHECK (payment_deadline > created_at)
);

CREATE INDEX orders_customer_created_idx ON orders (customer_id, created_at DESC, id DESC);
CREATE INDEX orders_status_created_idx ON orders (status, created_at DESC, id DESC);
CREATE INDEX orders_created_idx ON orders (created_at DESC, id DESC);
-- Expiracion de ordenes impagas (research R7).
CREATE INDEX orders_pending_deadline_idx ON orders (payment_deadline) WHERE status = 'PENDING_PAYMENT';

-- product_id sin FK a products: la linea es una copia congelada (FR-003, research R12).
CREATE TABLE order_lines (
    id         UUID PRIMARY KEY,
    order_id   UUID          NOT NULL
        CONSTRAINT order_lines_order_id_fkey REFERENCES orders (id) ON DELETE CASCADE,
    position   INTEGER       NOT NULL CONSTRAINT order_lines_position_ck CHECK (position > 0),
    product_id UUID          NOT NULL,
    title      VARCHAR(300)  NOT NULL,
    unit_price NUMERIC(12,0) NOT NULL CONSTRAINT order_lines_unit_price_ck CHECK (unit_price > 0),
    quantity   INTEGER       NOT NULL CONSTRAINT order_lines_quantity_ck CHECK (quantity BETWEEN 1 AND 10),
    subtotal   NUMERIC(12,0) NOT NULL,
    CONSTRAINT order_lines_subtotal_ck CHECK (subtotal = unit_price * quantity),
    CONSTRAINT order_lines_order_position_uk UNIQUE (order_id, position),
    CONSTRAINT order_lines_order_product_uk UNIQUE (order_id, product_id)
);

CREATE TABLE order_status_changes (
    id                  UUID PRIMARY KEY,
    order_id            UUID        NOT NULL
        CONSTRAINT order_status_changes_order_id_fkey REFERENCES orders (id) ON DELETE CASCADE,
    sequence            INTEGER     NOT NULL,
    status              VARCHAR(16) NOT NULL
        CONSTRAINT order_status_changes_status_ck
            CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'SHIPPED', 'DELIVERED', 'CANCELLED')),
    cancellation_reason VARCHAR(10)
        CONSTRAINT order_status_changes_cancellation_reason_ck
            CHECK (cancellation_reason IN ('CUSTOMER', 'EXPIRED')),
    changed_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT order_status_changes_cancellation_consistency_ck
        CHECK ((status = 'CANCELLED') = (cancellation_reason IS NOT NULL)),
    CONSTRAINT order_status_changes_order_sequence_uk UNIQUE (order_id, sequence)
);

-- Sin columnas del medio de pago: el paymentToken nunca se persiste (FR-010).
CREATE TABLE payment_attempts (
    id                UUID PRIMARY KEY,
    order_id          UUID          NOT NULL
        CONSTRAINT payment_attempts_order_id_fkey REFERENCES orders (id) ON DELETE CASCADE,
    result            VARCHAR(10)   NOT NULL CONSTRAINT payment_attempts_result_ck CHECK (result IN ('APPROVED', 'DECLINED')),
    amount            NUMERIC(12,0) NOT NULL CONSTRAINT payment_attempts_amount_ck CHECK (amount > 0),
    gateway_reference VARCHAR(64)   NOT NULL,
    attempted_at      TIMESTAMPTZ   NOT NULL
);

CREATE INDEX payment_attempts_order_idx ON payment_attempts (order_id, attempted_at);
-- Respaldo de FR-011: nunca dos pagos aprobados de la misma orden.
CREATE UNIQUE INDEX payment_attempts_one_approved_uk ON payment_attempts (order_id) WHERE result = 'APPROVED';

-- Movimientos de stock originados por ordenes (FR-022, FR-027). order_id sin FK: inventory no depende
-- del esquema de order (research R12). Los movimientos existentes son de administrador y cumplen el CHECK.
ALTER TABLE stock_movements
    ALTER COLUMN admin_id DROP NOT NULL,
    ALTER COLUMN admin_email DROP NOT NULL,
    ADD COLUMN order_id UUID,
    DROP CONSTRAINT stock_movements_reason_ck,
    ADD CONSTRAINT stock_movements_reason_ck
        CHECK (reason IN ('RESTOCK', 'CORRECTION', 'LOSS', 'ORDER', 'RELEASE')),
    ADD CONSTRAINT stock_movements_origin_ck CHECK (
        (reason IN ('RESTOCK', 'CORRECTION', 'LOSS')
            AND admin_id IS NOT NULL AND admin_email IS NOT NULL AND order_id IS NULL)
     OR (reason IN ('ORDER', 'RELEASE')
            AND admin_id IS NULL AND admin_email IS NULL AND order_id IS NOT NULL));
