-- Volumen de la prueba de carga (feature 025, data-model §5, FR-014). Se ejecuta DESPUES de que la app haya
-- arrancado contra la base de carga (Flyway V1..V14 ya aplicado, sin semilla) y antes de cualquier lectura:
--
--   docker compose -f load-test/compose.yaml exec -T postgres \
--     psql -v ON_ERROR_STOP=1 -U mangateca -d mangateca < load-test/data/load-data.sql
--
-- Todo en una transaccion; aborta si algun recuento final difiere. Los IDs son deterministas, para que la
-- simulacion los calcule sin consultar:
--   producto n   -> md5('load:product:' || n)::uuid         (n = 1..10500; 1..10000 publicados, 1..20 escasos)
--   cliente n    -> md5('load:customer:' || n)::uuid        (email load-customer-NNNN@example.com, NNNN = n a 4 digitos)
--   serie n      -> md5('load:series:' || n)::uuid          (n = 1..1000; todas con 6 volumenes publicados)
--
-- Vocabulario de titulos (200 palabras, 4 letras): palabra(i) = c1[i % 10] || v[(i / 10) % 5] || c2[(i / 50) % 4] || 'a'
-- con c1 = bdgkmnrstz, v = aeiou, c2 = lnrs. La simulacion usa la misma formula (CatalogAndPurchaseSimulation).
--
-- Desviacion de data-model §5: el stock inicial es de 100.000 unidades (no 1.000.000) porque
-- stock_movements_delta_ck limita cada movimiento a +-100.000 y cantidad = suma de movimientos.

BEGIN;

CREATE TEMP TABLE load_vocabulary ON COMMIT DROP AS
SELECT i,
       substr('bdgkmnrstz', (i % 10) + 1, 1) || substr('aeiou', ((i / 10) % 5) + 1, 1)
           || substr('lnrs', ((i / 50) % 4) + 1, 1) || 'a' AS word
FROM generate_series(0, 199) AS i;

-- Editoriales, generos, autores y series -----------------------------------------------------------------
INSERT INTO publishers (id, name)
SELECT md5('load:publisher:' || n)::uuid, 'Editorial de carga ' || lpad(n::text, 3, '0')
FROM generate_series(1, 50) AS n;

INSERT INTO genres (id, name)
SELECT md5('load:genre:' || n)::uuid, 'Genero de carga ' || lpad(n::text, 2, '0')
FROM generate_series(1, 30) AS n;

INSERT INTO authors (id, name)
SELECT md5('load:author:' || n)::uuid, 'Autor de carga ' || lpad(n::text, 4, '0')
FROM generate_series(1, 2000) AS n;

INSERT INTO series (id, name, description)
SELECT md5('load:series:' || n)::uuid, 'Serie de carga ' || lpad(n::text, 4, '0'),
       'Serie generada para la prueba de carga numero ' || n
FROM generate_series(1, 1000) AS n;

-- Productos -----------------------------------------------------------------------------------------------
-- 1..10000 publicados; 10001..10500 en borrador (pares) o despublicados (impares). El 60 % de los publicados
-- (n % 5 < 3) va en una serie: el r-esimo producto con serie es el volumen ((r-1)/1000)+1 de la serie
-- ((r-1)%1000)+1, asi cada una de las 1.000 series tiene 6 volumenes publicados y (serie, volumen) es unico.
INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count, publication_date,
                      cover_url, publisher_id, series_id, volume_number, created_at, version, updated_at,
                      first_published_at)
SELECT md5('load:product:' || p.n)::uuid,
       (ARRAY['MANGA', 'MANGA', 'MANGA', 'LIBRO', 'COMIC'])[(p.n % 5) + 1],
       p.status,
       initcap(w1.word) || ' ' || initcap(w2.word),
       'Sinopsis de carga del producto ' || p.n,
       5000 + (p.n % 40) * 500,
       NULL,
       'es',
       100 + (p.n % 300),
       date '2020-01-01' + (p.n % 2000),
       'https://covers.example.com/load/' || p.n || '.jpg',
       md5('load:publisher:' || ((p.n % 50) + 1))::uuid,
       CASE WHEN p.series_rank IS NOT NULL THEN md5('load:series:' || (((p.series_rank - 1) % 1000) + 1))::uuid END,
       CASE WHEN p.series_rank IS NOT NULL THEN ((p.series_rank - 1) / 1000) + 1 END,
       p.published_at - interval '2 days',
       0,
       p.published_at - interval '2 days',
       CASE WHEN p.status = 'DRAFT' THEN NULL ELSE p.published_at END
FROM (SELECT n,
             CASE WHEN n <= 10000 THEN 'PUBLISHED' WHEN n % 2 = 0 THEN 'DRAFT' ELSE 'UNPUBLISHED' END AS status,
             now() - (n % 900) * interval '1 day' - (n % 1440) * interval '1 minute' AS published_at,
             CASE WHEN n <= 10000 AND n % 5 < 3
                  THEN count(*) FILTER (WHERE n <= 10000 AND n % 5 < 3) OVER (ORDER BY n) END AS series_rank
      FROM generate_series(1, 10500) AS n) AS p
JOIN load_vocabulary w1 ON w1.i = (p.n - 1) % 200
JOIN load_vocabulary w2 ON w2.i = ((p.n - 1) / 200) % 200;

-- Autores y generos de cada producto (UNION descarta el par repetido que violaria la clave primaria).
INSERT INTO product_authors (product_id, author_id)
SELECT md5('load:product:' || n)::uuid, md5('load:author:' || a)::uuid
FROM (SELECT n, ((n - 1) % 2000) + 1 AS a FROM generate_series(1, 10500) AS n
      UNION
      SELECT n, ((n * 7) % 2000) + 1 FROM generate_series(1, 10500) AS n WHERE n % 3 = 0) AS pairs;

