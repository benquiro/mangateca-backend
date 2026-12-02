#!/usr/bin/env bash
# Creates an access key for mangateca-ses-smtp, derives the SES SMTP password (signature v4) and stores
# {"username","password"} in mangateca/smtp. Prints no secret value.
# Rotation: run again (IAM allows two keys), deploy the API, then delete the old key.
set -euo pipefail

REGION=us-east-1

aws iam create-access-key --user-name mangateca-ses-smtp --output json |
  REGION="$REGION" python3 -I -c '
import base64, hmac, hashlib, json, os, sys
key = json.load(sys.stdin)["AccessKey"]
def sign(k, msg):
    return hmac.new(k, msg.encode(), hashlib.sha256).digest()
sig = ("AWS4" + key["SecretAccessKey"]).encode()
for part in ("11111111", os.environ["REGION"], "ses", "aws4_request", "SendRawEmail"):
    sig = sign(sig, part)
password = base64.b64encode(b"\x04" + sig).decode()
print(json.dumps({"username": key["AccessKeyId"], "password": password}))
' |
  aws secretsmanager put-secret-value --secret-id mangateca/smtp --secret-string file:///dev/stdin \
    --query VersionId --output text >/dev/null

echo "mangateca/smtp loaded."
