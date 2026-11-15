-- Feature 031 (seed) V12: escenarios de búsqueda de catálogo por relevancia (niveles 2..8), contenido (sinopsis y
-- serie) y tolerancia a errores de escritura (FR-013).
-- Productos publicados (2001..2010):
--   2001 Monster                       (nivel 2 para `monster`)
--   2002 Monster Hunter Stories        (nivel 3)
--   2003 El pequeño Monster            (nivel 4, palabra completa no inicial)
--   2004 Little Monsters               (nivel 5, fragmento)
--   2005 La casa del lago              (nivel 6, autor Monsterini)
--   2006 Granja de leyendas            (nivel 7, serie Monster Rancher)
--   2007 Noches de feria               (nivel 8, palabra «monster» solo en la sinopsis)
--   2008 Mar abierto                   («piratas» solo en la sinopsis)
--   2009 La saga de Freezer            (serie «Dragon Ball», sin el nombre de la serie en título/sinopsis)
--   2010 Alba sobre la cordillera      («mañana» en sinopsis, sin «ana» como palabra completa ni en título/autor)
-- Fechas dentro de los 120 días previos (119 días) y fechas de publicación anteriores a 2011 para conservar el orden de
-- los ejemplos de catálogo existentes.

INSERT INTO authors (id, name) VALUES
  ('5eed0000-0002-4000-8000-000000002001', 'Monsterini');

INSERT INTO series (id, name, description) VALUES
  ('5eed0000-0004-4000-8000-000000002001', 'Monster Rancher', 'Competencias fantásticas con criaturas invocadas a partir de discos antiguos.'),
  ('5eed0000-0004-4000-8000-000000002002', 'Dragon Ball', 'La búsqueda de las siete esferas mágicas y grandes torneos de artes marciales.');

INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count, publication_date,
                      cover_url, publisher_id, series_id, volume_number, created_at, updated_at, version,
                      first_published_at)
