# proyecto-mangateca-api

## Arranque local

### Requisitos

- JDK 25
- Docker en ejecución, con `docker compose`

No hace falta nada más: no se instala PostgreSQL ni Maven (se usa el wrapper `./mvnw`).

### Comandos de la suite

El `Makefile` de la raíz gestiona la suite completa: PostgreSQL, Redis, Mailpit, Prometheus,
Tempo, Grafana y la API.

| Comando | Qué hace |
|---|---|
| `make up` | Levanta todos los contenedores en segundo plano, espera a que estén listos y arranca la API en primer plano |
| `make stop` | Apaga los contenedores; conserva contenedores y datos |
| `make down` | Elimina los contenedores; el siguiente `make up` los recrea solo |
| `make reset` | Elimina los contenedores y todos los volúmenes (también los datos de Prometheus, Tempo y Grafana) |

`Ctrl+C` detiene solo la API; los contenedores siguen levantados hasta `make stop` o `make down`.
`make up` exporta `MANGATECA_OBSERVABILITY_METRICS_PASSWORD=mangateca-local` (la misma que el perfil
`dev`) y `OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:4318` (trazas hacia Tempo); ambas se pueden
sobrescribir desde el entorno.

PostgreSQL guarda los datos en un volumen anónimo: tras `make down` o `make reset` la base se crea
vacía y Flyway y la semilla la rellenan al arrancar la API.

| Servicio | URL |
|---|---|
| API | <http://localhost:8080> |
| Mailpit (correo local) | <http://localhost:8025> |
| Grafana | <http://localhost:3000> |
| Prometheus | <http://localhost:9090> |

### Solo la API

```bash
./mvnw spring-boot:run
```

Sin `make`, Spring Boot levanta PostgreSQL, Redis y Mailpit desde `compose.yaml` (no el stack de
observabilidad), Flyway aplica las migraciones y la API escucha en `http://localhost:8080`.
Al pulsar `Ctrl+C` los contenedores que arrancó Spring Boot se detienen sin eliminarse, así que los
datos persisten. Si ya estaban levantados (por ejemplo con `make up`), Spring Boot no los toca.

### Sin Docker

Si Docker no está en ejecución o no tiene `docker compose`, el arranque falla con un mensaje
que indica el requisito ausente.

## Configuración por entorno

En local (perfil `dev`, activado por `./mvnw spring-boot:run`) no hace falta ninguna variable:
la base es el contenedor de `compose.yaml`, el JWT usa un par RSA efímero en memoria, CORS
admite `http://localhost:5173`, `/actuator/prometheus` usa por defecto `metrics:mangateca-local`
y las cuotas de límite de peticiones son `60/min` (`auth`) y `600/min` (`general`). El perfil
`dev` es exclusivo: combinarlo con cualquier otro perfil (`dev,prod`, `dev,staging`, `dev,test`)
aborta el arranque con `IllegalStateException`. Ningún secreto de producción se versiona.

Fuera de dev, la configuración llega por variables de entorno:

| Variable | Obligatoria | Ejemplo | Si falta o es inválida |
|----------|-------------|---------|------------------------|
| `SPRING_DATASOURCE_URL` | Sí | `jdbc:postgresql://db:5432/mangateca` | El arranque falla |
| `SPRING_DATASOURCE_USERNAME` | Sí | `mangateca` | El arranque falla |
| `SPRING_DATASOURCE_PASSWORD` | Sí | *(secreto)* | El arranque falla |
| `MANGATECA_CORS_ALLOWED_ORIGINS` | Sí (fuera de dev/test) | `https://app.example.com,https://admin.example.com` | Vacía o con un origen `http`: la aplicación no arranca. Con `*` o un valor que no sea `scheme://host[:port]`, tampoco |
| `MANGATECA_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE` | No | `10` | Cuota por dirección de los endpoints de autenticación. Menor que 1: no arranca |
| `MANGATECA_RATE_LIMIT_GENERAL_REQUESTS_PER_MINUTE` | No | `120` | Cuota por cuenta o dirección del resto de la API. Menor que 1: no arranca |
| `SERVER_FORWARD_HEADERS_STRATEGY` / `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` | No | `native` / `10\.0\.0\.5` | Solo detrás de un proxy de confianza; por defecto `X-Forwarded-*` se ignora (ver [`docs/security.md`](docs/security.md)) |

## Datos semilla, contrato OpenAPI y CORS del frontend

- **Semilla local**: en `dev` se cargan al arrancar datos de demostración (catálogo, cuentas, órdenes,
  inventario y carritos). Cuentas, escenarios y cómo restablecerlos: [`docs/seed-data.md`](docs/seed-data.md)
  (contraseña común `Mangateca2026!`; reiniciar desde cero con `make reset` y `make up`).
