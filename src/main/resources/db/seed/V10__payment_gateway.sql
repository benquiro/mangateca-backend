-- Feature 028 (seed) V10: pagos asíncronos, notificaciones duplicadas y aprobación tardía.
-- Órdenes nuevas: 1029 (cliente11@, PENDING_PAYMENT con intento PENDING vigente),
-- 1030 (cliente12@, PAID con intento APPROVED y dos recepciones APPLIED + DUPLICATE),
-- 1031 (cliente13@, CANCELLED EXPIRED con intento APPROVED resuelto tras la expiración, reembolso LATE_APPROVAL y
-- notificación APPLIED).
-- Ids: 5eed0000-0008-4000-8000-<1029..1031>, 0009 <3001..3003>, 000a <3011..3032>, 000b <0031..0033>,
-- 000c <0003>, 000d <5001..5003, 6001>, 0014 <0001..0003> (payment_notifications).
-- Todo dato dependiente se inserta con JOIN a cuentas, productos y órdenes (FR-018 de la 011).

INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total, total_quantity,
                    ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region, ship_phone,
                    created_at, payment_deadline, updated_at)
SELECT v.id::uuid, u.id, u.email, v.status, v.reason, v.total, v.total_quantity, v.recipient, v.street, NULL,
       v.commune, v.region, v.phone, v.created_at, v.created_at + interval '30 minutes', v.updated_at
FROM (VALUES
  ('5eed0000-0008-4000-8000-000000001029', '5eed0000-0006-4000-8000-000000001013', 'PENDING_PAYMENT', NULL::varchar,
   9990, 1, 'Javiera Cliente', 'Pasaje Los Aromos 111', 'Maipú', 'Metropolitana', '+56955550011',
   now() - interval '2 minutes', now() - interval '1 minute'),
  ('5eed0000-0008-4000-8000-000000001030', '5eed0000-0006-4000-8000-000000001014', 'PAID', NULL::varchar,
   19980, 2, 'Cristóbal Cliente', 'Pasaje Los Aromos 112', 'Maipú', 'Metropolitana', '+56955550012',
   now() - interval '2 hours', now() - interval '118 minutes'),
  ('5eed0000-0008-4000-8000-000000001031', '5eed0000-0006-4000-8000-000000001015', 'CANCELLED', 'EXPIRED'::varchar,
   12990, 1, 'Martina Cliente', 'Pasaje Los Aromos 113', 'Maipú', 'Metropolitana', '+56955550013',
   now() - interval '3 days', now() - interval '3 days' + interval '35 minutes')
) AS v(id, user_id, status, reason, total, total_quantity, recipient, street, commune, region, phone,
         created_at, updated_at)
JOIN users u ON u.id = v.user_id::uuid AND u.role = 'CUSTOMER';

INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
SELECT v.id::uuid, o.id, 1, p.id, p.title, v.unit_price, v.quantity, v.unit_price * v.quantity
FROM (VALUES
  ('5eed0000-0009-4000-8000-000000003001', '5eed0000-0008-4000-8000-000000001029',
   '5eed0000-0005-4000-8000-000000000039', 9990, 1),
  ('5eed0000-0009-4000-8000-000000003002', '5eed0000-0008-4000-8000-000000001030',
   '5eed0000-0005-4000-8000-000000000040', 9990, 2),
  ('5eed0000-0009-4000-8000-000000003003', '5eed0000-0008-4000-8000-000000001031',
   '5eed0000-0005-4000-8000-000000000024', 12990, 1)
) AS v(id, order_id, product_id, unit_price, quantity)
JOIN orders o ON o.id = v.order_id::uuid
JOIN products p ON p.id = v.product_id::uuid;

INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at, admin_id,
                                  admin_email, note)
SELECT ('5eed0000-000a-4000-8000-' || lpad((v.base + v.sequence)::text, 12, '0'))::uuid,
       o.id, v.sequence, v.status, v.reason, o.created_at + v.minutes * interval '1 minute',
       NULL, NULL, NULL
