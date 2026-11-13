-- Feature 024: lista de deseos y avisos de vuelta de stock (data-model, research R4/R8/R10).
-- R4: el aviso se genera tras el commit del ajuste; la unica (customer_id, product_id, stock_version) hace
--     idempotente cada reintento del evento StockReplenished.
-- R8: el limite de 100 elementos lo serializa la aplicacion (bloqueo consultivo por cliente); la PK impide duplicados.
-- R10: sin claves foraneas: el producto (catalog) y el cliente (identity) pertenecen a otros modulos.
CREATE TABLE wishlist_items (
    customer_id UUID        NOT NULL,
    product_id  UUID        NOT NULL,
    added_at    TIMESTAMPTZ NOT NULL,
    CONSTRAINT wishlist_items_pk PRIMARY KEY (customer_id, product_id)
);

-- Pagina de la lista del cliente, de la mas reciente a la mas antigua.
CREATE INDEX wishlist_items_customer_added_idx ON wishlist_items (customer_id, added_at DESC, product_id DESC);
-- Generacion de avisos: clientes que desean un producto.
CREATE INDEX wishlist_items_product_idx ON wishlist_items (product_id);

CREATE TABLE restock_alerts (
    id            UUID        NOT NULL,
    customer_id   UUID        NOT NULL,
    product_id    UUID        NOT NULL,
    stock_version BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    read          BOOLEAN     NOT NULL,
    CONSTRAINT restock_alerts_pk PRIMARY KEY (id),
    CONSTRAINT restock_alerts_customer_product_version_uk UNIQUE (customer_id, product_id, stock_version),
    CONSTRAINT restock_alerts_stock_version_ck CHECK (stock_version >= 1)
);

-- Pagina de avisos del cliente, del mas reciente al mas antiguo.
CREATE INDEX restock_alerts_customer_created_idx ON restock_alerts (customer_id, created_at DESC, id DESC);
-- Recuento de avisos sin leer.
CREATE INDEX restock_alerts_customer_unread_idx ON restock_alerts (customer_id) WHERE NOT read;
