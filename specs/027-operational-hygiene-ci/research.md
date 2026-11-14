# Research: Higiene operacional e integración continua

**Feature**: `027-operational-hygiene-ci`  
**Date**: 2026-11-14  
**Spec**: [spec.md](spec.md)

## Resumen

No quedan incógnitas (`NEEDS CLARIFICATION`) pendientes. Las 6 preguntas de alcance se resolvieron en `spec.md` (sección *Clarifications*) y las decisiones técnicas de implementación se documentan a continuación (R1–R9) utilizando exclusivamente capacidades nativas de Java 25, Spring Boot 4.1.2, PostgreSQL 18 y GitHub Actions (sin nuevas dependencias Maven ni nuevos ADRs).

---

## R1 — Flujo de integración continua de compilación y pruebas (`.github/workflows/ci.yml`)

- **Decision**: Crear `.github/workflows/ci.yml` disparado en `pull_request` (`branches: [main]`), `push` (`branches: [main]`) y `workflow_dispatch`, ejecutando `./mvnw -B verify` sobre `ubuntu-latest` con Temurin Java 25 y caché de Maven, permisos mínimos `contents: read`, `timeout-minutes: 25`, y control de concurrencia que cancela ejecuciones previas en curso solo para la misma rama de un pull request (`cancel-in-progress: ${{ github.event_name == 'pull_request' }}`). Fijar todas las acciones por SHA completo inmutable idéntico a `.github/workflows/dependency-scan.yml` y `.github/workflows/api-docs.yml`:
  - `actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1`
  - `actions/setup-java@77dd5b2ce225ea11469928ac317850245a74ae78 # v6.2.0`
- **Rationale**:
  - `./mvnw -B verify` ejecuta en una sola orden el compilador con `-Xlint:all,-processing` y `<failOnWarning>true</failOnWarning>`, Surefire (`*Tests.java`, incluyendo `ModularityTests`, `PublicContractTests`, `ApiExamplesSchemaTests`, `DependencyCheckSuppressionsTests`) y Failsafe (`*IT.java` con Testcontainers PostgreSQL 18 sobre el demonio Docker preinstalado en `ubuntu-latest`, incluyendo `OpenApiContractIT`, `ApiCompatibilityIT`, `SeedDataIT` y `WalkthroughsIT`).
  - Usar `group: ci-${{ github.workflow }}-${{ github.event.pull_request.number || github.ref }}` con `cancel-in-progress: ${{ github.event_name == 'pull_request' }}` garantiza que nuevas subidas a un mismo PR cancelen la corrida anterior en curso sin interrumpir jamás una verificación en `main` ni una corrida manual sobre `main` (FR-004, US1-4).
  - Reutilizar los mismos SHAs de `actions/checkout` y `actions/setup-java` ya auditados en `dependency-scan.yml` evita dispersión de versiones en el repositorio.
- **Alternatives considered**:
  - *Añadir la compilación y los tests dentro de `dependency-scan.yml`*: descartado porque `dependency-scan.yml` consulta la base NVD (hasta 60 min y programación semanal) y mezclar ambos acoplaría el diagnóstico rápido de cada PR con la disponibilidad de NVD.
  - *Separar compilación, tests unitarios y tests de integración en varios jobs de GitHub Actions*: descartado por KISS (Principio VII); implicaría recompilar o transferir artefactos entre máquinas virtuales y levantar el proceso de Maven varias veces para un monolito cuya suite completa corre en pocos minutos en un único runner.

---

## R2 — Aislamiento estricto del perfil `dev` frente a otros perfiles (FR-006, FR-007)

