-- Feature 019 (seed) V6: auditoría administrativa con los cinco tipos de cambio.
-- Los datos dependientes se derivan de las filas semilla ya cargadas (productos, movimientos de stock, historial de
-- órdenes, reembolsos y cuentas) con JOIN, de modo que cada entrada coincide con su origen y, si una cuenta semilla
-- se omitió (FR-018 de la 011), sus entradas también. Ids: 5eed0000-0010-4000-8000-<n>; 1xxx precios, 2xxx stock,
-- 3xxx órdenes, 4xxx cuentas. Los instantes son los de los datos de origen o relativos a now(), nunca futuros.

-- PRODUCT_PRICE: precio inicial (sin valor anterior) de diez productos publicados. En tres de ellos el precio
-- inicial era menor que el vigente; su cambio posterior se inserta más abajo.
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((1000 + v.n)::text, 12, '0'))::uuid, 'PRODUCT_PRICE', a.id, a.email,
       'PRODUCT', p.id, NULL, COALESCE(v.initial_price, p.price)::text || ' CLP', NULL, NULL, NULL, p.created_at
FROM (VALUES
  (1, '5eed0000-0005-4000-8000-000000000001', 16990),
  (2, '5eed0000-0005-4000-8000-000000000002', NULL::int),
  (3, '5eed0000-0005-4000-8000-000000000003', 9990),
  (4, '5eed0000-0005-4000-8000-000000000004', 8990),
  (5, '5eed0000-0005-4000-8000-000000000005', NULL::int),
  (6, '5eed0000-0005-4000-8000-000000000006', NULL::int),
  (7, '5eed0000-0005-4000-8000-000000000007', NULL::int),
  (8, '5eed0000-0005-4000-8000-000000000008', NULL::int),
  (9, '5eed0000-0005-4000-8000-000000000009', NULL::int),
  (10, '5eed0000-0005-4000-8000-000000000010', NULL::int)
) AS v(n, product_id, initial_price)
JOIN products p ON p.id = v.product_id::uuid
JOIN users a ON lower(a.email) = 'admin@mangateca.example';

-- PRODUCT_PRICE: cambio posterior al precio vigente de la semilla (el anterior es el precio inicial de arriba).
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((1100 + v.n)::text, 12, '0'))::uuid, 'PRODUCT_PRICE', a.id, a.email,
       'PRODUCT', p.id, v.initial_price::text || ' CLP', p.price::text || ' CLP', NULL, NULL, NULL,
       p.created_at + v.days * interval '1 day'
FROM (VALUES
  (1, '5eed0000-0005-4000-8000-000000000001', 16990, 20, 'admin@mangateca.example'),
  (2, '5eed0000-0005-4000-8000-000000000003', 9990, 25, 'admin@mangateca.example'),
  (3, '5eed0000-0005-4000-8000-000000000004', 8990, 30, 'operaciones@mangateca.example')
) AS v(n, product_id, initial_price, days, author_email)
JOIN products p ON p.id = v.product_id::uuid AND p.price::int <> v.initial_price
JOIN users a ON lower(a.email) = v.author_email;

-- STOCK_ADJUSTMENT: una entrada por cada ajuste manual de V4 (los movimientos con administrador), con su autor,
-- cantidades, motivo, nota e instante. Las reservas y liberaciones de órdenes no se auditan.
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((2000 + row_number() OVER (ORDER BY m.created_at, m.id))::text, 12, '0'))::uuid,
       'STOCK_ADJUSTMENT', m.admin_id, m.admin_email, 'PRODUCT', m.product_id,
       (m.quantity_after - m.delta)::text, m.quantity_after::text, m.reason, m.note, NULL, m.created_at
FROM stock_movements m
WHERE m.admin_id IS NOT NULL AND m.id::text LIKE '5eed0000-%';

-- ORDER_STATUS: una entrada por cada transición administrativa de V4 (envío, entrega y cancelación). La cancelación
-- de una orden pagada lleva la referencia de su reembolso.
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT ('5eed0000-0010-4000-8000-' || lpad((3000 + row_number() OVER (ORDER BY c.changed_at, c.id))::text, 12, '0'))::uuid,
       'ORDER_STATUS', c.admin_id, c.admin_email, 'ORDER', c.order_id, c.previous_status, c.status, NULL, c.note,
       r.gateway_reference, c.changed_at
FROM (SELECT x.id, x.order_id, x.status, x.note, x.admin_id, x.admin_email, x.changed_at,
             lag(x.status) OVER (PARTITION BY x.order_id ORDER BY x.sequence) AS previous_status
      FROM order_status_changes x
      WHERE x.order_id::text LIKE '5eed0000-%') c
LEFT JOIN refunds r ON r.order_id = c.order_id AND c.status = 'CANCELLED' AND c.previous_status = 'PAID'
WHERE c.admin_id IS NOT NULL;

-- ACCOUNT_ROLE: operaciones@ fue promovida a ADMIN por admin@ poco después de registrarse.
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT '5eed0000-0010-4000-8000-000000004001'::uuid, 'ACCOUNT_ROLE', a.id, a.email, 'ACCOUNT', t.id,
       'CUSTOMER', 'ADMIN', NULL, NULL, NULL, t.created_at + interval '1 hour'
FROM users t
JOIN users a ON lower(a.email) = 'admin@mangateca.example'
WHERE lower(t.email) = 'operaciones@mangateca.example' AND t.role = 'ADMIN';

-- ACCOUNT_STATUS: bloqueado@ fue bloqueada por operaciones@ (coherente con su estado deshabilitado).
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT '5eed0000-0010-4000-8000-000000004002'::uuid, 'ACCOUNT_STATUS', a.id, a.email, 'ACCOUNT', t.id,
       'ENABLED', 'BLOCKED', NULL, NULL, NULL, t.created_at + interval '10 days'
FROM users t
JOIN users a ON lower(a.email) = 'operaciones@mangateca.example'
WHERE lower(t.email) = 'bloqueado@example.com' AND NOT t.enabled;

-- ACCOUNT_STATUS: cliente10@ fue bloqueada por admin@ y desbloqueada dos días después por operaciones@ (hoy está
-- habilitada).
INSERT INTO admin_audit_entries (id, change_type, actor_id, actor_email, resource_type, resource_id,
                                 previous_value, new_value, reason, note, refund_reference, occurred_at)
SELECT v.id::uuid, 'ACCOUNT_STATUS', a.id, a.email, 'ACCOUNT', t.id, v.previous_status, v.new_status, NULL, NULL,
       NULL, t.created_at + v.days * interval '1 day'
FROM (VALUES
  ('5eed0000-0010-4000-8000-000000004003', 'admin@mangateca.example', 'ENABLED', 'BLOCKED', 3),
  ('5eed0000-0010-4000-8000-000000004004', 'operaciones@mangateca.example', 'BLOCKED', 'ENABLED', 5)
) AS v(id, author_email, previous_status, new_status, days)
JOIN users t ON lower(t.email) = 'cliente10@example.com' AND t.enabled
JOIN users a ON lower(a.email) = v.author_email;

SELECT seed.assert_invariants();
