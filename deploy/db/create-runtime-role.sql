-- Idempotent least-privilege PostgreSQL runtime role setup (H14).
-- Execute as the schema owner/superuser before starting the API with separate Flyway credentials:
--   psql -U mangateca -d mangateca -v app_password='change-me-app-password' -f deploy/db/create-runtime-role.sql
--
-- Configure the API with:
--   SPRING_DATASOURCE_USERNAME=mangateca_app
--   SPRING_DATASOURCE_PASSWORD=<app_password>
--   SPRING_FLYWAY_USER=mangateca
--   SPRING_FLYWAY_PASSWORD=<owner_password>

\set ON_ERROR_STOP on

SELECT NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'mangateca_app') AS create_role \gset
\if :create_role
CREATE ROLE mangateca_app LOGIN PASSWORD :'app_password';
\else
ALTER ROLE mangateca_app WITH LOGIN PASSWORD :'app_password';
\endif

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO mangateca_app;

GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO mangateca_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO mangateca_app;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA public TO mangateca_app;

DO $$
BEGIN
	IF to_regclass('public.admin_audit_entries') IS NOT NULL THEN
		REVOKE UPDATE, DELETE, TRUNCATE ON TABLE public.admin_audit_entries FROM mangateca_app;
	END IF;
	IF to_regclass('public.flyway_schema_history') IS NOT NULL THEN
		REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE public.flyway_schema_history FROM mangateca_app;
	END IF;
END
$$;

ALTER DEFAULT PRIVILEGES IN SCHEMA public
	GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO mangateca_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public
	GRANT USAGE, SELECT ON SEQUENCES TO mangateca_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public
	GRANT EXECUTE ON FUNCTIONS TO mangateca_app;
