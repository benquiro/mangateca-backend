-- Catalog admin (004): ciclo de vida de publicacion, versionado optimista y unicidad normalizada.

ALTER TABLE products DROP CONSTRAINT products_status_check;
UPDATE products SET status = 'DRAFT' WHERE status = 'UNPUBLISHED';
ALTER TABLE products ADD CONSTRAINT products_status_ck CHECK (status IN ('DRAFT', 'PUBLISHED', 'UNPUBLISHED'));

ALTER TABLE products ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE products ADD COLUMN updated_at TIMESTAMPTZ;
UPDATE products SET updated_at = created_at;
ALTER TABLE products ALTER COLUMN updated_at SET NOT NULL;

ALTER TABLE products ADD COLUMN first_published_at TIMESTAMPTZ;
UPDATE products SET first_published_at = created_at WHERE status = 'PUBLISHED';
ALTER TABLE products ADD CONSTRAINT products_first_published_ck CHECK ((status = 'DRAFT') = (first_published_at IS NULL));

DROP INDEX products_pub_created_idx;
CREATE INDEX products_pub_first_published_idx ON products (first_published_at, id) WHERE status = 'PUBLISHED';

CREATE UNIQUE INDEX genres_name_normalized_uk ON genres (catalog_normalize(name));
CREATE UNIQUE INDEX publishers_name_normalized_uk ON publishers (catalog_normalize(name));
CREATE UNIQUE INDEX series_name_normalized_uk ON series (catalog_normalize(name));
