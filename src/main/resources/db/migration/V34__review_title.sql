-- Feature 035 (Punto 4): título opcional en reseñas (hasta 100 caracteres tras recortar; vacío cuenta como ausente).
ALTER TABLE reviews
    ADD COLUMN title VARCHAR(100) NULL;

ALTER TABLE reviews
    ADD CONSTRAINT reviews_title_ck CHECK (title IS NULL OR (btrim(title) <> '' AND char_length(title) <= 100)) NOT VALID;

ALTER TABLE reviews
    VALIDATE CONSTRAINT reviews_title_ck;
