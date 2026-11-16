-- Feature 034 (seed) V13: descubrimiento, comercio y fidelización de la tienda. Un archivo, una sección por historia;
-- cada sección añade sus escenarios y amplía las invariantes al final (seed.assert_invariants() envuelve la de V10).
--
-- US1 (ordenar y filtrar el catálogo): productos publicados 3001..3003 con fechas de publicación relativas a hoy
--   3001 Próximo lanzamiento     publicación dentro de 20 días (sección «próximos lanzamientos»), stock 10
--   3002 Novedad del mes         publicación hace 3 días, stock 10
--   3003 Agotado de la semana    publicación hace 5 días, stock 0 sin movimientos (marca `available = false`)
-- Además recalcula `product_metrics` de todos los productos con el mismo criterio que la migración V28: stock actual,
-- reseñas VISIBLE y unidades de pedidos PAID/SHIPPED/DELIVERED pagados en los últimos 30 días (las órdenes y reseñas
-- semilla anteriores aportan los productos con ventas y valoraciones; los demás quedan en 0).

INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count, publication_date,
                      cover_url, publisher_id, series_id, volume_number, created_at, updated_at, version,
                      first_published_at)
VALUES
  ('5eed0000-0005-4000-8000-000000003001', 'MANGA', 'PUBLISHED', 'Próximo lanzamiento',
   'Primer tomo de una saga de aventuras que llegará a las librerías dentro de las próximas semanas.',
   12990, '9790000003019', 'es', 200, current_date + 20,
   'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', NULL, NULL,
   now() - interval '3 days', now() - interval '3 days', 0, now() - interval '3 days'),
  ('5eed0000-0005-4000-8000-000000003002', 'LIBRO', 'PUBLISHED', 'Novedad del mes',
   'Novela recién publicada sobre un viaje en tren a través de tres países y una amistad inesperada.',
   13990, '9790000003026', 'es', 280, current_date - 3,
   'https://covers.openlibrary.org/b/isbn/9780141439518-L.jpg',
   '5eed0000-0001-4000-8000-000000000002', NULL, NULL,
   now() - interval '3 days', now() - interval '3 days', 0, now() - interval '3 days'),
  ('5eed0000-0005-4000-8000-000000003003', 'COMIC', 'PUBLISHED', 'Agotado de la semana',
   'Edición de coleccionista que se agotó pocos días después de salir a la venta.',
   15990, '9790000003033', 'es', 96, current_date - 5,
   'https://covers.openlibrary.org/b/isbn/9781607066019-L.jpg',
   '5eed0000-0001-4000-8000-000000000006', NULL, NULL,
   now() - interval '5 days', now() - interval '5 days', 0, now() - interval '5 days');

INSERT INTO product_genres (product_id, genre_id) VALUES
  ('5eed0000-0005-4000-8000-000000003001', '5eed0000-0003-4000-8000-000000000002'),
  ('5eed0000-0005-4000-8000-000000003002', '5eed0000-0003-4000-8000-000000000002'),
  ('5eed0000-0005-4000-8000-000000003003', '5eed0000-0003-4000-8000-000000000002');

-- 3001 y 3002 con stock 10 (una reposición inicial); 3003 con fila de stock en 0 y sin movimientos.
INSERT INTO stock_levels (product_id, quantity, version, updated_at)
VALUES ('5eed0000-0005-4000-8000-000000003001', 10, 1, now() - interval '3 days'),
       ('5eed0000-0005-4000-8000-000000003002', 10, 1, now() - interval '3 days'),
       ('5eed0000-0005-4000-8000-000000003003', 0, 0, now() - interval '5 days');

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id, admin_email,
                             stock_version, created_at)
SELECT ('5eed0000-000d-4000-8000-' || lpad((9500 + row_number() OVER (ORDER BY p.id))::text, 12, '0'))::uuid,
       p.id, 10, 10, 'RESTOCK', 'Stock inicial', a.id, a.email, 1, now() - interval '3 days'
