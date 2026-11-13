# Implementation Plan: Security Hardening

**Branch**: `020-security-hardening` | **Date**: 2026-11-12 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/020-security-hardening/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

Añade cuatro defensas transversales sin cambiar el comportamiento funcional de ningún endpoint:
un límite de peticiones en memoria con dos cuotas (autenticación por dirección, general por cuenta o
dirección) evaluado en las cinco cadenas de Spring Security; cabeceras de seguridad comunes a toda respuesta;
reglas de producción por defecto (CORS solo `https` y obligatorio, documentación interactiva
apagada); y un escaneo de dependencias con OWASP Dependency-Check en un flujo nuevo de GitHub Actions.

Decisiones clave (detalle en [research.md](research.md)):

1. **Algoritmo**: registro deslizante de las últimas `N` marcas atendidas por cliente y cuota; exacto
   en cualquier intervalo de 60 s y con `Retry-After` exacto. Token bucket descartado: admite `2N` (R1).
2. **Memoria acotada**: `ConcurrentHashMap` con `compute` atómico y barrido amortizado cada ≤10 s de
   las ventanas inactivas 60 s; sin dependencias (R2).
3. **Posición**: un bean `Customizer<HttpSecurity>` aplica el filtro y las cabeceras a las **cinco**
   cadenas (principal, `/actuator/prometheus`, identity, catalog e inventory) sin que ningún módulo
   importe `platform`; el filtro va después de `BearerTokenAuthenticationFilter` (reutiliza la
   autenticación, sin doble decodificación ni doble consulta a BD). Las rutas anónimas cuentan por
   dirección aunque lleven token; los tokens inválidos se cuentan contra la dirección en un punto de
   entrada propio del resource server (R3).
4. **Dirección real**: nativo de Tomcat; `server.forward-headers-strategy: none` explícito por
   defecto, `native` + `internal-proxies` solo detrás de un proxy de confianza (R4).
5. **Cabeceras**: `SecurityHeaders`, aplicado por el mismo bean a las cinco cadenas; `permissionsPolicyHeader` (el
   `permissionsPolicy` está deprecado en Security 7.1.2); CSP propia solo para la documentación (R6, R7).
6. **Producción por defecto**: `matchesProfiles("dev | test")`, la convención ya usada para las claves
   JWT; CORS valida al arrancar; springdoc apagado en `application.yaml` (R7, R8).
7. **Escaneo**: Dependency-Check Maven 13.0.0, `failBuildOnCVSS=7`, supresiones con `until`; un test
   hace cumplir el máximo de 90 días; workflow en PR, push a `main`, semanal y manual (R9–R11).
   ADR-008.

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Security 7.1.2 con `oauth2-resource-server`, MVC,
Actuator/Micrometer), springdoc-openapi 3.2.0. **Nueva**: plugin de build
`org.owasp:dependency-check-maven` 13.0.0 (no entra en el artefacto) → ADR-008. El límite de
peticiones usa solo APIs del JDK y de Spring.

**Storage**: N/A. Estado del límite en memoria del proceso; hallazgos aceptados en
`config/dependency-check-suppressions.xml`. Sin migraciones ni cambios de semilla.

**Testing**: JUnit 5 + AssertJ. Unitarios sin Spring: ventana deslizante y barrido con `Clock`
controlado, clasificación de rutas, `RateLimitProperties`, `CorsProperties.requireProductionOrigins`,
`DependencyCheckSuppressionsTests`. `@SpringBootTest` + MockMvc + Testcontainers para el límite
(cuotas bajas por `@TestPropertySource`), cabeceras en éxito y errores de las cinco cadenas,
documentación apagada y OpenAPI. `RANDOM_PORT` + Tomcat real para el proxy de confianza. Reglas de
CORS de producción con la invocación directa de `SecurityConfiguration.corsFilter` y un
`MockEnvironment` sin perfiles (sin contexto: la excepción de ese método es la que impide arrancar).

