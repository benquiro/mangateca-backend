-- Feature 034: proyección de métricas del catálogo, perfiles de autor y editorial, galería, colecciones
-- y índices de sugerencias. Solo creación y ampliación; ninguna migración aplicada se modifica.

-- Proyección del catálogo (R1): cada módulo dueño del dato escribe solo su columna.
CREATE TABLE product_metrics (
    product_id         UUID        NOT NULL,
    in_stock           BOOLEAN     NOT NULL DEFAULT false,
    units_sold_30d     INTEGER     NOT NULL DEFAULT 0,
    sales_refreshed_at TIMESTAMPTZ,
    rating_count       INTEGER     NOT NULL DEFAULT 0,
    rating_sum         INTEGER     NOT NULL DEFAULT 0,
    CONSTRAINT product_metrics_pk PRIMARY KEY (product_id),
    CONSTRAINT product_metrics_product_fk FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE CASCADE,
    CONSTRAINT product_metrics_units_ck CHECK (units_sold_30d >= 0),
    CONSTRAINT product_metrics_rating_count_ck CHECK (rating_count >= 0),
    CONSTRAINT product_metrics_rating_sum_ck CHECK (rating_sum >= 0 AND rating_sum <= 5 * rating_count)
);

-- Backfill: stock actual, reseñas VISIBLE y unidades de pedidos pagados en los últimos 30 días
-- (mismo criterio que OrderReportRepository: fecha de la fila PAID del historial de estados).
INSERT INTO product_metrics (product_id, in_stock, units_sold_30d, sales_refreshed_at, rating_count, rating_sum)
SELECT p.id,
       COALESCE(s.quantity > 0, false),
       COALESCE(u.units, 0),
       now(),
       COALESCE(r.rating_count, 0),
       COALESCE(r.rating_sum, 0)
  FROM products p
  LEFT JOIN stock_levels s ON s.product_id = p.id
  LEFT JOIN (SELECT ol.product_id, sum(ol.quantity)::integer AS units
               FROM order_lines ol
               JOIN orders o ON o.id = ol.order_id
               JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
              WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
                AND c.changed_at >= now() - interval '30 days'
              GROUP BY ol.product_id) u ON u.product_id = p.id
  LEFT JOIN (SELECT product_id, count(*)::integer AS rating_count, sum(rating)::integer AS rating_sum
               FROM reviews
              WHERE status = 'VISIBLE'
              GROUP BY product_id) r ON r.product_id = p.id;

-- Fichas de autor y editorial (perfil opcional).
ALTER TABLE authors
    ADD COLUMN biography TEXT,
    ADD COLUMN image_url VARCHAR(2048),
    ADD CONSTRAINT authors_biography_ck CHECK (biography IS NULL OR char_length(biography) <= 2000),
    ADD CONSTRAINT authors_image_url_ck CHECK (image_url IS NULL OR image_url ~ '^https://\S+$');

ALTER TABLE publishers
    ADD COLUMN description TEXT,
    ADD COLUMN image_url VARCHAR(2048),
    ADD CONSTRAINT publishers_description_ck CHECK (description IS NULL OR char_length(description) <= 2000),
    ADD CONSTRAINT publishers_image_url_ck CHECK (image_url IS NULL OR image_url ~ '^https://\S+$');

-- Galería de imágenes (máximo 10 por producto).
CREATE TABLE product_images (
    product_id UUID          NOT NULL,
    position   SMALLINT      NOT NULL,
    url        VARCHAR(2048) NOT NULL,
    alt_text   VARCHAR(300)  NOT NULL,
    CONSTRAINT product_images_pk PRIMARY KEY (product_id, position),
    CONSTRAINT product_images_product_fk FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE CASCADE,
    CONSTRAINT product_images_position_ck CHECK (position BETWEEN 0 AND 9),
    CONSTRAINT product_images_url_ck CHECK (url ~ '^https://\S+$'),
    CONSTRAINT product_images_alt_text_ck CHECK (btrim(alt_text) <> '')
);

-- Colecciones curadas.
CREATE TABLE collections (
    id          UUID         NOT NULL,
    slug        VARCHAR(80)  NOT NULL,
    title       VARCHAR(150) NOT NULL,
    description TEXT,
    image_url   VARCHAR(2048),
    position    INTEGER      NOT NULL,
    status      VARCHAR(16)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT collections_pk PRIMARY KEY (id),
    CONSTRAINT collections_slug_uk UNIQUE (slug),
    CONSTRAINT collections_slug_ck CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT collections_title_ck CHECK (btrim(title) <> ''),
    CONSTRAINT collections_description_ck CHECK (description IS NULL OR char_length(description) <= 2000),
    CONSTRAINT collections_image_url_ck CHECK (image_url IS NULL OR image_url ~ '^https://\S+$'),
    CONSTRAINT collections_position_ck CHECK (position >= 0),
    CONSTRAINT collections_status_ck CHECK (status IN ('DRAFT', 'PUBLISHED'))
);

CREATE INDEX collections_status_position_idx ON collections (status, position, slug);

CREATE TABLE collection_products (
    collection_id UUID     NOT NULL,
    product_id    UUID     NOT NULL,
    position      SMALLINT NOT NULL,
    CONSTRAINT collection_products_pk PRIMARY KEY (collection_id, product_id),
    CONSTRAINT collection_products_collection_fk FOREIGN KEY (collection_id) REFERENCES collections (id) ON DELETE CASCADE,
    CONSTRAINT collection_products_product_fk FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE CASCADE,
    CONSTRAINT collection_products_position_ck CHECK (position BETWEEN 0 AND 49),
    CONSTRAINT collection_products_position_uk UNIQUE (collection_id, position)
);

CREATE INDEX collection_products_product_idx ON collection_products (product_id);

-- Sugerencias por prefijo de palabra (R7). Sin CONCURRENTLY: la construcción bloquea las escrituras de estas tablas,
-- aceptable mientras sean pequeñas; con tablas grandes iría en una migración propia con executeInTransaction=false.
CREATE INDEX products_title_fts_idx ON products USING GIN (to_tsvector('simple', catalog_normalize(title)));
CREATE INDEX authors_name_fts_idx ON authors USING GIN (to_tsvector('simple', catalog_normalize(name)));
CREATE INDEX series_name_fts_idx ON series USING GIN (to_tsvector('simple', catalog_normalize(name)));
