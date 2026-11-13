-- Feature 023: reseñas de compra verificada (data-model, research R13).
-- Sin claves foráneas: el producto (catalog), el autor y el administrador (identity) pertenecen a
-- otros módulos, y las lecturas cruzadas pasan por sus fachadas públicas.
CREATE TABLE reviews (
    id            UUID          NOT NULL,
    product_id    UUID          NOT NULL,
    author_id     UUID          NOT NULL,
    rating        SMALLINT      NOT NULL,
    comment       VARCHAR(2000),
    status        VARCHAR(16)   NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL,
    edited_at     TIMESTAMPTZ,
    hidden_reason VARCHAR(500),
    hidden_by     UUID,
    hidden_at     TIMESTAMPTZ,
    CONSTRAINT reviews_pk PRIMARY KEY (id),
    CONSTRAINT reviews_rating_ck CHECK (rating BETWEEN 1 AND 5),
    CONSTRAINT reviews_comment_ck CHECK (comment IS NULL OR btrim(comment) <> ''),
    CONSTRAINT reviews_status_ck CHECK (status IN ('VISIBLE', 'HIDDEN')),
    CONSTRAINT reviews_hidden_consistency_ck CHECK (
        (status = 'HIDDEN'
            AND hidden_reason IS NOT NULL AND hidden_by IS NOT NULL AND hidden_at IS NOT NULL)
        OR (status = 'VISIBLE'
            AND hidden_reason IS NULL AND hidden_by IS NULL AND hidden_at IS NULL)),
    CONSTRAINT reviews_edited_after_created_ck CHECK (edited_at IS NULL OR edited_at >= created_at),
    CONSTRAINT reviews_author_product_uk UNIQUE (author_id, product_id)
);

-- Lista pública por producto, de la más reciente a la más antigua.
CREATE INDEX reviews_product_created_idx ON reviews (product_id, created_at DESC, id DESC);
-- Resumen de calificaciones: solo reseñas visibles, agrupadas por producto y estrellas.
CREATE INDEX reviews_product_rating_visible_idx ON reviews (product_id, rating)
    WHERE status = 'VISIBLE';
-- Listado de moderación sin filtro de producto.
CREATE INDEX reviews_created_idx ON reviews (created_at DESC, id DESC);
