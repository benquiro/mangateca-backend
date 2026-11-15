# ADR-008: Escaneo de dependencias con OWASP Dependency-Check

- **Estado**: Aceptado
- **Fecha**: 2026-11-12

## Contexto y problema

La feature 020 (`specs/020-security-hardening`) pide detectar dependencias con vulnerabilidades
conocidas antes de llegar a producción (FR-017–FR-021b): el escaneo debe fallar con una gravedad CVSS
de 7.0 o más, permitir aceptar un hallazgo con una fecha de revisión que caduca, ejecutarse en local y
en GitHub Actions, y no entrar en el artefacto.

Hoy el repositorio no tiene ningún escaneo ni integración continua. La Constitución (III) exige un ADR
para toda dependencia externa nueva, también las de build.

## Alternativas consideradas

- **OSV-Scanner**: soporta `effectiveUntil` por hallazgo, pero no tiene umbral de gravedad: falla con
  cualquier vulnerabilidad, incluidas las medias y bajas (incumple FR-020 sin un script propio). Es un
  binario externo. Descartado.
- **Trivy**: tiene umbral (`--severity HIGH,CRITICAL`) y caducidad (`.trivyignore.yaml`), pero es un
  binario externo que reconstruye el árbol de Maven por su cuenta. Descartado.
- **Dependabot / GitHub dependency review**: no se ejecuta en local (FR-021b) ni tiene caducidad por
  hallazgo. Descartado.

## Decisión

1. **`org.owasp:dependency-check-maven` 13.0.0**, declarado en `<build><plugins>` **sin ejecución
   ligada al ciclo de vida**: no forma parte de `./mvnw verify`. Se invoca con
   `./mvnw -B dependency-check:check ${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}`.
2. `failBuildOnCVSS=7`: un hallazgo con CVSS ≥ 7.0 sin aceptar falla; los de gravedad menor se
   informan sin fallar.
3. Hallazgos aceptados en `config/dependency-check-suppressions.xml`, con `until` (formato
   `YYYY-MM-DDZ`), una línea `Aceptado: YYYY-MM-DD` y una `Justificación:` en `<notes>`. Pasado
   `until`, Dependency-Check ignora la entrada y el hallazgo vuelve a fallar. Dependency-Check no
   limita la duración: `DependencyCheckSuppressionsTests` hace cumplir el máximo de 90 días en
   `./mvnw verify`.
4. Informes HTML y JSON; OSS Index y el analizador de ensamblados .NET desactivados (el primero exige
   credenciales propias; el segundo no aplica).
5. Flujo `.github/workflows/dependency-scan.yml` en PR contra `main`, push a `main`, semanal y manual.
   Acciones fijadas por SHA completo.

## Consecuencias

- **Positivas**: se ejecuta con el Maven Wrapper del proyecto, sin binarios externos; analiza las
  dependencias directas y transitivas resueltas por Maven; umbral y caducidad nativos.
- **Negativas**: la primera descarga de la base de datos de NVD tarda minutos (más sin clave). Se
  cachea en CI.
- **Datos de NVD**: el `pom.xml` fija `nvdDatafeedUrl` al espejo que publica el proyecto Dependency-Check
  (`dependency-check.github.io/DependencyCheck_Builder/nvd_cache/`). Con Dependency-Check 13.0.0 la API
  directa de NVD falla sin clave (el plugin envía `apiKey` vacía y NVD responde 404), y los PR desde forks no
  reciben ningún secreto; con el espejo el escaneo no necesita clave. Dependemos de la disponibilidad de ese
  espejo.
- **Clave de NVD**: `NVD_API_KEY` es opcional. Nunca se versiona ni se configura en el `pom.xml`: llega por
  `-DnvdApiKey` solo si está definida (con valor vacío el escaneo falla).
- **Licencia y compatibilidad**: Apache-2.0; compatible con Java 25 y con el Maven Wrapper del
  proyecto. Es un plugin de build y no entra en el artefacto.
- **Falsos positivos**: son habituales en un análisis por CPE. Se resuelven con una supresión
  justificada y con fecha de revisión, nunca desactivando el escaneo.

## Override temporal de `swagger-ui`

El primer escaneo detectó que springdoc 3.2.0 (la última versión disponible) trae
`org.webjars:swagger-ui` 5.34.0, que empaqueta DOMPurify 3.4.16 con CVE-2026-116803 y CVE-2026-116804
(CVSS 10.0). Como no hay una versión de springdoc corregida y la supresión no era aceptable para un
CVSS 10, se corrigió subiendo el webjar:

- `pom.xml`: propiedad `swagger-ui.version` = 5.34.1 (DOMPurify 3.4.17), aplicada en `dependencyManagement`.
- `application.yaml`: `springdoc.swagger-ui.version` toma ese mismo valor (`'@swagger-ui.version@'`, filtrado por
  Maven). springdoc fija además esa propiedad a 5.34.0; sin sobrescribirla, `/swagger-ui/index.html` responde 404
  porque busca los recursos de la versión antigua.
- **Condición de retirada**: cuando springdoc incorpore un `swagger-ui` corregido (≥ 5.34.1 o con DOMPurify
  ≥ 3.4.17), eliminar la entrada de `dependencyManagement`, la propiedad `swagger-ui.version` y la línea
  `version` de `springdoc.swagger-ui`, y comprobar que `dependency-check:check` sigue pasando.
- Solo afecta a la documentación interactiva, que se sirve únicamente en `dev` y `test` (FR-011a).

## Adenda (2026-11-15, H21): Escaneo de imagen OCI con Trivy y política EOL

Aunque `org.owasp:dependency-check-maven` sigue siendo la herramienta autoritativa para el árbol de dependencias JVM en Maven, **no inspecciona los paquetes del sistema operativo ni las capas de la imagen OCI** (`eclipse-temurin:25-jre`, librerías de Ubuntu 26.04, `nginx:1.30-alpine-slim`). Por ello:

1. Se incorpora `aquasecurity/trivy-action` fijado por SHA de commit completo (`ed142fd0673e97e23eac54620cfb913e5ce36c25`, `v0.36.0`) en `.github/workflows/ci.yml` (`jobs.image`) y `.github/workflows/dependency-scan.yml` (`jobs.image-scan`).
2. Cada ejecución construye `mangateca-api` y la analiza con `--severity HIGH,CRITICAL`, `vuln-type: os,library`, `ignore-unfixed: true` y `exit-code: '1'`, bloqueando paquetes con vulnerabilidades reparables sin romper por CVEs sin parche disponible aún en Ubuntu/upstream; el flujo semanal revisa además `nginx:1.30-alpine-slim@sha256:...`.
3. La puerta de CI valida adicionalmente la sintaxis de `compose.yaml` y `deploy/compose.multi-instance.yaml`, prohíbe etiquetas en fin de soporte (`nginx:1.27`), prohíbe argumentos CLI con credenciales en Redis y verifica el contrato completo TLS en un trabajo dedicado `compose-smoke`.
