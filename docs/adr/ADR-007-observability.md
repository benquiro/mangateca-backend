# ADR-007: Observabilidad: métricas Prometheus, commit de la build y credencial del recolector

- **Estado**: Aceptado
- **Fecha**: 2026-11-11

## Contexto y problema

La feature 016 (`specs/016-observability`) pide métricas de API, del proceso, de negocio y de eventos
entre módulos, legibles periódicamente por un recolector con una credencial propia, distinta de las
cuentas de usuario e inyectada por variable de entorno (FR-017–FR-024). También pide que
`/actuator/info` muestre la versión y el commit de la build (FR-016a).

La Constitución v5.0.0 lo impedía por tres vías:

- Higiene Operacional limitaba Actuator a `health` e `info`.
- V exigía JWT como único mecanismo de autenticación.
- III exige un ADR para toda dependencia externa nueva.

La enmienda v6.0.0, que acompaña a este ADR en el mismo PR, resuelve las dos primeras. Este documento
resuelve la tercera y deja constancia del mecanismo de autenticación elegido.

## Alternativas consideradas

- **Métricas solo por `/actuator/metrics`** (JSON nativo, sin dependencia): no es un formato que un
  recolector estándar lea de forma periódica, y expone un endpoint de exploración que no se pide.
  Descartado.
- **Exportación OTLP *push*** (`micrometer-registry-otlp`): exige un colector desplegado y configurado
  para recibir. El spec pide que el recolector lea las métricas (*pull*, FR-021). Descartado.
- **`spring-modulith-observability`**: solo aporta contadores de eventos publicados, como un medidor
  por tipo, y añade observaciones de invocaciones entre módulos que nadie pidió. Los completados, los
  pendientes y su antigüedad habría que implementarlos igualmente. Descartado.
- **Commit por propiedad de Maven** (`-Dgit.commit=…` hacia `build-info`): sin dependencia, pero
  depende de que cada build pase el valor a mano. Un olvido deja un `info` falso. Descartado.
- **JWT para el recolector**: necesitaría una cuenta de usuario (mezcla personas con sistemas y
  amplía el alcance de los roles) o un segundo emisor de tokens. Descartado.
- **Token *bearer* estático en un filtro propio**: V prohíbe los filtros servlet manuales de
  autenticación. Descartado.
- **Métricas sin credencial en un puerto de gestión separado**: delega la protección en la red, que
  el código no puede verificar, e incumple FR-022. Descartado.

## Decisión

1. **`io.micrometer:micrometer-registry-prometheus`** (scope runtime, versión gestionada por el BOM de
   Spring Boot 4.1.x). Se expone el endpoint `prometheus`. Las métricas nativas de Boot
   (`http.server.requests`, JVM, proceso, Hikari) y las propias de la feature se publican con
   dimensiones acotadas y sin PII.
2. **`io.github.git-commit-id:git-commit-id-maven-plugin`** (solo build; versión y ejecución gestionadas
   por `spring-boot-starter-parent`). Genera `git.properties`. `management.info.git` en modo `simple`
   muestra rama, commit y fecha. Con `failOnNoGitDirectory=false`, un build sin `.git` no falla y omite
   `git`. `env`, `java` y `os` siguen desactivados.
3. **Credencial del recolector**: una `SecurityFilterChain` propia, de máxima prioridad, cuyo
   `securityMatcher` es solo `/actuator/prometheus`:
   - `httpBasic` nativo de Spring Security, con un `AuthenticationManager` **local** a esa cadena
     (`ProviderManager` + `DaoAuthenticationProvider` + `InMemoryUserDetailsManager`). No se publica un
     `UserDetailsService` global, así que la autoconfiguración y las demás cadenas no cambian.
   - Usuario y contraseña por `MANGATECA_OBSERVABILITY_METRICS_USERNAME` (por defecto `metrics`) y
     `MANGATECA_OBSERVABILITY_METRICS_PASSWORD`. La contraseña se codifica al arrancar con el
     `PasswordEncoder` delegante. Nunca se versiona ni se registra; el `toString()` de sus propiedades
     la oculta.
   - Sin contraseña configurada, la cadena aplica `denyAll()`.
   - La autoridad `ROLE_METRICS_COLLECTOR` no es un rol de usuario y no aparece en ningún JWT.
   - Los rechazos usan los mismos *Problem Details* que el resto de la API.

## Consecuencias

- **Positivas**: formato estándar que cualquier recolector compatible con Prometheus lee; `info`
  identifica la build desplegada sin pasos manuales; la credencial del recolector no da acceso a la
  API ni se confunde con los usuarios.
- **Negativas**: una dependencia de runtime y un plugin de build más; una segunda cadena de seguridad
  que mantener; HTTP Basic exige TLS en cualquier despliegue fuera de local (ya necesario para el
  resto de la API).
- **Coste**: comparar la contraseña con bcrypt en cada lectura cuesta del orden de 100 ms de CPU por
  *scrape*. Es aceptable con intervalos de 15–30 s.
- **Republicación de eventos**: la feature activa
  `spring.modulith.events.republish-outstanding-events-on-restart`. Modulith lo desaconseja con varias
  instancias concurrentes. Hoy se despliega una única instancia (Principio I); con varias, se revisa
  esta decisión.
- **Condición de revisión**: si se adopta rastreo distribuido u OTLP, se reevalúa la exportación y el
  identificador de correlación propio (`X-Request-Id`).
