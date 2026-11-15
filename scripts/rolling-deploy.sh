#!/usr/bin/env bash
set -euo pipefail

# Despliegue rodado sin tiempo de inactividad sobre deploy/compose.multi-instance.yaml.
# Uso: ./scripts/rolling-deploy.sh [IMAGE_TAG]

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd -- "${SCRIPT_DIR}/.." && pwd)"
DEPLOY_DIR="${ROOT_DIR}/deploy"
COMPOSE_FILE="${DEPLOY_DIR}/compose.multi-instance.yaml"
ENV_FILE="${DEPLOY_DIR}/.env"

OVERRIDE_IMAGE_TAG="${1:-${IMAGE_TAG:-}}"
if [[ -n "${OVERRIDE_IMAGE_TAG}" ]]; then
  export IMAGE_TAG="${OVERRIDE_IMAGE_TAG}"
fi

for required in \
  "${ENV_FILE}" \
  "${DEPLOY_DIR}/jwt-private.pem" \
  "${DEPLOY_DIR}/jwt-public.pem" \
  "${DEPLOY_DIR}/certs/fullchain.pem" \
  "${DEPLOY_DIR}/certs/privkey.pem"; do
  if [[ ! -s "${required}" ]]; then
    echo "Falta artefacto requerido para despliegue: ${required}" >&2
    exit 1
  fi
done

compose() {
  set -a
  # shellcheck disable=SC1090
  source "${ENV_FILE}"
  if [[ -n "${OVERRIDE_IMAGE_TAG}" ]]; then
    export IMAGE_TAG="${OVERRIDE_IMAGE_TAG}"
  fi
  set +a
  docker compose --env-file "${ENV_FILE}" -f "${COMPOSE_FILE}" "$@"
}

wait_healthy() {
  local service="$1"
  local container_id
  container_id="$(compose ps -q "${service}")"
  if [[ -z "${container_id}" ]]; then
    echo "No se encontro contenedor para el servicio ${service}" >&2
    return 1
  fi
  for _ in $(seq 1 45); do
    local status
    status="$(docker inspect --format '{{.State.Health.Status}}' "${container_id}" 2>/dev/null || echo "starting")"
    if [[ "${status}" == "healthy" ]]; then
      echo "${service} saludable"
      return 0
    fi
    if [[ "${status}" == "unhealthy" ]]; then
      echo "${service} reporto estado unhealthy" >&2
      return 1
    fi
    sleep 2
  done
  echo "Tiempo agotado esperando salud de ${service}" >&2
  return 1
}

echo "Levantando dependencias base (postgres, redis)..."
compose up -d postgres redis
wait_healthy postgres
wait_healthy redis

echo "Actualizando app-1 y esperando readiness/liveness..."
compose up -d --no-deps --force-recreate app-1
wait_healthy app-1

echo "Actualizando app-2 y esperando readiness/liveness..."
compose up -d --no-deps --force-recreate app-2
wait_healthy app-2

echo "Validando y asegurando nginx TLS..."
compose up -d --no-deps nginx
compose exec -T nginx nginx -t
compose exec -T nginx nginx -s reload

echo "Despliegue rodado completado correctamente."
