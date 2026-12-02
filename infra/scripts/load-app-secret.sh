#!/usr/bin/env bash
# Generates the values of the mangateca/app secret and stores them in Secrets Manager.
# Refuses to overwrite an existing value unless --force. Prints no secret value.
# Rotating db_app_password also requires re-running db-bootstrap (phase 06).
set -euo pipefail

SECRET_ID=mangateca/app
FORCE=false
[[ "${1:-}" == "--force" ]] && FORCE=true

if [[ "$FORCE" == false ]] && aws secretsmanager get-secret-value --secret-id "$SECRET_ID" \
    --query VersionId --output text >/dev/null 2>&1; then
  echo "$SECRET_ID already has a value; use --force to overwrite." >&2
  exit 1
fi

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$tmp/jwt-private.pem" 2>/dev/null
openssl pkey -in "$tmp/jwt-private.pem" -pubout -out "$tmp/jwt-public.pem"
priv="base64:$(base64 < "$tmp/jwt-private.pem" | tr -d '\n')"
pub="base64:$(base64 < "$tmp/jwt-public.pem" | tr -d '\n')"

# '|| true' on the pipes: tr/head close early and would trip pipefail with SIGPIPE.
db_app_password=$(openssl rand -base64 48 | tr -d '/+=\n' | head -c 32 || true)

jq -n \
  --arg db_app_password "$db_app_password" \
  --arg valkey_password "$(openssl rand -hex 32)" \
  --arg jwt_private_key_location "$priv" \
  --arg jwt_public_key_location "$pub" \
  --arg payments_webhook_secret "$(openssl rand -hex 32)" \
  --arg payments_fingerprint_secret "$(openssl rand -hex 32)" \
  --arg seed_admin_password "$(openssl rand -base64 24)" \
  '$ARGS.named' |
  aws secretsmanager put-secret-value --secret-id "$SECRET_ID" --secret-string file:///dev/stdin \
    --query VersionId --output text >/dev/null

echo "$SECRET_ID loaded (7 keys)."
