# Quickstart: Security Hardening

**Feature**: `020-security-hardening` | Guía de validación. Contratos en
[contracts/](contracts/), modelo en [data-model.md](data-model.md).

## Prerrequisitos

- Java 25, Docker en marcha (Testcontainers y `compose.yaml` de desarrollo).
- `curl` y `jq`. Opcional: `NVD_API_KEY` (acelera el escaneo).
- Contraseña del cliente semilla: ver `docs/seed-data.md`.

## 1. Build y tests

```bash
./mvnw verify
```

Esperado: `BUILD SUCCESS`; incluye los tests del límite, cabeceras, CORS de producción, documentación
en producción y `DependencyCheckSuppressionsTests`; `OpenApiContractIT` coincide con
`docs/api/openapi.json` regenerado (429 en las operaciones de `/api/v1`).

## 2. Arranque en desarrollo

```bash
./mvnw spring-boot:run          # perfil dev, origen http://localhost:5173, cuotas por defecto
```

### 2.1 Cuota de autenticación (US1, SC-001)

```bash
for i in $(seq 1 12); do
  curl -s -o /dev/null -w "%{http_code} " -X POST localhost:8080/api/v1/auth/login \
    -H 'Content-Type: application/json' -d '{"email":"nadie@example.com","password":"x"}'
done; echo
```

Esperado: diez `401` y luego `429`. Repetir una vez con `-i` y comprobar `Retry-After` (1–60) y
cuerpo Problem Details con `requestId`. En el log, **una** línea
`com.mangateca.api.ratelimit` con `rate_limit.quota=auth`, sin dirección ni correo.

Mientras dura el rechazo, el catálogo responde (US1-4):

```bash
curl -s -o /dev/null -w "%{http_code}\n" localhost:8080/api/v1/products   # 200
```

### 2.2 Cuota general y exenciones (US2)

```bash
for i in $(seq 1 125); do curl -s -o /dev/null -w "%{http_code}\n" localhost:8080/api/v1/products; done | sort | uniq -c
curl -s -o /dev/null -w "%{http_code}\n" localhost:8080/actuator/health/readiness     # 200
curl -s -o /dev/null -w "%{http_code}\n" -X OPTIONS localhost:8080/api/v1/products \
  -H 'Origin: http://localhost:5173' -H 'Access-Control-Request-Method: GET'          # 200
```

Esperado: 120 `200` y 5 `429`; health y preflight siguen en 200. Con el token del cliente semilla,
`GET /api/v1/users/me` responde 200 aunque la dirección haya agotado la cuota anónima (la cuota del
usuario es por cuenta).

Métrica (credencial del recolector según `docs/observability.md`):

```bash
curl -s -u metrics:"$MANGATECA_OBSERVABILITY_METRICS_PASSWORD" localhost:8080/actuator/prometheus \
  | grep mangateca_rate_limit_rejections_total
```

Esperado: series `quota="auth"` y `quota="general"`, sin otras etiquetas de cliente.

### 2.3 Cabeceras (US3)

```bash
curl -sI localhost:8080/api/v1/products
curl -sI localhost:8080/api/v1/users/me          # 401
curl -sI localhost:8080/no-existe                # 401 o 404
```

Esperado: las cabeceras de [http-hardening.md](contracts/http-hardening.md) §2 en las tres (sin HSTS:
la conexión no es segura).

### 2.4 Documentación en desarrollo (US3-3)

Abrir `http://localhost:8080/swagger-ui.html` en un navegador con la consola abierta. Esperado: la
interfaz carga, lista las operaciones y «Try it out» funciona; la consola no muestra violaciones de
CSP. Si las muestra, ajustar la CSP de documentación con la fuente mínima y anotarlo en
[research.md](research.md) R7.

### 2.5 Uso humano (SC-007)

Con el cliente web contra la semilla, navegar catálogo, carrito, checkout e historial durante unos
minutos. Esperado: ningún `429`.

## 3. Reglas de producción (US4, FR-011a, FR-012)

Cubiertas por tests de integración con un contexto sin perfil `dev`/`test` (ver tareas). Validación
manual opcional con el JAR (requiere claves JWT y base de datos propias):

```bash
./mvnw -DskipTests package
java -jar target/api-0.0.1-SNAPSHOT.jar                                   # sin orígenes
MANGATECA_CORS_ALLOWED_ORIGINS=http://tienda.mangateca.com java -jar target/api-0.0.1-SNAPSHOT.jar
```

Esperado: ambos fallan al arrancar con los mensajes de
[http-hardening.md](contracts/http-hardening.md) §4. Con `https://tienda.mangateca.com` arranca;
`/swagger-ui.html` y `/v3/api-docs` responden 404, y una petición con
`X-Forwarded-Proto: https` desde un proxy de confianza
(`SERVER_FORWARD_HEADERS_STRATEGY=native`, `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES`) lleva
`Strict-Transport-Security: max-age=31536000 ; includeSubDomains`. Sin esa configuración,
`X-Forwarded-For` no cambia la dirección con la que se cuenta la cuota.

## 4. Escaneo de dependencias (US5)

```bash
./mvnw -B dependency-check:check ${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}
```

Esperado con las dependencias actuales: éxito, o fallo solo por hallazgos que se evalúan y se
registran en `config/dependency-check-suppressions.xml`.

Prueba negativa (no se commitea): añadir temporalmente al `pom.xml`
`org.apache.commons:commons-text:1.9` (CVE-2022-42889, CVSS 9.8) y repetir. Esperado: `BUILD FAILURE`
que nombra `commons-text`, `1.9` y `CVE-2022-42889`. Añadir una entrada aceptada con `until` futuro:
pasa. Cambiar `until` a una fecha pasada: vuelve a fallar. Revertir los cambios.

CI: abrir el PR contra `main` y comprobar que aparece la comprobación `dependency-scan`; lanzar
`workflow_dispatch` una vez para validar la caché y el artefacto `dependency-check-report`.
