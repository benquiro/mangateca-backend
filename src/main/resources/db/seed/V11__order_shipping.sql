-- Feature 029 (seed) V11: costos de envío, despachos por transportista, historial de correcciones y auditoría
-- ORDER_SHIPMENT (FR-028, data-model §8).
-- Órdenes nuevas: 3001 (cliente14@, PENDING_PAYMENT c/envío 3990), 3002 (cliente14@, PAID c/envío 3990),
-- 3003 (cliente14@, SHIPPED CHILEXPRESS c/envío 3990), 3004 (cliente15@, SHIPPED STARKEN c/envío 3990),
-- 3005 (cliente15@, SHIPPED CORREOS_CHILE c/envío 3990), 3006 (cliente15@, SHIPPED BLUE_EXPRESS corregida desde
-- CHILEXPRESS, 1 fila en shipment_corrections y 2 entradas ORDER_SHIPMENT), 3007 (cliente14@, DELIVERED CHILEXPRESS
-- c/envío 3990), 3008 (cliente15@, DELIVERED STARKEN envío gratis >= 50.000), 3009 (cliente14@, CANCELLED ADMIN desde
-- PAID con Refund ADMIN_CANCELLATION por el total con envío).
-- Ids: 5eed0000-0008 <3001..3009>, 0009 <4001..4009>, 000a <4010..4094>, 000b <3001..3008>, 000c <0004>,
-- 000d <7001..7009, 8001>, 0010 <6001..6009, 7001..7007>, 0015 <0001> (shipment_correction).
-- Todo dato dependiente se inserta con JOIN a cuentas, productos y órdenes (FR-018 de la 011).

INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total, shipping_cost, total_quantity,
                    ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region, ship_phone,
                    shipment_carrier, shipment_tracking_number, shipped_at, created_at, payment_deadline, updated_at)
SELECT v.id::uuid, u.id, u.email, v.status, v.reason, v.total, v.shipping_cost, v.total_quantity, v.recipient, v.street,
       NULL, v.commune, v.region, v.phone, v.carrier, v.tracking,
       CASE WHEN v.shipped_minutes IS NOT NULL THEN v.created_at + v.shipped_minutes * interval '1 minute' END,
       v.created_at, v.created_at + interval '30 minutes',
       v.created_at + v.updated_minutes * interval '1 minute'