VALUES
  ('5eed0000-0005-4000-8000-000000002001', 'MANGA', 'PUBLISHED', 'Monster',
   'Un joven neurocirujano descubre que una decisión ética del pasado lo vincula con una oscura conspiración en Europa.',
   14990, '9790000002005', 'es', 420, DATE '1994-12-05', 'https://covers.openlibrary.org/b/isbn/9781593070205-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', NULL, NULL,
   now() - interval '172090 minutes', now() - interval '172090 minutes', 0, now() - interval '172090 minutes'),
  ('5eed0000-0005-4000-8000-000000002002', 'MANGA', 'PUBLISHED', 'Monster Hunter Stories',
   'Un joven jinete recorre aldeas y desiertos junto a su compañero alado para salvar su mundo de una plaga misteriosa.',
   11990, '9790000002012', 'es', 192, DATE '2010-10-08', 'https://covers.openlibrary.org/b/isbn/9781569319017-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', NULL, NULL,
   now() - interval '172080 minutes', now() - interval '172080 minutes', 0, now() - interval '172080 minutes'),
  ('5eed0000-0005-4000-8000-000000002003', 'LIBRO', 'PUBLISHED', 'El pequeño Monster',
   'Relato ilustrado sobre una criatura amigable que aprende a convivir en una ciudad llena de inventos.',
   10990, '9790000002029', 'es', 168, DATE '2008-04-12', 'https://covers.openlibrary.org/b/isbn/9780060883287-L.jpg',
   '5eed0000-0001-4000-8000-000000000002', NULL, NULL,
   now() - interval '172070 minutes', now() - interval '172070 minutes', 0, now() - interval '172070 minutes'),
  ('5eed0000-0005-4000-8000-000000002004', 'COMIC', 'PUBLISHED', 'Little Monsters',
   'Vampiros infantiles deambulan por una ciudad abandonada buscando comprender el pasado humano.',
   13990, '9790000002036', 'en', 144, DATE '2009-03-02', 'https://covers.openlibrary.org/b/isbn/9781607066019-L.jpg',
   '5eed0000-0001-4000-8000-000000000006', NULL, NULL,
   now() - interval '172060 minutes', now() - interval '172060 minutes', 0, now() - interval '172060 minutes'),
  ('5eed0000-0005-4000-8000-000000002005', 'LIBRO', 'PUBLISHED', 'La casa del lago',
   'Una correspondencia inesperada entre dos desconocidos revela un secreto oculto bajo el muelle de madera.',
   12990, '9790000002043', 'es', 240, DATE '2007-09-10', 'https://covers.openlibrary.org/b/isbn/9780141439518-L.jpg',
   '5eed0000-0001-4000-8000-000000000002', NULL, NULL,
   now() - interval '172050 minutes', now() - interval '172050 minutes', 0, now() - interval '172050 minutes'),
  ('5eed0000-0005-4000-8000-000000002006', 'MANGA', 'PUBLISHED', 'Granja de leyendas',
   'Un entrenador debutante participa en torneos regionales mientras reconstruye una antigua aldea agrícola.',
   11990, '9790000002050', 'es', 184, DATE '2000-05-18', 'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', '5eed0000-0004-4000-8000-000000002001', 1,
   now() - interval '172040 minutes', now() - interval '172040 minutes', 0, now() - interval '172040 minutes'),
  ('5eed0000-0005-4000-8000-000000002007', 'LIBRO', 'PUBLISHED', 'Noches de feria',
   'Cuentos nocturnos alrededor de un circo ambulante donde un antiguo monster vigila la entrada principal.',
   11990, '9790000002067', 'es', 210, DATE '2006-10-31', 'https://covers.openlibrary.org/b/isbn/9780486282114-L.jpg',
   '5eed0000-0001-4000-8000-000000000001', NULL, NULL,
   now() - interval '172030 minutes', now() - interval '172030 minutes', 0, now() - interval '172030 minutes'),
  ('5eed0000-0005-4000-8000-000000002008', 'LIBRO', 'PUBLISHED', 'Mar abierto',
   'Crónica de navegantes que enfrentan tormentas, mapas perdidos y piratas en islas remotas del Pacífico.',
   13990, '9790000002074', 'es', 310, DATE '2005-07-14', 'https://covers.openlibrary.org/b/isbn/9780060934347-L.jpg',
   '5eed0000-0001-4000-8000-000000000001', NULL, NULL,
   now() - interval '172020 minutes', now() - interval '172020 minutes', 0, now() - interval '172020 minutes'),
  ('5eed0000-0005-4000-8000-000000002009', 'MANGA', 'PUBLISHED', 'La saga de Freezer',
   'Guerreros provenientes del espacio exterior viajan al planeta Namek en busca de esferas ancestrales.',
   11990, '9790000002081', 'es', 196, DATE '1991-03-08', 'https://covers.openlibrary.org/b/isbn/9781591167532-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', '5eed0000-0004-4000-8000-000000002002', 1,
   now() - interval '172010 minutes', now() - interval '172010 minutes', 0, now() - interval '172010 minutes'),
  ('5eed0000-0005-4000-8000-000000002010', 'LIBRO', 'PUBLISHED', 'Alba sobre la cordillera',
   'El sol de la mañana ilumina el sendero helado antes de que parta el primer tren del valle.',
   11990, '9790000002098', 'es', 198, DATE '2004-06-21', 'https://covers.openlibrary.org/b/isbn/9780060935467-L.jpg',
   '5eed0000-0001-4000-8000-000000000002', NULL, NULL,
   now() - interval '172000 minutes', now() - interval '172000 minutes', 0, now() - interval '172000 minutes');