FROM products p
JOIN LATERAL (SELECT a.id, a.email FROM users a WHERE a.role = 'ADMIN'
        ORDER BY (lower(a.email) = 'operaciones@mangateca.example') DESC, a.created_at, a.id LIMIT 1) a ON true
WHERE p.id IN ('5eed0000-0005-4000-8000-000000003001', '5eed0000-0005-4000-8000-000000003002');

INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((9500 + row_number() OVER (ORDER BY m.created_at, m.id))::text, 12, '0'))::uuid,
       'STOCK_ADJUSTMENT', m.admin_id, m.admin_email, 'PRODUCT', m.product_id,
       '0', m.quantity_after::text, m.reason, m.note, NULL, m.created_at
FROM stock_movements m
WHERE m.id::text LIKE '5eed0000-000d-4000-8000-0000000095%' AND m.admin_id IS NOT NULL;

-- Dos productos con una sola reseña visible (por debajo del mínimo de 3 para ir primero en `sort=rating`): el autor es
-- un cliente que recibió el producto en una orden DELIVERED propia y el producto aún no tenía reseñas.
INSERT INTO reviews (id, product_id, author_id, rating, comment, status, created_at)
SELECT ('5eed0000-0011-4000-8000-' || lpad((3000 + row_number() OVER (ORDER BY c.product_id))::text, 12, '0'))::uuid,
       c.product_id, c.customer_id, CASE WHEN row_number() OVER (ORDER BY c.product_id) = 1 THEN 5 ELSE 4 END,
       'Buena edición, la recomiendo.', 'VISIBLE', now() - interval '2 days'
FROM (SELECT DISTINCT ON (l.product_id) l.product_id, o.customer_id
      FROM order_lines l
      JOIN orders o ON o.id = l.order_id AND o.status = 'DELIVERED'
      JOIN users u ON u.id = o.customer_id AND u.role = 'CUSTOMER' AND lower(u.email) <> 'cliente@mangateca.example'
      JOIN products p ON p.id = l.product_id AND p.status = 'PUBLISHED'
      WHERE NOT EXISTS (SELECT 1 FROM reviews r WHERE r.product_id = l.product_id)
      ORDER BY l.product_id, o.created_at, o.id
      LIMIT 2) c;

-- Recalcula la proyección de todos los productos (V28 solo cubre las filas que existían al migrar).
INSERT INTO product_metrics (product_id, in_stock, units_sold_30d, sales_refreshed_at, rating_count, rating_sum)
SELECT p.id,
       COALESCE(s.quantity > 0, false),
       COALESCE(u.units, 0),
       now(),
       COALESCE(r.rating_count, 0),
       COALESCE(r.rating_sum, 0)
FROM products p
LEFT JOIN stock_levels s ON s.product_id = p.id
LEFT JOIN (SELECT ol.product_id, sum(ol.quantity)::integer AS units
           FROM order_lines ol
           JOIN orders o ON o.id = ol.order_id
           JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
           WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
             AND c.changed_at >= now() - interval '30 days'
           GROUP BY ol.product_id) u ON u.product_id = p.id
LEFT JOIN (SELECT product_id, count(*)::integer AS rating_count, sum(rating)::integer AS rating_sum
           FROM reviews
           WHERE status = 'VISIBLE'
           GROUP BY product_id) r ON r.product_id = p.id
ON CONFLICT (product_id) DO UPDATE SET in_stock = EXCLUDED.in_stock,
                                       units_sold_30d = EXCLUDED.units_sold_30d,
                                       sales_refreshed_at = EXCLUDED.sales_refreshed_at,
                                       rating_count = EXCLUDED.rating_count,
                                       rating_sum = EXCLUDED.rating_sum;

-- US2 (disponibilidad y recuentos): 3004 es un borrador del género Acción y aventura que ya tienen 3001..3003 (publicados,
-- con y sin stock en la misma página): `product-facets` cuenta solo los publicados y `available` distingue 3003 de 3001.
INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count, publication_date,
                      cover_url, publisher_id, series_id, volume_number, created_at, updated_at, version,
                      first_published_at)