**Target Platform**: servidor Linux / contenedor OCI, una instancia (FR-002a); CI en GitHub Actions.

**Project Type**: web-service (monolito modular).

**Performance Goals**: decisión del límite O(1) por petición (un `compute` y una comparación);
barrido O(clientes activos) como mucho cada 10 s. Sin E/S añadida en la ruta de la petición.

**Constraints**: FR-022 (ningún cambio funcional para clientes dentro de cuota); sin PII en
métricas ni logs; sin APIs deprecadas (`-Xlint:all` + `failOnWarning`); memoria proporcional a los
clientes activos (FR-002b); `NVD_API_KEY` nunca versionada.

**Scale/Scope**: 1 filtro aplicado a 5 cadenas, 1 punto de entrada, ~7 tipos nuevos en `platform.security`, 1 customizer
OpenAPI, 3 ficheros YAML, 1 plugin, 1 workflow, 1 fichero de supresiones, 1 ADR,
`docs/security.md`.

No quedan «NEEDS CLARIFICATION»: la spec tiene 7 clarificaciones y research.md (R1–R12) resuelve el
resto.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio / regla | Evaluación | Estado |
|---|---|---|
| **I. Monolito modular** | Todo vive en el módulo `platform` (`platform.security`, `platform.web`). No se añaden dependencias entre módulos: el filtro lee la `Authentication` de Spring, no tipos de `identity`, y llega a las cadenas de identity, catalog e inventory como bean `Customizer<HttpSecurity>` (Spring Security lo aplica a todo `HttpSecurity`), sin que esos módulos importen `platform` (cerrado; `inventory` solo depende de `catalog`). `ApplicationModules.verify()` sigue pasando. FR-002a declara fuera de alcance varias instancias. | ✅ |
| **II. Integridad del dominio** | `RateLimitProperties`, `ClientKey` y `RateLimitDecision` validan en su constructor compacto; `CorsProperties` conserva su validación. | ✅ |
| **III. Dependencias** | Una dependencia nueva de build (Dependency-Check) con ADR-008 (necesidad, alternativas nativas inexistentes, mantenimiento, licencia Apache-2.0, compatibilidad Java 25). El límite usa capacidades nativas; Bucket4j y Caffeine descartados (R1, R2). `permissionsPolicy` deprecado evitado (R6). Tipos nuevos `record`/`enum`/`sealed`. | ✅ |
| **IV. Contrato de API** | 429 en Problem Details (RFC 9457) vía `ProblemDetailsResponseWriter`; OpenAPI declara 429 en `/api/v1` (FR-023) y `docs/api/openapi.json` se regenera. Rutas sin cambios. | ✅ |
| **V. Seguridad por defecto** | JWT nativo intacto; el filtro no autentica, solo lee la autenticación ya resuelta (R3). Deny-by-default intacto. La documentación sigue en `permitAll` (ya lo estaba) pero en producción no se sirve (404); no se añade ningún endpoint anónimo. La credencial del recolector no cambia. | ✅ |
| **VI. Calidad verificable** | Tests de seguridad crítica: límite (cuotas, clave por cuenta/dirección, exenciones, FR-006), cabeceras, CORS de producción, documentación en producción. Unitarios de la lógica del límite con `Clock`. Mocks solo de `Clock`. Compilación sin advertencias. | ✅ |
| **VII. KISS / YAGNI** | Ver trade-offs abajo. Sin interfaces nuevas; variantes cerradas con `sealed` y `enum`. | ✅ |
| **Higiene operacional** | Secretos por entorno (`NVD_API_KEY`); CORS sin `*` y ahora obligatorio en producción; Actuator sin cambios de exposición; métrica con una dimensión finita y log sin PII. | ✅ |
| **DoD** | `./mvnw verify` sin advertencias, contexto arranca (perfil `test`), OpenAPI actualizado. | ✅ |

### Trade-offs (VII)

