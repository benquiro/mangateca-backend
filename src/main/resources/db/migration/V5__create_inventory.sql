-- Feature 005-inventory: stock por producto e historial de movimientos (data-model §1–§3, research R4, R7).
-- Las FK hacia products borran en cascada el stock y el historial al eliminar un borrador (FR-012).

CREATE TABLE stock_levels (
    product_id UUID PRIMARY KEY
        CONSTRAINT stock_levels_product_id_fkey REFERENCES products (id) ON DELETE CASCADE,
    quantity   INTEGER     NOT NULL CONSTRAINT stock_levels_quantity_ck CHECK (quantity >= 0),
    version    BIGINT      NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX stock_levels_quantity_idx ON stock_levels (quantity, product_id);

-- admin_id sin FK a users: no acopla inventory con identity.
CREATE TABLE stock_movements (
    id             UUID PRIMARY KEY,
    product_id     UUID         NOT NULL
        CONSTRAINT stock_movements_product_id_fkey REFERENCES products (id) ON DELETE CASCADE,
    delta          INTEGER      NOT NULL
        CONSTRAINT stock_movements_delta_ck CHECK (delta <> 0 AND delta BETWEEN -100000 AND 100000),
    quantity_after INTEGER      NOT NULL CONSTRAINT stock_movements_quantity_after_ck CHECK (quantity_after >= 0),
    reason         VARCHAR(10)  NOT NULL
        CONSTRAINT stock_movements_reason_ck CHECK (reason IN ('RESTOCK', 'CORRECTION', 'LOSS')),
    note           VARCHAR(500),
    admin_id       UUID         NOT NULL,
    admin_email    VARCHAR(254) NOT NULL,
    stock_version  BIGINT       NOT NULL CONSTRAINT stock_movements_stock_version_ck CHECK (stock_version > 0),
    created_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT stock_movements_product_version_uk UNIQUE (product_id, stock_version)
);

-- Backfill: los productos existentes nacen con stock 0 y la fecha de creación del producto (FR-002).
INSERT INTO stock_levels (product_id, quantity, version, updated_at)
SELECT id, 0, 0, created_at FROM products;