VALUES ('5eed0000-0005-4000-8000-000000003004', 'MANGA', 'DRAFT', 'Borrador de la semana',
        'Tomo en preparación que aún no se publica: no debe contarse en los recuentos ni aparecer en el listado.',
        11990, '9790000003040', 'es', 180, current_date + 60,
        'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
        '5eed0000-0001-4000-8000-000000000004', NULL, NULL,
        now() - interval '1 day', now() - interval '1 day', 0, NULL);

INSERT INTO product_authors (product_id, author_id)
VALUES ('5eed0000-0005-4000-8000-000000003004', '5eed0000-0002-4000-8000-000000001001');

INSERT INTO product_genres (product_id, genre_id)
VALUES ('5eed0000-0005-4000-8000-000000003004', '5eed0000-0003-4000-8000-000000000002');

INSERT INTO product_metrics (product_id) VALUES ('5eed0000-0005-4000-8000-000000003004');

-- US3 (fichas de autor y de editorial): Kentaro Miura y VIZ Media con ficha completa (texto + imagen https); Eiichiro Oda
-- y Dark Horse Comics sin ficha (`biography`, `description` e `image_url` nulos) para ver el caso vacío.
UPDATE authors
SET biography = 'Mangaka japonés (1966-2021), creador de Berserk, una de las obras de fantasía oscura más influyentes del manga.',
    image_url = 'https://images.mangateca.example/authors/kentaro-miura.jpg'
WHERE id = '5eed0000-0002-4000-8000-000000000003';

UPDATE publishers
SET description = 'Editorial estadounidense especializada en manga y anime, responsable de la publicación en inglés de One Piece y Naruto.',
    image_url = 'https://images.mangateca.example/publishers/viz-media.png'
WHERE id = '5eed0000-0001-4000-8000-000000000004';

-- US4 (sugerencias y productos relacionados): la serie «Crónicas del Ámbar» con 5 tomos publicados (3011..3015), su autora
-- «Úrsula Ámbar» con otro título fuera de la serie (3016, «Relatos del Ámbar») y un producto aislado (3017) con autor,
-- género (*Divulgación ilustrada*) y sin serie propios, mientras la serie y su autora comparten el género *Fantasía épica*; los nombres llevan tildes para probar `search-suggestions` sin distinguir acentos.
INSERT INTO genres (id, name) VALUES
  ('5eed0000-0003-4000-8000-000000003001', 'Divulgación ilustrada'),
  ('5eed0000-0003-4000-8000-000000003002', 'Fantasía épica');

INSERT INTO authors (id, name) VALUES
  ('5eed0000-0002-4000-8000-000000003001', 'Úrsula Ámbar'),
  ('5eed0000-0002-4000-8000-000000003002', 'Ñandú Solitario');

INSERT INTO series (id, name, description)
VALUES ('5eed0000-0004-4000-8000-000000003001', 'Crónicas del Ámbar',
        'Saga de fantasía en cinco tomos ambientada en un reino de resina y ceniza.');

INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count, publication_date,
                      cover_url, publisher_id, series_id, volume_number, created_at, updated_at, version,
                      first_published_at)
