-- Feature 012 (seed) V9: recuperación de cuenta y correo de reposición.
-- Tokens de recuperación en los tres estados terminales, para cliente@mangateca.example (C) y otaku@example.com (E): usado,
-- expirado (sin consumir, vencido hace días) e invalidado (reemplazado por otra solicitud). El hash es aleatorio y no
-- hay valor en claro conocido: son historial, no sirven para restablecer ninguna contraseña. Ninguno está vigente.
-- cliente02@example.com desea Saga, Vol. 2 (agotado) y tiene el correo de reposición desactivado; cliente01@example.com no
-- tiene fila (activado): al reponer Saga, Vol. 2 solo cliente01@ recibe correo. restock_email_log queda vacío.
-- Ids de tokens: 5eed0000-0013-4000-8000-<n>. Todo dato dependiente se inserta con JOIN a cuentas (FR-018 de la 011).

INSERT INTO password_recovery_tokens (id, user_id, token_hash, issued_at, expires_at, used_at, invalidated_at)
SELECT ('5eed0000-0013-4000-8000-' || lpad(v.n::text, 12, '0'))::uuid, u.id,
       decode(md5(gen_random_uuid()::text) || md5(gen_random_uuid()::text), 'hex'),
       now() - v.days * interval '1 day',
       now() - v.days * interval '1 day' + interval '30 minutes',
       CASE v.state WHEN 'used' THEN now() - v.days * interval '1 day' + interval '5 minutes' END,
       CASE v.state WHEN 'invalidated' THEN now() - v.days * interval '1 day' + interval '1 minute' END
FROM (VALUES
  (1, '5eed0000-0006-4000-8000-000000000002', 'used', 3),
  (2, '5eed0000-0006-4000-8000-000000000002', 'expired', 2),
  (3, '5eed0000-0006-4000-8000-000000000002', 'invalidated', 1),
  (4, '5eed0000-0006-4000-8000-000000000004', 'used', 3),
  (5, '5eed0000-0006-4000-8000-000000000004', 'expired', 2),
  (6, '5eed0000-0006-4000-8000-000000000004', 'invalidated', 1)
) AS v(n, user_id, state, days)
JOIN users u ON u.id = v.user_id::uuid AND u.role = 'CUSTOMER';

INSERT INTO restock_email_preferences (customer_id, enabled, updated_at)
SELECT u.id, false, now() - interval '5 days'
FROM users u
WHERE u.id = '5eed0000-0006-4000-8000-000000001004'::uuid AND u.role = 'CUSTOMER';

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
END
$$;

SELECT seed.assert_invariants();