FROM (VALUES
  ('5eed0000-0008-4000-8000-000000001029', 3010, 1, 'PENDING_PAYMENT', NULL::varchar, 0),
  ('5eed0000-0008-4000-8000-000000001030', 3020, 1, 'PENDING_PAYMENT', NULL::varchar, 0),
  ('5eed0000-0008-4000-8000-000000001030', 3020, 2, 'PAID', NULL::varchar, 2),
  ('5eed0000-0008-4000-8000-000000001031', 3030, 1, 'PENDING_PAYMENT', NULL::varchar, 0),
  ('5eed0000-0008-4000-8000-000000001031', 3030, 2, 'CANCELLED', 'EXPIRED'::varchar, 30)
) AS v(order_id, base, sequence, status, reason, minutes)
JOIN orders o ON o.id = v.order_id::uuid;

INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, gateway_idempotency_key, attempted_at,
                              resolved_at)
SELECT v.id::uuid, o.id, v.result, o.total, 'sim_' || v.id, v.gateway_key,
       o.created_at + v.attempted_minutes * interval '1 minute',
       CASE WHEN v.resolved_minutes IS NOT NULL
            THEN o.created_at + v.resolved_minutes * interval '1 minute' END
FROM (VALUES
  ('5eed0000-000b-4000-8000-000000000031', '5eed0000-0008-4000-8000-000000001029', 'PENDING', 'gw_seed_0031',
   1, NULL::integer),
  ('5eed0000-000b-4000-8000-000000000032', '5eed0000-0008-4000-8000-000000001030', 'APPROVED', 'gw_seed_0032',
   1, 2),
  ('5eed0000-000b-4000-8000-000000000033', '5eed0000-0008-4000-8000-000000001031', 'APPROVED', 'gw_seed_0033',
   5, 35)
) AS v(id, order_id, result, gateway_key, attempted_minutes, resolved_minutes)
JOIN orders o ON o.id = v.order_id::uuid;

INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at, reason)
SELECT v.id::uuid, o.id, p.id, o.total, 'sim_refund_' || v.id, o.created_at + interval '35 minutes', 'LATE_APPROVAL'
FROM (VALUES
  ('5eed0000-000c-4000-8000-000000000003', '5eed0000-0008-4000-8000-000000001031',
   '5eed0000-000b-4000-8000-000000000033')
) AS v(id, order_id, attempt_id)
JOIN orders o ON o.id = v.order_id::uuid
JOIN payment_attempts p ON p.id = v.attempt_id::uuid AND p.order_id = o.id;

INSERT INTO payment_notifications (id, request_id, gateway_payment_id, payment_attempt_id, outcome, received_at)
SELECT v.id::uuid, v.request_id, p.gateway_reference, p.id, v.outcome, p.resolved_at + v.offset_seconds * interval '1 second'
FROM (VALUES
  ('5eed0000-0014-4000-8000-000000000001', 'seed-notif-1030-1', '5eed0000-000b-4000-8000-000000000032', 'APPLIED', 0),
  ('5eed0000-0014-4000-8000-000000000002', 'seed-notif-1030-2', '5eed0000-000b-4000-8000-000000000032', 'DUPLICATE', 5),
  ('5eed0000-0014-4000-8000-000000000003', 'seed-notif-1031-1', '5eed0000-000b-4000-8000-000000000033', 'APPLIED', 0)
) AS v(id, request_id, attempt_id, outcome, offset_seconds)
JOIN payment_attempts p ON p.id = v.attempt_id::uuid;

-- Movimientos ORDER/RELEASE de las tres órdenes nuevas y recálculo de la cadena de stock.
INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, created_at, order_id)
SELECT ('5eed0000-000d-4000-8000-' || lpad((5000 + row_number() OVER (ORDER BY o.id, l.position))::text, 12, '0'))::uuid,
       l.product_id, -l.quantity, 0, 'ORDER', 600000 + row_number() OVER (ORDER BY o.id, l.position), o.created_at, o.id
