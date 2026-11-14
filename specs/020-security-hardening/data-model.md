# Data Model: Security Hardening

**Feature**: `020-security-hardening` | **Fecha**: 2026-11-12

Esta feature **no persiste nada**: no hay tablas, migraciones ni cambios en la semilla. Las
entidades de la spec viven en memoria (cuotas y clientes) o en un fichero versionado (hallazgos
aceptados). Todos los tipos nuevos de Java son `record`, `enum` o `sealed interface` (Constitución
III y VII) y viven en `com.mangateca.api.platform.security` con visibilidad de paquete salvo que se
indique.

## Quota (enum)

| Valor     | Rutas                                                                                         | Clave del cliente                      | Defecto |
|-----------|-----------------------------------------------------------------------------------------------|----------------------------------------|---------|
| `AUTH`    | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout` | siempre la dirección de red           | 10/min  |
| `GENERAL` | cualquier otra petición de cualquier cadena, salvo las exentas                              | `sub` del JWT válido (solo la cadena principal valida tokens); si no, la dirección | 120/min |

- Etiqueta de la métrica: `auth` | `general` (`tag()`).
- Las rutas anónimas de identity, catalog e inventory se cuentan siempre por dirección, aunque la
  petición lleve token (clarificación de FR-003).
- **Exentas (FR-007)**: `/actuator/**` (health, info y prometheus), comprobaciones previas CORS
  (`OPTIONS` con `Origin` y `Access-Control-Request-Method`), despacho `ERROR`.
- La clasificación compara método y ruta exactos (`request.getServletPath()` sin barra final
  añadida); `GET /api/v1/auth/me` es `GENERAL`.

## ClientKey (record)

`ClientKey(Quota quota, String client)`

- `client` = `"user:" + sub` para una cuenta, `"ip:" + remoteAddr` para una dirección.
- Validación: ninguno nulo ni vacío.
- Nunca sale del proceso: no se registra ni se usa como etiqueta (FR-008, FR-008a).

## ClientWindow (clase interna mutable, solo accedida dentro de `ConcurrentHashMap.compute`)

| Campo         | Tipo     | Significado                                                                 |
|---------------|----------|-----------------------------------------------------------------------------|
| `timestamps`  | `long[]` | búfer circular de marcas (epoch ms) de las peticiones atendidas; crece hasta la cuota |
| `head`, `size`| `int`    | posición de la marca más antigua y número de marcas                         |
| `lastSeenMs`  | `long`   | última petición (atendida o rechazada); decide el descarte                  |
| `rejecting`   | `boolean`| `true` desde el primer rechazo hasta la siguiente petición atendida (FR-008a) |

Reglas (R1):

- `size < limit` → atiende: añade `now`, `rejecting = false`.
- `size == limit` y `now − oldest ≥ 60 000` → atiende: sustituye la más antigua por `now`,
  `rejecting = false`.
- En otro caso → rechaza con `retryAfterSeconds = max(1, ceil((oldest + 60 000 − now) / 1000))`;
  `firstRejection = !rejecting`; después `rejecting = true`.
- `lastSeenMs = now` siempre.
- Descarte (FR-002b): la ventana se elimina en el barrido si `now − lastSeenMs ≥ 60 000`.

Si la cuota cambia, cambia en el arranque (las propiedades no se recargan en caliente), así que el
búfer de una ventana nunca supera su límite.

## RateLimitDecision (sealed interface)

```text
RateLimitDecision
├── Allowed                                        (singleton record)
└── Rejected(long retryAfterSeconds, boolean firstRejection)
```

- `retryAfterSeconds ≥ 1`.
- `firstRejection` decide si se escribe el evento de log (FR-008a).

## RateLimitProperties (record, `@ConfigurationProperties("mangateca.rate-limit")`, público)

| Propiedad                    | Variable de entorno                                   | Defecto | Validación |
|------------------------------|-------------------------------------------------------|---------|------------|
| `auth-requests-per-minute`   | `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE`       | `10`    | ≥ 1        |
| `general-requests-per-minute`| `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE`    | `120`   | ≥ 1        |

Un valor < 1 lanza `IllegalArgumentException` en el constructor compacto, con el nombre de la
propiedad: la aplicación no arranca.

## CorsProperties (record existente, ampliado)

- Sin cambios en la validación de formato (FR-015).
- Nuevo `void requireProductionOrigins()`: falla si la lista está vacía (FR-013) o si algún origen no
  es `https` (FR-014), con los mensajes de [research.md](research.md) R8. Lo llama
  `SecurityConfiguration` cuando el entorno no es `dev` ni `test` (FR-012a).

## Hallazgo aceptado (fichero `config/dependency-check-suppressions.xml`)

Formato de Dependency-Check (`dependency-suppression.1.3.xsd`). Cada entrada:

```xml
<suppress until="2027-02-01Z">
  <notes><![CDATA[
  Aceptado: 2026-11-12
  Justificación: <por qué no es explotable en Mangateca o por qué no hay versión corregida>
  ]]></notes>
  <packageUrl regex="true">^pkg:maven/<grupo>/<artefacto>@.*$</packageUrl>
  <vulnerabilityName>CVE-AAAA-NNNNN</vulnerabilityName>
</suppress>
```

| Dato                | Dónde                                    | Regla                                       |
|---------------------|------------------------------------------|---------------------------------------------|
| Identificador       | `<vulnerabilityName>` o `<cve>`          | obligatorio, uno por entrada                |
| Dependencia         | `<packageUrl>`                           | obligatorio                                 |
| Fecha de aceptación | línea `Aceptado: YYYY-MM-DD` en `<notes>`| obligatoria                                 |
| Justificación       | línea `Justificación: …` en `<notes>`    | obligatoria, no vacía                       |
| Fecha de revisión   | atributo `until` (`YYYY-MM-DDZ`)         | obligatoria, ≤ aceptación + 90 días (FR-019a) |

Estados de una entrada:

```text
vigente (hoy < until) ──(pasa until)──▶ caducada: Dependency-Check la ignora y el hallazgo vuelve a fallar
caducada ──(nueva evaluación: nueva Aceptado + nuevo until)──▶ vigente
cualquiera ──(se borra la entrada)──▶ retirada
```

`DependencyCheckSuppressionsTests` hace cumplir las reglas de la tabla en `./mvnw verify` (R10).
