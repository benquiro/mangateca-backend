-- Feature 037 (S6): papel de cada autor en un producto (guion, dibujo o ambos).
--
-- Tabla aparte, solo para los autores con rol conocido: `product_authors` no cambia ni se reescribe, y los productos
-- existentes siguen sin rol (la API lo publica como nulo). No hay datos que migrar.
-- La clave foránea compuesta garantiza que solo un autor del producto tenga rol, y se borra con él. Es diferible
-- porque Hibernate escribe `product_authors` y esta tabla en sentencias separadas dentro de la misma transacción.

CREATE TABLE product_author_roles
(
    product_id UUID        NOT NULL,
    author_id  UUID        NOT NULL,
    role       VARCHAR(16) NOT NULL,
    CONSTRAINT product_author_roles_pk PRIMARY KEY (product_id, author_id),
    CONSTRAINT product_author_roles_member_fk FOREIGN KEY (product_id, author_id)
        REFERENCES product_authors (product_id, author_id) ON DELETE CASCADE DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT product_author_roles_role_ck CHECK (role IN ('STORY', 'ART', 'STORY_AND_ART'))
);
