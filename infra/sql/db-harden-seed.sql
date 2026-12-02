\set ON_ERROR_STOP on
\set admin_password `echo "$SEED_ADMIN_PASSWORD"`
CREATE EXTENSION IF NOT EXISTS pgcrypto;
WITH upd AS (
  UPDATE users
     SET password_hash = '{bcrypt}' || crypt(:'admin_password', gen_salt('bf', 12))
   WHERE lower(email) IN ('admin@mangateca.example', 'operaciones@mangateca.example')
  RETURNING 1)
SELECT count(*) = 2 AS hardened FROM upd \gset
\if :hardened
  \echo 'Seed ADMIN password updated (2 accounts)'
\else
  \echo 'Expected 2 seed ADMIN accounts: has the API loaded the seed yet?'
  SELECT 1/0;
\endif
