-- Feature 023 (seed) V7: reseñas de compra verificada y sus compras de apoyo.
-- Producto P = Harry Potter y la piedra filosofal (10): cuatro clientes distintos lo recibieron (dos entregas
-- existentes de V4 y dos órdenes DELIVERED nuevas de esta versión). Q = One Piece, Vol. 2 (39), publicado y sin
-- reseñas. R = Berserk, Vol. 1 (3): cliente@ lo recibió y no lo reseñó. S = Fullmetal Alchemist, Vol. 1 (22):
-- otaku@ tiene una orden SHIPPED y ninguna DELIVERED. Ids de reseñas: 5eed0000-0011-4000-8000-<n>; órdenes nuevas
-- 2001-2002. Todo dato dependiente se inserta con JOIN a cuentas y órdenes (FR-018 de la 011).

-- Dos órdenes DELIVERED de P (lectora@ y cliente01@), con historial, pago aprobado y movimiento de stock.
INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total, total_quantity,
                    ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region, ship_phone,
                    created_at, payment_deadline, updated_at)
SELECT v.id::uuid, u.id, u.email, 'DELIVERED', NULL, 16990, 1, v.recipient, v.street, NULL, v.commune, v.region,
       v.phone, now() - interval '20 days', now() - interval '20 days' + interval '30 minutes',
       now() - interval '20 days' + 5760 * interval '1 minute'
FROM (VALUES
  ('5eed0000-0008-4000-8000-000000002001', '5eed0000-0006-4000-8000-000000000003', 'Valentina Rojas',
   'Calle Barros Arana 890', 'Concepción', 'Biobío', '+56922222222'),
  ('5eed0000-0008-4000-8000-000000002002', '5eed0000-0006-4000-8000-000000001003', 'Sofía Cliente',
   'Pasaje Los Aromos 101', 'Maipú', 'Metropolitana', '+56955550001')
) AS v(id, user_id, recipient, street, commune, region, phone)
JOIN users u ON u.id = v.user_id::uuid
JOIN products p ON p.id = '5eed0000-0005-4000-8000-000000000010'::uuid;

INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
SELECT v.id::uuid, o.id, 1, p.id, p.title, 16990, 1, 16990
FROM (VALUES
  ('5eed0000-0009-4000-8000-000000002001', '5eed0000-0008-4000-8000-000000002001'),
  ('5eed0000-0009-4000-8000-000000002002', '5eed0000-0008-4000-8000-000000002002')
) AS v(id, order_id)
JOIN orders o ON o.id = v.order_id::uuid
JOIN products p ON p.id = '5eed0000-0005-4000-8000-000000000010'::uuid;

INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at, admin_id,
                                  admin_email, note)
SELECT ('5eed0000-000a-4000-8000-' || lpad((v.base + v.sequence)::text, 12, '0'))::uuid,
       o.id, v.sequence, v.status, NULL, o.created_at + v.minutes * interval '1 minute',
       CASE WHEN v.by_admin THEN a.id END, CASE WHEN v.by_admin THEN a.email END, v.note
FROM (VALUES
  ('5eed0000-0008-4000-8000-000000002001', 2010, 1, 'PENDING_PAYMENT', 0, false, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000002001', 2010, 2, 'PAID', 5, false, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000002001', 2010, 3, 'SHIPPED', 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-0008-4000-8000-000000002001', 2010, 4, 'DELIVERED', 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-0008-4000-8000-000000002002', 2020, 1, 'PENDING_PAYMENT', 0, false, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000002002', 2020, 2, 'PAID', 5, false, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000002002', 2020, 3, 'SHIPPED', 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-0008-4000-8000-000000002002', 2020, 4, 'DELIVERED', 5760, true, 'Entregado al destinatario'::varchar)
) AS v(order_id, base, sequence, status, minutes, by_admin, note)
JOIN orders o ON o.id = v.order_id::uuid
LEFT JOIN LATERAL (SELECT a.id, a.email FROM users a WHERE a.role = 'ADMIN'
        ORDER BY (lower(a.email) = 'operaciones@mangateca.example') DESC, a.created_at, a.id LIMIT 1) a ON true;

INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, attempted_at)
SELECT v.id::uuid, o.id, 'APPROVED', o.total, 'sim_' || v.id, o.created_at + interval '4 minutes'
FROM (VALUES
  ('5eed0000-000b-4000-8000-000000002001', '5eed0000-0008-4000-8000-000000002001'),
  ('5eed0000-000b-4000-8000-000000002002', '5eed0000-0008-4000-8000-000000002002')
) AS v(id, order_id)
JOIN orders o ON o.id = v.order_id::uuid;

