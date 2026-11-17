-- Feature 036 (seed) V14: cuenta del remitente en los mensajes de contacto y oferta en la lista de deseos.
-- El mensaje pendiente de Marina (…0018-…0001) lo escribió con sesión lectora@ (5eed0000-0006-4000-8000-000000000003);
-- el atendido (…0018-…0002) queda sin cuenta (escrito sin sesión). cliente03@ (5eed0000-0006-4000-8000-000000001005) añade a su lista Relatos del Ámbar
-- (5eed0000-0005-4000-8000-000000003016), que tiene una oferta vigente.

UPDATE contact_messages
SET user_id = '5eed0000-0006-4000-8000-000000000003'
WHERE id = '5eed0000-0018-4000-8000-000000000001'
  AND EXISTS (SELECT 1 FROM users WHERE id = '5eed0000-0006-4000-8000-000000000003' AND role = 'CUSTOMER');

INSERT INTO wishlist_items (customer_id, product_id, added_at)
SELECT u.id, p.id, now() - interval '1 day'
FROM users u
JOIN products p ON p.id = '5eed0000-0005-4000-8000-000000003016'
WHERE u.id = '5eed0000-0006-4000-8000-000000001005' AND u.role = 'CUSTOMER';

SELECT seed.assert_invariants();