VALUES
  ('5eed0000-0005-4000-8000-000000003011', 'COMIC', 'PUBLISHED', 'Crónicas del Ámbar, Vol. 1',
   'Tomo 1 de una saga de fantasía ambientada en un reino de resina y ceniza.',
   16100, '9790000003118', 'es', 192, current_date - 370,
   'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', '5eed0000-0004-4000-8000-000000003001', 1,
   now() - interval '290 days', now() - interval '290 days', 0, now() - interval '290 days'),
  ('5eed0000-0005-4000-8000-000000003012', 'COMIC', 'PUBLISHED', 'Crónicas del Ámbar, Vol. 2',
   'Tomo 2 de una saga de fantasía ambientada en un reino de resina y ceniza.',
   16200, '9790000003125', 'es', 192, current_date - 340,
   'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', '5eed0000-0004-4000-8000-000000003001', 2,
   now() - interval '280 days', now() - interval '280 days', 0, now() - interval '280 days'),
  ('5eed0000-0005-4000-8000-000000003013', 'COMIC', 'PUBLISHED', 'Crónicas del Ámbar, Vol. 3',
   'Tomo 3 de una saga de fantasía ambientada en un reino de resina y ceniza.',
   16300, '9790000003132', 'es', 192, current_date - 310,
   'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', '5eed0000-0004-4000-8000-000000003001', 3,
   now() - interval '270 days', now() - interval '270 days', 0, now() - interval '270 days'),
  ('5eed0000-0005-4000-8000-000000003014', 'COMIC', 'PUBLISHED', 'Crónicas del Ámbar, Vol. 4',
   'Tomo 4 de una saga de fantasía ambientada en un reino de resina y ceniza.',
   16400, '9790000003149', 'es', 192, current_date - 280,
   'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', '5eed0000-0004-4000-8000-000000003001', 4,
   now() - interval '260 days', now() - interval '260 days', 0, now() - interval '260 days'),
  ('5eed0000-0005-4000-8000-000000003015', 'COMIC', 'PUBLISHED', 'Crónicas del Ámbar, Vol. 5',
   'Tomo 5 de una saga de fantasía ambientada en un reino de resina y ceniza.',
   16500, '9790000003156', 'es', 192, current_date - 250,
   'https://covers.openlibrary.org/b/isbn/9781421520544-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', '5eed0000-0004-4000-8000-000000003001', 5,
   now() - interval '250 days', now() - interval '250 days', 0, now() - interval '250 days'),
  ('5eed0000-0005-4000-8000-000000003016', 'LIBRO', 'PUBLISHED', 'Relatos del Ámbar',
   'Cuentos sueltos de la autora de «Crónicas del Ámbar», fuera de la saga principal.',
   11990, '9790000003163', 'es', 160, current_date - 200,
   'https://covers.openlibrary.org/b/isbn/9780141439518-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', NULL, NULL,
   now() - interval '200 days', now() - interval '200 days', 0, now() - interval '200 days'),
  ('5eed0000-0005-4000-8000-000000003017', 'COMIC', 'PUBLISHED', 'Ñandú: un viaje solitario',
   'Novela gráfica sobre un naturalista que cruza la pampa sin compañía; no comparte serie, autor ni género con otro título.',
   16990, '9790000003170', 'es', 120, current_date - 150,
   'https://covers.openlibrary.org/b/isbn/9781607066019-L.jpg',
   '5eed0000-0001-4000-8000-000000000004', NULL, NULL,
   now() - interval '150 days', now() - interval '150 days', 0, now() - interval '150 days');

INSERT INTO product_authors (product_id, author_id)
SELECT p.id, '5eed0000-0002-4000-8000-000000003001'
FROM products p WHERE p.id::text BETWEEN '5eed0000-0005-4000-8000-000000003011' AND '5eed0000-0005-4000-8000-000000003016';
INSERT INTO product_authors (product_id, author_id)
VALUES ('5eed0000-0005-4000-8000-000000003017', '5eed0000-0002-4000-8000-000000003002');

INSERT INTO product_genres (product_id, genre_id)
SELECT p.id, '5eed0000-0003-4000-8000-000000003002'
FROM products p WHERE p.id::text BETWEEN '5eed0000-0005-4000-8000-000000003011' AND '5eed0000-0005-4000-8000-000000003016';
INSERT INTO product_genres (product_id, genre_id)
VALUES ('5eed0000-0005-4000-8000-000000003017', '5eed0000-0003-4000-8000-000000003001');

INSERT INTO product_metrics (product_id)
SELECT p.id FROM products p
WHERE p.id::text BETWEEN '5eed0000-0005-4000-8000-000000003011' AND '5eed0000-0005-4000-8000-000000003017';

