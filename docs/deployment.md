# Despliegue en contenedor

Guía de empaquetado, configuración en tiempo de ejecución, sondas de salud y ciclo de vida de la imagen OCI de la API. Referencias de arquitectura: [`ADR-015`](adr/ADR-015-container-image.md).

## Construcción de la imagen

Desde un clon limpio del repositorio (solo requiere Docker; el directorio `.git` es necesario para incluir el identificador de commit en `/actuator/info` y no se copia a la imagen final):

```bash
docker build \
  --build-arg IMAGE_VERSION=0.1.0 \
  --build-arg IMAGE_REVISION="$(git rev-parse HEAD)" \
  -t mangateca-api:0.1.0 .
```

La compilación activa el perfil Maven `-Pcontainer-image`, que excluye `db/seed/**`, `**/application-dev.*` y `**/*.pem` del artefacto final (`application.jar`). La etapa de ejecución parte de `eclipse-temurin:25-jre` fijada por digest `@sha256:...`, instala la aplicación en `/opt/mangateca` con el usuario de sistema `mangateca` (**UID `10001`**, no superusuario) y expone:

- Etiquetas OCI: `org.opencontainers.image.version` y `org.opencontainers.image.revision`.
- `GET /actuator/info`: devuelve únicamente metadatos de compilación y Git (`build.*` y `git.*`: versión, nombre, `git.commit.id`, `git.branch`, `git.commit.time`, sin `env`, `os`, `java` ni `process`).
- Logs estructurados en formato ECS JSON por `stdout`.

## Claves JWT (RS256) locales o de pruebas

Todas las instancias de un mismo despliegue deben compartir el mismo par de claves RSA. Para generar un par PKCS#8 / X.509 local:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
openssl pkey -in jwt-private.pem -pubout -out jwt-public.pem
chmod 600 jwt-private.pem
chmod 644 jwt-public.pem
# En hosts Linux, el contenedor corre con USER 10001 ('mangateca') y debe poder leer la clave privada (usar sudo si no es root):
chown 10001:10001 jwt-private.pem
```

No incluya ficheros `*.pem` en la imagen ni en el repositorio; móntelos como secreto/volumen y apunte las variables `MANGATECA_IDENTITY_JWT_PRIVATEKEYLOCATION` y `MANGATECA_IDENTITY_JWT_PUBLICKEYLOCATION` a `file:/ruta/al/fichero.pem`. En entornos Linux, mantenga el permiso `0600` en `jwt-private.pem` y asígnelo al propietario `10001` (`chown 10001:10001`, con `sudo` si ejecuta como usuario sin privilegios), ya que OpenSSL 3 genera la clave privada con permiso `0600` para el usuario creador, y mantenga `0644` en `jwt-public.pem` si el `umask` del host es restrictivo.

## Variables de entorno

Los secretos se reciben únicamente por entorno. Ningún fallo de arranque imprime el valor de una variable de configuración. Los nombres siguen la regla de enlace relajado de Spring Boot (eliminar guiones, sustituir puntos por `_`, mayúsculas).

### Obligatorias en todo entorno

| Variable | Obligatoria | Propiedad destino | Notas |
|---|---|---|---|
| `SPRING_DATASOURCE_URL` | Sí | `spring.datasource.url` | JDBC PostgreSQL (`jdbc:postgresql://host:5432/db`) |
| `SPRING_DATASOURCE_USERNAME` | Sí | `spring.datasource.username` | Usuario de base de datos |
| `SPRING_DATASOURCE_PASSWORD` | Sí | `spring.datasource.password` | Secreto |
| `MANGATECA_REDIS_HOST` | Sí | `spring.data.redis.host` | Obligatoria si no se define `SPRING_DATA_REDIS_URL` |
| `MANGATECA_REDIS_PASSWORD` | Sí | `spring.data.redis.password` | Obligatoria fuera del perfil `dev`; nunca se registra en logs |
| `MANGATECA_IDENTITY_JWT_ISSUER` | Sí | `mangateca.identity.jwt.issuer` | Emisor del token JWT (p. ej. `https://api.mangateca.example`) |
| `MANGATECA_IDENTITY_JWT_PRIVATEKEYLOCATION` | Sí | `mangateca.identity.jwt.private-key-location` | Recurso PEM PKCS#8 (`file:/run/secrets/jwt-private.pem`) |
| `MANGATECA_IDENTITY_JWT_PUBLICKEYLOCATION` | Sí | `mangateca.identity.jwt.public-key-location` | Recurso PEM X.509 (`file:/run/secrets/jwt-public.pem`) |
| `MANGATECA_PAYMENTS_WEBHOOK_SECRET` | Sí | `mangateca.payments.webhook-secret` | Secreto de firma HMAC para webhooks, mínimo 32 caracteres |
| `MANGATECA_PAYMENTS_FINGERPRINT_SECRET` | Sí | `mangateca.payments.fingerprint-secret` | Secreto independiente para huellas HMAC de tokens de pago (H28), mínimo 32 caracteres |
| `SPRING_MAIL_HOST` | Sí | `spring.mail.host` | Host SMTP |
| `MANGATECA_MAIL_FROM` | Sí | `mangateca.mail.from` | Dirección remitente |
| `MANGATECA_FRONTEND_BASE_URL` | Sí | `mangateca.frontend.base-url` | URL base absoluta `http(s)` del frontend para enlaces en correos |
| `MANGATECA_CORS_ALLOWEDORIGINS` | Sí | `mangateca.cors.allowed-origins` | Lista separada por comas de orígenes `https://...` (nunca `*` fuera de `dev`) |