-- Movimiento ORDER de cada línea nueva (a la hora de creación de la orden) y recálculo de la cadena de stock, igual
-- que V4: la cadena y los niveles se derivan de los movimientos.
INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, created_at, order_id)
SELECT ('5eed0000-000d-4000-8000-' || lpad((4000 + row_number() OVER (ORDER BY o.id))::text, 12, '0'))::uuid,
       l.product_id, -l.quantity, 0, 'ORDER', 500000 + row_number() OVER (ORDER BY o.id), o.created_at, o.id
FROM order_lines l JOIN orders o ON o.id = l.order_id
WHERE o.id IN ('5eed0000-0008-4000-8000-000000002001'::uuid, '5eed0000-0008-4000-8000-000000002002'::uuid);

UPDATE stock_movements m
SET quantity_after = c.running, stock_version = c.position
FROM (SELECT x.id, sum(x.delta) OVER w AS running, row_number() OVER w AS position
      FROM stock_movements x
      WINDOW w AS (PARTITION BY x.product_id ORDER BY x.created_at, x.id)) c
WHERE c.id = m.id;

UPDATE stock_levels s
SET quantity = x.total, version = x.movements, updated_at = x.last_at
FROM (SELECT m.product_id, sum(m.delta) AS total, count(*) AS movements, max(m.created_at) AS last_at
      FROM stock_movements m GROUP BY m.product_id) x
WHERE x.product_id = s.product_id;

-- ORDER_STATUS: una entrada de auditoría por cada transición administrativa de las órdenes nuevas (como V6).
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((5000 + row_number() OVER (ORDER BY c.changed_at, c.id))::text, 12, '0'))::uuid,
       'ORDER_STATUS', c.admin_id, c.admin_email, 'ORDER', c.order_id, c.previous_status, c.status, NULL, c.note,
       NULL, c.changed_at
FROM (SELECT x.id, x.order_id, x.status, x.note, x.admin_id, x.admin_email, x.changed_at,
             lag(x.status) OVER (PARTITION BY x.order_id ORDER BY x.sequence) AS previous_status
      FROM order_status_changes x
      WHERE x.order_id IN ('5eed0000-0008-4000-8000-000000002001'::uuid,
                           '5eed0000-0008-4000-8000-000000002002'::uuid)) c
WHERE c.admin_id IS NOT NULL;

-- Reseñas de P: tres visibles de clientes distintos (5, 4 editada y 2) y una oculta por admin@ con motivo.
INSERT INTO reviews (id, product_id, author_id, rating, comment, status, created_at, edited_at, hidden_reason,
                     hidden_by, hidden_at)
SELECT v.id::uuid, p.id, u.id, v.rating, v.comment, CASE WHEN v.reason IS NULL THEN 'VISIBLE' ELSE 'HIDDEN' END,
       now() - v.created_days * interval '1 day',
       CASE WHEN v.edited_days IS NOT NULL THEN now() - v.edited_days * interval '1 day' END,
       v.reason, CASE WHEN v.reason IS NOT NULL THEN a.id END,
       CASE WHEN v.reason IS NOT NULL THEN now() - v.hidden_days * interval '1 day' END
