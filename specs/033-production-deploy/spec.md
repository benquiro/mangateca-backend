# Feature Specification: Production Multi-Instance Deployment Hardening

**Feature Branch**: `033-auditoria-remediation`

**Created**: 2026-11-15

**Status**: Active

**Input**: Endurecimiento de despliegue multi-instancia (H04, H05, H06, H07, H08, H19, H22, H33).

## Contexto y Objetivos

La topología inicial `deploy/compose.production.yaml` servía como entorno local de dos réplicas sin TLS ni límites de recursos, incluía `mailpit` en la pila por defecto, permitía `--requirepass` en argumentos de proceso y empaquetaba `application-dev.yaml` en el artefacto `container-image`. Esta especificación define el contrato real de despliegue en producción:

1. **Artefacto OCI limpio (`H07`)**: El perfil Maven `container-image` excluye `db/seed/**`, `**/application-dev.*` y `**/*.pem`. Ninguna configuración ni semilla local de desarrollo entra al JAR desplegable.
2. **Imágenes fijadas y soportadas (`H06`)**: Todas las imágenes base y de runtime en `Dockerfile`, `compose.yaml` y `deploy/compose.multi-instance.yaml` fijan tag soportado (`nginx:1.30-alpine-slim`, `eclipse-temurin:25`, `postgres:18`, `redis:8`, `prom/prometheus:v3.5.0`, `grafana/tempo:2.7.2`, `grafana/grafana:12.1.0`, `axllent/mailpit:v1.33.1`) junto con su digest inmutable `@sha256:...`.
3. **Límites de recursos y reinicio (`H04`)**: Cada servicio en `deploy/compose.multi-instance.yaml` declara `restart: unless-stopped` (salvo `mailpit` en perfil `local-smoke`), `mem_limit` y `cpus` explícitos.
4. **TLS, cabeceras de proxy y aislamiento de Actuator (`H05`, `H08`, `H19`)**:
   - `deploy/nginx.conf` escucha `:80` con redirección `301 https://$host$request_uri` y `:443 ssl` con certificado montado en `/etc/nginx/certs/`, TLS 1.2/1.3, `Strict-Transport-Security` y `server_tokens off`.
   - `nginx` devuelve `404` en `location /actuator/`, bloqueando su exposición pública externa.
   - `nginx` reenvía `X-Forwarded-For $remote_addr` y `X-Forwarded-Proto https` sin concatenar valores falsificados del cliente.
   - `deploy/compose.multi-instance.yaml` declara una red puente con subred fija `172.30.0.0/24` y `deploy/production.env.example` acota `MANGATECA_TRUSTED_PROXIES=172\.30\.0\.\d+`.
   - La aplicación fija `management.endpoint.health.show-components: when-authorized` con `roles: ADMIN` y `show-details: never`.
5. **Secretos sin fuga en procesos (`H33`)**: PostgreSQL recibe contraseña mediante `POSTGRES_PASSWORD_FILE=/run/secrets/postgres_password` y Redis mediante configuración temporal `0600` y `REDISCLI_AUTH` en la sonda, eliminando `--requirepass` y `-a` de los argumentos de proceso.
6. **Correo SMTP real y despliegue rodado (`H22`)**:
   - `deploy/compose.multi-instance.yaml` sustituye a `compose.production.yaml`.
   - `mailpit` queda confinado al perfil `local-smoke`; `deploy/production.env.example` documenta `SPRING_MAIL_*` con autenticación y STARTTLS obligatorio.
   - `scripts/rolling-deploy.sh` actualiza dependencias, `app-1`, `app-2` (esperando estado `healthy` una a la vez) y recarga `nginx` sin corte de servicio.

## Criterios de Aceptación

- `jar tf` sobre el artefacto generado con `-Pcontainer-image` no contiene `db/seed/`, `application-dev.*` ni `*.pem`.
- `ActuatorAndDocsIT` y `HealthProbesIT` verifican que `/actuator/health`, `/actuator/health/liveness` y `/actuator/health/readiness` anónimos y `CUSTOMER` ocultan `components` y `details`, mientras `ADMIN` observa `components` sin `details`.
- El arranque con `docker compose -f deploy/compose.multi-instance.yaml config` valida sin errores; con certificados de prueba, `nginx` redirige HTTP a HTTPS y responde `404` a `/actuator/health` mientras sirve tráfico API por HTTPS sobre `app-1` y `app-2`.
- En el contenedor `redis`, `ps` no expone la contraseña ni `requirepass` como argumento CLI.
