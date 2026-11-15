CREATE FUNCTION prevent_admin_audit_entries_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
	RAISE EXCEPTION 'admin_audit_entries is append-only';
END;
$$;

CREATE TRIGGER admin_audit_entries_append_only_tr
	BEFORE UPDATE OR DELETE OR TRUNCATE ON admin_audit_entries
	FOR EACH STATEMENT
	EXECUTE FUNCTION prevent_admin_audit_entries_mutation();
