-- Feature 034 (US11): solicitudes de devolución de pedidos entregados. El reembolso de la devolución vive en la propia
-- solicitud (no en refunds, que admite uno por pedido). La reposición de stock usa el motivo nuevo RETURN con order_id.
CREATE TABLE return_requests (
    id                       UUID          PRIMARY KEY,
    order_id                 UUID          NOT NULL
        CONSTRAINT return_requests_order_id_fkey REFERENCES orders (id) ON DELETE RESTRICT,
    customer_id              UUID          NOT NULL,
    reason                   VARCHAR(24)   NOT NULL,
    customer_comment         VARCHAR(1000) NULL,
    status                   VARCHAR(16)   NOT NULL,
    admin_comment            VARCHAR(1000) NULL,
    refund_amount            NUMERIC(12,0) NOT NULL,
    refund_gateway_reference VARCHAR(64)   NULL,
    refund_failure_count     SMALLINT      NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ   NOT NULL,
    decided_at               TIMESTAMPTZ   NULL,
    received_at              TIMESTAMPTZ   NULL,
    refunded_at              TIMESTAMPTZ   NULL,
    updated_at               TIMESTAMPTZ   NOT NULL,
    version                  BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT return_requests_reason_ck CHECK (reason IN ('DAMAGED', 'WRONG_ITEM', 'NOT_AS_DESCRIBED', 'CHANGED_MIND')),
    CONSTRAINT return_requests_status_ck CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'REFUNDED', 'REFUND_FAILED')),
    CONSTRAINT return_requests_refund_amount_ck CHECK (refund_amount > 0),
    CONSTRAINT return_requests_failure_count_ck CHECK (refund_failure_count >= 0),
    CONSTRAINT return_requests_rejected_comment_ck CHECK (
        status <> 'REJECTED' OR (admin_comment IS NOT NULL AND btrim(admin_comment) <> '')),
    CONSTRAINT return_requests_refunded_ck CHECK (
        status <> 'REFUNDED' OR (refund_gateway_reference IS NOT NULL AND refunded_at IS NOT NULL)),
    CONSTRAINT return_requests_decided_ck CHECK (status = 'PENDING' OR decided_at IS NOT NULL)
);

CREATE INDEX return_requests_order_idx ON return_requests (order_id);
-- Listado de administración: por estado, la más reciente primero.
CREATE INDEX return_requests_status_created_idx ON return_requests (status, created_at DESC, id);

CREATE TABLE return_request_lines (
    return_request_id UUID     NOT NULL
        CONSTRAINT return_request_lines_request_fkey REFERENCES return_requests (id) ON DELETE CASCADE,
    order_line_id     UUID     NOT NULL
        CONSTRAINT return_request_lines_order_line_fkey REFERENCES order_lines (id) ON DELETE RESTRICT,
    quantity          SMALLINT NOT NULL CONSTRAINT return_request_lines_quantity_ck CHECK (quantity > 0),
    PRIMARY KEY (return_request_id, order_line_id)
);

CREATE INDEX return_request_lines_order_line_idx ON return_request_lines (order_line_id);

-- Motivo de movimiento RETURN (reposición tras reembolso): siempre con order_id y sin administrador, como ORDER y RELEASE.
-- stock_movements crece con cada pedido: las constraints se añaden NOT VALID y se validan en V33, sin bloquear escrituras.
ALTER TABLE stock_movements
    DROP CONSTRAINT stock_movements_reason_ck,
    DROP CONSTRAINT stock_movements_origin_ck,
    ADD CONSTRAINT stock_movements_reason_ck
        CHECK (reason IN ('RESTOCK', 'CORRECTION', 'LOSS', 'ORDER', 'RELEASE', 'RETURN')) NOT VALID,
    ADD CONSTRAINT stock_movements_origin_ck CHECK (
        (reason IN ('RESTOCK', 'CORRECTION', 'LOSS')
            AND admin_id IS NOT NULL AND admin_email IS NOT NULL AND order_id IS NULL)
     OR (reason IN ('ORDER', 'RELEASE', 'RETURN')
            AND admin_id IS NULL AND admin_email IS NULL AND order_id IS NOT NULL)) NOT VALID;
