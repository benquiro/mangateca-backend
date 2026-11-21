-- Feature 037 (S19): `collections.position` pasa a ser única para poder mover una colección en una sola operación.
--
-- 1. Las colecciones existentes se renumeran 1..n respetando el orden público actual (position, slug): el orden
--    que ve la tienda no cambia, solo desaparecen los empates y los huecos.
-- 2. La restricción es DEFERRABLE INITIALLY IMMEDIATE: PostgreSQL la comprueba al final de cada sentencia (no fila a
--    fila), así que `UPDATE ... SET position = position + 1` puede desplazar un bloque sin chocar consigo mismo.
-- La tabla es pequeña (colecciones editoriales, decenas de filas): ambos pasos son instantáneos.

WITH ranked AS (
    SELECT id, row_number() OVER (ORDER BY position, slug) AS new_position
    FROM collections
)
UPDATE collections c
SET position = ranked.new_position
FROM ranked
WHERE c.id = ranked.id
  AND c.position <> ranked.new_position;

ALTER TABLE collections
    ADD CONSTRAINT collections_position_uk UNIQUE (position) DEFERRABLE INITIALLY IMMEDIATE;