FROM (VALUES
  ('5eed0000-0008-4000-8000-000000003001', '5eed0000-0006-4000-8000-000000001016', 'PENDING_PAYMENT', NULL::varchar,
   13980, 3990, 1, 'Agustín Cliente', 'Pasaje Los Aromos 114', 'Maipú', 'Metropolitana', '+56955550014',
   NULL::varchar, NULL::varchar, NULL::integer, now() - interval '5 minutes', 0),
  ('5eed0000-0008-4000-8000-000000003002', '5eed0000-0006-4000-8000-000000001016', 'PAID', NULL::varchar,
   13980, 3990, 1, 'Agustín Cliente', 'Pasaje Los Aromos 114', 'Maipú', 'Metropolitana', '+56955550014',
   NULL::varchar, NULL::varchar, NULL::integer, now() - interval '6 days', 2),
  ('5eed0000-0008-4000-8000-000000003003', '5eed0000-0006-4000-8000-000000001016', 'SHIPPED', NULL::varchar,
   13980, 3990, 1, 'Agustín Cliente', 'Pasaje Los Aromos 114', 'Maipú', 'Metropolitana', '+56955550014',
   'CHILEXPRESS'::varchar, 'CHX-3003001'::varchar, 1440, now() - interval '5 days', 1440),
  ('5eed0000-0008-4000-8000-000000003004', '5eed0000-0006-4000-8000-000000001017', 'SHIPPED', NULL::varchar,
   13980, 3990, 1, 'Emilia Cliente', 'Pasaje Los Aromos 115', 'Maipú', 'Metropolitana', '+56955550015',
   'STARKEN'::varchar, 'STK-3004001'::varchar, 1440, now() - interval '5 days' + interval '1 hour', 1440),
  ('5eed0000-0008-4000-8000-000000003005', '5eed0000-0006-4000-8000-000000001017', 'SHIPPED', NULL::varchar,
   13980, 3990, 1, 'Emilia Cliente', 'Pasaje Los Aromos 115', 'Maipú', 'Metropolitana', '+56955550015',
   'CORREOS_CHILE'::varchar, 'CC-3005001'::varchar, 1440, now() - interval '4 days', 1440),
  ('5eed0000-0008-4000-8000-000000003006', '5eed0000-0006-4000-8000-000000001017', 'SHIPPED', NULL::varchar,
   13980, 3990, 1, 'Emilia Cliente', 'Pasaje Los Aromos 115', 'Maipú', 'Metropolitana', '+56955550015',
   'BLUE_EXPRESS'::varchar, 'BX-3006001'::varchar, 1440, now() - interval '4 days' + interval '2 hours', 1560),
  ('5eed0000-0008-4000-8000-000000003007', '5eed0000-0006-4000-8000-000000001016', 'DELIVERED', NULL::varchar,
   13980, 3990, 1, 'Agustín Cliente', 'Pasaje Los Aromos 114', 'Maipú', 'Metropolitana', '+56955550014',
   'CHILEXPRESS'::varchar, 'CHX-3007001'::varchar, 1440, now() - interval '9 days', 4320),
  ('5eed0000-0008-4000-8000-000000003008', '5eed0000-0006-4000-8000-000000001017', 'DELIVERED', NULL::varchar,
   59940, 0, 6, 'Emilia Cliente', 'Pasaje Los Aromos 115', 'Maipú', 'Metropolitana', '+56955550015',
   'STARKEN'::varchar, 'STK-3008001'::varchar, 1440, now() - interval '8 days', 4320),
  ('5eed0000-0008-4000-8000-000000003009', '5eed0000-0006-4000-8000-000000001016', 'CANCELLED', 'ADMIN'::varchar,
   13980, 3990, 1, 'Agustín Cliente', 'Pasaje Los Aromos 114', 'Maipú', 'Metropolitana', '+56955550014',
   NULL::varchar, NULL::varchar, NULL::integer, now() - interval '7 days', 1440)
) AS v(id, user_id, status, reason, total, shipping_cost, total_quantity, recipient, street, commune, region, phone,
         carrier, tracking, shipped_minutes, created_at, updated_minutes)
JOIN users u ON u.id = v.user_id::uuid AND u.role = 'CUSTOMER';

INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
SELECT v.id::uuid, o.id, 1, p.id, p.title, 9990, o.total_quantity, 9990 * o.total_quantity
FROM (VALUES
  ('5eed0000-0009-4000-8000-000000004001', '5eed0000-0008-4000-8000-000000003001'),
  ('5eed0000-0009-4000-8000-000000004002', '5eed0000-0008-4000-8000-000000003002'),
  ('5eed0000-0009-4000-8000-000000004003', '5eed0000-0008-4000-8000-000000003003'),
  ('5eed0000-0009-4000-8000-000000004004', '5eed0000-0008-4000-8000-000000003004'),
  ('5eed0000-0009-4000-8000-000000004005', '5eed0000-0008-4000-8000-000000003005'),
  ('5eed0000-0009-4000-8000-000000004006', '5eed0000-0008-4000-8000-000000003006'),
  ('5eed0000-0009-4000-8000-000000004007', '5eed0000-0008-4000-8000-000000003007'),
  ('5eed0000-0009-4000-8000-000000004008', '5eed0000-0008-4000-8000-000000003008'),
  ('5eed0000-0009-4000-8000-000000004009', '5eed0000-0008-4000-8000-000000003009')
) AS v(id, order_id)
JOIN orders o ON o.id = v.order_id::uuid
JOIN products p ON p.id = '5eed0000-0005-4000-8000-000000000004'::uuid;

INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at, admin_id,
                                  admin_email, note)
SELECT ('5eed0000-000a-4000-8000-' || lpad((v.base + v.sequence)::text, 12, '0'))::uuid,
       o.id, v.sequence, v.status, v.reason, o.created_at + v.minutes * interval '1 minute',
       a.id, a.email, v.note
