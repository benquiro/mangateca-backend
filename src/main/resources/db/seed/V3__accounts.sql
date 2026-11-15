-- Feature 011 (seed) V3: cuentas, telefonos y direcciones. Contrasena comun Mangateca2026! (research R8).
-- Cuentas con ON CONFLICT DO NOTHING (FR-018): una cuenta existente con el mismo id o correo se conserva.

INSERT INTO users (id, email, display_name, password_hash, role, enabled, phone, created_at, updated_at) VALUES
  ('5eed0000-0006-4000-8000-000000000001', 'admin@mangateca.example', 'Administración Mangateca', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'ADMIN', true, NULL, now() - interval '119 days', now() - interval '119 days'),
  ('5eed0000-0006-4000-8000-000000000002', 'cliente@mangateca.example', 'Cliente Demo', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, '+56911111111', now() - interval '118 days', now() - interval '118 days'),
  ('5eed0000-0006-4000-8000-000000000003', 'lectora@example.com', 'Valentina Rojas', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, '+56922222222', now() - interval '100 days', now() - interval '100 days'),
  ('5eed0000-0006-4000-8000-000000000004', 'otaku@example.com', 'Matías González', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '80 days', now() - interval '80 days'),
  ('5eed0000-0006-4000-8000-000000000005', 'comiquero@example.com', 'Camila Muñoz', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '60 days', now() - interval '60 days'),
  ('5eed0000-0006-4000-8000-000000001001', 'operaciones@mangateca.example', 'Operaciones Mangateca', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'ADMIN', true, NULL, now() - interval '117 days', now() - interval '117 days'),
  ('5eed0000-0006-4000-8000-000000001002', 'bloqueado@example.com', 'Cuenta Bloqueada', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', false, NULL, now() - interval '40 days', now() - interval '40 days'),
  ('5eed0000-0006-4000-8000-000000001003', 'cliente01@example.com', 'Sofía Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '91 days', now() - interval '91 days'),
  ('5eed0000-0006-4000-8000-000000001004', 'cliente02@example.com', 'Mateo Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '87 days', now() - interval '87 days'),
  ('5eed0000-0006-4000-8000-000000001005', 'cliente03@example.com', 'Isidora Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '83 days', now() - interval '83 days'),
  ('5eed0000-0006-4000-8000-000000001006', 'cliente04@example.com', 'Benjamín Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '79 days', now() - interval '79 days'),
  ('5eed0000-0006-4000-8000-000000001007', 'cliente05@example.com', 'Antonia Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '75 days', now() - interval '75 days'),
  ('5eed0000-0006-4000-8000-000000001008', 'cliente06@example.com', 'Vicente Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '71 days', now() - interval '71 days'),
  ('5eed0000-0006-4000-8000-000000001009', 'cliente07@example.com', 'Florencia Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '67 days', now() - interval '67 days'),
  ('5eed0000-0006-4000-8000-000000001010', 'cliente08@example.com', 'Joaquín Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '63 days', now() - interval '63 days'),
  ('5eed0000-0006-4000-8000-000000001011', 'cliente09@example.com', 'Catalina Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '59 days', now() - interval '59 days'),
  ('5eed0000-0006-4000-8000-000000001012', 'cliente10@example.com', 'Tomás Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '55 days', now() - interval '55 days'),
  ('5eed0000-0006-4000-8000-000000001013', 'cliente11@example.com', 'Javiera Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '51 days', now() - interval '51 days'),
  ('5eed0000-0006-4000-8000-000000001014', 'cliente12@example.com', 'Cristóbal Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '47 days', now() - interval '47 days'),
  ('5eed0000-0006-4000-8000-000000001015', 'cliente13@example.com', 'Martina Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '43 days', now() - interval '43 days'),
  ('5eed0000-0006-4000-8000-000000001016', 'cliente14@example.com', 'Agustín Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '39 days', now() - interval '39 days'),
  ('5eed0000-0006-4000-8000-000000001017', 'cliente15@example.com', 'Emilia Cliente', '{bcrypt}$2a$10$kjJ3DfVFI4IE4XckKLCrquShHi7W38SnJSifIC2FO/b.r4NQlfNLm', 'CUSTOMER', true, NULL, now() - interval '35 days', now() - interval '35 days')
ON CONFLICT DO NOTHING;

INSERT INTO shipping_addresses (id, user_id, recipient, phone, street, complement, commune, region, postal_code,
                               is_default, created_at, updated_at)
SELECT v.id::uuid, u.id, v.recipient, v.phone, v.street, v.complement, v.commune, v.region, v.postal_code,
       v.is_default, v.created_at, v.created_at
FROM (VALUES
  ('5eed0000-0007-4000-8000-000000000001', '5eed0000-0006-4000-8000-000000000002', 'Cliente Demo', '+56911111111', 'Av. Providencia 1234', 'Depto 56'::varchar, 'Providencia', 'RM', '7500000'::char(7), true, now() - interval '118 days'),
  ('5eed0000-0007-4000-8000-000000000002', '5eed0000-0006-4000-8000-000000000002', 'Cliente Demo', '+56911111111', 'Av. Apoquindo 4500', NULL::varchar, 'Las Condes', 'RM', NULL::char(7), false, now() - interval '118 days'),
  ('5eed0000-0007-4000-8000-000000000003', '5eed0000-0006-4000-8000-000000000003', 'Valentina Rojas', '+56922222222', 'Calle Barros Arana 890', NULL::varchar, 'Concepción', 'BI', '4030000'::char(7), true, now() - interval '100 days'),
  ('5eed0000-0007-4000-8000-000000000004', '5eed0000-0006-4000-8000-000000000004', 'Matías González', '+56933333333', 'Av. Libertad 321', 'Depto 12'::varchar, 'Viña del Mar', 'VS', '2520000'::char(7), true, now() - interval '80 days'),
  ('5eed0000-0007-4000-8000-000000000005', '5eed0000-0006-4000-8000-000000001002', 'Camila Muñoz', '+56944444444', 'Calle Pedro de Valdivia 77', NULL::varchar, 'Temuco', 'AR', '4780000'::char(7), true, now() - interval '60 days'),
  ('5eed0000-0007-4000-8000-000000001001', '5eed0000-0006-4000-8000-000000000002', 'Cliente Demo', '+56911111111', 'Av. Irarrázaval 2100', 'Casa B'::varchar, 'Ñuñoa', 'RM', '7750000'::char(7), false, now() - interval '90 days')
) AS v(id, user_id, recipient, phone, street, complement, commune, region, postal_code, is_default, created_at)
JOIN users u ON u.id = v.user_id::uuid;

SELECT seed.assert_invariants();