- **Despliegue y contenedor**: imagen OCI, usuario UID `10001`, variables de entorno, sondas y apagado ordenado: [`docs/deployment.md`](docs/deployment.md).
- **Despliegue en AWS**: plan por fases (red, base de datos, ECS Fargate, ALB, CloudFront, CI/CD, costos): [`docs/aws/README.md`](docs/aws/README.md).
- **Observabilidad**: trazado por `X-Request-Id`, sondas de salud, métricas y eventos: [`docs/observability.md`](docs/observability.md).
- **Rendimiento**: caché del catálogo, prueba de carga repetible, informes y revisión de índices: [`docs/performance.md`](docs/performance.md).
- **Seguridad**: límite de peticiones, proxy de confianza, cabeceras, producción por defecto y escaneo de dependencias: [`docs/security.md`](docs/security.md).
- **Documentación pública de la API**: sitio <https://benquiro.github.io/mangateca-backend/>; publicación y mantenimiento en [`docs/api-docs.md`](docs/api-docs.md).
- **Contrato**: [`docs/api/openapi.json`](docs/api/openapi.json) es la copia versionada de `/v3/api-docs`.
  `OpenApiContractIT` falla si el documento publicado se desvía. Tras cambiar la API, regenerar con:

  ```bash
  ./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true
  ```

- **CORS**: el frontend en `http://localhost:5173` funciona en `dev` sin configurar nada. Para otros
  orígenes define `MANGATECA_CORS_ALLOWED_ORIGINS` con la lista exacta de orígenes (nunca `*`). El
  navegador puede leer `Location` y `Retry-After`, y reutiliza el *preflight* durante 1 hora.

## Identidad y claves

En `dev` y `test`, si no se define ninguna ruta de clave, la aplicación genera un par RSA 2048
efímero en memoria: los tokens dejan de ser válidos al reiniciar. Fuera de esos perfiles las
claves son obligatorias y, si faltan, el arranque falla. La variable
`SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_PUBLIC_KEY_LOCATION` ya no se usa (ADR-006).

| Variable | Obligatoria | Ejemplo | Notas |
|----------|-------------|---------|-------|
| `MANGATECA_IDENTITY_JWT_ISSUER` | Sí (fuera de dev/test) | `https://<host-publico-de-la-api>` | Se escribe en `iss` y lo exige el decodificador |
| `MANGATECA_IDENTITY_JWT_PRIVATE_KEY_LOCATION` | Sí (fuera de dev/test) | `file:/run/secrets/jwt-private.pem` | PEM PKCS#8 |
| `MANGATECA_IDENTITY_JWT_PUBLIC_KEY_LOCATION` | Sí (fuera de dev/test) | `file:/run/secrets/jwt-public.pem` | PEM X.509; debe formar par con la privada |

