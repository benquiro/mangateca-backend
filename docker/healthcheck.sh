#!/usr/bin/env bash
set -euo pipefail

exec 3<>/dev/tcp/127.0.0.1/8080 2>/dev/null || exit 1
printf 'GET /actuator/health/liveness HTTP/1.1\r\nHost: 127.0.0.1:8080\r\nConnection: close\r\n\r\n' >&3

response=""
while IFS= read -r -t 5 line <&3; do
  response+="${line}"$'\n'
done || true
exec 3<&- 3>&-

status_line="${response%%$'\r'*}"
status_line="${status_line%%$'\n'*}"

if [[ "${status_line}" != HTTP/*\ 200* ]]; then
  exit 1
fi

if [[ "${response}" != *'"UP"'* ]]; then
  exit 1
fi

exit 0
