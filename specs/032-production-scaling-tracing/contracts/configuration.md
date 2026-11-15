# Contract: Runtime Configuration of the Container Image

**Feature**: `032-production-scaling-tracing` | FR-002, FR-004, FR-005, FR-012a, FR-012b, FR-028, FR-031

This is the operator-facing contract. `docs/deployment.md` MUST list every variable below with the same
name, whether it is required, and its default.

**Rules for every variable**:
- Secrets are only ever read from the environment. They are never written to the image or the repository.
- A missing required variable fails startup with a message that names the variable and prints no secret
  values.

## Build

| Command | Result |
|---|---|
| `docker build -t mangateca-api:<version> .` | Image built from a clean clone; needs only Docker |

- **Image labels**: `org.opencontainers.image.version` and `org.opencontainers.image.revision`.
- **`/actuator/info`**: shows `build.version` and `git.commit.id`, and nothing about the environment,
  OS or JVM.

## Runtime environment

### Required in every environment

| Variable | Maps to | Notes |
|---|---|---|
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.*` | Existing |
| `MANGATECA_REDIS_HOST` | `spring.data.redis.host` | **New.** Startup fails when it is empty and no `SPRING_DATA_REDIS_URL` is set (FR-012a) |
| `MANGATECA_REDIS_PASSWORD` | `spring.data.redis.password` | **New.** Required outside the `dev` profile (FR-012b); never logged |
| Relaxed-binding forms of `mangateca.identity.jwt.issuer`, `.private-key-location`, `.public-key-location` (e.g. `MANGATECA_IDENTITY_JWT_PRIVATEKEYLOCATION`) | `mangateca.identity.jwt.*` | Existing (ADR-006). Every instance MUST receive the same keys (FR-019) |
| `MANGATECA_PAYMENTS_WEBHOOK_SECRET` | `mangateca.payments.webhook-secret` | Existing, ≥ 32 characters |
| `SPRING_MAIL_HOST`, `MANGATECA_MAIL_FROM` | mail | Existing |
| `MANGATECA_FRONTEND_BASE_URL` | `mangateca.frontend.base-url` | Existing, absolute `http(s)` URL for links in transactional emails |
| Relaxed-binding form of the `mangateca.cors.*` allowed origins | CORS | Existing; never `*` |

`docs/deployment.md` MUST print the exact environment variable name for every existing property, following
Spring Boot relaxed binding: drop dashes, replace dots with `_`, uppercase. `ImageConfigurationContractIT`
checks that each documented variable binds by starting the context with only those variables.

### Optional

| Variable | Default | Notes |
|---|---|---|
| `MANGATECA_REDIS_PORT` | `6379` | New |
| `MANGATECA_REDIS_SSL_ENABLED` | `false` | New. Encrypts the Redis connection (FR-012b) |
| `SPRING_MAIL_PORT` | `25` | Existing. Outbound SMTP port (`1025` with Mailpit in Compose) |
| `MANGATECA_SHIPPING_FLAT_RATE` | `3990` | Existing. Flat shipping rate in CLP |
| `MANGATECA_SHIPPING_FREE_THRESHOLD` | `50000` | Existing. Free-shipping threshold in CLP |
| `MANGATECA_CACHE_TIME_TO_LIVE` | `10m` | Existing. Local cache entry TTL |
| `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE` | `10` | Existing. Per-minute rate limit on `/api/v1/auth/**` |
| `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE` | `120` | Existing. General per-minute rate limit |
| `MANGATECA_RATE_LIMIT_PASSWORD_RECOVERY_REQUESTS_PER_HOUR` | `10` | Existing. Per-hour rate limit on `POST /api/v1/auth/password-recovery-requests` |
| `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` | — | Existing. Without it, `/actuator/prometheus` stays closed |
| `MANGATECA_SHUTDOWN_TIMEOUT` | `30s` | New. Graceful shutdown deadline (FR-005) |
| `MANGATECA_FORWARD_HEADERS_STRATEGY` | `none` | New. Set it to `native` only behind a trusted balancer |
| `MANGATECA_TRUSTED_PROXIES` | empty | New. Regex of the proxy addresses whose `X-Forwarded-For` is trusted |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | unset | New. OTLP/HTTP base URL (`http://collector:4318`). When unset, nothing is exported but trace IDs still appear in the logs (FR-031) |
| `MANGATECA_TRACING_SAMPLING_PROBABILITY` | `0.1` | New. The `dev` profile uses `1.0` (FR-028) |
| `MANGATECA_EVENTS_RESUBMISSION_MAX_ATTEMPTS` | `5` | New. Automatic retries of a failed event publication |
| `HOSTNAME` | set by the runtime | Reported as `service.instance.id` in traces |

## Startup failure messages (stable text)

| Condition | Message names |
|---|---|
| No Redis connection configured | `MANGATECA_REDIS_HOST` |
| Redis password missing outside `dev` | `MANGATECA_REDIS_PASSWORD` |
| JWT keys missing outside `dev`/`test` | existing message (unchanged) |
| Webhook secret missing or short | existing message (unchanged) |

## Probes and lifecycle

| Purpose | Endpoint | Includes |
|---|---|---|
| Liveness (image `HEALTHCHECK`) | `GET /actuator/health/liveness` | `livenessState` |
| Readiness | `GET /actuator/health/readiness` | `readinessState`, `db`. **Not** Redis: losing Redis degrades service but does not stop it (FR-013) |

**On `SIGTERM`**, the instance:
1. reports readiness as `OUT_OF_SERVICE`;
2. stops accepting new connections;
3. finishes in-flight requests within `MANGATECA_SHUTDOWN_TIMEOUT`;
4. exits.

The orchestrator's stop grace period MUST be longer than the shutdown timeout (45 s with the default).

**Process**: runs as UID `10001` (non-root, FR-003) and logs ECS JSON to stdout (FR-007).
