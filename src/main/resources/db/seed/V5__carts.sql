-- Feature 011 (seed) V5: carritos e items. Con JOIN users (FR-018); position por orden de addedAt.

INSERT INTO carts (id, customer_id, created_at, updated_at)
SELECT v.id::uuid, u.id, v.created_at, v.updated_at
FROM (VALUES
  ('5eed0000-000e-4000-8000-000000000001', '5eed0000-0006-4000-8000-000000000002', now() - interval '13 days', now() - interval '15845 minutes'),
  ('5eed0000-000e-4000-8000-000000000002', '5eed0000-0006-4000-8000-000000000003', now() - interval '10 days', now() - interval '10 days'),
  ('5eed0000-000e-4000-8000-000000001001', '5eed0000-0006-4000-8000-000000000004', now() - interval '3 days', now() - interval '3 days')
) AS v(id, user_id, created_at, updated_at)
JOIN users u ON u.id = v.user_id::uuid;

INSERT INTO cart_items (id, cart_id, product_id, quantity, position, added_at)
SELECT v.id::uuid, c.id, v.product_id::uuid, v.quantity, v.position, v.added_at
FROM (VALUES
  ('5eed0000-000f-4000-8000-000000000001', '5eed0000-000e-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000000004', 1, 1, now() - interval '13 days'),
  ('5eed0000-000f-4000-8000-000000000002', '5eed0000-000e-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000000039', 1, 2, now() - interval '15845 minutes'),
  ('5eed0000-000f-4000-8000-000000001001', '5eed0000-000e-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000000022', 2, 3, now() - interval '11 days'),
  ('5eed0000-000f-4000-8000-000000000003', '5eed0000-000e-4000-8000-000000000002', '5eed0000-0005-4000-8000-000000000006', 6, 1, now() - interval '10 days')
) AS v(id, cart_id, product_id, quantity, position, added_at)
JOIN carts c ON c.id = v.cart_id::uuid;

SELECT seed.assert_invariants();
