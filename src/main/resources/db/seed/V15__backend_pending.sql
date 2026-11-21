-- Feature 037 (seed) V15: mejoras de backend-pendiente.md.
-- «Próximo lanzamiento» (…3001, publicación dentro de 20 días) pasa a ser el tomo 1 de la serie «Crónicas del Alba»:
-- su ficha de serie anuncia ese tomo en `nextVolume.productId`.

INSERT INTO series (id, name, description) VALUES
  ('5eed0000-0004-4000-8000-000000000020', 'Crónicas del Alba',
   'Saga de aventuras cuyo primer tomo llega a las librerías dentro de las próximas semanas.');

UPDATE products
SET series_id = '5eed0000-0004-4000-8000-000000000020', volume_number = 1
WHERE id = '5eed0000-0005-4000-8000-000000003001' AND series_id IS NULL;

-- Papel de los autores (V40): un autor que escribe y dibuja, y un producto con guionista y dibujante distintos.
-- El resto de los productos queda sin rol (la API lo publica como nulo).
INSERT INTO product_author_roles (product_id, author_id, role) VALUES
  ('5eed0000-0005-4000-8000-000000000003', '5eed0000-0002-4000-8000-000000000003', 'STORY_AND_ART'),
  ('5eed0000-0005-4000-8000-000000000024', '5eed0000-0002-4000-8000-000000000025', 'STORY'),
  ('5eed0000-0005-4000-8000-000000000024', '5eed0000-0002-4000-8000-000000000026', 'ART');

SELECT seed.assert_invariants();