- **Decision**: Incorporar una validación de aislamiento del perfil `dev` en el arranque (`DevProfileIsolationValidator` registrado en `platform.security.SecurityConfiguration`, además de una utilidad de comprobación en las guardas de perfil) que inspeccione `environment.getActiveProfiles()`: si el conjunto de perfiles activos (ignorando duplicados y blancos) contiene `"dev"` y su tamaño es mayor que 1 (por ejemplo `dev,prod` o `dev,staging`), lanzar `IllegalStateException` descriptiva antes de servir tráfico o ejecutar `ApplicationRunner` (`SeedDataRunner`). Adicionalmente, mantener las comprobaciones de producción por defecto en `SecurityConfiguration.corsFilter` y `JwtKeyConfiguration` para cualquier entorno que no sea `dev` exclusivo ni `test`.
- **Rationale**:
  - `environment.matchesProfiles("dev | test")` evalúa verdadero cuando `SPRING_PROFILES_ACTIVE=dev,prod`, lo que permitiría combinar accidentalmente un perfil productivo con la semilla de demostración (`SeedDataRunner`), las claves JWT efímeras (`JwtKeyConfiguration`), los orígenes HTTP o la contraseña local de métricas de `application-dev.yaml`.
  - Fallar durante la creación de beans de configuración (fase de `refresh` del `ApplicationContext`) detiene el proceso antes de que `Tomcat` abra el puerto y antes de que `SeedDataRunner` (`ApplicationRunner` con `Ordered.LOWEST_PRECEDENCE`) toque la base de datos (US2-4, Edge Case 6).
- **Alternatives considered**:
  - *Validar solo dentro de `SeedDataRunner`*: descartado porque `SeedDataRunner` solo se activa si `mangateca.seed.enabled=true` y se ejecuta después de inicializar los beans de seguridad y JWT; validar en la configuración de seguridad protege todo el contexto incluso si alguien desactiva la semilla.
  - *Usar `SpringApplicationRunListener` o `EnvironmentPostProcessor` en `META-INF/spring.factories`*: descartado porque un bean de validación en `SecurityConfiguration` (y el chequeo en `JwtKeyConfiguration`) es más explícito, no requiere ficheros `META-INF` adicionales y se prueba directamente tanto en unitarios con `MockEnvironment` como con `SpringApplicationBuilder`.

---

## R3 — Valores por defecto del perfil `dev` y preservación de las reglas de producción (FR-005, FR-007)

- **Decision**: Definir exclusivamente en `src/main/resources/application-dev.yaml`:
  - `mangateca.observability.metrics.password: mangateca-local`
  - `mangateca.rate-limit.auth-requests-per-minute: 60`
  - `mangateca.rate-limit.general-requests-per-minute: 600`
  Mantener `src/main/resources/application.yaml` sin cambios en esos valores (`mangateca.observability.metrics.password` ausente → `/actuator/prometheus` cerrado con `denyAll()`; cuotas `10` y `120` por minuto) y mantener en `RefreshCookieFactory` los atributos `httpOnly(true)`, `secure(true)` y `sameSite(properties.refreshCookie().sameSite())` en todos los entornos.
- **Rationale**:
  - `observability/prometheus/prometheus.yml` y `docs/observability.md` ya utilizan la contraseña local `mangateca-local`. Configurarla por defecto en `application-dev.yaml` permite que `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` exponga `/actuator/prometheus` con HTTP Basic (`metrics` / `mangateca-local`) sin pasos manuales previos en la terminal de la aplicación (US2-1, SC-002), y que pueda sobrescribirse con `MANGATECA_OBSERVABILITY_METRICS_PASSWORD` si se desea.
  - Los navegadores modernos tratan `http://localhost` como contexto seguro (*Potentially Trustworthy Origin*, W3C Secure Contexts), por lo que aceptan y envían cookies `Secure; HttpOnly; SameSite=Strict` en desarrollo local sin relajar la Constitución V (clarificación Q1).
- **Alternatives considered**:
  - *Poner un valor por defecto `${MANGATECA_OBSERVABILITY_METRICS_PASSWORD:mangateca-local}` en `application.yaml`*: descartado porque violaría la Constitución V y la Higiene Operacional al dejar abierto `/actuator/prometheus` con una contraseña conocida si alguien despliega en producción olvidando la variable de entorno.

---

## R4 — Criterio de retención de `refresh_tokens` y preservación de la detección de robo de sesión (FR-008)

- **Decision**: Eliminar únicamente las filas de `refresh_tokens` con `expires_at < now - retention`, donde `retention` se configura mediante `mangateca.identity.refresh-tokens.retention` con valor por defecto `P7D` (validado como estrictamente positivo en `IdentityProperties.RefreshTokens`).
- **Rationale**:
  - En el módulo `identity` (feature 002, FR-013), cuando un token rotado o revocado se presenta de nuevo antes de expirar, el sistema detecta la reutilización de un token ya consumido y revoca toda la familia (`family_id`). Si la limpieza borrara inmediatamente los tokens con `revoked_at IS NOT NULL`, un atacante que reutilizara el token robado recibiría un simple «token no encontrado» en lugar de disparar la revocación de toda la familia activa.
  - Al filtrar por `expires_at < cutoff` (`cutoff = clock.instant().minus(retention)`), cualquier token —activo, rotado o revocado— permanece en la tabla durante toda su vida útil original más los 7 días de margen posteriores a su expiración, preservando al 100 % la detección de robo de familia (clarificación Q2, US3-2).
