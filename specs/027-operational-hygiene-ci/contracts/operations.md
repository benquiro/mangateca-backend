# Contrato operativo: CI, perfil `dev` y trabajos programados de limpieza

**Feature**: `027-operational-hygiene-ci`  
**Date**: 2026-11-14  
**Spec**: [spec.md](spec.md)

**Contrato HTTP público (`/api/v1/**`)**: sin cambios. Ninguna ruta, método, parámetro, cuerpo de petición o respuesta, código de estado ni esquema OpenAPI cambia (`docs/api/openapi.json` permanece idéntico). Este documento define los contratos operativos de configuración, aislamiento de perfiles, métricas, logs estructurados y flujo de integración continua.

---

## 1. Flujo de integración continua (`.github/workflows/ci.yml`)

| Aspecto | Especificación |
|---------|----------------|
| **Fichero** | `.github/workflows/ci.yml` |
| **Nombre del workflow** | `ci` |
| **Eventos de disparo** | `pull_request` (`branches: [main]`), `push` (`branches: [main]`), `workflow_dispatch` |
| **Permisos (`permissions`)** | `contents: read` (mínimo privilegio) |
| **Concurrencia (`concurrency`)** | `group: ci-${{ github.workflow }}-${{ github.event.pull_request.number || github.ref }}` con `cancel-in-progress: ${{ github.event_name == 'pull_request' }}` (cancela ejecuciones previas en curso de la misma rama de un PR sin cancelar nunca ejecuciones de `main`) |
| **Runner y tiempo máximo** | `ubuntu-latest`, `timeout-minutes: 25` |
| **Acciones fijadas por SHA** | `actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1` (`v7.0.1`), `actions/setup-java@77dd5b2ce225ea11469928ac317850245a74ae78` (`v6.2.0`, Temurin 25, caché `maven`) |
| **Comando de verificación** | `./mvnw -B verify` |
| **Condiciones de fallo (FR-003)** | Cualquier advertencia del compilador (`-Xlint:all,-processing` + `failOnWarning`), violación de límites modulares (`ModularityTests`), fallo unitario (`*Tests`) o de integración con Testcontainers PostgreSQL (`*IT`), desviación del contrato OpenAPI (`OpenApiContractIT`, `PublicContractTests`, `ApiCompatibilityIT`) o fallo de la semilla (`SeedDataIT`). |

---

## 2. Contrato de configuración y aislamiento de perfiles

### 2.1 Propiedades por entorno (`default` / producción, `dev` y `test`)