FROM order_lines l
JOIN orders o ON o.id = l.order_id
WHERE o.id IN ('5eed0000-0008-4000-8000-000000001029'::uuid,
               '5eed0000-0008-4000-8000-000000001030'::uuid,
               '5eed0000-0008-4000-8000-000000001031'::uuid);

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, created_at, order_id)
SELECT ('5eed0000-000d-4000-8000-' || lpad((6000 + row_number() OVER (ORDER BY o.id, l.position))::text, 12, '0'))::uuid,
       l.product_id, l.quantity, 0, 'RELEASE', 700000 + row_number() OVER (ORDER BY o.id, l.position), c.changed_at, o.id
FROM order_lines l
JOIN orders o ON o.id = l.order_id
JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'CANCELLED'
WHERE o.id = '5eed0000-0008-4000-8000-000000001031'::uuid;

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

  -- order-payment (feature 028): PAID tiene APPROVED; APPROVED paga o tiene LATE_APPROVAL; a lo más un PENDING solo en PENDING_PAYMENT o CANCELLED
  PERFORM seed.violation('order-payment', 'orders',
                         (SELECT bad.order_id FROM (
                            SELECT o.id AS order_id FROM orders o
                              JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
                            WHERE NOT EXISTS (SELECT 1 FROM payment_attempts p
                                              WHERE p.order_id = o.id AND p.result = 'APPROVED'
                                                AND p.amount = o.total AND p.attempted_at <= c.changed_at)
                            UNION ALL
                            SELECT p.order_id FROM payment_attempts p
                              JOIN orders o ON o.id = p.order_id
                            WHERE p.result = 'APPROVED'
                              AND NOT EXISTS (SELECT 1 FROM order_status_changes c
                                              WHERE c.order_id = p.order_id AND c.status = 'PAID')
                              AND NOT (o.status = 'CANCELLED'
                                       AND EXISTS (SELECT 1 FROM refunds r
                                                   WHERE r.order_id = o.id AND r.payment_attempt_id = p.id
                                                     AND r.reason = 'LATE_APPROVAL' AND r.amount = o.total))
                            UNION ALL
                            SELECT p.order_id FROM payment_attempts p
                              JOIN order_status_changes c ON c.order_id = p.order_id AND c.sequence = 2
                            WHERE p.attempted_at > c.changed_at
                            UNION ALL
                            SELECT p.order_id FROM payment_attempts p
                            WHERE p.result = 'PENDING'
                            GROUP BY p.order_id
                            HAVING count(*) > 1
                            UNION ALL
                            SELECT p.order_id FROM payment_attempts p
                              JOIN orders o ON o.id = p.order_id
                            WHERE p.result = 'PENDING'
                              AND o.status NOT IN ('PENDING_PAYMENT', 'CANCELLED')
                          ) bad ORDER BY bad.order_id LIMIT 1));

  -- order-refund (feature 028): ADMIN_CANCELLATION exige PAID previo y cancelación ADMIN; LATE_APPROVAL exige CANCELLED sin PAID
  PERFORM seed.violation('order-refund', 'refunds',
                         (SELECT r.id FROM refunds r
                            JOIN orders o ON o.id = r.order_id
                            LEFT JOIN payment_attempts p ON p.id = r.payment_attempt_id
                          WHERE r.amount <> o.total
                             OR p.id IS NULL OR p.order_id <> r.order_id OR p.result <> 'APPROVED'
                             OR r.reason NOT IN ('ADMIN_CANCELLATION', 'LATE_APPROVAL')
                             OR (r.reason = 'ADMIN_CANCELLATION' AND NOT (
                                 o.status = 'CANCELLED' AND o.cancellation_reason = 'ADMIN'
                                 AND EXISTS (SELECT 1 FROM order_status_changes c
                                             WHERE c.order_id = o.id AND c.status = 'PAID')))
                             OR (r.reason = 'LATE_APPROVAL' AND NOT (
                                 o.status = 'CANCELLED'
                                 AND NOT EXISTS (SELECT 1 FROM order_status_changes c
                                                 WHERE c.order_id = o.id AND c.status = 'PAID')))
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

  -- wishlist-owner (feature 024): el dueño de cada elemento y de cada aviso es CUSTOMER (el id es el del cliente)
  PERFORM seed.violation('wishlist-owner', 'wishlist_items',
                         (SELECT w.customer_id FROM wishlist_items w
                          WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = w.customer_id AND u.role = 'CUSTOMER')
                          ORDER BY w.customer_id, w.product_id LIMIT 1));
  PERFORM seed.violation('wishlist-owner', 'restock_alerts',
                         (SELECT a.id FROM restock_alerts a
                          WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = a.customer_id AND u.role = 'CUSTOMER')
                          ORDER BY a.id LIMIT 1));

  -- wishlist-product (feature 024): el producto de cada elemento existe y no es DRAFT
  PERFORM seed.violation('wishlist-product', 'wishlist_items',
                         (SELECT w.customer_id FROM wishlist_items w
                          WHERE NOT EXISTS (SELECT 1 FROM products p WHERE p.id = w.product_id AND p.status <> 'DRAFT')
                          ORDER BY w.customer_id, w.product_id LIMIT 1));

  -- wishlist-capacity (feature 024): como máximo 100 elementos por cliente
  PERFORM seed.violation('wishlist-capacity', 'wishlist_items',
                         (SELECT w.customer_id FROM wishlist_items w
                          GROUP BY w.customer_id
                          HAVING count(*) > 100
                          ORDER BY w.customer_id LIMIT 1));

  -- alert-movement (feature 024, R13): cada aviso corresponde a un movimiento real de 0 a 1 o más del producto, con la
  -- misma versión y el mismo instante
  PERFORM seed.violation('alert-movement', 'restock_alerts',
                         (SELECT a.id FROM restock_alerts a
                          WHERE NOT EXISTS (SELECT 1 FROM stock_movements m
                                            WHERE m.product_id = a.product_id AND m.stock_version = a.stock_version
                                              AND m.delta > 0 AND m.quantity_after - m.delta = 0
                                              AND m.created_at = a.created_at)
                          ORDER BY a.id LIMIT 1));

  -- recovery-token-live (feature 012): como máximo un token de recuperación sin consumir ni invalidar por cuenta
  PERFORM seed.violation('recovery-token-live', 'password_recovery_tokens',
                         (SELECT t.user_id FROM password_recovery_tokens t
                          WHERE t.used_at IS NULL AND t.invalidated_at IS NULL
                          GROUP BY t.user_id
                          HAVING count(*) > 1
                          ORDER BY t.user_id LIMIT 1));

  -- recovery-token-owner (feature 012): ningún token de una cuenta inexistente
  PERFORM seed.violation('recovery-token-owner', 'password_recovery_tokens',
                         (SELECT t.id FROM password_recovery_tokens t
                          WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = t.user_id)
                          ORDER BY t.id LIMIT 1));

  -- payment-notification (feature 028): cada recepción apunta a un intento existente coherente o es UNKNOWN sin intento
  PERFORM seed.violation('payment-notification', 'payment_notifications',
                         (SELECT n.id FROM payment_notifications n
                            LEFT JOIN payment_attempts p ON p.id = n.payment_attempt_id
                          WHERE (n.outcome = 'UNKNOWN' AND (n.payment_attempt_id IS NOT NULL
                                 OR EXISTS (SELECT 1 FROM payment_attempts e
                                            WHERE e.gateway_reference = n.gateway_payment_id)))
                             OR (n.outcome <> 'UNKNOWN' AND (p.id IS NULL
                                 OR p.gateway_reference <> n.gateway_payment_id))
                          ORDER BY n.id LIMIT 1));
END
$$;

SELECT seed.assert_invariants();
