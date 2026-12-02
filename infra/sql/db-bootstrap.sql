\set ON_ERROR_STOP on
\set app_password `echo "$APP_DB_PASSWORD"`
SELECT 'CREATE ROLE mangateca_app LOGIN'
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'mangateca_app') \gexec
ALTER ROLE mangateca_app WITH LOGIN PASSWORD :'app_password';
-- PostgreSQL 16+: creating a database owned by another role requires SET ROLE to that role
GRANT mangateca_app TO CURRENT_USER WITH INHERIT FALSE, SET TRUE;
SELECT 'CREATE DATABASE mangateca OWNER mangateca_app'
 WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'mangateca') \gexec
REVOKE ALL ON DATABASE mangateca FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE mangateca TO mangateca_app;
