# Contrato: escaneo de dependencias

**Feature**: `020-security-hardening` | Herramienta: OWASP Dependency-Check Maven 13.0.0
([research.md](../research.md) R9).

## 1. Ejecución (FR-017, FR-018, FR-020, FR-021b)

```bash
./mvnw -B dependency-check:check ${NVD_API_KEY:+-DnvdApiKey="$NVD_API_KEY"}
```

| Situación                                                        | Código de salida | Salida |
|------------------------------------------------------------------|------------------|--------|
| ningún hallazgo con CVSS ≥ 7.0 sin aceptar                        | 0                | informes en `target/dependency-check-report.{html,json}`; medios y bajos listados |
| algún hallazgo con CVSS ≥ 7.0 no aceptado o con aceptación caducada | ≠ 0            | `BUILD FAILURE` con la dependencia, su versión y el identificador (CVE/GHSA) |

- Analiza dependencias directas y transitivas del ámbito de ejecución resueltas por Maven.
- `NVD_API_KEY` es opcional; sin ella la actualización de la base es más lenta. Nunca se versiona.
- No forma parte de `./mvnw verify`.

## 2. Hallazgos aceptados (FR-019, FR-019a)

Fichero versionado: `config/dependency-check-suppressions.xml`. Formato de entrada en
[data-model.md](../data-model.md) («Hallazgo aceptado»). Reglas que `./mvnw verify` hace cumplir
(`DependencyCheckSuppressionsTests`):

1. `until` presente, formato `YYYY-MM-DDZ`.
2. `<notes>` con `Aceptado: YYYY-MM-DD` y `Justificación:` no vacía.
3. `until` ≤ `Aceptado` + 90 días.

Pasado `until`, Dependency-Check ignora la entrada y el hallazgo vuelve a fallar el escaneo.

## 3. Integración continua (FR-021a)

`.github/workflows/dependency-scan.yml`:

| Disparador          | Filtro               |
|---------------------|----------------------|
| `pull_request`      | rama destino `main`  |
| `push`              | rama `main`          |
| `schedule`          | `0 6 * * 1` (lunes 06:00 UTC) |
| `workflow_dispatch` | —                    |

- Comprobación visible: trabajo `dependency-scan` (nombre estable para una futura regla de
  protección de rama).
- Secreto: `NVD_API_KEY` (opcional).
- Artefacto: `dependency-check-report` (HTML y JSON), subido también cuando el escaneo falla.
- `permissions: contents: read`; acciones fijadas por SHA completo.
