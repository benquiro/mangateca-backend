-- Feature 035 (Punto 7): cantidad exacta de stock en la proyección product_metrics para listado y orden administrativo.
ALTER TABLE product_metrics
    ADD COLUMN stock_quantity INTEGER NOT NULL DEFAULT 0;

UPDATE product_metrics pm
SET stock_quantity = sl.quantity
FROM stock_levels sl
WHERE sl.product_id = pm.product_id;

ALTER TABLE product_metrics
    ADD CONSTRAINT product_metrics_stock_quantity_ck CHECK (stock_quantity >= 0) NOT VALID;

ALTER TABLE product_metrics
    VALIDATE CONSTRAINT product_metrics_stock_quantity_ck;
