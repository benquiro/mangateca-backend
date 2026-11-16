-- Feature 034 (US5): ofertas de productos con vigencia exacta [starts_at, ends_at). Solo creación.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE product_offers (
    id             UUID          NOT NULL,
    product_id     UUID          NOT NULL,
    sale_price     NUMERIC(12,0) NOT NULL,
    previous_price NUMERIC(12,0) NOT NULL,
    starts_at      TIMESTAMPTZ   NOT NULL,
    ends_at        TIMESTAMPTZ   NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL,
    version        BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT product_offers_pk PRIMARY KEY (id),
    CONSTRAINT product_offers_product_fk FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE CASCADE,
    CONSTRAINT product_offers_sale_price_ck CHECK (sale_price > 0),
    CONSTRAINT product_offers_previous_price_ck CHECK (previous_price > sale_price),
    CONSTRAINT product_offers_period_ck CHECK (ends_at > starts_at),
    -- Un producto no puede tener dos ofertas con periodos que se solapan (respaldo de la comprobación de aplicación).
    CONSTRAINT product_offers_no_overlap EXCLUDE USING gist (product_id WITH =,
        tstzrange(starts_at, ends_at, '[)') WITH &&)
);

CREATE INDEX product_offers_product_idx ON product_offers (product_id);
