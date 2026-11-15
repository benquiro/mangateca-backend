-- Feature 011 (seed) V4: ordenes completas e inventario derivado (research R5, R7).
-- Todo dato dependiente de una cuenta se inserta con JOIN users / orders (FR-018).
-- Orden de las fechas: relativas a now() (constante dentro de la transaccion).

INSERT INTO orders (id, customer_id, customer_email, status, cancellation_reason, total, total_quantity,
                    ship_recipient, ship_street, ship_additional_info, ship_commune, ship_region, ship_phone,
                    created_at, payment_deadline, updated_at)
SELECT v.id::uuid, u.id, u.email, v.status, v.reason, v.total, v.total_quantity, v.recipient, v.street, v.info,
       v.commune, v.region, v.phone, v.created_at, v.created_at + interval '30 minutes',
       v.created_at + v.last_offset * interval '1 minute'
FROM (VALUES
  ('5eed0000-0008-4000-8000-000000000001', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 21980, 2, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '132601 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000000002', '5eed0000-0006-4000-8000-000000000003', 'DELIVERED', NULL::varchar, 18990, 1, 'Valentina Rojas', 'Calle Barros Arana 890', NULL::varchar, 'Concepción', 'Biobío', '+56922222222', now() - interval '102567 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000000003', '5eed0000-0006-4000-8000-000000000004', 'SHIPPED', NULL::varchar, 49960, 4, 'Matías González', 'Av. Libertad 321', 'Depto 12'::varchar, 'Viña del Mar', 'Valparaíso', '+56933333333', now() - interval '7714 minutes', 1440),
  ('5eed0000-0008-4000-8000-000000000004', '5eed0000-0006-4000-8000-000000000005', 'PAID', NULL::varchar, 18990, 1, 'Camila Muñoz', 'Calle Pedro de Valdivia 77', NULL::varchar, 'Temuco', 'La Araucanía', '+56944444444', now() - interval '524 minutes', 5),
  ('5eed0000-0008-4000-8000-000000000005', '5eed0000-0006-4000-8000-000000000002', 'CANCELLED', 'CUSTOMER'::varchar, 23990, 1, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '121065 minutes', 20),
  ('5eed0000-0008-4000-8000-000000000006', '5eed0000-0006-4000-8000-000000000004', 'PENDING_PAYMENT', NULL::varchar, 15990, 1, 'Matías González', 'Av. Libertad 321', 'Depto 12'::varchar, 'Viña del Mar', 'Valparaíso', '+56933333333', now(), 0),
  ('5eed0000-0008-4000-8000-000000001001', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 44970, 3, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '141441 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001002', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 38970, 3, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '137185 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001003', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 28980, 2, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '117210 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001004', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 43960, 4, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '115791 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001005', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 33970, 3, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '112752 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001006', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 42970, 3, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '111447 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001007', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 65950, 5, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '108537 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001008', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 62950, 5, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '105145 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001009', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 64950, 5, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '103785 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001010', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 76950, 5, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '92627 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001011', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 87940, 6, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '85450 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001012', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 34970, 3, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '83673 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001013', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 47960, 4, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '79677 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001014', '5eed0000-0006-4000-8000-000000000002', 'DELIVERED', NULL::varchar, 23980, 2, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '54820 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001015', '5eed0000-0006-4000-8000-000000000002', 'CANCELLED', 'EXPIRED'::varchar, 53960, 4, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '46570 minutes', 30),
  ('5eed0000-0008-4000-8000-000000001016', '5eed0000-0006-4000-8000-000000000002', 'CANCELLED', 'CUSTOMER'::varchar, 10990, 1, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '43579 minutes', 20),
  ('5eed0000-0008-4000-8000-000000001017', '5eed0000-0006-4000-8000-000000000002', 'CANCELLED', 'ADMIN'::varchar, 21980, 2, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '23461 minutes', 1440),
  ('5eed0000-0008-4000-8000-000000001018', '5eed0000-0006-4000-8000-000000000002', 'PAID', NULL::varchar, 28980, 2, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '20622 minutes', 5),
  ('5eed0000-0008-4000-8000-000000001019', '5eed0000-0006-4000-8000-000000000002', 'SHIPPED', NULL::varchar, 10990, 1, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '17403 minutes', 1440),
  ('5eed0000-0008-4000-8000-000000001020', '5eed0000-0006-4000-8000-000000000002', 'PAID', NULL::varchar, 21980, 2, 'Cliente Demo', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'Metropolitana', '+56911111111', now() - interval '3245 minutes', 9),
  ('5eed0000-0008-4000-8000-000000001021', '5eed0000-0006-4000-8000-000000001003', 'PENDING_PAYMENT', NULL::varchar, 67960, 4, 'Sofía Cliente', 'Pasaje Los Aromos 101', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550001', now(), 0),
  ('5eed0000-0008-4000-8000-000000001022', '5eed0000-0006-4000-8000-000000001004', 'DELIVERED', NULL::varchar, 69950, 5, 'Mateo Cliente', 'Pasaje Los Aromos 102', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550002', now() - interval '58116 minutes', 5760),
  ('5eed0000-0008-4000-8000-000000001023', '5eed0000-0006-4000-8000-000000001005', 'SHIPPED', NULL::varchar, 42970, 3, 'Isidora Cliente', 'Pasaje Los Aromos 103', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550003', now() - interval '8778 minutes', 1440),
  ('5eed0000-0008-4000-8000-000000001024', '5eed0000-0006-4000-8000-000000001006', 'PAID', NULL::varchar, 34980, 2, 'Benjamín Cliente', 'Pasaje Los Aromos 104', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550004', now() - interval '3412 minutes', 5),
  ('5eed0000-0008-4000-8000-000000001025', '5eed0000-0006-4000-8000-000000001007', 'CANCELLED', 'CUSTOMER'::varchar, 35980, 2, 'Antonia Cliente', 'Pasaje Los Aromos 105', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550005', now() - interval '47595 minutes', 20),
  ('5eed0000-0008-4000-8000-000000001026', '5eed0000-0006-4000-8000-000000001008', 'CANCELLED', 'EXPIRED'::varchar, 37980, 2, 'Vicente Cliente', 'Pasaje Los Aromos 106', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550006', now() - interval '30601 minutes', 30),
  ('5eed0000-0008-4000-8000-000000001027', '5eed0000-0006-4000-8000-000000001009', 'CANCELLED', 'ADMIN'::varchar, 25980, 2, 'Florencia Cliente', 'Pasaje Los Aromos 107', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550007', now() - interval '17767 minutes', 1440),
  ('5eed0000-0008-4000-8000-000000001028', '5eed0000-0006-4000-8000-000000001010', 'PAID', NULL::varchar, 25980, 2, 'Joaquín Cliente', 'Pasaje Los Aromos 108', NULL::varchar, 'Maipú', 'Metropolitana', '+56955550008', now() - interval '6269 minutes', 9)
) AS v(id, user_id, status, reason, total, total_quantity, recipient, street, info, commune, region, phone,
         created_at, last_offset)
JOIN users u ON u.id = v.user_id::uuid;

INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, subtotal)
SELECT v.id::uuid, o.id, v.position, v.product_id::uuid, v.title, v.unit_price, v.quantity, v.unit_price * v.quantity
FROM (VALUES
  ('5eed0000-0009-4000-8000-000000000001', '5eed0000-0008-4000-8000-000000000001', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000002', '5eed0000-0008-4000-8000-000000000001', 2, '5eed0000-0005-4000-8000-000000000037', 'Berserk, Vol. 2', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000003', '5eed0000-0008-4000-8000-000000000002', 1, '5eed0000-0005-4000-8000-000000000001', 'Cien años de soledad', 18990, 1),
  ('5eed0000-0009-4000-8000-000000000004', '5eed0000-0008-4000-8000-000000000003', 1, '5eed0000-0005-4000-8000-000000000024', 'Death Note, Vol. 1', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000005', '5eed0000-0008-4000-8000-000000000003', 2, '5eed0000-0005-4000-8000-000000000042', 'Death Note, Vol. 2', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000006', '5eed0000-0008-4000-8000-000000000003', 3, '5eed0000-0005-4000-8000-000000000022', 'Fullmetal Alchemist, Vol. 1', 11990, 2),
  ('5eed0000-0009-4000-8000-000000000007', '5eed0000-0008-4000-8000-000000000004', 1, '5eed0000-0005-4000-8000-000000000005', 'Watchmen', 18990, 1),
  ('5eed0000-0009-4000-8000-000000000008', '5eed0000-0008-4000-8000-000000000005', 1, '5eed0000-0005-4000-8000-000000000032', 'Civil War (Marvel)', 23990, 1),
  ('5eed0000-0009-4000-8000-000000000009', '5eed0000-0008-4000-8000-000000000006', 1, '5eed0000-0005-4000-8000-000000000021', 'Vagabond, Vol. 1', 15990, 1),
  ('5eed0000-0009-4000-8000-000000000010', '5eed0000-0008-4000-8000-000000001001', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000011', '5eed0000-0008-4000-8000-000000001001', 2, '5eed0000-0005-4000-8000-000000000044', 'Harry Potter y la cámara secreta', 16990, 2),
  ('5eed0000-0009-4000-8000-000000000012', '5eed0000-0008-4000-8000-000000001002', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000013', '5eed0000-0008-4000-8000-000000001002', 2, '5eed0000-0005-4000-8000-000000000035', 'Hellboy: Semilla de destrucción', 15990, 1),
  ('5eed0000-0009-4000-8000-000000000014', '5eed0000-0008-4000-8000-000000001002', 3, '5eed0000-0005-4000-8000-000000000022', 'Fullmetal Alchemist, Vol. 1', 11990, 1),
  ('5eed0000-0009-4000-8000-000000000015', '5eed0000-0008-4000-8000-000000001003', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000016', '5eed0000-0008-4000-8000-000000001003', 2, '5eed0000-0005-4000-8000-000000000028', 'V de Vendetta', 17990, 1),
  ('5eed0000-0009-4000-8000-000000000017', '5eed0000-0008-4000-8000-000000001004', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000018', '5eed0000-0008-4000-8000-000000001004', 2, '5eed0000-0005-4000-8000-000000000024', 'Death Note, Vol. 1', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000019', '5eed0000-0008-4000-8000-000000001004', 3, '5eed0000-0005-4000-8000-000000000040', 'One Piece, Vol. 3', 9990, 2),
  ('5eed0000-0009-4000-8000-000000000020', '5eed0000-0008-4000-8000-000000001005', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000021', '5eed0000-0008-4000-8000-000000001005', 2, '5eed0000-0005-4000-8000-000000000002', '1984', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000022', '5eed0000-0008-4000-8000-000000001005', 3, '5eed0000-0005-4000-8000-000000000030', 'Saga, Vol. 1', 9990, 1),
  ('5eed0000-0009-4000-8000-000000000023', '5eed0000-0008-4000-8000-000000001006', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000024', '5eed0000-0008-4000-8000-000000001006', 2, '5eed0000-0005-4000-8000-000000000035', 'Hellboy: Semilla de destrucción', 15990, 2),
  ('5eed0000-0009-4000-8000-000000000025', '5eed0000-0008-4000-8000-000000001007', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000026', '5eed0000-0008-4000-8000-000000001007', 2, '5eed0000-0005-4000-8000-000000000009', 'Orgullo y Prejuicio', 10990, 2),
  ('5eed0000-0009-4000-8000-000000000027', '5eed0000-0008-4000-8000-000000001007', 3, '5eed0000-0005-4000-8000-000000000037', 'Berserk, Vol. 2', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000028', '5eed0000-0008-4000-8000-000000001007', 4, '5eed0000-0005-4000-8000-000000000045', 'El Señor de los Anillos: Las dos torres', 21990, 1),
  ('5eed0000-0009-4000-8000-000000000029', '5eed0000-0008-4000-8000-000000001008', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000030', '5eed0000-0008-4000-8000-000000001008', 2, '5eed0000-0005-4000-8000-000000000036', 'Astérix el Galo', 12990, 2),
  ('5eed0000-0009-4000-8000-000000000031', '5eed0000-0008-4000-8000-000000001008', 3, '5eed0000-0005-4000-8000-000000000042', 'Death Note, Vol. 2', 12990, 2),
  ('5eed0000-0009-4000-8000-000000000032', '5eed0000-0008-4000-8000-000000001009', 1, '5eed0000-0005-4000-8000-000000000003', 'Berserk, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000033', '5eed0000-0008-4000-8000-000000001009', 2, '5eed0000-0005-4000-8000-000000000010', 'Harry Potter y la piedra filosofal', 16990, 2),
  ('5eed0000-0009-4000-8000-000000000034', '5eed0000-0008-4000-8000-000000001009', 3, '5eed0000-0005-4000-8000-000000000004', 'One Piece, Vol. 1', 9990, 2),
  ('5eed0000-0009-4000-8000-000000000035', '5eed0000-0008-4000-8000-000000001010', 1, '5eed0000-0005-4000-8000-000000000042', 'Death Note, Vol. 2', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000036', '5eed0000-0008-4000-8000-000000001010', 2, '5eed0000-0005-4000-8000-000000000011', 'El Señor de los Anillos: La Comunidad del Anillo', 21990, 2),
  ('5eed0000-0009-4000-8000-000000000037', '5eed0000-0008-4000-8000-000000001010', 3, '5eed0000-0005-4000-8000-000000000017', 'Alicia en el país de las maravillas', 9990, 2),
  ('5eed0000-0009-4000-8000-000000000038', '5eed0000-0008-4000-8000-000000001011', 1, '5eed0000-0005-4000-8000-000000000022', 'Fullmetal Alchemist, Vol. 1', 11990, 2),
  ('5eed0000-0009-4000-8000-000000000039', '5eed0000-0008-4000-8000-000000001011', 2, '5eed0000-0005-4000-8000-000000000035', 'Hellboy: Semilla de destrucción', 15990, 2),
  ('5eed0000-0009-4000-8000-000000000040', '5eed0000-0008-4000-8000-000000001011', 3, '5eed0000-0005-4000-8000-000000000026', 'Batman: El regreso del Caballero Oscuro', 15990, 2),
  ('5eed0000-0009-4000-8000-000000000041', '5eed0000-0008-4000-8000-000000001012', 1, '5eed0000-0005-4000-8000-000000000037', 'Berserk, Vol. 2', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000042', '5eed0000-0008-4000-8000-000000001012', 2, '5eed0000-0005-4000-8000-000000000015', 'Frankenstein', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000043', '5eed0000-0008-4000-8000-000000001012', 3, '5eed0000-0005-4000-8000-000000000024', 'Death Note, Vol. 1', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000044', '5eed0000-0008-4000-8000-000000001013', 1, '5eed0000-0005-4000-8000-000000000044', 'Harry Potter y la cámara secreta', 16990, 1),
  ('5eed0000-0009-4000-8000-000000000045', '5eed0000-0008-4000-8000-000000001013', 2, '5eed0000-0005-4000-8000-000000000030', 'Saga, Vol. 1', 9990, 2),
  ('5eed0000-0009-4000-8000-000000000046', '5eed0000-0008-4000-8000-000000001013', 3, '5eed0000-0005-4000-8000-000000000015', 'Frankenstein', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000047', '5eed0000-0008-4000-8000-000000001014', 1, '5eed0000-0005-4000-8000-000000000037', 'Berserk, Vol. 2', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000048', '5eed0000-0008-4000-8000-000000001014', 2, '5eed0000-0005-4000-8000-000000000024', 'Death Note, Vol. 1', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000049', '5eed0000-0008-4000-8000-000000001015', 1, '5eed0000-0005-4000-8000-000000000045', 'El Señor de los Anillos: Las dos torres', 21990, 1),
  ('5eed0000-0009-4000-8000-000000000050', '5eed0000-0008-4000-8000-000000001015', 2, '5eed0000-0005-4000-8000-000000000022', 'Fullmetal Alchemist, Vol. 1', 11990, 1),
  ('5eed0000-0009-4000-8000-000000000051', '5eed0000-0008-4000-8000-000000001015', 3, '5eed0000-0005-4000-8000-000000000039', 'One Piece, Vol. 2', 9990, 2),
  ('5eed0000-0009-4000-8000-000000000052', '5eed0000-0008-4000-8000-000000001016', 1, '5eed0000-0005-4000-8000-000000000023', 'Hunter x Hunter, Vol. 1', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000053', '5eed0000-0008-4000-8000-000000001017', 1, '5eed0000-0005-4000-8000-000000000015', 'Frankenstein', 10990, 2),
  ('5eed0000-0009-4000-8000-000000000054', '5eed0000-0008-4000-8000-000000001018', 1, '5eed0000-0005-4000-8000-000000000039', 'One Piece, Vol. 2', 9990, 1),
  ('5eed0000-0009-4000-8000-000000000055', '5eed0000-0008-4000-8000-000000001018', 2, '5eed0000-0005-4000-8000-000000000001', 'Cien años de soledad', 18990, 1),
  ('5eed0000-0009-4000-8000-000000000056', '5eed0000-0008-4000-8000-000000001019', 1, '5eed0000-0005-4000-8000-000000000015', 'Frankenstein', 10990, 1),
  ('5eed0000-0009-4000-8000-000000000057', '5eed0000-0008-4000-8000-000000001020', 1, '5eed0000-0005-4000-8000-000000000023', 'Hunter x Hunter, Vol. 1', 10990, 2),
  ('5eed0000-0009-4000-8000-000000000058', '5eed0000-0008-4000-8000-000000001021', 1, '5eed0000-0005-4000-8000-000000000001', 'Cien años de soledad', 18990, 2),
  ('5eed0000-0009-4000-8000-000000000059', '5eed0000-0008-4000-8000-000000001021', 2, '5eed0000-0005-4000-8000-000000000027', 'Batman: La broma asesina', 14990, 2),
  ('5eed0000-0009-4000-8000-000000000060', '5eed0000-0008-4000-8000-000000001022', 1, '5eed0000-0005-4000-8000-000000000010', 'Harry Potter y la piedra filosofal', 16990, 2),
  ('5eed0000-0009-4000-8000-000000000061', '5eed0000-0008-4000-8000-000000001022', 2, '5eed0000-0005-4000-8000-000000000017', 'Alicia en el país de las maravillas', 9990, 1),
  ('5eed0000-0009-4000-8000-000000000062', '5eed0000-0008-4000-8000-000000001022', 3, '5eed0000-0005-4000-8000-000000000042', 'Death Note, Vol. 2', 12990, 2),
  ('5eed0000-0009-4000-8000-000000000063', '5eed0000-0008-4000-8000-000000001023', 1, '5eed0000-0005-4000-8000-000000000007', 'Don Quijote de la Mancha', 14990, 2),
  ('5eed0000-0009-4000-8000-000000000064', '5eed0000-0008-4000-8000-000000001023', 2, '5eed0000-0005-4000-8000-000000000036', 'Astérix el Galo', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000065', '5eed0000-0008-4000-8000-000000001024', 1, '5eed0000-0005-4000-8000-000000000045', 'El Señor de los Anillos: Las dos torres', 21990, 1),
  ('5eed0000-0009-4000-8000-000000000066', '5eed0000-0008-4000-8000-000000001024', 2, '5eed0000-0005-4000-8000-000000000036', 'Astérix el Galo', 12990, 1),
  ('5eed0000-0009-4000-8000-000000000067', '5eed0000-0008-4000-8000-000000001025', 1, '5eed0000-0005-4000-8000-000000000033', 'Persépolis', 16990, 1),
  ('5eed0000-0009-4000-8000-000000000068', '5eed0000-0008-4000-8000-000000001025', 2, '5eed0000-0005-4000-8000-000000000001', 'Cien años de soledad', 18990, 1),
  ('5eed0000-0009-4000-8000-000000000069', '5eed0000-0008-4000-8000-000000001026', 1, '5eed0000-0005-4000-8000-000000000029', 'The Sandman: Preludios y Nocturnos', 18990, 2),
  ('5eed0000-0009-4000-8000-000000000070', '5eed0000-0008-4000-8000-000000001027', 1, '5eed0000-0005-4000-8000-000000000002', '1984', 12990, 2),
  ('5eed0000-0009-4000-8000-000000000071', '5eed0000-0008-4000-8000-000000001028', 1, '5eed0000-0005-4000-8000-000000000026', 'Batman: El regreso del Caballero Oscuro', 15990, 1),
  ('5eed0000-0009-4000-8000-000000000072', '5eed0000-0008-4000-8000-000000001028', 2, '5eed0000-0005-4000-8000-000000000039', 'One Piece, Vol. 2', 9990, 1)
) AS v(id, order_id, position, product_id, title, unit_price, quantity)
JOIN orders o ON o.id = v.order_id::uuid;

INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, changed_at, admin_id,
                                  admin_email, note)
SELECT v.id::uuid, o.id, v.sequence, v.status, v.reason, o.created_at + v.minutes * interval '1 minute',
       CASE WHEN v.by_admin THEN a.id END, CASE WHEN v.by_admin THEN a.email END, v.note
FROM (VALUES
  ('5eed0000-000a-4000-8000-000000000001', '5eed0000-0008-4000-8000-000000000001', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000002', '5eed0000-0008-4000-8000-000000000001', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000003', '5eed0000-0008-4000-8000-000000000001', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000004', '5eed0000-0008-4000-8000-000000000001', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000005', '5eed0000-0008-4000-8000-000000000002', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000006', '5eed0000-0008-4000-8000-000000000002', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000007', '5eed0000-0008-4000-8000-000000000002', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000008', '5eed0000-0008-4000-8000-000000000002', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000009', '5eed0000-0008-4000-8000-000000000003', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000010', '5eed0000-0008-4000-8000-000000000003', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000011', '5eed0000-0008-4000-8000-000000000003', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Starken'::varchar),
  ('5eed0000-000a-4000-8000-000000000012', '5eed0000-0008-4000-8000-000000000004', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000013', '5eed0000-0008-4000-8000-000000000004', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000014', '5eed0000-0008-4000-8000-000000000005', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000015', '5eed0000-0008-4000-8000-000000000005', 2, 'CANCELLED', 'CUSTOMER'::varchar, 20, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000016', '5eed0000-0008-4000-8000-000000000006', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000017', '5eed0000-0008-4000-8000-000000001001', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000018', '5eed0000-0008-4000-8000-000000001001', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000019', '5eed0000-0008-4000-8000-000000001001', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000020', '5eed0000-0008-4000-8000-000000001001', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000021', '5eed0000-0008-4000-8000-000000001002', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000022', '5eed0000-0008-4000-8000-000000001002', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000023', '5eed0000-0008-4000-8000-000000001002', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000024', '5eed0000-0008-4000-8000-000000001002', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000025', '5eed0000-0008-4000-8000-000000001003', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000026', '5eed0000-0008-4000-8000-000000001003', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000027', '5eed0000-0008-4000-8000-000000001003', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000028', '5eed0000-0008-4000-8000-000000001003', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000029', '5eed0000-0008-4000-8000-000000001004', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000030', '5eed0000-0008-4000-8000-000000001004', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000031', '5eed0000-0008-4000-8000-000000001004', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000032', '5eed0000-0008-4000-8000-000000001004', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000033', '5eed0000-0008-4000-8000-000000001005', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000034', '5eed0000-0008-4000-8000-000000001005', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000035', '5eed0000-0008-4000-8000-000000001005', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000036', '5eed0000-0008-4000-8000-000000001005', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000037', '5eed0000-0008-4000-8000-000000001006', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000038', '5eed0000-0008-4000-8000-000000001006', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000039', '5eed0000-0008-4000-8000-000000001006', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000040', '5eed0000-0008-4000-8000-000000001006', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000041', '5eed0000-0008-4000-8000-000000001007', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000042', '5eed0000-0008-4000-8000-000000001007', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000043', '5eed0000-0008-4000-8000-000000001007', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000044', '5eed0000-0008-4000-8000-000000001007', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000045', '5eed0000-0008-4000-8000-000000001008', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000046', '5eed0000-0008-4000-8000-000000001008', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000047', '5eed0000-0008-4000-8000-000000001008', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000048', '5eed0000-0008-4000-8000-000000001008', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000049', '5eed0000-0008-4000-8000-000000001009', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000050', '5eed0000-0008-4000-8000-000000001009', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000051', '5eed0000-0008-4000-8000-000000001009', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000052', '5eed0000-0008-4000-8000-000000001009', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000053', '5eed0000-0008-4000-8000-000000001010', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000054', '5eed0000-0008-4000-8000-000000001010', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000055', '5eed0000-0008-4000-8000-000000001010', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000056', '5eed0000-0008-4000-8000-000000001010', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000057', '5eed0000-0008-4000-8000-000000001011', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000058', '5eed0000-0008-4000-8000-000000001011', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000059', '5eed0000-0008-4000-8000-000000001011', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000060', '5eed0000-0008-4000-8000-000000001011', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000061', '5eed0000-0008-4000-8000-000000001012', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000062', '5eed0000-0008-4000-8000-000000001012', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000063', '5eed0000-0008-4000-8000-000000001012', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000064', '5eed0000-0008-4000-8000-000000001012', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000065', '5eed0000-0008-4000-8000-000000001013', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000066', '5eed0000-0008-4000-8000-000000001013', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000067', '5eed0000-0008-4000-8000-000000001013', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000068', '5eed0000-0008-4000-8000-000000001013', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000069', '5eed0000-0008-4000-8000-000000001014', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000070', '5eed0000-0008-4000-8000-000000001014', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000071', '5eed0000-0008-4000-8000-000000001014', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000072', '5eed0000-0008-4000-8000-000000001014', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000073', '5eed0000-0008-4000-8000-000000001015', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000074', '5eed0000-0008-4000-8000-000000001015', 2, 'CANCELLED', 'EXPIRED'::varchar, 30, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000075', '5eed0000-0008-4000-8000-000000001016', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000076', '5eed0000-0008-4000-8000-000000001016', 2, 'CANCELLED', 'CUSTOMER'::varchar, 20, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000077', '5eed0000-0008-4000-8000-000000001017', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000078', '5eed0000-0008-4000-8000-000000001017', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000079', '5eed0000-0008-4000-8000-000000001017', 3, 'CANCELLED', 'ADMIN'::varchar, 1440, true, 'Producto dañado, se reembolsa el pedido'::varchar),
  ('5eed0000-000a-4000-8000-000000000080', '5eed0000-0008-4000-8000-000000001018', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000081', '5eed0000-0008-4000-8000-000000001018', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000082', '5eed0000-0008-4000-8000-000000001019', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000083', '5eed0000-0008-4000-8000-000000001019', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000084', '5eed0000-0008-4000-8000-000000001019', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Starken'::varchar),
  ('5eed0000-000a-4000-8000-000000000085', '5eed0000-0008-4000-8000-000000001020', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000086', '5eed0000-0008-4000-8000-000000001020', 2, 'PAID', NULL::varchar, 9, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000087', '5eed0000-0008-4000-8000-000000001021', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000088', '5eed0000-0008-4000-8000-000000001022', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000089', '5eed0000-0008-4000-8000-000000001022', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000090', '5eed0000-0008-4000-8000-000000001022', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Chilexpress'::varchar),
  ('5eed0000-000a-4000-8000-000000000091', '5eed0000-0008-4000-8000-000000001022', 4, 'DELIVERED', NULL::varchar, 5760, true, 'Entregado al destinatario'::varchar),
  ('5eed0000-000a-4000-8000-000000000092', '5eed0000-0008-4000-8000-000000001023', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000093', '5eed0000-0008-4000-8000-000000001023', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000094', '5eed0000-0008-4000-8000-000000001023', 3, 'SHIPPED', NULL::varchar, 1440, true, 'Despachado con Starken'::varchar),
  ('5eed0000-000a-4000-8000-000000000095', '5eed0000-0008-4000-8000-000000001024', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000096', '5eed0000-0008-4000-8000-000000001024', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000097', '5eed0000-0008-4000-8000-000000001025', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000098', '5eed0000-0008-4000-8000-000000001025', 2, 'CANCELLED', 'CUSTOMER'::varchar, 20, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000099', '5eed0000-0008-4000-8000-000000001026', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000100', '5eed0000-0008-4000-8000-000000001026', 2, 'CANCELLED', 'EXPIRED'::varchar, 30, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000101', '5eed0000-0008-4000-8000-000000001027', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000102', '5eed0000-0008-4000-8000-000000001027', 2, 'PAID', NULL::varchar, 5, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000103', '5eed0000-0008-4000-8000-000000001027', 3, 'CANCELLED', 'ADMIN'::varchar, 1440, true, 'Producto dañado, se reembolsa el pedido'::varchar),
  ('5eed0000-000a-4000-8000-000000000104', '5eed0000-0008-4000-8000-000000001028', 1, 'PENDING_PAYMENT', NULL::varchar, 0, false, NULL::varchar),
  ('5eed0000-000a-4000-8000-000000000105', '5eed0000-0008-4000-8000-000000001028', 2, 'PAID', NULL::varchar, 9, false, NULL::varchar)
) AS v(id, order_id, sequence, status, reason, minutes, by_admin, note)
JOIN orders o ON o.id = v.order_id::uuid
LEFT JOIN LATERAL (SELECT a.id, a.email FROM users a WHERE a.role = 'ADMIN'
        ORDER BY (lower(a.email) = 'operaciones@mangateca.example') DESC, a.created_at, a.id LIMIT 1) a ON true;

INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, attempted_at)
SELECT v.id::uuid, o.id, v.result, o.total, v.reference, o.created_at + v.minutes * interval '1 minute'
FROM (VALUES
  ('5eed0000-000b-4000-8000-000000000001', '5eed0000-0008-4000-8000-000000000001', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000001'),
  ('5eed0000-000b-4000-8000-000000000002', '5eed0000-0008-4000-8000-000000000002', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000002'),
  ('5eed0000-000b-4000-8000-000000000003', '5eed0000-0008-4000-8000-000000000003', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000003'),
  ('5eed0000-000b-4000-8000-000000000004', '5eed0000-0008-4000-8000-000000000004', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000004'),
  ('5eed0000-000b-4000-8000-000000000005', '5eed0000-0008-4000-8000-000000001001', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000005'),
  ('5eed0000-000b-4000-8000-000000000006', '5eed0000-0008-4000-8000-000000001002', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000006'),
  ('5eed0000-000b-4000-8000-000000000007', '5eed0000-0008-4000-8000-000000001003', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000007'),
  ('5eed0000-000b-4000-8000-000000000008', '5eed0000-0008-4000-8000-000000001004', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000008'),
  ('5eed0000-000b-4000-8000-000000000009', '5eed0000-0008-4000-8000-000000001005', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000009'),
  ('5eed0000-000b-4000-8000-000000000010', '5eed0000-0008-4000-8000-000000001006', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000010'),
  ('5eed0000-000b-4000-8000-000000000011', '5eed0000-0008-4000-8000-000000001007', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000011'),
  ('5eed0000-000b-4000-8000-000000000012', '5eed0000-0008-4000-8000-000000001008', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000012'),
  ('5eed0000-000b-4000-8000-000000000013', '5eed0000-0008-4000-8000-000000001009', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000013'),
  ('5eed0000-000b-4000-8000-000000000014', '5eed0000-0008-4000-8000-000000001010', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000014'),
  ('5eed0000-000b-4000-8000-000000000015', '5eed0000-0008-4000-8000-000000001011', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000015'),
  ('5eed0000-000b-4000-8000-000000000016', '5eed0000-0008-4000-8000-000000001012', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000016'),
  ('5eed0000-000b-4000-8000-000000000017', '5eed0000-0008-4000-8000-000000001013', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000017'),
  ('5eed0000-000b-4000-8000-000000000018', '5eed0000-0008-4000-8000-000000001014', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000018'),
  ('5eed0000-000b-4000-8000-000000000019', '5eed0000-0008-4000-8000-000000001017', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000019'),
  ('5eed0000-000b-4000-8000-000000000020', '5eed0000-0008-4000-8000-000000001018', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000020'),
  ('5eed0000-000b-4000-8000-000000000021', '5eed0000-0008-4000-8000-000000001019', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000021'),
  ('5eed0000-000b-4000-8000-000000000022', '5eed0000-0008-4000-8000-000000001020', 'DECLINED', 3, 'sim_5eed0000-000b-4000-8000-000000000022'),
  ('5eed0000-000b-4000-8000-000000000023', '5eed0000-0008-4000-8000-000000001020', 'APPROVED', 8, 'sim_5eed0000-000b-4000-8000-000000000023'),
  ('5eed0000-000b-4000-8000-000000000024', '5eed0000-0008-4000-8000-000000001021', 'DECLINED', 0, 'sim_5eed0000-000b-4000-8000-000000000024'),
  ('5eed0000-000b-4000-8000-000000000025', '5eed0000-0008-4000-8000-000000001022', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000025'),
  ('5eed0000-000b-4000-8000-000000000026', '5eed0000-0008-4000-8000-000000001023', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000026'),
  ('5eed0000-000b-4000-8000-000000000027', '5eed0000-0008-4000-8000-000000001024', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000027'),
  ('5eed0000-000b-4000-8000-000000000028', '5eed0000-0008-4000-8000-000000001027', 'APPROVED', 4, 'sim_5eed0000-000b-4000-8000-000000000028'),
  ('5eed0000-000b-4000-8000-000000000029', '5eed0000-0008-4000-8000-000000001028', 'DECLINED', 3, 'sim_5eed0000-000b-4000-8000-000000000029'),
  ('5eed0000-000b-4000-8000-000000000030', '5eed0000-0008-4000-8000-000000001028', 'APPROVED', 8, 'sim_5eed0000-000b-4000-8000-000000000030')
) AS v(id, order_id, result, minutes, reference)
JOIN orders o ON o.id = v.order_id::uuid;

INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, refunded_at)
SELECT v.id::uuid, o.id, p.id, o.total, v.reference, o.created_at + v.minutes * interval '1 minute'
FROM (VALUES
  ('5eed0000-000c-4000-8000-000000000001', '5eed0000-0008-4000-8000-000000001017', '5eed0000-000b-4000-8000-000000000019', 1440, 'sim_refund_5eed0000-000c-4000-8000-000000000001'),
  ('5eed0000-000c-4000-8000-000000000002', '5eed0000-0008-4000-8000-000000001027', '5eed0000-000b-4000-8000-000000000028', 1440, 'sim_refund_5eed0000-000c-4000-8000-000000000002')
) AS v(id, order_id, payment_id, minutes, reference)
JOIN orders o ON o.id = v.order_id::uuid
JOIN payment_attempts p ON p.id = v.payment_id::uuid AND p.order_id = o.id;

-- Inventario (research R7): movimientos explicitos de administrador, ORDER/RELEASE desde las lineas,
-- reposicion inicial de balance y cadena quantity_after/stock_version por funciones de ventana.
INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id, admin_email,
                             stock_version, created_at)
SELECT v.id::uuid, v.product_id::uuid, v.delta, 0, v.reason, v.note, a.id, a.email, 100000 + v.n,
       now() - v.minutes * interval '1 minute'
FROM (VALUES
  ('5eed0000-000d-4000-8000-000000000001', '5eed0000-0005-4000-8000-000000000003', 'RESTOCK', 12, 'Reposición proveedor', 144090, 1),
  ('5eed0000-000d-4000-8000-000000000002', '5eed0000-0005-4000-8000-000000000003', 'CORRECTION', -1, 'Ajuste por conteo de inventario', 136890, 2),
  ('5eed0000-000d-4000-8000-000000000003', '5eed0000-0005-4000-8000-000000000003', 'LOSS', -2, 'Ejemplares dañados en bodega', 126810, 3),
  ('5eed0000-000d-4000-8000-000000000004', '5eed0000-0005-4000-8000-000000000003', 'RESTOCK', 8, 'Reposición proveedor', 115290, 4),
  ('5eed0000-000d-4000-8000-000000000005', '5eed0000-0005-4000-8000-000000000003', 'CORRECTION', 1, 'Ejemplar encontrado en conteo', 103770, 5),
  ('5eed0000-000d-4000-8000-000000000006', '5eed0000-0005-4000-8000-000000000003', 'RESTOCK', 6, 'Reposición proveedor', 93690, 6),
  ('5eed0000-000d-4000-8000-000000000007', '5eed0000-0005-4000-8000-000000000003', 'LOSS', -1, 'Ejemplar extraviado', 79290, 7),
  ('5eed0000-000d-4000-8000-000000000008', '5eed0000-0005-4000-8000-000000000003', 'RESTOCK', 10, 'Reposición proveedor', 66330, 8),
  ('5eed0000-000d-4000-8000-000000000009', '5eed0000-0005-4000-8000-000000000003', 'CORRECTION', -1, 'Ajuste por conteo de inventario', 54810, 9),
  ('5eed0000-000d-4000-8000-000000000010', '5eed0000-0005-4000-8000-000000000003', 'RESTOCK', 5, 'Reposición proveedor', 38970, 10),
  ('5eed0000-000d-4000-8000-000000000011', '5eed0000-0005-4000-8000-000000000003', 'LOSS', -1, 'Ejemplar dañado en despacho', 26010, 11),
  ('5eed0000-000d-4000-8000-000000000012', '5eed0000-0005-4000-8000-000000000003', 'RESTOCK', 6, 'Reposición proveedor', 13050, 12),
  ('5eed0000-000d-4000-8000-000000000013', '5eed0000-0005-4000-8000-000000000001', 'RESTOCK', 10, 'Reposición proveedor', 86490, 13),
  ('5eed0000-000d-4000-8000-000000000014', '5eed0000-0005-4000-8000-000000000001', 'LOSS', -1, 'Ejemplar dañado', 43290, 14),
  ('5eed0000-000d-4000-8000-000000000015', '5eed0000-0005-4000-8000-000000000004', 'RESTOCK', 15, 'Reposición proveedor', 72090, 15),
  ('5eed0000-000d-4000-8000-000000000016', '5eed0000-0005-4000-8000-000000000004', 'CORRECTION', -2, 'Ajuste por conteo de inventario', 28890, 16),
  ('5eed0000-000d-4000-8000-000000000017', '5eed0000-0005-4000-8000-000000000022', 'LOSS', -1, 'Tapa dañada', 64890, 17),
  ('5eed0000-000d-4000-8000-000000000018', '5eed0000-0005-4000-8000-000000000024', 'RESTOCK', 6, 'Reposición proveedor', 57690, 18),
  ('5eed0000-000d-4000-8000-000000000019', '5eed0000-0005-4000-8000-000000000024', 'CORRECTION', 1, 'Ejemplar encontrado en conteo', 21690, 19),
  ('5eed0000-000d-4000-8000-000000000020', '5eed0000-0005-4000-8000-000000000005', 'LOSS', -1, 'Ejemplar dañado', 50490, 20)
) AS v(id, product_id, reason, delta, note, minutes, n)
JOIN LATERAL (SELECT a.id, a.email FROM users a WHERE a.role = 'ADMIN'
        ORDER BY (lower(a.email) = 'operaciones@mangateca.example') DESC, a.created_at, a.id LIMIT 1) a ON true
JOIN products p ON p.id = v.product_id::uuid;

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, created_at, order_id)
SELECT ('5eed0000-000d-4000-8000-' || lpad((1000 + row_number() OVER w)::text, 12, '0'))::uuid, l.product_id,
       -l.quantity, 0, 'ORDER', 200000 + row_number() OVER w, o.created_at, o.id
FROM order_lines l JOIN orders o ON o.id = l.order_id
WHERE o.id::text LIKE '5eed0000-%'
WINDOW w AS (ORDER BY o.id, l.position);

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, created_at, order_id)
SELECT ('5eed0000-000d-4000-8000-' || lpad((2000 + row_number() OVER w)::text, 12, '0'))::uuid, l.product_id,
       l.quantity, 0, 'RELEASE', 300000 + row_number() OVER w, c.changed_at, o.id
FROM order_lines l
JOIN orders o ON o.id = l.order_id
JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'CANCELLED'
WHERE o.id::text LIKE '5eed0000-%'
WINDOW w AS (ORDER BY o.id, l.position);

INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, note, admin_id, admin_email,
                             stock_version, created_at)
SELECT ('5eed0000-000d-4000-8000-' || lpad((3000 + row_number() OVER (ORDER BY t.product_id))::text, 12, '0'))::uuid,
       t.product_id::uuid, t.target - COALESCE(s.total, 0), 0, 'RESTOCK', 'Stock inicial', a.id, a.email,
       400000 + row_number() OVER (ORDER BY t.product_id), now() - interval '120 days'
FROM (VALUES
  ('5eed0000-0005-4000-8000-000000000001', 24),
  ('5eed0000-0005-4000-8000-000000000002', 18),
  ('5eed0000-0005-4000-8000-000000000003', 32),
  ('5eed0000-0005-4000-8000-000000000004', 42),
  ('5eed0000-0005-4000-8000-000000000005', 9),
  ('5eed0000-0005-4000-8000-000000000006', 3),
  ('5eed0000-0005-4000-8000-000000000007', 12),
  ('5eed0000-0005-4000-8000-000000000008', 30),
  ('5eed0000-0005-4000-8000-000000000009', 15),
  ('5eed0000-0005-4000-8000-000000000010', 26),
  ('5eed0000-0005-4000-8000-000000000011', 8),
  ('5eed0000-0005-4000-8000-000000000012', 0),
  ('5eed0000-0005-4000-8000-000000000013', 11),
  ('5eed0000-0005-4000-8000-000000000014', 6),
  ('5eed0000-0005-4000-8000-000000000015', 14),
  ('5eed0000-0005-4000-8000-000000000016', 10),
  ('5eed0000-0005-4000-8000-000000000017', 20),
  ('5eed0000-0005-4000-8000-000000000018', 5),
  ('5eed0000-0005-4000-8000-000000000019', 13),
  ('5eed0000-0005-4000-8000-000000000020', 2),
  ('5eed0000-0005-4000-8000-000000000021', 4),
  ('5eed0000-0005-4000-8000-000000000022', 16),
  ('5eed0000-0005-4000-8000-000000000023', 9),
  ('5eed0000-0005-4000-8000-000000000024', 21),
  ('5eed0000-0005-4000-8000-000000000025', 1),
  ('5eed0000-0005-4000-8000-000000000026', 7),
  ('5eed0000-0005-4000-8000-000000000027', 12),
  ('5eed0000-0005-4000-8000-000000000028', 6),
  ('5eed0000-0005-4000-8000-000000000029', 8),
  ('5eed0000-0005-4000-8000-000000000030', 19),
  ('5eed0000-0005-4000-8000-000000000031', 0),
  ('5eed0000-0005-4000-8000-000000000032', 3),
  ('5eed0000-0005-4000-8000-000000000033', 10),
  ('5eed0000-0005-4000-8000-000000000034', 5),
  ('5eed0000-0005-4000-8000-000000000035', 7),
  ('5eed0000-0005-4000-8000-000000000036', 11),
  ('5eed0000-0005-4000-8000-000000000037', 6),
  ('5eed0000-0005-4000-8000-000000000038', 5),
  ('5eed0000-0005-4000-8000-000000000039', 28),
  ('5eed0000-0005-4000-8000-000000000040', 22),
  ('5eed0000-0005-4000-8000-000000000041', 4),
  ('5eed0000-0005-4000-8000-000000000042', 9),
  ('5eed0000-0005-4000-8000-000000000043', 0),
  ('5eed0000-0005-4000-8000-000000000044', 15),
  ('5eed0000-0005-4000-8000-000000000045', 8)
) AS t(product_id, target)
JOIN products p ON p.id = t.product_id::uuid
LEFT JOIN (SELECT m.product_id, sum(m.delta) AS total FROM stock_movements m GROUP BY m.product_id) s
  ON s.product_id = p.id
JOIN LATERAL (SELECT a.id, a.email FROM users a WHERE a.role = 'ADMIN'
        ORDER BY (lower(a.email) = 'operaciones@mangateca.example') DESC, a.created_at, a.id LIMIT 1) a ON true
WHERE t.target - COALESCE(s.total, 0) > 0;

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

SELECT seed.assert_invariants();