### Opcionales

| Variable | Obligatoria | Valor por defecto | Notas |
|---|---|---|---|
| `MANGATECA_REDIS_PORT` | No | `6379` | Puerto de Redis |
| `MANGATECA_REDIS_SSL_ENABLED` | No | `false` | Activa TLS hacia Redis |
| `MANGATECA_IDENTITY_JWT_PREVIOUS_PUBLIC_KEY_LOCATION` | No | *(sin definir)* | Clave pública RSA X.509 PEM previa para validar tokens antiguos por `kid` durante una rotación gradual (`file:/run/secrets/jwt-public-prev.pem`, H13) |
| `SPRING_MAIL_PORT` | No | `25` | Puerto SMTP saliente (`1025` con Mailpit en Compose) |
| `MANGATECA_SHIPPING_FLAT_RATE` | No | `3990` | Tarifa plana de envío en CLP |
| `MANGATECA_SHIPPING_FREE_THRESHOLD` | No | `50000` | Umbral en CLP para envío gratuito |
| `MANGATECA_CACHE_TIME_TO_LIVE` | No | `10m` | Caducidad máxima por entrada de caché local (la frescura depende de la generación en Redis) |
| `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE` | No | `10` | Cuota por minuto para endpoints `/api/v1/auth/**` |
| `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE` | No | `120` | Cuota general por minuto por cliente autenticador/IP |
| `MANGATECA_RATE_LIMIT_PASSWORD_RECOVERY_REQUESTS_PER_HOUR` | No | `10` | Cuota por hora de recuperación de contraseña por origen |
| `MANGATECA_RATE_LIMIT_GUEST_CART_CREATIONS_PER_HOUR` | No | `20` | Cuota por hora de creación de carritos de invitado por origen |
| `MANGATECA_RATE_LIMIT_NEWSLETTER_REQUESTS_PER_HOUR` | No | `5` | Cuota por hora de peticiones a las tres rutas anónimas del boletín por origen |
| `MANGATECA_RATE_LIMIT_CONTACT_REQUESTS_PER_HOUR` | No | `5` | Cuota por hora de envíos del formulario de contacto por origen |
| `MANGATECA_PAYMENTS_GATEWAY` | No | *(sin valor)* | Solo `simulated` para dev/test/smoke sin pasarela externa; sin valor y sin adaptador real de `PaymentGateway`, la API rechaza arrancar |
| `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` | No | *(sin valor)* | Si no se define, `/actuator/prometheus` permanece cerrado |
| `MANGATECA_SHUTDOWN_TIMEOUT` | No | `30s` | Plazo máximo para completar peticiones en curso al recibir `SIGTERM` |
| `MANGATECA_FORWARD_HEADERS_STRATEGY` | No | `none` | Usar `native` solo detrás de un balanceador de confianza |
| `MANGATECA_TRUSTED_PROXIES` | No | *(vacío)* | Expresión regular de IPs del proxy cuyo `X-Forwarded-For` se acepta |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | No | *(sin definir)* | URL base OTLP/HTTP (`http://tempo:4318`). Sin ella no se exporta, pero los logs conservan `traceId`/`spanId` |
| `MANGATECA_TRACING_SAMPLING_PROBABILITY` | No | `0.1` | Probabilidad de muestreo de trazas (`1.0` en `dev`) |
| `MANGATECA_EVENTS_RESUBMISSION_MAX_ATTEMPTS` | No | `5` | Reintentos automáticos máximos de una publicación de evento fallida |
| `SPRING_FLYWAY_USER` | No | *(usa `SPRING_DATASOURCE_USERNAME`)* | Usuario propietario opcional para migraciones Flyway cuando la API corre con un rol restringido (`deploy/db/create-runtime-role.sql`; ver [política de migraciones](migrations.md)) |
| `SPRING_FLYWAY_PASSWORD` | No | *(usa `SPRING_DATASOURCE_PASSWORD`)* | Contraseña correspondiente a `SPRING_FLYWAY_USER` (definir ambos si se separan roles) |
| `SPRING_THREADS_VIRTUAL_ENABLED` | No | `false` | Activa hilos virtuales de Java 25 (`spring.threads.virtual.enabled`, H31); evaluar con `load-test/run.sh` antes de activar en producción |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | No | `10` | Tamaño máximo del pool HikariCP (`spring.datasource.hikari.maximum-pool-size`, H31); ajustar junto con `max_connections` de PostgreSQL |
| `HOSTNAME` | No | *(runtime)* | Identificador de instancia emitido como `service.instance.id` en trazas |

