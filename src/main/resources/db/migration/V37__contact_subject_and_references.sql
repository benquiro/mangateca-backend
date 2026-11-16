-- Punto 5: motivos normalizados para contacto y referencias opcionales a pedido o producto.
UPDATE contact_messages
SET subject = 'OTHER'
WHERE subject NOT IN ('ORDER', 'SHIPPING', 'RETURN', 'PRODUCT', 'ACCOUNT', 'OTHER');

ALTER TABLE contact_messages
    ADD COLUMN IF NOT EXISTS order_id UUID NULL,
    ADD COLUMN IF NOT EXISTS product_id UUID NULL;

ALTER TABLE contact_messages
    DROP CONSTRAINT IF EXISTS contact_messages_subject_ck;

ALTER TABLE contact_messages
    ADD CONSTRAINT contact_messages_subject_ck
        CHECK (subject IN ('ORDER', 'SHIPPING', 'RETURN', 'PRODUCT', 'ACCOUNT', 'OTHER')) NOT VALID;

ALTER TABLE contact_messages VALIDATE CONSTRAINT contact_messages_subject_ck;

CREATE INDEX IF NOT EXISTS contact_messages_subject_created_idx ON contact_messages (subject, created_at DESC);