INSERT INTO product_authors (product_id, author_id) VALUES
  ('5eed0000-0005-4000-8000-000000002001', '5eed0000-0002-4000-8000-000000000027'),
  ('5eed0000-0005-4000-8000-000000002002', '5eed0000-0002-4000-8000-000000000022'),
  ('5eed0000-0005-4000-8000-000000002003', '5eed0000-0002-4000-8000-000000000002'),
  ('5eed0000-0005-4000-8000-000000002004', '5eed0000-0002-4000-8000-000000000034'),
  ('5eed0000-0005-4000-8000-000000002005', '5eed0000-0002-4000-8000-000000002001'),
  ('5eed0000-0005-4000-8000-000000002006', '5eed0000-0002-4000-8000-000000000023'),
  ('5eed0000-0005-4000-8000-000000002007', '5eed0000-0002-4000-8000-000000000001'),
  ('5eed0000-0005-4000-8000-000000002008', '5eed0000-0002-4000-8000-000000000008'),
  ('5eed0000-0005-4000-8000-000000002009', '5eed0000-0002-4000-8000-000000000024'),
  ('5eed0000-0005-4000-8000-000000002010', '5eed0000-0002-4000-8000-000000000014');

INSERT INTO product_genres (product_id, genre_id) VALUES
  ('5eed0000-0005-4000-8000-000000002001', '5eed0000-0003-4000-8000-000000000017'),
  ('5eed0000-0005-4000-8000-000000002002', '5eed0000-0003-4000-8000-000000000005'),
  ('5eed0000-0005-4000-8000-000000002003', '5eed0000-0003-4000-8000-000000000015'),
  ('5eed0000-0005-4000-8000-000000002004', '5eed0000-0003-4000-8000-000000000007'),
  ('5eed0000-0005-4000-8000-000000002004', '5eed0000-0003-4000-8000-000000000010'),
  ('5eed0000-0005-4000-8000-000000002005', '5eed0000-0003-4000-8000-000000000017'),
  ('5eed0000-0005-4000-8000-000000002006', '5eed0000-0003-4000-8000-000000000004'),
  ('5eed0000-0005-4000-8000-000000002006', '5eed0000-0003-4000-8000-000000000005'),
  ('5eed0000-0005-4000-8000-000000002007', '5eed0000-0003-4000-8000-000000000004'),
  ('5eed0000-0005-4000-8000-000000002008', '5eed0000-0003-4000-8000-000000000005'),
  ('5eed0000-0005-4000-8000-000000002009', '5eed0000-0003-4000-8000-000000000004'),
  ('5eed0000-0005-4000-8000-000000002010', '5eed0000-0003-4000-8000-000000000002');

INSERT INTO stock_levels (product_id, quantity, version, updated_at)
SELECT p.id, 10, 1, now() - interval '119 days'
FROM products p
WHERE p.id::text LIKE '5eed0000-0005-4000-8000-0000000020%';

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id, admin_email,
                             stock_version, created_at)
SELECT ('5eed0000-000d-4000-8000-' || lpad((9000 + row_number() OVER (ORDER BY p.id))::text, 12, '0'))::uuid,
       p.id, 10, 10, 'RESTOCK', 'Stock inicial', a.id, a.email, 1, now() - interval '119 days'
FROM products p
JOIN LATERAL (SELECT a.id, a.email FROM users a WHERE a.role = 'ADMIN'
        ORDER BY (lower(a.email) = 'operaciones@mangateca.example') DESC, a.created_at, a.id LIMIT 1) a ON true
WHERE p.id::text LIKE '5eed0000-0005-4000-8000-0000000020%';

INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((9000 + row_number() OVER (ORDER BY m.created_at, m.id))::text, 12, '0'))::uuid,
       'STOCK_ADJUSTMENT', m.admin_id, m.admin_email, 'PRODUCT', m.product_id,
       '0', m.quantity_after::text, m.reason, m.note, NULL, m.created_at
FROM stock_movements m
WHERE m.id::text LIKE '5eed0000-000d-4000-8000-0000000090%' AND m.admin_id IS NOT NULL;

SELECT seed.assert_invariants();