## Mensajes de arranque estables

Las comprobaciones previas a conectar con bases de datos o Redis emiten mensajes estables que nombran la variable faltante y nunca imprimen secretos:

| Condición | Texto estable en el error |
|---|---|
| Sin conexión a Redis configurada | `MANGATECA_REDIS_HOST` |
| Contraseña de Redis ausente fuera de `dev` | `MANGATECA_REDIS_PASSWORD` |
| Claves JWT ausentes fuera de `dev`/`test` | mensaje existente de `JwtKeyConfiguration` |
| Secreto de webhook ausente o < 32 caracteres | mensaje existente de `PaymentProperties` |

## Sondas de salud y ciclo de vida

| Sonda | Endpoint | Componentes | Notas |
|---|---|---|---|
| Liveness (`HEALTHCHECK`) | `GET /actuator/health/liveness` | `livenessState` | Ejecutada por `/opt/mangateca/healthcheck.sh` con `bash` y `/dev/tcp` |
| Readiness | `GET /actuator/health/readiness` | `readinessState`, `db` | **Excluye Redis**: perder Redis degrada caché y límite sin sacar la instancia de rotación |

### Apagado ordenado (`SIGTERM`)

Al recibir `SIGTERM`:

1. La instancia pasa el readiness a `OUT_OF_SERVICE`.
2. Deja de aceptar nuevas conexiones HTTP.
3. Completa las peticiones en curso hasta un máximo de `MANGATECA_SHUTDOWN_TIMEOUT` (por defecto `30s`).
4. Finaliza el proceso.