| Abstracción | Problema real hoy | Alternativa simple descartada | Coste aceptado |
|---|---|---|---|
| `RateLimiter` (clase concreta) separado de `RateLimitFilter` | La decisión de cuota la necesitan dos llamadores: el filtro y el punto de entrada de tokens inválidos (R3); además se prueba sin servlet con `Clock` controlado. | Lógica dentro del filtro: el punto de entrada no podría reutilizarla y los tests necesitarían peticiones simuladas. | Una clase más, sin interfaz. |
| `RateLimitDecision` (`sealed`: `Allowed` / `Rejected`) | El llamador necesita el `Retry-After` y si es el primer rechazo (log de FR-008a). | `boolean` + campos mutables o `long` con valores mágicos (−1 = atendida). | Dos records. |
| `RateLimitedAuthenticationEntryPoint` | Los tokens inválidos no llegan al filtro y la spec exige contarlos contra la dirección. | Filtro antes de la autenticación que valida el JWT: doble verificación y doble consulta a BD por petición (R3). | Un decorador del punto de entrada existente, solo en `oauth2ResourceServer`. |
| `SecurityHeaders` + bean `Customizer<HttpSecurity>` (`httpSecurityHardening`) | Cinco cadenas, tres de ellas en otros módulos, deben llevar el mismo filtro y las mismas cabeceras (FR-001, FR-009). | `.headers(...)` y `addFilterAfter(...)` en cada cadena: tres módulos importarían `platform.security` (Modulith lo prohíbe) y una cadena nueva podría olvidarlo. | Una clase y un método `@Bean`; capacidad nativa de Spring Security 7.1. |
| Barrido amortizado en `RateLimiter` | FR-002b exige descartar clientes inactivos. | `@Scheduled` o Caffeine: hilo o dependencia nuevos (R2). | ~15 líneas y un `AtomicLong`. |
| `DependencyCheckSuppressionsTests` | Dependency-Check aplica la caducidad pero no limita su duración (FR-019a). | Revisión manual o script solo en CI (no corre en local). | Un test unitario con el parser DOM del JDK. |

No hay violaciones: **Complexity Tracking** queda vacío.

**Re-check post-diseño (Phase 1)**: data-model y contratos no añaden persistencia, endpoints,
interfaces ni dependencias de runtime. Gate superado.

## Project Structure

### Documentation (this feature)