INSERT INTO product_genres (product_id, genre_id)
SELECT md5('load:product:' || n)::uuid, md5('load:genre:' || g)::uuid
FROM (SELECT n, (n % 30) + 1 AS g FROM generate_series(1, 10500) AS n
      UNION
      SELECT n, ((n / 3) % 30) + 1 FROM generate_series(1, 10500) AS n WHERE n % 2 = 0
      UNION
      SELECT n, ((n / 7) % 30) + 1 FROM generate_series(1, 10500) AS n WHERE n % 5 = 0) AS pairs;

-- Stock: un nivel y un movimiento inicial por producto (cantidad = suma de movimientos). Productos 1..20 "escasos".
INSERT INTO stock_levels (product_id, quantity, version, updated_at)
SELECT md5('load:product:' || n)::uuid, CASE WHEN n <= 20 THEN 5 ELSE 100000 END, 1, now()
FROM generate_series(1, 10500) AS n
ON CONFLICT (product_id) DO UPDATE SET quantity = EXCLUDED.quantity, version = EXCLUDED.version,
                                       updated_at = EXCLUDED.updated_at;

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id, admin_email,
                             stock_version, created_at)
SELECT md5('load:movement:' || n)::uuid, md5('load:product:' || n)::uuid,
       CASE WHEN n <= 20 THEN 5 ELSE 100000 END, CASE WHEN n <= 20 THEN 5 ELSE 100000 END,
       'RESTOCK', NULL, md5('load:admin')::uuid, 'load-admin@example.com', 1, now()
FROM generate_series(1, 10500) AS n;

-- Clientes (contrasena de la semilla, Mangateca2026!, mismo hash) con una direccion por defecto -------------
INSERT INTO users (id, email, display_name, password_hash, role, enabled, phone, created_at, updated_at)
SELECT md5('load:customer:' || n)::uuid, 'load-customer-' || lpad(n::text, 4, '0') || '@example.com',
       'Cliente de carga ' || lpad(n::text, 4, '0'),
       '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true,
       '+56911' || lpad(n::text, 6, '0'), now() - interval '60 days', now() - interval '60 days'
FROM generate_series(1, 2000) AS n;

INSERT INTO shipping_addresses (id, user_id, recipient, phone, street, complement, commune, region, postal_code,
                                is_default, created_at, updated_at)
SELECT md5('load:address:' || n)::uuid, md5('load:customer:' || n)::uuid,
       'Cliente de carga ' || lpad(n::text, 4, '0'), '+56911' || lpad(n::text, 6, '0'),
       'Calle de carga ' || n, NULL, 'Santiago', 'RM', '8320000', true,
       now() - interval '60 days', now() - interval '60 days'
FROM generate_series(1, 2000) AS n;

-- Resenas visibles: 20 por producto en los productos 1..5000 (100.000 en total). Los autores son clientes de
-- carga; k * 101 es inyectivo modulo 2.000, asi no se repite (autor, producto).
INSERT INTO reviews (id, product_id, author_id, rating, comment, status, created_at)
SELECT md5('load:review:' || p || ':' || k)::uuid, md5('load:product:' || p)::uuid,
       md5('load:customer:' || (((p * 37 + k * 101) % 2000) + 1))::uuid, ((p + k) % 5) + 1,
       CASE WHEN k % 2 = 0 THEN 'Resena de carga ' || k END, 'VISIBLE',
       now() - (p % 300) * interval '1 hour' - k * interval '1 minute'
FROM generate_series(1, 5000) AS p CROSS JOIN generate_series(0, 19) AS k;

-- Recuentos esperados --------------------------------------------------------------------------------------
DO $$
DECLARE
    expected CONSTANT jsonb := '{"products_published": 10000, "products_unpublished": 500, "authors": 2000,
        "genres": 30, "publishers": 50, "series": 1000, "customers": 2000, "reviews": 100000,
        "stock_levels": 10500, "scarce": 20}';
    actual jsonb;
    key text;
BEGIN
    actual := jsonb_build_object(
        'products_published', (SELECT count(*) FROM products WHERE status = 'PUBLISHED'),
        'products_unpublished', (SELECT count(*) FROM products WHERE status <> 'PUBLISHED'),
        'authors', (SELECT count(*) FROM authors),
        'genres', (SELECT count(*) FROM genres),
        'publishers', (SELECT count(*) FROM publishers),
        'series', (SELECT count(*) FROM series),
        'customers', (SELECT count(*) FROM users WHERE role = 'CUSTOMER'),
        'reviews', (SELECT count(*) FROM reviews WHERE status = 'VISIBLE'),
        'stock_levels', (SELECT count(*) FROM stock_levels),
        'scarce', (SELECT count(*) FROM stock_levels WHERE quantity = 5));
    FOR key IN SELECT jsonb_object_keys(expected) LOOP
        IF actual -> key <> expected -> key THEN
            RAISE EXCEPTION 'Recuento inesperado de %: esperado %, actual %', key, expected -> key, actual -> key;
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM stock_levels s
               WHERE s.quantity <> (SELECT sum(delta) FROM stock_movements m WHERE m.product_id = s.product_id)) THEN
        RAISE EXCEPTION 'cantidad <> suma de movimientos en algun producto';
    END IF;
    IF (SELECT min(c) FROM (SELECT count(*) AS c FROM products WHERE status = 'PUBLISHED' AND series_id IS NOT NULL
                            GROUP BY series_id) AS per_series) < 3 THEN
        RAISE EXCEPTION 'Hay series con menos de 3 volumenes publicados';
    END IF;
END
$$;

COMMIT;