-- US5 (ofertas): las fechas son relativas al momento de carga para que el estado (vigente, futura, vencida) se mantenga.
--   3016 «Relatos del Ámbar»  oferta VIGENTE   9.990 (antes 11.990), desde hace 2 días hasta dentro de 30
--   3017 «Ñandú…»             oferta FUTURA    12.990 (antes 16.990), entre dentro de 10 y 20 días
--   3015 «Crónicas…, Vol. 5»  oferta VENCIDA   14.000 (antes 16.500), terminó hace 10 días
INSERT INTO product_offers (id, product_id, sale_price, previous_price, starts_at, ends_at, created_at, updated_at,
                            version)
VALUES ('5eed0000-0012-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000003016', 9990, 11990,
        now() - interval '2 days', now() + interval '30 days', now() - interval '2 days', now() - interval '2 days', 0),
       ('5eed0000-0012-4000-8000-000000000002', '5eed0000-0005-4000-8000-000000003017', 12990, 16990,
        now() + interval '10 days', now() + interval '20 days', now() - interval '1 day', now() - interval '1 day', 0),
       ('5eed0000-0012-4000-8000-000000000003', '5eed0000-0005-4000-8000-000000003015', 14000, 16500,
        now() - interval '30 days', now() - interval '10 days', now() - interval '31 days', now() - interval '31 days',
        0);

-- US6 (colecciones): una colección publicada y sus productos en un orden explícito.
--   «coleccionismo» (posición 1, PUBLICADA) 3016, 3011 y 3003 en ese orden; 3003 sigue publicado (agotado), así que
--                   aparece con `available = false`
--   «bloque-principal» (posición 2, PUBLICADA) 3001, 3002 y 3004: 3004 es un borrador, de modo que el producto
--                   «retirado» no aparece al leer y volvería a aparecer si se publicara
--   «proximamente» (posición 3, BORRADOR) 3017: no figura en el listado y su slug responde 404
INSERT INTO collections (id, slug, title, description, image_url, position, status, created_at, updated_at, version)
VALUES ('5eed0000-0016-4000-8000-000000000001', 'coleccionismo', 'Coleccionismo',
        'Tomos y ediciones que todo coleccionista quiere tener en su estantería.',
        'https://images.mangateca.example/collections/coleccionismo.jpg', 1, 'PUBLISHED',
        now() - interval '5 days', now() - interval '5 days', 0),
       ('5eed0000-0016-4000-8000-000000000002', 'bloque-principal', 'Bloque principal del inicio',
        'Selección editorial que abre la portada de la tienda.', NULL, 2, 'PUBLISHED',
        now() - interval '4 days', now() - interval '4 days', 0),
       ('5eed0000-0016-4000-8000-000000000003', 'proximamente', 'Próximamente',
        'Colección en preparación: todavía no se publica.', NULL, 3, 'DRAFT',
        now() - interval '1 day', now() - interval '1 day', 0);

INSERT INTO collection_products (collection_id, product_id, position)
VALUES ('5eed0000-0016-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000003016', 0),
       ('5eed0000-0016-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000003011', 1),
       ('5eed0000-0016-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000003003', 2),
       ('5eed0000-0016-4000-8000-000000000002', '5eed0000-0005-4000-8000-000000003001', 0),
       ('5eed0000-0016-4000-8000-000000000002', '5eed0000-0005-4000-8000-000000003002', 1),
       ('5eed0000-0016-4000-8000-000000000002', '5eed0000-0005-4000-8000-000000003004', 2),
       ('5eed0000-0016-4000-8000-000000000003', '5eed0000-0005-4000-8000-000000003017', 0);