FROM (VALUES
  ('5eed0000-0011-4000-8000-000000000001', '5eed0000-0006-4000-8000-000000000003', 5,
   'Una edición preciosa y muy bien traducida.'::varchar, 14, NULL::int, NULL::varchar, NULL::int),
  ('5eed0000-0011-4000-8000-000000000002', '5eed0000-0006-4000-8000-000000001004', 4,
   'Buena lectura, aunque la tapa llegó algo marcada.'::varchar, 30, 28, NULL::varchar, NULL::int),
  ('5eed0000-0011-4000-8000-000000000003', '5eed0000-0006-4000-8000-000000001003', 2,
   'No era lo que esperaba.'::varchar, 10, NULL::int, NULL::varchar, NULL::int),
  ('5eed0000-0011-4000-8000-000000000004', '5eed0000-0006-4000-8000-000000000002', 1,
   'Pésimo, no lo recomiendo a nadie.'::varchar, 60, NULL::int, 'Lenguaje ofensivo'::varchar, 55)
) AS v(id, author_id, rating, comment, created_days, edited_days, reason, hidden_days)
JOIN users u ON u.id = v.author_id::uuid
JOIN products p ON p.id = '5eed0000-0005-4000-8000-000000000010'::uuid
JOIN LATERAL (SELECT x.id FROM users x WHERE lower(x.email) = 'admin@mangateca.example') a ON true
WHERE EXISTS (SELECT 1 FROM orders o JOIN order_lines l ON l.order_id = o.id
              WHERE o.customer_id = u.id AND o.status = 'DELIVERED' AND l.product_id = p.id);

CREATE OR REPLACE FUNCTION seed.assert_invariants() RETURNS void
  LANGUAGE plpgsql