FROM (VALUES
  ('5eed0000-0008-4000-8000-000000003001', 4010, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003002', 4020, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003002', 4020, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003003', 4030, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003003', 4030, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003003', 4030, 3, 'SHIPPED', NULL::varchar, 1440, 'admin@mangateca.example', 'Despachado con Chilexpress'),
  ('5eed0000-0008-4000-8000-000000003004', 4040, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003004', 4040, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003004', 4040, 3, 'SHIPPED', NULL::varchar, 1440, 'operaciones@mangateca.example', 'Despachado con Starken'),
  ('5eed0000-0008-4000-8000-000000003005', 4050, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003005', 4050, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003005', 4050, 3, 'SHIPPED', NULL::varchar, 1440, 'admin@mangateca.example', 'Despachado con Correos de Chile'),
  ('5eed0000-0008-4000-8000-000000003006', 4060, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003006', 4060, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003006', 4060, 3, 'SHIPPED', NULL::varchar, 1440, 'admin@mangateca.example', 'Despacho inicial'),
  ('5eed0000-0008-4000-8000-000000003007', 4070, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003007', 4070, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003007', 4070, 3, 'SHIPPED', NULL::varchar, 1440, 'operaciones@mangateca.example', 'Despachado con Chilexpress'),
  ('5eed0000-0008-4000-8000-000000003007', 4070, 4, 'DELIVERED', NULL::varchar, 4320, 'operaciones@mangateca.example', 'Entregado al cliente'),
  ('5eed0000-0008-4000-8000-000000003008', 4080, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003008', 4080, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003008', 4080, 3, 'SHIPPED', NULL::varchar, 1440, 'admin@mangateca.example', 'Despachado con Starken'),
  ('5eed0000-0008-4000-8000-000000003008', 4080, 4, 'DELIVERED', NULL::varchar, 4320, 'admin@mangateca.example', 'Entregado con envío gratis'),
  ('5eed0000-0008-4000-8000-000000003009', 4090, 1, 'PENDING_PAYMENT', NULL::varchar, 0, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003009', 4090, 2, 'PAID', NULL::varchar, 2, NULL::varchar, NULL::varchar),
  ('5eed0000-0008-4000-8000-000000003009', 4090, 3, 'CANCELLED', 'ADMIN'::varchar, 1440, 'admin@mangateca.example', 'Cancelada antes de despacho')
) AS v(order_id, base, sequence, status, reason, minutes, actor_email, note)
JOIN orders o ON o.id = v.order_id::uuid
LEFT JOIN users a ON v.actor_email IS NOT NULL AND lower(a.email) = v.actor_email AND a.role = 'ADMIN';

INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, gateway_idempotency_key, attempted_at,
                              resolved_at)
SELECT v.id::uuid, o.id, 'APPROVED', o.total, 'sim_' || v.id, 'gw_seed_' || v.suffix,
       o.created_at + interval '1 minute', o.created_at + interval '2 minutes'
FROM (VALUES
  ('5eed0000-000b-4000-8000-000000003002', '5eed0000-0008-4000-8000-000000003002', '3002'),
  ('5eed0000-000b-4000-8000-000000003003', '5eed0000-0008-4000-8000-000000003003', '3003'),
  ('5eed0000-000b-4000-8000-000000003004', '5eed0000-0008-4000-8000-000000003004', '3004'),
  ('5eed0000-000b-4000-8000-000000003005', '5eed0000-0008-4000-8000-000000003005', '3005'),
  ('5eed0000-000b-4000-8000-000000003006', '5eed0000-0008-4000-8000-000000003006', '3006'),
  ('5eed0000-000b-4000-8000-000000003007', '5eed0000-0008-4000-8000-000000003007', '3007'),
  ('5eed0000-000b-4000-8000-000000003008', '5eed0000-0008-4000-8000-000000003008', '3008'),
  ('5eed0000-000b-4000-8000-000000003009', '5eed0000-0008-4000-8000-000000003009', '3009')
) AS v(id, order_id, suffix)
JOIN orders o ON o.id = v.order_id::uuid;

INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at, reason)
SELECT '5eed0000-000c-4000-8000-000000000004'::uuid, o.id, p.id, o.total,
       'sim_refund_5eed0000-000c-4000-8000-000000000004', o.updated_at, 'ADMIN_CANCELLATION'
