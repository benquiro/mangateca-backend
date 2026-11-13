-- Feature 025: revisión de índices contra las consultas reales (research R11, docs/performance.md §5).
-- Evidencia: EXPLAIN (ANALYZE, BUFFERS) sobre el volumen de carga (10.500 productos, 100.000 reseñas) y
-- pg_stat_statements tras una ejecución de la prueba de carga. Solo índices; nunca claves primarias ni únicas.

-- products.publisher_id solo estaba indexado para los publicados. La administración filtra por editorial sin filtrar
-- por estado y borrar una editorial comprueba si algún producto la usa (existsByPublisherId y la clave foránea):
-- ambas recorrían toda la tabla (10.500 filas, 310 páginas). El índice completo sirve a esas consultas y al listado
-- público por editorial (mismo plan y tiempo que el parcial), así que sustituye al parcial.
DROP INDEX products_pub_publisher_idx;
CREATE INDEX products_publisher_idx ON products (publisher_id);

-- Listado de administración filtrado por estado (borradores o despublicados, ~2 % de la tabla), ordenado por fecha
-- de creación: recorría toda la tabla y ordenaba (310 páginas); con el índice, 4 páginas y sin ordenar.
CREATE INDEX products_status_created_idx ON products (status, created_at DESC, id DESC);

-- La clave foránea refresh_tokens.replaced_by no tenía índice: cada borrado de un token (en cascada al borrar un
-- usuario) recorre toda la tabla, que crece con cada inicio de sesión. Parcial: solo los tokens ya reemplazados.
CREATE INDEX refresh_tokens_replaced_by_idx ON refresh_tokens (replaced_by) WHERE replaced_by IS NOT NULL;

-- Moderación de reseñas filtrada por estado OCULTA (pocas de muchas): recorría las 100.000 reseñas (1.437 páginas,
-- 8 ms); con el índice parcial lee las 20 primeras.
CREATE INDEX reviews_hidden_created_idx ON reviews (created_at DESC, id DESC) WHERE status = 'HIDDEN';