- **Alternatives considered**:
  - *Borrar tokens revocados tras N días desde `revoked_at`*: descartado porque si algún día el TTL de emisión superara la retención o si se redujera la retención, podría borrarse un token revocado cuya fecha `expires_at` aún no venció. Evaluar siempre `expires_at < cutoff` es más simple y garantiza por construcción que el token ya era inválido por expiración.

---

## R5 — Resolución de la autorreferencia `replaced_by` al purgar `refresh_tokens` (FR-009)

- **Decision**: Antes de ejecutar el `DELETE FROM refresh_tokens WHERE expires_at < :cutoff` dentro de la misma transacción de limpieza, ejecutar un `UPDATE` preparatorio que desvincule las referencias entrantes hacia los tokens elegibles:
  ```sql
  UPDATE refresh_tokens
  SET replaced_by = NULL
  WHERE replaced_by IS NOT NULL
    AND replaced_by IN (
        SELECT id FROM refresh_tokens WHERE expires_at < :cutoff
    )
    AND expires_at >= :cutoff
  ```
  Seguido de:
  ```sql
  DELETE FROM refresh_tokens
  WHERE expires_at < :cutoff
  ```
  Además, en la migración `V16__cleanup_indexes.sql`, cambiar la restricción `refresh_tokens_replaced_by_fkey` a `ON DELETE SET NULL` para que la invariante de integridad quede garantizada también a nivel de esquema en PostgreSQL ante cualquier borrado puntual.
- **Rationale**:
  - En `V2__create_identity.sql`, `replaced_by UUID REFERENCES refresh_tokens (id)` se creó con `ON DELETE NO ACTION` por defecto. Cuando un token `T1` rota hacia `T2`, `T1.replaced_by = T2.id` (y `T2.expires_at >= T1.expires_at`).
  - Si `T1` y `T2` tienen ambos `expires_at < cutoff`, un único `DELETE FROM refresh_tokens WHERE expires_at < :cutoff` borra ambos sin violar la clave foránea. Sin embargo, si por cualquier desfase de reloj o ajuste de TTL un token con `expires_at >= cutoff` apuntara a un token con `expires_at < cutoff`, `ON DELETE NO ACTION` abortaría toda la purga.
  - Combinar `ON DELETE SET NULL` en la FK (`V16`) con la desvinculación explícita en el repositorio cumple FR-009 tanto en la consulta de aplicación como en la definición declarativa del esquema, sin arrastrar ni borrar nunca tokens cuya expiración siga dentro de la ventana de retención.
- **Alternatives considered**:
  - *`ON DELETE CASCADE` en `replaced_by`*: descartado porque borrar un token antiguo cascadearía hacia atrás si la relación fuera inversa, o borraría filas que aún están dentro de su ventana de retención.
  - *Cargar las entidades JPA en memoria y desvincularlas una por una*: descartado porque generaría lecturas y `UPDATE` individuales innecesarios cuando dos sentencias SQL sobre índices resuelven el lote completo en milisegundos.

---

## R6 — Limpieza uniforme de carritos inactivos y cascada sobre `cart_items` (FR-010)

- **Decision**: Eliminar en una única sentencia `DELETE FROM carts WHERE updated_at < :cutoff` todos los carritos cuya última modificación sea estrictamente anterior a `clock.instant().minus(retention)` (`mangateca.cart.cleanup.retention`, por defecto `P30D`, validado como positivo en `CartCleanupProperties`).
- **Rationale**:
  - Tanto al modificar líneas (`Cart.addItem`, `updateItemQuantity`, `removeItem`, `clear`) como al drenar el carrito en el checkout (`CartCheckout.drain`), el dominio actualiza `carts.updated_at = now`. Por tanto, `updated_at` refleja fielmente la última actividad del cliente sobre su carrito, tenga o no líneas (clarificación Q3).
  - En `V6__create_cart.sql`, `cart_items.cart_id` define `REFERENCES carts (id) ON DELETE CASCADE` y cuenta con los índices únicos `cart_items_cart_product_uk (cart_id, product_id)` y `cart_items_cart_position_uk (cart_id, position)` cuya primera columna es `cart_id`. Al borrar filas de `carts`, PostgreSQL elimina en cascada sus `cart_items` mediante búsqueda indexada sin recorridos secuenciales.
  - Con `P30D` por defecto, los carritos de la semilla de demostración (`V6__seed_carts_and_orders.sql`, con antigüedades de `13 days`, `10 days` y `3 days`) quedan siempre dentro de la ventana activa y nunca son eliminados al arrancar en `dev` (Edge Case 4, SC-004).