AS
$$
BEGIN
  -- isbn-checksum
  PERFORM seed.violation('isbn-checksum', 'products',
                         (SELECT p.id FROM products p
                          WHERE p.isbn IS NOT NULL AND NOT seed.isbn_valid(p.isbn)
                          ORDER BY p.id LIMIT 1));

  -- email-format
  PERFORM seed.violation('email-format', 'users',
                         (SELECT u.id FROM users u
                          WHERE u.email <> lower(u.email)
                             OR u.email !~ '^[^@[:space:]]+@[^@[:space:]]+$'
                          ORDER BY u.id LIMIT 1));

  -- password-hash
  PERFORM seed.violation('password-hash', 'users',
                         (SELECT u.id FROM users u
                          WHERE left(u.password_hash, 8) <> '{bcrypt}'
                          ORDER BY u.id LIMIT 1));

  -- default-address (el id es el del usuario ofensor)
  PERFORM seed.violation('default-address', 'users',
                         (SELECT a.user_id FROM shipping_addresses a
                          GROUP BY a.user_id
                          HAVING count(*) FILTER (WHERE a.is_default) <> 1
                          ORDER BY a.user_id LIMIT 1));

  -- stock-sum
  PERFORM seed.violation('stock-sum', 'stock_levels',
                         (SELECT s.product_id FROM stock_levels s
                          WHERE s.quantity <> COALESCE((SELECT sum(m.delta) FROM stock_movements m
                                                        WHERE m.product_id = s.product_id), 0)
                             OR s.version <> (SELECT count(*) FROM stock_movements m
                                              WHERE m.product_id = s.product_id)
                          ORDER BY s.product_id LIMIT 1));

  -- stock-chain
  PERFORM seed.violation('stock-chain', 'stock_movements',
                         (SELECT c.id FROM (SELECT m.id,
                                                   m.quantity_after,
                                                   m.stock_version,
                                                   sum(m.delta) OVER w AS running,
                                                   row_number() OVER w AS position
                                            FROM stock_movements m
                                            WINDOW w AS (PARTITION BY m.product_id ORDER BY m.created_at, m.id)) c
                          WHERE c.quantity_after <> c.running OR c.stock_version <> c.position
                          ORDER BY c.id LIMIT 1));

  -- order-total
  PERFORM seed.violation('order-total', 'orders',
                         (SELECT o.id FROM orders o
                          WHERE o.total <> COALESCE((SELECT sum(l.subtotal) FROM order_lines l WHERE l.order_id = o.id), 0)
                             OR o.total_quantity <> COALESCE((SELECT sum(l.quantity) FROM order_lines l
                                                              WHERE l.order_id = o.id), 0)
                          ORDER BY o.id LIMIT 1));

  -- order-deadline (Order.PAYMENT_WINDOW = 30 minutos)
  PERFORM seed.violation('order-deadline', 'orders',
                         (SELECT o.id FROM orders o
                          WHERE o.payment_deadline <> o.created_at + interval '30 minutes'
                          ORDER BY o.id LIMIT 1));

  -- order-history
  PERFORM seed.violation('order-history', 'orders',
                         (SELECT bad.order_id FROM (
                            SELECT o.id AS order_id FROM orders o
                            WHERE NOT EXISTS (SELECT 1 FROM order_status_changes c WHERE c.order_id = o.id)
                            UNION ALL
                            SELECT c.order_id FROM order_status_changes c
                            GROUP BY c.order_id
                            HAVING min(c.sequence) <> 1 OR count(*) <> max(c.sequence)
                            UNION ALL
                            SELECT o.id FROM orders o
                              JOIN order_status_changes c ON c.order_id = o.id AND c.sequence = 1
                            WHERE c.status <> 'PENDING_PAYMENT' OR c.changed_at <> o.created_at
                            UNION ALL
                            SELECT s.order_id FROM (SELECT c.order_id, c.status, c.cancellation_reason, c.changed_at,
                                                           lag(c.status) OVER w AS previous_status,
                                                           lag(c.changed_at) OVER w AS previous_at
                                                    FROM order_status_changes c
                                                    WINDOW w AS (PARTITION BY c.order_id ORDER BY c.sequence)) s
                            WHERE s.previous_status IS NOT NULL
                              AND (s.changed_at < s.previous_at
                                OR NOT ((s.previous_status = 'PENDING_PAYMENT' AND s.status IN ('PAID', 'CANCELLED'))
                                     OR (s.previous_status = 'PAID' AND (s.status = 'SHIPPED'
                                         OR (s.status = 'CANCELLED' AND s.cancellation_reason = 'ADMIN')))
                                     OR (s.previous_status = 'SHIPPED' AND s.status = 'DELIVERED')))
                            UNION ALL
                            SELECT o.id FROM orders o
                              JOIN LATERAL (SELECT c.status, c.cancellation_reason FROM order_status_changes c
                                            WHERE c.order_id = o.id ORDER BY c.sequence DESC LIMIT 1) lc ON true
                            WHERE lc.status <> o.status
                               OR lc.cancellation_reason IS DISTINCT FROM o.cancellation_reason
                          ) bad ORDER BY bad.order_id LIMIT 1));

  -- order-payment
  PERFORM seed.violation('order-payment', 'orders',
                         (SELECT bad.order_id FROM (
                            SELECT o.id AS order_id FROM orders o
                              JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
                            WHERE NOT EXISTS (SELECT 1 FROM payment_attempts p
                                              WHERE p.order_id = o.id AND p.result = 'APPROVED'
                                                AND p.amount = o.total AND p.attempted_at <= c.changed_at)
                            UNION ALL
                            SELECT p.order_id FROM payment_attempts p
                            WHERE p.result = 'APPROVED'
                              AND NOT EXISTS (SELECT 1 FROM order_status_changes c
                                              WHERE c.order_id = p.order_id AND c.status = 'PAID')
                            UNION ALL
                            SELECT p.order_id FROM payment_attempts p
                              JOIN order_status_changes c ON c.order_id = p.order_id AND c.sequence = 2
                            WHERE p.attempted_at > c.changed_at
                          ) bad ORDER BY bad.order_id LIMIT 1));

  -- order-refund
  PERFORM seed.violation('order-refund', 'refunds',
                         (SELECT r.id FROM refunds r
                            JOIN orders o ON o.id = r.order_id
                            LEFT JOIN payment_attempts p ON p.id = r.payment_attempt_id
                          WHERE NOT (o.status = 'CANCELLED' AND o.cancellation_reason = 'ADMIN'
                                     AND EXISTS (SELECT 1 FROM order_status_changes c
                                                 WHERE c.order_id = o.id AND c.status = 'PAID'))
                             OR r.amount <> o.total
                             OR p.id IS NULL OR p.order_id <> r.order_id OR p.result <> 'APPROVED'
                          ORDER BY r.id LIMIT 1));

  -- order-customer
  PERFORM seed.violation('order-customer', 'orders',
                         (SELECT o.id FROM orders o
                            JOIN users u ON u.id = o.customer_id
                          WHERE o.customer_email <> u.email
                          ORDER BY o.id LIMIT 1));

  -- order-stock (la hora exacta de los movimientos se exige solo a las ordenes semilla)
  PERFORM seed.violation('order-stock', 'orders',
                         (SELECT x.id FROM (
                            SELECT o.id,
                                   (SELECT count(*) FROM stock_movements m
                                    WHERE m.order_id = o.id AND m.product_id = l.product_id
                                      AND m.reason = 'ORDER' AND m.delta = -l.quantity) AS orders_ok,
                                   (SELECT count(*) FROM stock_movements m
                                    WHERE m.order_id = o.id AND m.product_id = l.product_id
                                      AND m.reason = 'ORDER' AND m.delta = -l.quantity
                                      AND m.created_at = o.created_at) AS orders_on_time,
                                   (SELECT count(*) FROM stock_movements m
                                    WHERE m.order_id = o.id AND m.product_id = l.product_id
                                      AND m.reason = 'RELEASE') AS releases,
                                   (SELECT count(*) FROM stock_movements m
                                    WHERE m.order_id = o.id AND m.product_id = l.product_id
                                      AND m.reason = 'RELEASE' AND m.delta = l.quantity) AS releases_ok,
                                   (SELECT count(*) FROM stock_movements m
                                    JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'CANCELLED'
                                    WHERE m.order_id = o.id AND m.product_id = l.product_id
                                      AND m.reason = 'RELEASE' AND m.created_at = c.changed_at) AS releases_on_time,
                                   o.status,
                                   o.id::text LIKE '5eed0000-%' AS is_seed
                            FROM orders o JOIN order_lines l ON l.order_id = o.id) x
                          WHERE x.orders_ok <> 1
                             OR (x.is_seed AND x.orders_on_time <> 1)
                             OR (x.status = 'CANCELLED' AND x.releases_ok <> 1)
                             OR (x.status = 'CANCELLED' AND x.is_seed AND x.releases_on_time <> 1)
                             OR (x.status <> 'CANCELLED' AND x.releases <> 0)
                          ORDER BY x.id LIMIT 1));

  -- admin-actor
  PERFORM seed.violation('admin-actor', 'stock_movements',
                         (SELECT m.id FROM stock_movements m
                          WHERE m.admin_id IS NOT NULL
                            AND NOT EXISTS (SELECT 1 FROM users u
                                            WHERE u.id = m.admin_id AND u.role = 'ADMIN'
                                              AND lower(u.email) = lower(m.admin_email))
                          ORDER BY m.id LIMIT 1));
  PERFORM seed.violation('admin-actor', 'order_status_changes',
                         (SELECT c.id FROM order_status_changes c
                          WHERE c.admin_id IS NOT NULL
                            AND NOT EXISTS (SELECT 1 FROM users u
                                            WHERE u.id = c.admin_id AND u.role = 'ADMIN'
                                              AND lower(u.email) = lower(c.admin_email))
                          ORDER BY c.id LIMIT 1));

  -- review-author (feature 023): el autor es CUSTOMER y recibió el producto en una orden DELIVERED propia
  PERFORM seed.violation('review-author', 'reviews',
                         (SELECT r.id FROM reviews r
                          WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = r.author_id AND u.role = 'CUSTOMER')
                             OR NOT EXISTS (SELECT 1 FROM orders o JOIN order_lines l ON l.order_id = o.id
                                            WHERE o.customer_id = r.author_id AND o.status = 'DELIVERED'
                                              AND l.product_id = r.product_id)
                          ORDER BY r.id LIMIT 1));

  -- review-hidden (feature 023): los campos de ocultación son coherentes con el estado y quien oculta es ADMIN
  PERFORM seed.violation('review-hidden', 'reviews',
                         (SELECT r.id FROM reviews r
                          WHERE (r.status = 'HIDDEN' AND (r.hidden_reason IS NULL OR r.hidden_at IS NULL
                                 OR NOT EXISTS (SELECT 1 FROM users u WHERE u.id = r.hidden_by AND u.role = 'ADMIN')))
                             OR (r.status = 'VISIBLE' AND (r.hidden_reason IS NOT NULL OR r.hidden_by IS NOT NULL
                                 OR r.hidden_at IS NOT NULL))
                          ORDER BY r.id LIMIT 1));

  -- review-rating (feature 023): calificación en 1..5 y una sola reseña por autor y producto
  PERFORM seed.violation('review-rating', 'reviews',
                         (SELECT r.id FROM reviews r
                          WHERE r.rating NOT BETWEEN 1 AND 5
                             OR EXISTS (SELECT 1 FROM reviews d WHERE d.author_id = r.author_id
                                        AND d.product_id = r.product_id AND d.id <> r.id)
                          ORDER BY r.id LIMIT 1));
END
$$;

SELECT seed.assert_invariants();