Generar el par (fuera del repositorio; guárdalo en el gestor de secretos del despliegue):

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
openssl rsa -in jwt-private.pem -pubout -out jwt-public.pem
```

`genpkey` produce la clave privada en PKCS#8 (`BEGIN PRIVATE KEY`) y `-pubout` la pública en
X.509 (`BEGIN PUBLIC KEY`).

### Administrador inicial (opcional)

| Variable | Ejemplo |
|----------|---------|
| `MANGATECA_IDENTITY_BOOTSTRAP_ADMIN_EMAIL` | `<email-del-administrador>` |
| `MANGATECA_IDENTITY_BOOTSTRAP_ADMIN_PASSWORD` | `<contraseña-secreta>` (8–64 caracteres, máx. 72 bytes) |

Si faltan o son inválidas, la aplicación arranca igualmente sin crear el administrador y emite
un aviso sin datos sensibles. Nunca versiones valores reales.

## Catálogo público

Lectura anónima (sin token) de productos publicados. Cada `GET` acepta también `HEAD`; cualquier
otro método responde 401.

| Ruta | Descripción |
|------|-------------|
| `GET /api/v1/products` | Listado con búsqueda (`q`), filtros (`type`, `genreId`, `authorId`, `publisherId`, `seriesId`, `minPrice`, `maxPrice`) y `sort` |
| `GET /api/v1/products/{id}` | Detalle de un producto publicado |
| `GET /api/v1/series` | Series con al menos un volumen publicado |
| `GET /api/v1/series/{id}` | Datos de una serie |
| `GET /api/v1/series/{id}/volumes` | Volúmenes publicados de una serie, por número de volumen |
| `GET /api/v1/genres` | Géneros con productos publicados |
| `GET /api/v1/authors` | Autores con productos publicados |
| `GET /api/v1/publishers` | Editoriales con productos publicados |

Todos los listados son paginados: `page` desde 0 y `size` de 20 por defecto, con máximo 100 (un
valor mayor responde 400, no se ajusta en silencio). La respuesta lleva `content` y `page`. Un
producto no publicado y uno inexistente responden el mismo 404.

### Extensiones de PostgreSQL

La migración V3 ejecuta `CREATE EXTENSION IF NOT EXISTS unaccent` y `pg_trgm` (búsqueda sin
tildes y parcial). Ambas son extensiones de confianza (*trusted*) desde PostgreSQL 13, así que
las puede crear el dueño de la base de datos; si el usuario de la aplicación no lo es, un
superusuario debe crearlas antes del primer arranque. En local (`postgres:18` de
`compose.yaml`) no hace falta nada.

## Administración del catálogo

Requiere token con rol ADMIN (sin token responde 401; con otro rol, 403). Las altas, reemplazos
(`PUT`) y bajas validan la versión del recurso cuando aplica y responden 409 ante conflictos.
Los listados son paginados con el mismo máximo de 100 que el catálogo público.

| Ruta | Descripción | Rol |
|------|-------------|-----|
| `GET /api/v1/admin/products` | Listado de productos (también borradores) con filtro por estado y orden | ADMIN |
| `POST /api/v1/admin/products` | Crea un producto en borrador | ADMIN |
| `GET /api/v1/admin/products/{id}` | Detalle de un producto, publicado o no | ADMIN |
| `PUT /api/v1/admin/products/{id}` | Reemplaza un producto (con control de versión) | ADMIN |
| `DELETE /api/v1/admin/products/{id}` | Elimina un producto en borrador (409 si no lo es) | ADMIN |
| `PUT /api/v1/admin/products/{id}/status` | Publica o despublica un producto | ADMIN |
| `GET`, `POST /api/v1/admin/authors` | Lista y crea autores | ADMIN |
| `GET`, `PUT`, `DELETE /api/v1/admin/authors/{id}` | Consulta, reemplaza y elimina un autor | ADMIN |
| `GET`, `POST /api/v1/admin/publishers` | Lista y crea editoriales | ADMIN |
| `GET`, `PUT`, `DELETE /api/v1/admin/publishers/{id}` | Consulta, reemplaza y elimina una editorial | ADMIN |
| `GET`, `POST /api/v1/admin/genres` | Lista y crea géneros | ADMIN |
| `GET`, `PUT`, `DELETE /api/v1/admin/genres/{id}` | Consulta, reemplaza y elimina un género | ADMIN |
| `GET`, `POST /api/v1/admin/series` | Lista y crea series | ADMIN |
| `GET`, `PUT`, `DELETE /api/v1/admin/series/{id}` | Consulta, reemplaza y elimina una serie | ADMIN |

## Pruebas

```bash
./mvnw verify
```

Requiere Docker: la suite levanta una instancia efímera de `postgres:18` con Testcontainers,
independiente de la base de desarrollo. Solo se escriben tests vitales (arquitectura y
arranque, seguridad crítica, errores sin fugas y esquema); no hay umbral de cobertura. El build
falla ante cualquier advertencia de compilación.

El flujo de integración continua [`.github/workflows/ci.yml`](.github/workflows/ci.yml) ejecuta
`./mvnw -B verify` automáticamente en cada pull request hacia `main`, cada push a `main` y bajo
demanda (`workflow_dispatch`).

### Niveles de tests

Testing basado en riesgo:

| Cuándo | Qué corre |
|---|---|
| `./mvnw verify` en local | Todo menos `@Tag("performance")` |
| Pull request | Módulos afectados por el cambio, sin rendimiento. Todo lo no marcado como rendimiento si el cambio toca algo más que clases de módulo, tests y documentación |
| Push a `main` | Todo |
| [`nightly.yml`](.github/workflows/nightly.yml) | Todo, con informe de cobertura como artefacto |

```bash
./mvnw verify -Dtest.excludedGroups=none                        # todo, incluido rendimiento
./mvnw verify -Dgroups=performance -Dtest.excludedGroups=none   # solo rendimiento
./mvnw verify -Pcoverage                                        # cobertura en target/site/jacoco/index.html
./mvnw verify -Dtest.skipOptimizations=false \
  -Dspring.modulith.test.reference-commit=main                  # solo lo afectado desde main
scripts/ci-test-timings.sh                                      # regenera los tiempos que reparten los shards
```

Un test que genera datos masivos lleva `@Tag("performance")`. Un test que protege a toda la aplicación (rutas,
autorización, contrato OpenAPI, semilla) va en `com.mangateca.api.guard`: al no pertenecer a ningún módulo corre en
todos los pull requests. El último comando de selección no aplica la
guarda de CI: si el cambio toca helpers de test o borra clases, ejecuta `./mvnw verify` completo.

## Higiene operacional y limpieza programada

- **Tokens de renovación (`refresh_tokens`)**: limpieza diaria (`0 30 3 * * *`) de registros con
  `expires_at < now - P7D` (`mangateca.identity.refresh-tokens.retention`), desvinculando
  `replaced_by` para preservar las cadenas recientes necesarias para detectar robo de sesión.
- **Carritos inactivos (`carts`)**: limpieza diaria (`0 45 3 * * *`) de carritos (vacíos o con
  líneas, en cascada con `cart_items`) con `updated_at < now - P30D`
  (`mangateca.cart.cleanup.retention`).

Detalle de configuración, métricas y políticas en [`docs/observability.md`](docs/observability.md)
y [`docs/security.md`](docs/security.md).

## Decisiones de arquitectura

Los ADR de las dependencias y herramientas adoptadas están en [`docs/adr/`](docs/adr/).
