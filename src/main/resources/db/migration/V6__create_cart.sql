-- Feature 006-shopping-cart: un carrito por cliente y sus lineas (data-model §1, research R8, R11).
-- Sin precio, titulo, total ni estado: se derivan del catalogo y del inventario en cada consulta.

-- customer_id sin FK a users: no acopla cart con identity (research R4).
CREATE TABLE carts (
    id          UUID PRIMARY KEY,
    customer_id UUID        NOT NULL CONSTRAINT carts_customer_id_uk UNIQUE,
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL
);

CREATE TABLE cart_items (
    id         UUID PRIMARY KEY,
    cart_id    UUID        NOT NULL
        CONSTRAINT cart_items_cart_id_fkey REFERENCES carts (id) ON DELETE CASCADE,
    product_id UUID        NOT NULL
        CONSTRAINT cart_items_product_id_fkey REFERENCES products (id) ON DELETE CASCADE,
    quantity   INTEGER     NOT NULL CONSTRAINT cart_items_quantity_ck CHECK (quantity BETWEEN 1 AND 10),
    position   INTEGER     NOT NULL CONSTRAINT cart_items_position_ck CHECK (position > 0),
    added_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT cart_items_cart_product_uk UNIQUE (cart_id, product_id),
    CONSTRAINT cart_items_cart_position_uk UNIQUE (cart_id, position)
);

-- La cascada desde products no recorre la tabla completa.
CREATE INDEX cart_items_product_id_idx ON cart_items (product_id);