- **Alternatives considered**:
  - *Dos umbrales distintos para carritos vacíos y carritos con productos*: descartado en la sesión de clarificación (Q3) en favor de un único criterio uniforme sobre `updated_at < cutoff` (principio KISS).

---

## R7 — Programación, desactivación en `test`, correlación en logs y métricas de limpieza (FR-011)

- **Decision**:
  1. **Activación condicional por módulo**: seguir el mismo patrón limpio de `OrderSchedulingConfiguration` (`order`):
     - En `identity`: `IdentityCleanupSchedulingConfiguration` anotada con `@Configuration(proxyBeanMethods = false)`, `@EnableScheduling` y `@ConditionalOnBooleanProperty(name = "mangateca.identity.refresh-tokens.cleanup-enabled", havingValue = true, matchIfMissing = true)`, que registra el bean `RefreshTokenCleanupJob` (`@Scheduled(cron = "${mangateca.identity.refresh-tokens.cleanup-cron:0 30 3 * * *}")`).
     - En `cart`: `CartCleanupSchedulingConfiguration` anotada con `@Configuration(proxyBeanMethods = false)` y `@EnableConfigurationProperties(CartCleanupProperties.class)`, junto con una subconfiguración estática anotada con `@EnableScheduling` y `@ConditionalOnBooleanProperty(name = "mangateca.cart.cleanup.enabled", havingValue = true, matchIfMissing = true)` que registra el bean `AbandonedCartCleanupJob` (`@Scheduled(cron = "${mangateca.cart.cleanup.cron:0 45 3 * * *}")`). Así `CartCleanupProperties` sigue disponible para `AbandonedCartCleanupService` cuando el job programado está desactivado en `test`.
     - En `src/test/resources/application-test.yaml`: fijar `mangateca.identity.refresh-tokens.cleanup-enabled: false` y `mangateca.cart.cleanup.enabled: false`. Los tests de integración invocan directamente los servicios `RefreshTokenCleanupService.purgeExpired()` y `AbandonedCartCleanupService.purgeAbandoned()` (y prueban también el job y la ausencia del bean cuando la propiedad es `false`).
  2. **Correlación (`requestId`) sin acoplar módulos**: `ScheduledTaskCorrelationHandler` en `platform.observability` ya intercepta toda observación `ScheduledTaskObservationContext` de Spring Scheduling y asigna un `requestId` UUIDv4 en el MDC antes de ejecutar cualquier método `@Scheduled`. Además, para que las invocaciones directas o programadas del trabajo tengan siempre `requestId` en el log estructurado incluso si se invoca el método del job en un test sin pasar por el scheduler, el job asegura un `requestId` en el MDC si no había uno activo (restaurándolo al salir), sin importar tipos de `platform`.
  3. **Métricas Prometheus sin PII**: pre-registrar al arrancar en `MeterRegistry` (valor inicial `0.0`) los dos contadores:
     - `mangateca.identity.refresh.tokens.cleaned` → exportado en `/actuator/prometheus` como `mangateca_identity_refresh_tokens_cleaned_total`
     - `mangateca.cart.abandoned.carts.cleaned` → exportado en `/actuator/prometheus` como `mangateca_cart_abandoned_carts_cleaned_total`
     Incrementar el contador tras el commit de la transacción (o al retornar del borrado transaccional) con el número de filas eliminadas (`counter.increment(deleted)`), sin etiquetas dinámicas ni datos de usuario.
- **Rationale**:
  - `identity` no declara dependencias hacia otros módulos en su `package-info.java` y `cart` solo depende de `catalog` e `inventory`. Mantener cada trabajo, servicio, propiedades y contador dentro de su propio módulo (`identity` y `cart`) conserva intacto el grafo de dependencias verificado por `ModularityTests` (Constitución I).
  - Pre-registrar el `Counter` en el constructor garantiza que la serie exista en `/actuator/prometheus` desde el arranque con valor `0.0`, igual que `OrderMetrics` en `order`.