```text
specs/020-security-hardening/
├── plan.md              # Este fichero
├── research.md          # Phase 0 (R1–R12)
├── data-model.md        # Phase 1: tipos en memoria y fichero de supresiones
├── quickstart.md        # Phase 1: validación
├── contracts/
│   ├── http-hardening.md    # 429, cabeceras, CORS de producción, docs, configuración
│   └── dependency-scan.md   # ejecución, supresiones, workflow
├── checklists/
└── tasks.md             # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
.github/workflows/
└── dependency-scan.yml                         # nuevo (FR-021a)

config/
└── dependency-check-suppressions.xml           # nuevo (FR-019)

docs/
├── adr/ADR-008-dependency-scanning.md          # nuevo
├── security.md                                 # nuevo: cuotas, proxy, producción, escaneo (FR-021)
└── api/openapi.json                            # regenerado (429)

pom.xml                                         # + plugin dependency-check-maven 13.0.0

src/main/java/com/mangateca/api/platform/
├── security/
│   ├── SecurityConfiguration.java              # cambia: bean Customizer<HttpSecurity> (filtro + cabeceras), entry point, CORS producción
│   ├── MetricsSecurityConfiguration.java       # sin cambios (recibe el Customizer<HttpSecurity>)
│   ├── CorsProperties.java                     # cambia: requireProductionOrigins()
│   ├── SecurityHeaders.java                    # nuevo
│   ├── Quota.java                              # nuevo (enum + clasificación de rutas)
│   ├── ClientKey.java                          # nuevo (record)
│   ├── RateLimitDecision.java                  # nuevo (sealed)
│   ├── RateLimitProperties.java                # nuevo (record, público)
│   ├── RateLimiter.java                        # nuevo (ventanas, barrido, métrica)
│   ├── RateLimitFilter.java                    # nuevo
│   └── RateLimitedAuthenticationEntryPoint.java# nuevo
└── web/
    └── OpenApiConfiguration.java               # cambia: customizer de 429

src/main/resources/
├── application.yaml                            # + forward-headers none, springdoc off, cuotas
└── application-dev.yaml                        # + springdoc on

src/test/resources/application-test.yaml        # + springdoc on, cuotas altas

src/test/java/com/mangateca/api/
├── platform/security/
│   ├── RateLimiterTests.java                   # unitario con Clock
│   ├── QuotaTests.java                         # clasificación de rutas
│   ├── RateLimitPropertiesTests.java
│   ├── CorsPropertiesTests.java                # + requireProductionOrigins
│   ├── RateLimitIT.java                        # US1, US2, FR-006, FR-007, FR-008, FR-008a
│   ├── TrustedProxyIT.java                     # FR-004 y HSTS tras proxy de confianza (Tomcat real)
│   ├── UntrustedForwardedHeadersIT.java        # FR-004: X-Forwarded-* ignoradas sin proxy de confianza
│   ├── SecurityHeadersIT.java                  # US3 (cinco cadenas; éxito, 401, 403, 404, 405, 429, HSTS seguro)
│   └── ProductionCorsStartupTests.java         # US4: corsFilter con MockEnvironment sin perfiles
├── platform/web/
│   ├── ApiDocsProductionIT.java                # FR-011a (springdoc off → 404)
│   └── OpenApiContractIT.java                  # cambia: exige el 429 en /api/v1; compara el contrato regenerado
└── build/
    └── DependencyCheckSuppressionsTests.java   # FR-019, FR-019a
```

**Structure Decision**: todo el código de runtime va en el módulo existente `platform`, paquete
`platform.security` (visibilidad de paquete salvo `RateLimitProperties`), junto a la configuración
CORS y de cadenas que modifica. El escaneo vive fuera del código: `pom.xml`, `config/` y
`.github/workflows/`.

### Notas de cableado (para `/speckit-tasks`)

- `RateLimiter`, `RateLimitFilter` y el punto de entrada se crean en `SecurityConfiguration` (no son
  `@Component`), igual que el `CorsFilter`; así los slices `@WebMvcTest` que importan
  `SecurityConfiguration` siguen funcionando. `Clock` y `MeterRegistry` llegan por `ObjectProvider`
  con `Clock.systemUTC()` y sin métrica como respaldo en los slices.
- Filtro y cabeceras se aplican con un bean `Customizer<HttpSecurity> httpSecurityHardening(...)`
  en `SecurityConfiguration` (el tipo de retorno MUST ser exactamente `Customizer<HttpSecurity>` para
  que Spring Security lo aplique a todo `HttpSecurity`). Las cadenas de identity, catalog, inventory
  y métricas **no se modifican**.
- El filtro no debe registrarse como filtro del servlet (no es un bean, o `FilterRegistrationBean`
  desactivado si se expone).
- `exceptionHandling(...)` conserva el punto de entrada actual; solo
  `oauth2ResourceServer(...).authenticationEntryPoint(...)` recibe el que cuenta cuota.
- Los tests existentes no cambian: el perfil `test` fija cuotas de 100.000 y activa springdoc.

### Datos semilla

Esta feature no añade ni cambia entidades, estados, motivos, invariantes ni migraciones: **no añade
ni modifica escenarios semilla**. La verificación que carga la semilla completa (`SeedDataIT`) debe
seguir pasando, y el quickstart §2.5 comprueba que el uso humano de la semilla no recibe 429
(SC-007).

## Complexity Tracking

Sin violaciones de la Constitución que justificar.