| Propiedad / Variable de entorno | Base (`application.yaml` — producción) | Perfil `dev` (`application-dev.yaml`) | Perfil `test` (`application-test.yaml`) | Validación / Contrato |
|---------------------------------|----------------------------------------|---------------------------------------|-----------------------------------------|-----------------------|
| `mangateca.observability.metrics.password` (`MANGATECA_OBSERVABILITY_METRICS_PASSWORD`) | `null` (`/actuator/prometheus` cerrado con `403`) | `mangateca-local` (listo para Prometheus local sin exportar variable) | `null` (salvo en IT que la fijan por `@TestPropertySource`) | En producción requiere variable de entorno explícita; en `dev` funciona al arrancar con un solo comando (FR-005). |
| `mangateca.rate-limit.auth-requests-per-minute` (`MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE`) | `10` | `60` | `100000` | Entero `> 0` (FR-005). |
| `mangateca.rate-limit.general-requests-per-minute` (`MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE`) | `120` | `600` | `100000` | Entero `> 0` (FR-005). |
| `mangateca.identity.refresh-cookie.same-site` | `Strict` (`HttpOnly=true`, `Secure=true` fijos) | Hereda `Strict` (`HttpOnly=true`, `Secure=true` fijos) | Hereda `Strict` (`HttpOnly=true`, `Secure=true` fijos) | Cumplimiento estricto de la Constitución V en todos los entornos (FR-007). |
| `mangateca.identity.refresh-tokens.cleanup-enabled` (`MANGATECA_IDENTITY_REFRESH_TOKENS_CLEANUP_ENABLED`) | `true` | Hereda `true` | `false` | Si `false`, no se registra el bean `RefreshTokenCleanupJob` (FR-011). |
| `mangateca.identity.refresh-tokens.retention` (`MANGATECA_IDENTITY_REFRESH_TOKENS_RETENTION`) | `P7D` | Hereda `P7D` | Hereda `P7D` | Duración ISO-8601 `> 0`; `0` o negativa aborta el arranque (FR-008). |
| `mangateca.identity.refresh-tokens.cleanup-cron` | `"0 30 3 * * *"` | Hereda `"0 30 3 * * *"` | Hereda `"0 30 3 * * *"` | Expresión cron de 6 campos no vacía (03:30 diarias). |
| `mangateca.cart.cleanup.enabled` (`MANGATECA_CART_CLEANUP_ENABLED`) | `true` | Hereda `true` | `false` | Si `false`, no se registra el bean `AbandonedCartCleanupJob` (FR-011). |
| `mangateca.cart.cleanup.retention` (`MANGATECA_CART_CLEANUP_RETENTION`) | `P30D` | Hereda `P30D` | Hereda `P30D` | Duración ISO-8601 `> 0`; `0` o negativa aborta el arranque (FR-010). |
| `mangateca.cart.cleanup.cron` | `"0 45 3 * * *"` | Hereda `"0 45 3 * * *"` | Hereda `"0 45 3 * * *"` | Expresión cron de 6 campos no vacía (03:45 diarias). |

### 2.2 Regla de aislamiento del perfil `dev` (FR-006)

- Si `dev` figura entre los perfiles activos (`spring.profiles.active` / `SPRING_PROFILES_ACTIVE`) junto con cualquier otro perfil distinto (p. ej. `dev,prod`, `dev,staging` o `dev,test`), la inicialización falla durante el arranque del contexto con `IllegalStateException` indicando que el perfil `dev` es exclusivo y no puede combinarse con otros perfiles, antes de atender tráfico HTTP o ejecutar `SeedDataRunner`.

---

## 3. Métricas Prometheus y logs estructurados de limpieza (FR-011, SC-005)

### 3.1 Contadores en `/actuator/prometheus`

Ambos contadores se registran al arrancar con valor inicial `0.0` y **cero etiquetas dinámicas** (cardinalidad = 1, 0 % PII):

| Nombre Micrometer | Serie exportada en `/actuator/prometheus` | Módulo | Cuándo se incrementa |
|-------------------|-------------------------------------------|--------|----------------------|
| `mangateca.identity.refresh.tokens.cleaned` | `mangateca_identity_refresh_tokens_cleaned_total` | `identity` | Al completarse la purga transaccional, en el número exacto de filas de `refresh_tokens` eliminadas. |
| `mangateca.cart.abandoned.carts.cleaned` | `mangateca_cart_abandoned_carts_cleaned_total` | `cart` | Al completarse la purga transaccional, en el número exacto de filas de `carts` eliminadas. |

### 3.2 Logs estructurados (ECS JSON)

Cada ejecución del trabajo programado de limpieza emite una línea `INFO` en formato ECS JSON con:
- `requestId`: UUIDv4 de correlación propio de esa ejecución programada (en el MDC).
- `message`: resumen con el número de registros eliminados y el periodo de retención aplicado (por ejemplo: `"Limpieza de tokens de renovación expirados terminada: eliminados={}, retención={}"` y `"Limpieza de carritos inactivos terminada: eliminados={}, retención={}"`).
- **Privacidad (Constitución Higiene Operacional / SC-005)**: ningún log ni métrica incluye `userId`, `customerId`, correos electrónicos, valores en claro ni hashes de tokens.