-- US8 (galería de imágenes): «Crónicas del Ámbar, Vol. 1» (3011) tiene 3 imágenes adicionales, con texto alternativo,
-- en un orden explícito; el resto de productos tiene la galería vacía (`images: []`).
INSERT INTO product_images (product_id, position, url, alt_text)
VALUES ('5eed0000-0005-4000-8000-000000003011', 0, 'https://images.mangateca.example/products/cronicas-del-ambar-1/interior-1.jpg',
        'Doble página del interior del primer tomo'),
       ('5eed0000-0005-4000-8000-000000003011', 1, 'https://images.mangateca.example/products/cronicas-del-ambar-1/contraportada.jpg',
        'Contraportada con la sinopsis y el código de barras'),
       ('5eed0000-0005-4000-8000-000000003011', 2, 'https://images.mangateca.example/products/cronicas-del-ambar-1/lomo.jpg',
        'Lomo del tomo junto al resto de la serie');

-- US7 (carrito sin sesión): un carrito de invitado vigente y uno caducado. En la base solo existe el SHA-256 de la
-- credencial; las credenciales en claro están en docs/seed-data.md. La actividad es relativa al momento de carga: el
-- vigente caduca 29 días después de cargar la semilla (`make reset` lo recrea).
INSERT INTO carts (id, guest_token_hash, created_at, updated_at, last_activity_at)
VALUES ('5eed0000-000e-4000-8000-000000002001', '222195f137b0d8ce0e9ee6611c5f3b15c27591fa6e949aac06e1052e5b80eed8',
        now() - interval '2 days', now() - interval '1 day', now() - interval '1 day'),
       ('5eed0000-000e-4000-8000-000000002002', '578d67ee008f2d480941945cc41c331f25aba8620f33dd360de67d86b35ad29c',
        now() - interval '32 days', now() - interval '31 days', now() - interval '31 days');

INSERT INTO cart_items (id, cart_id, product_id, quantity, position, added_at)
VALUES ('5eed0000-000f-4000-8000-000000002001', '5eed0000-000e-4000-8000-000000002001',
        '5eed0000-0005-4000-8000-000000000004', 1, 1, now() - interval '2 days'),
       ('5eed0000-000f-4000-8000-000000002002', '5eed0000-000e-4000-8000-000000002001',
        '5eed0000-0005-4000-8000-000000000003', 2, 2, now() - interval '1 day'),
       ('5eed0000-000f-4000-8000-000000002003', '5eed0000-000e-4000-8000-000000002002',
        '5eed0000-0005-4000-8000-000000000022', 1, 1, now() - interval '32 days');

-- US9 (boletín): una suscripción en cada estado. En la base solo existen los SHA-256 de las credenciales; las
-- credenciales en claro están en docs/seed-data.md. Las fechas son relativas al momento de carga: la pendiente vigente
-- deja de valer 6 días después de cargar la semilla y la pendiente vencida ya no se puede confirmar (el trabajo diario
-- la borra). Tras la baja la fila no conserva correo ni credenciales.
INSERT INTO newsletter_subscriptions (id, email, status, confirmation_token_hash, confirmation_expires_at,
                                      unsubscribe_token_hash, created_at, confirmed_at, unsubscribed_at)
VALUES ('5eed0000-0017-4000-8000-000000000001', 'pendiente@boletin.example', 'PENDING',
        '115d5be93e1378a0c9e7b507f44e3d2f336fc5399046aec92721b97cb333fd58', now() + interval '6 days',
        'cc92249c3b6ae0647099ea7b54a5cecfeda04946d2e907ff2fdcc30d65976785', now() - interval '1 day', NULL, NULL),
       ('5eed0000-0017-4000-8000-000000000002', 'vencida@boletin.example', 'PENDING',
        '2b494910c147e6abef06b97a7097b12d908d9e3905f4af0d3561953067d95b0a', now() - interval '2 days',
        'c4c8b4a21a85b994b56714882af4eaf1a50a686d3ae43c52cf65628cbf95c2d4', now() - interval '9 days', NULL, NULL),
       ('5eed0000-0017-4000-8000-000000000003', 'confirmada@boletin.example', 'CONFIRMED', NULL, NULL,
        '36f90575b121ce47a8d1e8e58abe32262ec2a7be87a0d63ffbb656ed4fdf2525', now() - interval '5 days',
        now() - interval '4 days', NULL),
       ('5eed0000-0017-4000-8000-000000000004', NULL, 'UNSUBSCRIBED', NULL, NULL, NULL, now() - interval '20 days',
        now() - interval '19 days', now() - interval '3 days');

