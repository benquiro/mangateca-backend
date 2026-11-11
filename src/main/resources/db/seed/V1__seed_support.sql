-- Feature 011 (seed): soporte de la semilla. Solo existe en local; la crea el runner con su propio historial.
-- seed.assert_invariants() verifica las reglas entre filas y tablas que la BD no expresa (research R6).
-- Una feature futura que anada una invariante la reemplaza con CREATE OR REPLACE en su propia version.

CREATE SCHEMA seed;

CREATE FUNCTION seed.isbn_valid(isbn text) RETURNS boolean
  LANGUAGE plpgsql IMMUTABLE
AS
$$
DECLARE
  total integer := 0;
  i     integer;
  c     text;
BEGIN
  IF length(isbn) = 13 THEN
    FOR i IN 1..12
      LOOP
        total := total + substr(isbn, i, 1)::integer * CASE WHEN i % 2 = 1 THEN 1 ELSE 3 END;
      END LOOP;
    RETURN (10 - total % 10) % 10 = substr(isbn, 13, 1)::integer;
  ELSIF length(isbn) = 10 THEN
    FOR i IN 1..10
      LOOP
        c := substr(isbn, i, 1);
        total := total + (11 - i) * CASE WHEN c = 'X' THEN 10 ELSE c::integer END;
      END LOOP;
    RETURN total % 11 = 0;
  END IF;
  RETURN false;
END
$$;

-- Lanza la violacion cuando se le pasa la primera fila ofensora de una regla.
CREATE FUNCTION seed.violation(rule text, tbl text, row_id uuid) RETURNS void
  LANGUAGE plpgsql
AS
$$
BEGIN
  IF row_id IS NOT NULL THEN
    RAISE EXCEPTION 'seed invariant % violated by % %', rule, tbl, row_id;
  END IF;
END
$$;

CREATE FUNCTION seed.assert_invariants() RETURNS void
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
END
$$;

SELECT seed.assert_invariants();