Configure el plazo de gracia del orquestador (`terminationGracePeriodSeconds` en Kubernetes o `stop_grace_period` en Compose) por encima de `MANGATECA_SHUTDOWN_TIMEOUT`: **45 s** con el valor por defecto de `30s`.

## Varias instancias y despliegue en producción

La pila [`deploy/compose.multi-instance.yaml`](../deploy/compose.multi-instance.yaml) (véase [`specs/033-production-deploy/spec.md`](../specs/033-production-deploy/spec.md)) levanta PostgreSQL 18, Redis 8, dos réplicas de la API (`app-1`, `app-2`), Nginx TLS (`:80` → `301 https` y `:443 ssl`), Tempo (`:3200` / OTLP `:4318`) y Prometheus (`:9090`); todas las imágenes llevan digest `@sha256:` fijado y límites explícitos de CPU/memoria. `mailpit` queda apartado al perfil `local-smoke` para pruebas sin servidor SMTP externo, y Grafana se levanta aparte con el perfil `observability` de `compose.yaml`.

### Requisitos compartidos y seguridad

- **Claves JWT compartidas**: ambas réplicas montan exactamente las mismas claves `jwt-private.pem` y `jwt-public.pem` (`/run/secrets/`) para emitir y validar tokens sin afinidad de sesión.
- **Almacén compartido (Redis) y PostgreSQL por secretos**: las contraseñas llegan vía `/run/secrets/` (`POSTGRES_PASSWORD_FILE` y configuración temporal `0600` + `REDISCLI_AUTH` en Redis) para no exponer credenciales en argumentos de proceso. Redis coordina las generaciones de caché (`CATALOG`, `RATINGS`) y las cuotas deslizantes de tasa (`AUTH`, `GENERAL`, `PASSWORD_RECOVERY`).
- **Bloqueos ShedLock en PostgreSQL**: aseguran que cada tarea programada (`order-expiration`, limpiezas y reenvío de eventos fallidos) se ejecute una sola vez por disparo; las ejecuciones omitidas se reflejan en `mangateca.scheduler.skipped{task=...}`.
- **TLS y cabeceras reenviadas detrás de proxy**: `nginx` termina TLS en `:443 ssl` con certificado en `deploy/certs/` (`fullchain.pem`, `privkey.pem`), bloquea `/actuator/` con `404` hacia el exterior, sobrescribe `X-Forwarded-For` con `$remote_addr` y fija `X-Forwarded-Proto https`. En la API, mantenga `MANGATECA_FORWARD_HEADERS_STRATEGY=none` si recibe tráfico directo y active `native` únicamente junto a `MANGATECA_TRUSTED_PROXIES` acotado a la subred de `nginx` (`172\.30\.0\.\d+`). Además, `management.endpoint.health.show-components: when-authorized` (`ADMIN`) evita divulgar componentes a clientes anónimos.
- **Pasarela simulada de pagos**: el adaptador simulado conserva estado local y exige `MANGATECA_PAYMENTS_GATEWAY=simulated` explícito; en entornos productivos configure el adaptador real.

### Arranque y despliegue rodado

```bash
cp deploy/production.env.example deploy/.env
# Editar secretos en deploy/.env, generar deploy/jwt-{private,public}.pem y certificados en deploy/certs/{fullchain,privkey}.pem
docker build -t mangateca-api:local .
./scripts/rolling-deploy.sh local

# Smoke test local con Mailpit en perfil local-smoke (sustituir SPRING_MAIL_* por mailpit:1025 en deploy/.env):
# docker compose --env-file deploy/.env -f deploy/compose.multi-instance.yaml --profile local-smoke up -d

curl -s http://127.0.0.1:8081/actuator/health/readiness   # -> {"status":"UP"} (por puerto interno/loopback)
curl -sk https://127.0.0.1:8443/v3/api-docs -o /dev/null -w "%{http_code}\n"

# Al finalizar:
docker compose --env-file deploy/.env -f deploy/compose.multi-instance.yaml down -v
```