FROM orders o
JOIN payment_attempts p ON p.order_id = o.id AND p.result = 'APPROVED'
WHERE o.id = '5eed0000-0008-4000-8000-000000003009'::uuid;

-- Corrección del despacho de la orden 3006 (CHILEXPRESS CHX-3006000 → BLUE_EXPRESS BX-3006001).
INSERT INTO shipment_corrections (id, order_id, sequence, admin_id, admin_email, previous_carrier,
                                  previous_tracking_number, carrier, tracking_number, corrected_at)
SELECT '5eed0000-0015-4000-8000-000000000001'::uuid, o.id, 1, a.id, a.email,
       'CHILEXPRESS', 'CHX-3006000', o.shipment_carrier, o.shipment_tracking_number, o.updated_at
FROM orders o
JOIN users a ON lower(a.email) = 'operaciones@mangateca.example' AND a.role = 'ADMIN'
WHERE o.id = '5eed0000-0008-4000-8000-000000003006'::uuid;

-- Auditoría ORDER_STATUS de las transiciones administrativas nuevas (mantiene paridad 1:1 con order_status_changes).
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((6000 + row_number() OVER (ORDER BY c.changed_at, c.id))::text, 12, '0'))::uuid,
       'ORDER_STATUS', c.admin_id, c.admin_email, 'ORDER', c.order_id, c.previous_status, c.status, NULL, c.note,
       r.gateway_reference, c.changed_at
FROM (SELECT x.id, x.order_id, x.status, x.note, x.admin_id, x.admin_email, x.changed_at,
             lag(x.status) OVER (PARTITION BY x.order_id ORDER BY x.sequence) AS previous_status
      FROM order_status_changes x
      WHERE x.order_id BETWEEN '5eed0000-0008-4000-8000-000000003001'::uuid AND '5eed0000-0008-4000-8000-000000003009'::uuid) c
LEFT JOIN refunds r ON r.order_id = c.order_id AND c.status = 'CANCELLED' AND c.previous_status = 'PAID'
WHERE c.admin_id IS NOT NULL;

-- Auditoría ORDER_SHIPMENT: un despacho inicial (previous_value NULL) por cada orden despachada y la corrección de 3006.
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((7000 + row_number() OVER (ORDER BY c.changed_at, c.order_id))::text, 12, '0'))::uuid,
       'ORDER_SHIPMENT', c.admin_id, c.admin_email, 'ORDER', o.id, NULL,
       CASE WHEN o.id = '5eed0000-0008-4000-8000-000000003006'::uuid
            THEN 'CHILEXPRESS CHX-3006000'
            ELSE o.shipment_carrier || ' ' || o.shipment_tracking_number END,
       NULL, NULL, NULL, c.changed_at
FROM orders o
JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'SHIPPED'
WHERE o.id BETWEEN '5eed0000-0008-4000-8000-000000003003'::uuid AND '5eed0000-0008-4000-8000-000000003008'::uuid;

INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT '5eed0000-0010-4000-8000-000000007007'::uuid, 'ORDER_SHIPMENT', sc.admin_id, sc.admin_email, 'ORDER',
       sc.order_id, sc.previous_carrier || ' ' || sc.previous_tracking_number,
       sc.carrier || ' ' || sc.tracking_number, NULL, NULL, NULL, sc.corrected_at
FROM shipment_corrections sc
WHERE sc.id = '5eed0000-0015-4000-8000-000000000001'::uuid;

-- Movimientos ORDER/RELEASE de las nueve órdenes nuevas y recálculo de la cadena de stock.
INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, created_at, order_id)
SELECT ('5eed0000-000d-4000-8000-' || lpad((7000 + row_number() OVER (ORDER BY o.id, l.position))::text, 12, '0'))::uuid,
       l.product_id, -l.quantity, 0, 'ORDER', 800000 + row_number() OVER (ORDER BY o.id, l.position), o.created_at, o.id