-- US10 (contacto): un mensaje pendiente y uno atendido (correos `.example`). Las fechas son relativas al momento de
-- carga; la retención de 24 meses solo borraría estos mensajes si pasaran dos años sin recargar la semilla.
INSERT INTO contact_messages (id, name, email, subject, message, status, created_at, handled_at)
VALUES ('5eed0000-0018-4000-8000-000000000001', 'Marina Lectora', 'marina@contacto.example',
        'Consulta sobre mi pedido',
        'Hola, mi pedido llegó con la cubierta del tomo 2 doblada. ¿Pueden ayudarme a cambiarlo?', 'PENDING',
        now() - interval '2 days', NULL),
       ('5eed0000-0018-4000-8000-000000000002', 'Tomás Coleccionista', 'tomas@contacto.example',
        'Ediciones de colección',
        'Buenas, ¿van a reponer las ediciones de colección que aparecen agotadas? Gracias.', 'HANDLED',
        now() - interval '10 days', now() - interval '9 days');

-- ---------------------------------------------------------------------------------------------------------------
-- Invariantes (feature 034): la función de V10 pasa a ser la base y la nueva la envuelve. Cada historia añade aquí
-- sus comprobaciones.
-- ---------------------------------------------------------------------------------------------------------------
ALTER FUNCTION seed.assert_invariants() RENAME TO assert_invariants_v10;

CREATE FUNCTION seed.assert_invariants() RETURNS void
  LANGUAGE plpgsql
AS
$$
BEGIN
  PERFORM seed.assert_invariants_v10();

  -- metrics-coherent (feature 034): cada producto tiene su fila de métricas y coincide con stock, reseñas y ventas
  PERFORM seed.violation('metrics-coherent', 'product_metrics',
                         (SELECT p.id FROM products p
                          LEFT JOIN product_metrics m ON m.product_id = p.id
                          WHERE m.product_id IS NULL
                             OR m.in_stock <> COALESCE((SELECT s.quantity > 0 FROM stock_levels s
                                                        WHERE s.product_id = p.id), false)
                             OR m.rating_count <> (SELECT count(*) FROM reviews r
                                                   WHERE r.product_id = p.id AND r.status = 'VISIBLE')
                             OR m.rating_sum <> COALESCE((SELECT sum(r.rating) FROM reviews r
                                                          WHERE r.product_id = p.id AND r.status = 'VISIBLE'), 0)
                          ORDER BY p.id LIMIT 1));

  -- offers-no-overlap (feature 034): ningún producto tiene dos ofertas con periodos que se solapan
  PERFORM seed.violation('offers-no-overlap', 'product_offers',
                         (SELECT a.id FROM product_offers a
                          JOIN product_offers b ON b.product_id = a.product_id AND b.id <> a.id
                           AND tstzrange(a.starts_at, a.ends_at, '[)') && tstzrange(b.starts_at, b.ends_at, '[)')
                          ORDER BY a.id LIMIT 1));

  -- collections-max-50 (feature 034): ninguna colección tiene más de 50 productos
  PERFORM seed.violation('collections-max-50', 'collections',
                         (SELECT c.id FROM collections c
                          JOIN collection_products cp ON cp.collection_id = c.id
                          GROUP BY c.id HAVING count(*) > 50
                          ORDER BY c.id LIMIT 1));

  -- carts-max-50-lines (feature 034): ningún carrito, de cliente o de invitado, tiene más de 50 líneas
  PERFORM seed.violation('carts-max-50-lines', 'carts',
                         (SELECT c.id FROM carts c
                          JOIN cart_items i ON i.cart_id = c.id
                          GROUP BY c.id HAVING count(*) > 50
                          ORDER BY c.id LIMIT 1));
END
$$;

SELECT seed.assert_invariants();