- **Alternatives considered**:
  - *Centralizar un único job en `platform` que inyecte `RefreshTokenRepository` y `CartRepository`*: descartado porque violaría la Constitución I (un módulo no puede acceder a repositorios ni tipos internos de otro).

---

## R8 — Índices de soporte para las consultas de limpieza (`V16__cleanup_indexes.sql`, FR-012)

- **Decision**: Crear la migración `src/main/resources/db/migration/V16__cleanup_indexes.sql` con:
  1. Actualización de la restricción autorreferencial `refresh_tokens_replaced_by_fkey` a `ON DELETE SET NULL`:
     ```sql
     ALTER TABLE refresh_tokens
         DROP CONSTRAINT refresh_tokens_replaced_by_fkey,
         ADD CONSTRAINT refresh_tokens_replaced_by_fkey
             FOREIGN KEY (replaced_by) REFERENCES refresh_tokens (id) ON DELETE SET NULL;
     ```
  2. Índice B-tree sobre `refresh_tokens (expires_at)`:
     ```sql
     CREATE INDEX refresh_tokens_expires_at_idx ON refresh_tokens (expires_at);
     ```
  3. Índice B-tree sobre `carts (updated_at)`:
     ```sql
     CREATE INDEX carts_updated_at_idx ON carts (updated_at);
     ```
  *(Nota: el índice parcial `refresh_tokens_replaced_by_idx ON refresh_tokens (replaced_by) WHERE replaced_by IS NOT NULL` ya fue creado en `V15__index_review.sql:18`; `V16` lo conserva y se apoya en él para la desvinculación y para la clave foránea `ON DELETE SET NULL`).*
- **Rationale**:
  - Sin `refresh_tokens_expires_at_idx`, `DELETE FROM refresh_tokens WHERE expires_at < :cutoff` obliga a un recorrido secuencial (`Seq Scan`) de toda la tabla `refresh_tokens`.
  - Sin `carts_updated_at_idx`, `DELETE FROM carts WHERE updated_at < :cutoff` obliga a un recorrido secuencial de toda la tabla `carts`.
  - Ninguno de los dos índices nuevos comparte prefijo de columnas con otros índices existentes en `refresh_tokens` (`id`, `token_hash`, `family_id`, `user_id`, `replaced_by`) ni en `carts` (`id`, `customer_id`), por lo que `IndexReviewMigrationIT.hasNoRedundantIndexes()` sigue pasando al 100 %.
- **Alternatives considered**:
  - *Modificar `V2__create_identity.sql`, `V6__create_cart.sql` o `V15__index_review.sql`*: prohibido tajantemente por la Constitución IV (las migraciones versionadas ya aplicadas son inmutables) y verificado por `SchemaDriftIT`.

---

## R9 — Reloj de sistema (`Clock`) en el módulo `cart`

- **Decision**: Comprobar cómo recibe `Clock` el módulo `cart` en producción y en tests. Si `Clock` se define hoy en `IdentitySecurityConfiguration`, asegurar que `cart` disponga del bean `Clock` en sus tests y en ejecución normal sin acoplar `cart` con `identity`.
- **Rationale**:
  - `IdentitySecurityConfiguration` ya expone `@Bean Clock clock() { return Clock.systemUTC(); }` en el contexto completo de la aplicación, que usan `CartService`, `CartCheckout`, `OrderExpirationService`, etc. En los tests de `cart` que usan `@SpringBootTest`, ese bean `Clock` (o el `@Primary MutableClock` / reloj de prueba cuando se importa una configuración de reloj) ya está presente en el contexto. En pruebas unitarias de `AbandonedCartCleanupService`, se pasa `Clock.fixed(...)` por constructor sin levantar Spring.
- **Alternatives considered**:
  - *Usar `Instant.now()` directamente o `now()` de PostgreSQL en las consultas de limpieza*: descartado porque recibir `Clock` por constructor permite probar de forma determinista el umbral exacto de corte (`expires_at < cutoff` vs `expires_at == cutoff`) en tests unitarios y de integración sin depender del reloj real de la máquina (Constitución VI).