FROM order_lines l
JOIN orders o ON o.id = l.order_id
WHERE o.id BETWEEN '5eed0000-0008-4000-8000-000000003001'::uuid AND '5eed0000-0008-4000-8000-000000003009'::uuid;

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, created_at, order_id)
SELECT '5eed0000-000d-4000-8000-000000008001'::uuid,
       l.product_id, l.quantity, 0, 'RELEASE', 900001, c.changed_at, o.id
FROM order_lines l
JOIN orders o ON o.id = l.order_id
JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'CANCELLED'
WHERE o.id = '5eed0000-0008-4000-8000-000000003009'::uuid;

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

  -- order-total (feature 029): total = products_subtotal + shipping_cost
  PERFORM seed.violation('order-total', 'orders',
                         (SELECT o.id FROM orders o
                          WHERE o.shipping_cost < 0
                             OR o.products_subtotal <> COALESCE((SELECT sum(l.subtotal) FROM order_lines l WHERE l.order_id = o.id), 0)
                             OR o.total <> o.products_subtotal + o.shipping_cost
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

  -- order-shipment (feature 029): despacho coherente solo en SHIPPED/DELIVERED y con shipped_at igual al cambio SHIPPED
  PERFORM seed.violation('order-shipment', 'orders',
                         (SELECT o.id FROM orders o
                          WHERE (o.shipment_carrier IS NOT NULL OR o.shipment_tracking_number IS NOT NULL
                                 OR o.shipped_at IS NOT NULL)
                            AND (o.status NOT IN ('SHIPPED', 'DELIVERED')
                              OR o.shipment_carrier IS NULL
                              OR o.shipment_tracking_number IS NULL
                              OR o.shipped_at IS NULL
                              OR NOT EXISTS (SELECT 1 FROM order_status_changes c
                                             WHERE c.order_id = o.id AND c.status = 'SHIPPED'
                                               AND c.changed_at = o.shipped_at))
                          ORDER BY o.id LIMIT 1));

  -- shipment-correction (feature 029): correcciones solo en órdenes con despacho, secuencia contigua y última igual al vigente
  PERFORM seed.violation('shipment-correction', 'orders',
                         (SELECT bad.order_id FROM (
                            SELECT sc.order_id FROM shipment_corrections sc
                              JOIN orders o ON o.id = sc.order_id
                            WHERE o.shipment_carrier IS NULL OR o.shipment_tracking_number IS NULL
                               OR o.shipped_at IS NULL OR sc.corrected_at < o.shipped_at
                               OR NOT EXISTS (SELECT 1 FROM users u
                                              WHERE u.id = sc.admin_id AND u.role = 'ADMIN'
                                                AND lower(u.email) = lower(sc.admin_email))
                            UNION ALL
                            SELECT sc.order_id FROM shipment_corrections sc
                            GROUP BY sc.order_id
                            HAVING min(sc.sequence) <> 1 OR count(*) <> max(sc.sequence)
                            UNION ALL
                            SELECT s.order_id FROM (SELECT sc.order_id, sc.previous_carrier, sc.previous_tracking_number,
                                                           sc.corrected_at,
                                                           lag(sc.carrier) OVER w AS prior_carrier,
                                                           lag(sc.tracking_number) OVER w AS prior_tracking,
                                                           lag(sc.corrected_at) OVER w AS prior_at
                                                    FROM shipment_corrections sc
                                                    WINDOW w AS (PARTITION BY sc.order_id ORDER BY sc.sequence)) s
                            WHERE s.prior_at IS NOT NULL
                              AND (s.corrected_at < s.prior_at
                                OR s.previous_carrier IS DISTINCT FROM s.prior_carrier
                                OR s.previous_tracking_number IS DISTINCT FROM s.prior_tracking)
                            UNION ALL
                            SELECT o.id FROM orders o
                              JOIN LATERAL (SELECT sc.carrier, sc.tracking_number FROM shipment_corrections sc
                                            WHERE sc.order_id = o.id ORDER BY sc.sequence DESC LIMIT 1) lc ON true
                            WHERE lc.carrier IS DISTINCT FROM o.shipment_carrier
                               OR lc.tracking_number IS DISTINCT FROM o.shipment_tracking_number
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
