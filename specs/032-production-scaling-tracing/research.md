# Research: Production Packaging, Horizontal Scaling and Distributed Tracing

**Feature**: `032-production-scaling-tracing` | **Date**: 2026-11-14 | **Spec**: [spec.md](spec.md)

## Punto de partida

Esto es lo que hay hoy en el código (mapeado el 2026-11-14):

- **Caché** (ADR-009). La caché usa Caffeine a través de `CaffeineCacheManager`, con 5 cachés de catálogo
  (`catalog/config/CatalogCacheConfiguration.java:28-41`) y una de calificaciones
  (`review/config/ReviewCacheConfiguration.java:22-25`), todas con TTL `mangateca.cache.time-to-live`
  (10 min).
  - `CatalogCache` (`catalog/application/CatalogCache.java:38`) y `RatingCache`
    (`review/application/RatingCache.java:28`) guardan cada uno un `AtomicLong generation`, que se incrementa
    en `afterCommit`. Cada lectura lee la generación antes de cargar y guarda el resultado bajo
    `CacheKey(generation, request)`.
  - Lo que se guarda son records de vista, que no son `Serializable`. Las claves de petición incluyen `Sort`
    de Spring Data.
  - En el perfil `test` la caché está apagada (`spring.cache.type: none`).
- **Límite de peticiones** (020). Es una ventana deslizante exacta escrita a mano, sobre un
  `ConcurrentHashMap<ClientKey, ClientWindow>` (`platform/security/RateLimiter.java`).
  - Solo cuenta las peticiones atendidas.
  - Cuotas `AUTH`, `GENERAL` y `PASSWORD_RECOVERY` (`Quota.java`).
  - La clave de cliente es la dirección remota, o el `name` del JWT para `GENERAL`.
  - Responde `429` con `ProblemDetail` y `Retry-After`.
  - `server.forward-headers-strategy: none`.
- **Tareas programadas**: `OrderExpirationJob` (cada 30 s, `fixedDelay`), `PaymentIdempotencyCleanupJob`,
  `RefreshTokenCleanupJob`, `AbandonedCartCleanupJob` y `EventPublicationCleanupJob` (cron diario) y
  `EventPublicationMetrics.refresh` (cada 30 s). Ninguna tiene bloqueo.
  - `OrderExpirationService` bloquea cada orden con `FOR UPDATE`.
  - En el perfil `test` todas están apagadas.
- **Eventos**: `spring.modulith.events.republish-outstanding-events-on-restart: true`.
  - La tabla `event_publication` (V1) ya tiene `status` y `completion_attempts`, la estructura de
    Modulith 2.
- **Observabilidad** (016):
  - `X-Request-Id` → MDC `requestId` (+ `userId`), copiado a los hilos asíncronos por
    `CorrelationTaskDecorator`.
  - `ScheduledTaskCorrelationHandler` engancha la observación `tasks.scheduled.execution`.
  - Logs ECS por consola; Prometheus vía Actuator.
  - No hay ninguna dependencia de trazas.
- **Pasarela simulada** (028). `SimulatedPaymentGateway` guarda pagos y claves en memoria y entrega las
  notificaciones por HTTP a `localhost:<puerto>` de la misma instancia (`SimulatedNotificationDeliverer`).
- **Sin** `Dockerfile`, `.dockerignore`, perfil de producción, Redis, ShedLock ni OpenTelemetry.
  - Boot 4.1.2, Modulith 2.1.2, Java 25.
  - El apagado ordenado usa el valor por defecto de Boot; el perfil `test` usa `server.shutdown: immediate`.

---

## R1. Imagen de contenedor (FR-001…FR-007, FR-009)

**Decision**: `Dockerfile` multi-etapa en la raíz, con `.dockerignore`.

1. **Etapa `build`** (`eclipse-temurin:25-jdk`). Copia el wrapper, `pom.xml`, `src/` y `.git/`. Ejecuta
   `./mvnw -B -Pcontainer-image -DskipTests package` y después
   `java -Djarmode=tools -jar target/*.jar extract --layers --launcher --destination /extracted`.
2. **Etapa final** (`eclipse-temurin:25-jre`, Ubuntu 26.04).
   - Crea el usuario de sistema `mangateca` (UID 10001) y copia las capas `dependencies`,
     `spring-boot-loader`, `snapshot-dependencies` y `application` en `/opt/mangateca` (`WORKDIR`), junto
     con `healthcheck.sh`.
   - `USER 10001`, `EXPOSE 8080`.
   - `ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "application.jar"]` en forma exec, para que
     `java` sea el PID 1 y reciba `SIGTERM`.
3. **`HEALTHCHECK`** contra `/actuator/health/liveness`, con un script que solo usa `bash` y
   `/dev/tcp`.
   - **Verificado** (2026-11-14, `docker run eclipse-temurin:25-jre`): la imagen trae `bash` y **no**
     trae `curl` ni `wget`.
   - Instalar `curl` añadiría paquetes y superficie de ataque solo para la sonda.
4. **Versión y commit** (FR-006). `build-info` ya pone la versión en `/actuator/info`, y
   `git-commit-id-maven-plugin` pone el commit desde `.git/`.
   - `.git/` se copia **solo** a la etapa `build`, que se descarta, así que la imagen final no la contiene.
   - `failOnNoGitDirectory=false` se mantiene; sin `.git`, `info` solo mostraría la versión.

**Rationale**:
- Spring Boot 4.1 documenta exactamente esta forma: extraer con `jarmode=tools` y arrancar
  `application.jar`. Arranca más rápido que el uber-jar y deja una capa de dependencias reutilizable.
- `docker build` desde un clon limpio no necesita Maven ni JDK en la máquina (SC-001).
- **Sin la semilla**. **Verificado**: hoy `src/main/resources/db/seed/` (V1…V12) **sí** va dentro del jar,
  aunque solo la use el perfil `dev`.
  - Un perfil Maven `container-image` redefine los recursos para excluir `db/seed/**`, y la etapa `build`
    empaqueta con `./mvnw -B -Pcontainer-image -DskipTests package`.
  - El jar normal (desarrollo, pruebas, `SeedDataIT`) no cambia.
  - `.dockerignore` excluye `target/`, `load-test/`, `observability/`, `docs/`, `specs/` y `*.pem`.
  - El humo de CI comprueba que la imagen no contiene `db/seed` (R13).

**Alternatives considered**:
- `spring-boot:build-image` (Buildpacks): no exige escribir `Dockerfile`, pero descarga el builder Paketo,
  que es grande y lento en CI, y es menos transparente sobre usuario, capas y sonda. Descartado.
- Construir el jar fuera (en CI) y solo copiarlo: dos pasos y una imagen que depende del entorno del
  host. Rompe "un comando documentado". Descartado.
- AOT cache (`-XX:AOTCache`, Java 25): la ejecución de entrenamiento con `spring.context.exit=onRefresh`
  necesita conectar a la base de datos y a Redis al refrescar el contexto. Fuera de alcance; se anota como
  mejora futura en ADR-015.
- `distroless/java25`: no tiene shell para la sonda y no es una imagen de Temurin, la que usa CI. Descartado.

## R2. Configuración por entorno y perfil `prod` (FR-002, FR-012a, FR-012b, FR-028)

**Decision**:

- **No se crea un perfil `prod`.** Los valores por defecto de `application.yaml` pasan a ser los de
  producción. `dev` y `test` siguen sobrescribiendo lo suyo.
- Las variables nuevas se leen con el binding relajado de Spring o con `${…}` en `application.yaml`. El
  contrato completo está en [contracts/configuration.md](contracts/configuration.md).
- **Comprobaciones al arrancar.** Las hace `SharedStoreConfiguration` (`platform.sharedstore`), con un
  mensaje que nombra la variable y nunca imprime valores:
  - **Conexión obligatoria** (FR-012a): si los `RedisConnectionDetails` vienen de propiedades y no hay
    `spring.data.redis.host` ni `spring.data.redis.url`, falla con `MANGATECA_REDIS_HOST`.
    - Con conexión de servicio (Docker Compose en `dev`, Testcontainers en pruebas) los detalles vienen de
      ahí y la comprobación no aplica.
  - **Contraseña** (FR-012b): fuera del perfil `dev`, una contraseña vacía falla con
    `MANGATECA_REDIS_PASSWORD`.
  - **Cifrado**: `spring.data.redis.ssl.enabled: ${MANGATECA_REDIS_SSL_ENABLED:false}`.
- **Pruebas**: el contenedor Redis de pruebas arranca con `--requirepass` (R9), así que el perfil `test`
  cumple FR-012b sin excepción.

**Rationale**: la spec dice "fuera del perfil de desarrollo". Las pruebas también cumplen la regla, así no
hay una rama de código solo para `test` (Constitución VII). Un perfil `prod` duplicaría valores que hoy ya
son los de producción.

**Alternatives considered**:
- Excluir también `test`, como hacen las claves JWT efímeras: contradice la letra de FR-012b, que solo
  exceptúa `dev`, y es innecesario porque Testcontainers puede poner contraseña. Descartado.
- `@ConfigurationProperties @Validated` sobre `spring.data.redis.*`: Boot ya tiene esas propiedades, y
  validar las suyas no detecta el caso de la conexión de servicio. Descartado.

## R3. Apagado ordenado (FR-005, SC-002)

**Decision**:

- **Configuración**: `server.shutdown: graceful` explícito y
  `spring.lifecycle.timeout-per-shutdown-phase: ${MANGATECA_SHUTDOWN_TIMEOUT:30s}`.
- **Readiness**: Boot publica `ReadinessState.REFUSING_TRAFFIC` al cerrar el contexto, y la sonda de
  readiness pasa a `OUT_OF_SERVICE` antes de que Tomcat deje de aceptar.
- **Orquestador**: la documentación indica que su plazo de parada debe ser mayor que el de la aplicación
  (`stop_grace_period: 45s` en compose; por defecto Docker espera 10 s).
- **Perfil `test`**: mantiene `immediate`.

**Rationale**: Boot ya lo hace de forma nativa; solo se fija el plazo por entorno. SC-002 se verifica con el
entorno de dos instancias (R12) parando una bajo carga.

## R4. Caché coherente entre instancias (FR-010, FR-011, FR-013, FR-014, despliegue escalonado)

**Decision**: **generación compartida en Redis y entradas locales en Caffeine.**

- **Generaciones**: `CatalogCache` y `RatingCache` dejan de guardar un `AtomicLong` y leen su generación
  de un componente nuevo, `SharedGenerations` (paquete raíz `platform`, API pública del módulo).
  - Claves Redis: `mangateca:cache:generation:catalog` y `mangateca:cache:generation:ratings`.
  - **Leer la generación**: un `GET` por lectura. Si la clave no existe, un script Lua la crea de forma
    atómica con un valor sacado de `redis.call('TIME')` (microsegundos). Así, tras reiniciar Redis, nunca
    se reutiliza un número de generación anterior.
  - **Invalidar**: un `INCR` en `afterCommit`, igual que hoy con el `AtomicLong`. Un rollback no invalida.
- **Entradas locales**: siguen en Caffeine, bajo `CacheKey(generation, request)`, con la carga única por
  clave, el TTL de 10 min y la regla de no guardar errores (FR-011 sin cambios).
  - Una lectura que empezó antes del `INCR` guarda bajo la generación vieja, que ninguna lectura posterior
    de ninguna instancia consulta. Es el mismo argumento que hoy (FR-010), ahora entre instancias.
- **Redis caído** (FR-013):
  - **Leer**: si no se puede leer la generación, la lectura va a la base de datos sin consultar ni llenar
    la caché.
  - **Invalidar**: si el `INCR` falla, la instancia anota una invalidación pendiente.
- **Al recuperar Redis** (FR-014), cada instancia, en su primera operación correcta tras la caída:
  1. vacía sus cachés locales de catálogo y calificaciones;
  2. ejecuta los `INCR` pendientes;
  3. vuelve a usar la caché.

  Una entrada anterior a la caída no sobrevive en esa instancia. Una instancia que no llegó a ver la caída
  ve el cambio en cuanto la que lo hizo ejecuta su `INCR` pendiente, que es su primera operación tras
  volver.
- **Despliegue escalonado**: las entradas son objetos de la JVM y nunca cruzan instancias, así que no hay
  formas incompatibles que tolerar. Las dos versiones comparten solo un entero.

**Rationale**:
- **Más simple** (Constitución VII): no hay que serializar records de vista ni claves con `Sort`, no hacen
  falta convertidores de Jackson por tipo genérico (`CatalogPage<ProductCard>`) y el caso de versiones con
  otra forma desaparece.
- **Rendimiento** (SC-008): un acierto cuesta un `GET` de un entero (~0,2 ms en red local) en vez de
  `GET` más deserializar JSON de una página. El p95 de referencia de 025 se mantiene con un margen mayor.
- **Mismo contrato que hoy**: la garantía de coherencia descansa en la generación, que es lo único que tiene
  que ser compartido.
- **Coste aceptado**: cada instancia calienta su caché por separado, así que la tasa de aciertos baja con
  N instancias, y la memoria de caché se multiplica por N (como mucho 36 500 entradas por instancia,
  límites actuales).
- **Spec**: la entidad "Entrada de caché compartida" queda como entrada local más generación compartida.
  Las garantías (FR-010, FR-011, FR-014 y el caso de despliegue escalonado) se cumplen igual. Se documenta
  en ADR-009 y en [data-model.md](data-model.md).

**Alternatives considered**:
- **`RedisCacheManager`** (valores en Redis) más la generación en Redis: comparte también los valores y
  calienta una sola vez. A cambio exige serializar todas las vistas y las claves, versionar el formato para
  el despliegue escalonado y pagar red más deserialización en cada acierto. Más código y más riesgo para un
  beneficio (tasa de aciertos) que la spec no pide. Descartado.
- **Invalidar por pub/sub de Redis** (cada instancia vacía su caché al recibir un mensaje): pub/sub no
  garantiza la entrega. Un mensaje perdido deja datos viejos indefinidamente, y FR-010 no lo permite.
  Descartado.
- **TTL corto sin invalidación**: rompe FR-010. Descartado.

## R5. Límite de peticiones conjunto (FR-012, FR-013)

**Decision**: **ventana deslizante exacta en Redis con un script Lua atómico.** El cálculo pasa a
`SharedRateLimiter` (`platform.security`). El `RateLimiter` actual se mantiene como respaldo por
instancia.

- **Clave**: `mangateca:ratelimit:{quota}:{sha256(clientKey)}`, un sorted set.
  - Se hashea para no guardar direcciones IP ni nombres en Redis.
- **Script** (`EVALSHA`):
  1. toma la hora con `redis.call('TIME')`, que no depende del reloj de cada instancia;
  2. borra los miembros más viejos que la ventana (`ZREMRANGEBYSCORE`) y cuenta los que quedan (`ZCARD`);
  3. si cuenta menos que el límite, añade la petición (`ZADD` con un miembro único: microsegundos y un
     sufijo aleatorio que pasa la instancia) y renueva la caducidad con `PEXPIRE` a la ventana;
  4. si no, devuelve el tiempo hasta que caduca el miembro más viejo, para `Retry-After`.
- **Mismo comportamiento que hoy**: se cuentan solo las peticiones atendidas; las cuotas, las ventanas, la
  clave de cliente, el cuerpo `429` y `Retry-After` no cambian (en segundos enteros, ≥ 1).
  `RateLimitFilter` y `RateLimitedAuthenticationEntryPoint` llaman a `SharedRateLimiter` en vez de a
  `RateLimiter`.
- **Redis caído** (FR-013): `SharedRateLimiter` delega en el `RateLimiter` en memoria de siempre, que pasa
  a ser el respaldo de todas las cuotas, también las de autenticación. Nunca se desactiva el límite ni se
  responde `503`.
  - Al volver Redis se cuenta de nuevo en Redis. Los conteos locales de la caída se descartan, y como
    mucho dan N × instancias durante la ventana de la caída, que es lo que la spec acepta.
- **Clave de cliente detrás de un balanceador**: con `forward-headers-strategy: none`, la dirección remota
  sería la del balanceador y todos los clientes compartirían cuota. Se habilita
  `server.forward-headers-strategy: ${MANGATECA_FORWARD_HEADERS_STRATEGY:none}` con
  `server.tomcat.remoteip.internal-proxies: ${MANGATECA_TRUSTED_PROXIES:}`.
  - Por defecto todo sigue igual que hoy.
  - El entorno de dos instancias (R12) pone `native` y la red del balanceador, y la documentación avisa de
    que confiar en cualquier origen permite falsificar `X-Forwarded-For`.

**Rationale**:
- Mantiene el algoritmo exacto de 020: la ventana deslizante sigue siendo exacta y no se convierte en
  ventana fija, que dejaría pasar 2N peticiones en el borde.
- Una sola ida y vuelta por petición, atómica, y la memoria por clave está acotada por el límite (como mucho
  600 miembros en `dev`).
- **`RateLimiter` sin interfaz**: no se extrae una interfaz común. `SharedRateLimiter` es una clase concreta
  que usa el `RateLimiter` concreto como respaldo; es composición, sin jerarquías (VII).

**Alternatives considered**:
- **Bucket4j con Redis**: dependencia nueva, y cambia el algoritmo a cubo de fichas, con otra semántica de
  `Retry-After`. Descartado.
- **Ventana fija con `INCR`/`EXPIRE`**: más simple, pero no es el comportamiento actual (FR-012 "MUST NOT
  cambiar"). Descartado.
- **Responder `503` con Redis caído**: lo prohíbe FR-013 (clarificación de la sesión 2026-11-14). Descartado.

## R6. Detección de caída y recuperación del almacén compartido (FR-013, FR-021)

**Decision**: un solo componente, `SharedStoreAvailability` (`platform.sharedstore`), que todos los usos de
Redis consultan y alimentan.

- **Estados** `UP` y `DOWN`.
  - Un fallo de comando (`RedisConnectionFailureException`, `RedisSystemException`, `QueryTimeoutException`)
    pasa a `DOWN`.
  - En `DOWN`, las operaciones no tocan Redis y usan el respaldo hasta `retryAt` (5 s después del último
    fallo). Entonces **una** operación prueba de nuevo, y si va bien pasa a `UP` y dispara la recuperación
    de R4.
- **Una línea WARN por transición**: `Almacén compartido no disponible: se degrada a base de datos y
  límite por instancia` y `Almacén compartido recuperado`, con el tipo de excepción y sin mensajes ni
  valores.
- **Métricas**:
  - gauge `mangateca.shared_store.available` (1/0);
  - contador `mangateca.shared_store.transitions{state=down|up}`;
  - contador `mangateca.shared_store.failures{operation=cache_generation|cache_invalidation|rate_limit}`.
- **Lettuce**: `spring.data.redis.timeout: 250ms` y `connect-timeout: 500ms`, más un
  `LettuceClientConfigurationBuilderCustomizer` con `disconnectedBehavior(REJECT_COMMANDS)`. Así, sin
  conexión los comandos fallan al momento en vez de esperar en cola al timeout.
- **Salud**: `management.health.redis.enabled: false`, como el correo. Redis no entra en readiness y la
  salud general no pasa a `DOWN` por una degradación prevista.

**Rationale**: sin la espera de 5 s, cada petición pagaría el timeout con Redis caído, y FR-013 exige seguir
atendiendo sin degradar la latencia de forma apreciable.

**Alternatives considered**:
- **Resilience4j**: dependencia nueva para un interruptor de dos estados. Descartado (Constitución III).
- **Indicador de salud de Redis en readiness**: lo prohíbe FR-013. Descartado.

## R7. Tareas programadas en una sola instancia (FR-015, FR-016, FR-021, casos borde)

**Decision**: **ShedLock 7.x** (`shedlock-spring` + `shedlock-provider-jdbc-template`).

- **Tabla** `shedlock` en PostgreSQL, migración `V21__scheduler_lock.sql`.
- **Bloqueo**: `JdbcTemplateLockProvider` con `usingDbTime()`, que usa el reloj de la base de datos y no el
  de cada instancia (caso borde de relojes desalineados).
- **Activación**: `@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")`, modo `PROXY_METHOD`, en
  `platform.scheduling.SchedulerLockConfiguration`.
  - Cada método `@Scheduled` lleva `@SchedulerLock(name, lockAtMostFor, lockAtLeastFor)`.
- **Tareas omitidas** (FR-021): un `LockProvider` decorador, `MeteredLockProvider`, cuenta
  `mangateca.scheduler.skipped{task}` cuando el bloqueo no se obtiene. `task` es el nombre del bloqueo, un
  conjunto cerrado.

| Bloqueo | Tarea | Disparo | `lockAtMostFor` | `lockAtLeastFor` |
|---|---|---|---|---|
| `order-expiration` | `OrderExpirationJob.expireDue` | cada 30 s | PT5M | PT25S |
| `payment-idempotency-cleanup` | `PaymentIdempotencyCleanupJob.purgeExpired` | cron diario | PT30M | PT5M |
| `refresh-token-cleanup` | `RefreshTokenCleanupJob.run` | cron diario | PT30M | PT5M |
| `abandoned-cart-cleanup` | `AbandonedCartCleanupJob.run` | cron diario | PT30M | PT5M |
| `event-publication-cleanup` | `EventPublicationCleanupJob.run` | cron diario | PT30M | PT5M |
| `event-publication-resubmission` | nueva (R8) | cada 5 min | PT10M | PT4M |

**Por qué estos plazos**:
- **`lockAtLeastFor` < intervalo**: dos instancias cuyos `fixedDelay` están desfasados, o cuyos relojes
  difieren hasta 5 min en los cron, no repiten la misma ejecución programada (SC-005).
- **`lockAtMostFor` ≫ duración normal** (segundos): si la instancia muere a mitad, otra retoma la tarea como
  mucho tras ese plazo (FR-016).
- **Expiración de pedidos**: si una ejecución supera los 5 min y otra entra a la vez, sigue siendo segura,
  porque cada orden se bloquea con `FOR UPDATE` y se comprueba su estado (no hay doble expiración ni doble
  liberación de stock).
- **Sin solapamiento** (FR-015): `fixedDelay` no solapa en la misma instancia, y el bloqueo no lo hace
  entre instancias.
- **Base de datos caída**: no se obtiene el bloqueo y no se ejecuta nada. La siguiente ejecución funciona
  con normalidad (caso borde).

**Sin bloqueo**:
- `EventPublicationMetrics.refresh` (FR-017) solo lee; cada instancia expone el valor de la tabla común.
  La documentación indica agregarlo con `max()`, no con `sum()`.
- `SimulatedNotificationDeliverer` usa el `TaskScheduler` para entregar las notificaciones de su propia
  instancia; es por diseño (R10).

**Rationale**:
- La spec fija ShedLock y la base de datos como sitio del bloqueo, y PostgreSQL ya es compartido.
- **Verificado** en la documentación de ShedLock (Context7, 2026-11-14):
  - `usingDbTime()` es el modo recomendado para PostgreSQL;
  - `PROXY_METHOD` es el modo por defecto (`PROXY_SCHEDULER` está deprecado para eliminarse);
  - el esquema de la tabla.
- `PROXY_METHOD` necesita que las clases de las tareas se puedan proxyear (no `final`) y se aplica también a
  las registradas con `@Bean`. Un test de integración lo fija (`SchedulerLockIT`).

**Alternatives considered**:
- **Bloqueo en Redis** (`shedlock-provider-redis`): haría que las tareas dependan de un segundo servicio; lo
  descarta la propia spec (Assumptions).
- **`pg_try_advisory_lock` a mano**: el bloqueo de sesión se pierde con la conexión del pool y no tiene plazo
  máximo; habría que reimplementar `lockAtMostFor`. Descartado.
- **Elegir una instancia "líder"**: más piezas (elección, latido) para el mismo resultado. Descartado.

## R8. Reenvío de publicaciones de eventos pendientes (FR-018, FR-020)

**Decision**: retirar `republish-outstanding-events-on-restart` (pasa a `false`) y usar el ciclo de vida de
Modulith 2.

- **Monitor de antigüedad** (Staleness Monitor, propio de Modulith):
  - `spring.modulith.events.staleness.published: PT5M`, `processing: PT10M`, `resubmitted: PT10M`.
  - Marca como `FAILED` las publicaciones atascadas, por ejemplo las de una instancia que murió.
  - Hace solo `UPDATE` condicionales, así que puede correr en todas las instancias.
- **Reenvío**: una tarea nueva, `EventPublicationResubmissionJob` (`platform.observability`), con bloqueo
  `event-publication-resubmission` (R7).
  - Cada 5 min llama a `FailedEventPublications.resubmit(ResubmissionOptions.defaults().withMinAge(PT1M)
    .withFilter(p -> p.getCompletionAttempts() < maxAttempts))`.
  - `maxAttempts` es `mangateca.observability.events.resubmission.max-attempts`, 5 por defecto.
  - Bajo el bloqueo solo una instancia reenvía a la vez. Cada publicación reenviada pasa a `PROCESSING` al
    ejecutarse su oyente, que la reclama, así que la procesa una sola instancia (FR-018).

**Rationale**:
- La propia documentación de Modulith 2.1 (Context7, 2026-11-14) desaconseja
  `republish-outstanding-events-on-restart` con varias instancias, y ofrece `FailedEventPublications`, la
  antigüedad y `ResubmissionOptions` para este caso.
- Con solo el arranque, una publicación huérfana pasaría a `FAILED` 10 min después y no se reintentaría
  hasta el siguiente reinicio, peor que hoy con una instancia. La tarea periódica lo resuelve.
- El tope de intentos evita reintentar cada 5 min para siempre un evento que siempre falla. Hoy se reintenta
  en cada reinicio; el tope es configurable y queda documentado.
- **Ningún correo ni evento se duplica** (FR-020): solo se reenvían las publicaciones `FAILED`, nunca las
  `PROCESSING` de otra instancia viva (salvo que superen 10 min, señal de instancia muerta).

**Alternatives considered**:
- **Mantener el reenvío al arrancar bajo un bloqueo de ShedLock**: reenvía `IncompleteEventPublications`,
  que incluye las `PROCESSING` de otras instancias vivas, con doble procesamiento. Descartado.
- **Externalizar eventos a un broker**: fuera de alcance y una dependencia nueva. Descartado.

## R9. Pruebas con Redis

**Decision**:
- **Contenedor**: `TestcontainersConfiguration` añade un contenedor maestro `redis:8` por JVM
  (`GenericContainer`, `--requirepass <aleatoria>` y `--databases 128`).
- **Aislamiento entre contextos**: cada contexto de Spring recibe su propio índice de base de datos lógica,
  que avanza con el mismo contador que hoy da `test_N` en PostgreSQL. Lo entrega un bean
  `RedisConnectionDetails` (host, puerto, contraseña, base de datos).
  - El límite de contextos en caché es 100 y hay como mucho 3 forks, cada uno con su contenedor.
  - Así ni la caché ni los contadores de cuota se mezclan entre contextos.
- **Sin dependencias de prueba nuevas** para Redis: `GenericContainer` ya está en Testcontainers.
- **Caída del almacén** (FR-013, FR-014, SC-007): se prueba con un contenedor propio de la prueba, que se
  pausa con `docker pause` (`DockerClient.pauseContainerCmd`) y se reanuda.
- **Varias instancias** (US2):
  - **Caché, cuota y tareas**: pruebas de integración con **dos contextos de Spring** en la misma JVM,
    misma base de datos y mismo Redis (`SpringApplicationBuilder`, puerto aleatorio).
  - **Balanceador, apagado y caída**: el entorno de R12 en `quickstart.md`.

**Rationale**: `@ServiceConnection` para Redis no pasa la contraseña ni el índice de base de datos;
declarar `RedisConnectionDetails` a mano sí lo hace y Boot lo usa en lugar de las propiedades.

## R10. Pasarela simulada con varias instancias

**Decision**: sin cambios de código. Se documenta el límite:

- **Pagos en memoria**: los pagos simulados y sus notificaciones viven en la instancia que hizo el cobro.
- **Entrega local**: la notificación se entrega a `localhost` de esa misma instancia (valor por defecto
  de `webhook-url`), que es la que conoce el pago al consultarlo.
- **`webhook-url`**: en el entorno de dos instancias **no** se configura apuntando al balanceador.
- **Reintentos**: un cobro reintentado que llega a la otra instancia lo deduplica `OrderPaymentService`
  por la clave de cobro guardada en la orden (`FOR UPDATE`), antes de llamar a la pasarela.

**Rationale**: la pasarela real está fuera de alcance (028). Hacer compartido el simulador sería diseñar para
un requisito que la spec no tiene (VII). FR-020 se cumple: cada notificación la procesa la instancia que la
recibe, una vez.

## R11. Trazas distribuidas (FR-022…FR-032)

**Decision**: OpenTelemetry a través de Micrometer Tracing, con el starter oficial de Boot 4.1.

**Dependencias**:
- `spring-boot-starter-opentelemetry`: SDK, puente `micrometer-tracing-bridge-otel` y exportador OTLP.
- `net.ttddyy.observation:datasource-micrometer-spring-boot` 2.2.x: la línea para Boot 4. Boot documenta
  este proyecto para JDBC.
- Prueba: `io.opentelemetry:opentelemetry-sdk-testing` (`InMemorySpanExporter`), con la versión del BOM de
  Boot.

**Pasos de la traza** (FR-022…FR-024):

| Paso | Origen |
|---|---|
| Entrada HTTP | Observación `http.server.requests` de Spring MVC; nombre `METHOD /plantilla` |
| Consultas | datasource-micrometer con `jdbc.includes: QUERY`, sin conexiones ni result sets, para no ahogar la traza |
| Pasarela (notificación HTTP) | Observación nativa de `RestClient` |
| Pasarela (cobro y consulta, en proceso) | Observación `mangateca.payment.gateway{operation=charge|find|refund}` en `SimulatedPaymentGateway` |
| Correo | Observación `mangateca.mail.send{type}` en `EmailSender` |
| Redis | Observación de Lettuce que autoconfigura Boot (`MicrometerTracing`, sin argumentos de comandos) |
| Oyentes asíncronos | `ContextPropagatingTaskDecorator` de Spring Framework, compuesto con el `CorrelationTaskDecorator` actual en un `CompositeTaskDecorator`; el oyente continúa la traza del hilo que publicó (FR-024) |
| Tareas programadas | Spring ya crea `tasks.scheduled.execution` por cada `@Scheduled`; es su propia traza raíz |

- **Logs** (FR-025): Micrometer Tracing pone `traceId` y `spanId` en el MDC, y el formato ECS los saca
  junto a `requestId`, que no cambia. El nombre exacto de los campos en la salida ECS se fija con una
  prueba (`TraceLogCorrelationIT`) y se documenta en
  [contracts/observability.md](contracts/observability.md).
- **Datos sensibles** (FR-026):
  - datasource-micrometer no incluye parámetros por defecto (`includeParameterValues=false`);
  - Lettuce sin argumentos de comandos;
  - una `ServerRequestObservationConvention` propia elimina el atributo `http.url` (ruta concreta), y la
    entrada queda solo con método, plantilla, estado y resultado;
  - sin cuerpos, cabeceras ni cadena de consulta.
  - Lo verifica `TraceDataHygieneIT` (SC-010) sobre el flujo completo de registro, inicio de sesión,
    checkout y pago, con el `InMemorySpanExporter`.
- **Excepciones** (FR-027):
  - `RedactingTracingObservationHandler`, subclase del `DefaultTracingObservationHandler` de Micrometer,
    registra en el paso un error sintético que solo lleva el nombre de la clase, sin mensaje ni traza de
    pila, y el atributo `exception.type`.
  - Las excepciones que gestiona `@RestControllerAdvice` (500) se marcan en el paso raíz con
    `ServerHttpObservationFilter.findObservationContext(request).ifPresent(c -> c.setError(ex))`, el
    mecanismo que documenta Spring Framework.
- **Muestreo** (FR-028):
  - `management.tracing.sampling.probability: ${MANGATECA_TRACING_SAMPLING_PROBABILITY:0.1}`, con `1.0`
    en `dev` y `test`;
  - el sampler por defecto de Boot (`parent-based-trace-id-ratio`) decide en la raíz y los hijos heredan,
    incluidos los oyentes que continúan la traza.
- **Contexto entrante** (FR-029): el propagador W3C `traceparent` es el que trae Boot por defecto.
- **Rutas excluidas** (FR-030): un `ObservationPredicate` deniega las observaciones de servidor de
  `/actuator/**`, `/v3/api-docs/**` y `/swagger-ui/**`, y `management.observations.enable.spring.security:
  false` quita los pasos de los filtros de seguridad.
  - **Efecto aceptado**: esas rutas dejan de producir `http.server.requests`, que solo eran ruido del
    propio rastreo de Prometheus. Se documenta en `docs/observability.md`.
- **Exportación** (FR-031):
  - OTLP/HTTP a `${OTEL_EXPORTER_OTLP_ENDPOINT}`, la variable estándar que Boot 4.1 respeta (con la ruta
    `/v1/traces` añadida).
  - El procesador por lotes del SDK es asíncrono y con cola acotada: si el recolector no responde, se
    descartan trazas sin bloquear peticiones.
  - Sin endpoint configurado no hay exportador; las trazas se crean igual, así que los identificadores
    siguen saliendo en los logs.
  - Se desactiva la exportación OTLP de métricas y logs (`management.otlp.metrics.export.enabled: false`),
    porque las métricas siguen en Prometheus.
  - Lo comprueba `TracingExporterUnavailableIT`.
- **Recurso**: `service.name=mangateca-api` y `service.instance.id=${HOSTNAME}`, para distinguir instancias
  en las trazas (FR-021).

**Visor local** (FR-032): Grafana Tempo en el perfil `observability` de `compose.yaml`.
- Recibe OTLP en 4318 y se añade como fuente de datos al Grafana existente.
- Prometheus guarda exemplars (`--enable-feature=exemplar-storage`) y Micrometer los publica con el
  `traceId`. Desde un pico de latencia en el panel se salta a la traza, y desde un `traceId` de un log se
  busca en Explore → Tempo (SC-009).

**Rationale**:
- Boot 4.1 trae OpenTelemetry de forma nativa (Context7: `spring-boot-starter-opentelemetry`,
  `management.tracing.sampling.probability`, `ContextPropagatingTaskDecorator`, `ObservationPredicate`).
- Micrometer Tracing aprovecha las observaciones que ya existen (MVC, `RestClient`, `@Scheduled`), así que
  se instrumenta solo lo que falta (correo y pasarela en proceso).
- Tempo reutiliza Grafana, que ya es el visor de métricas: una sola interfaz con salto métrica → traza.

**Alternatives considered**:
- **Agente Java de OpenTelemetry** (`-javaagent`): instrumenta automáticamente, pero es una pieza fuera del
  ciclo de Spring, con su propia configuración. Además duplicaría las observaciones de Micrometer y tiene
  menos control sobre los atributos sensibles. Descartado.
- **Jaeger como visor**: interfaz propia aparte de Grafana y sin salto desde exemplars en el panel
  existente. Descartado.
- **Recolector OpenTelemetry delante de Tempo**: una pieza más sin necesidad local, porque Tempo ya acepta
  OTLP. En producción el operador puede ponerlo; la aplicación solo conoce un endpoint OTLP.
- **Instrumentación JDBC del agente o de OTel**: datasource-micrometer encaja en Micrometer Observation y
  Boot lo recomienda. Descartado.
- **Limpiar mensajes en un `SpanExporter` decorador**: Boot registra los exportadores por su cuenta, y añadir
  otro bean exportaría dos veces. El manejador de observación es el punto de entrada único.

**Pendiente de verificar al implementar**, cada punto fijado con un test:
- que el starter no crea el exportador OTLP de trazas sin endpoint, o que con endpoint inalcanzable solo
  registra avisos del SDK, sin errores hacia el cliente;
- el nombre de los campos de traza en ECS;
- que Boot 4.1 autoconfigura la observación de Lettuce;
- que `CompositeTaskDecorator` está en Spring Framework 7.

## R12. Entorno local de producción con dos instancias (FR-008)

**Decision**: un archivo aparte, `deploy/compose.production.yaml`. No va en `compose.yaml`, que Boot
arranca solo en `dev`.

- **`app-1` y `app-2`**:
  - `build: ..` con la imagen de R1;
  - variables de `deploy/production.env.example`; los secretos (claves JWT, contraseña de Redis, secreto
    del webhook, credencial de métricas) llegan por `secrets:` o por el `.env` local, que no se versiona;
  - `stop_grace_period: 45s`;
  - `MANGATECA_FORWARD_HEADERS_STRATEGY=native` y `MANGATECA_TRUSTED_PROXIES` con la red interna.
- **`balancer`**: `nginx:1.29-alpine`, con turno rotatorio y `proxy_set_header X-Forwarded-For`; expone
  `127.0.0.1:8080`.
- **Servicios de apoyo**: `postgres:18`; `redis:8` con `--requirepass`; `mailpit`; Tempo, Prometheus
  (rastrea `app-1` y `app-2` por separado, así que la etiqueta `instance` distingue de dónde viene cada
  métrica) y Grafana.

**Rationale**: la definición de desarrollo y la de producción local tienen fines distintos. Mezclarlas en
`compose.yaml` haría que Boot intentara gestionar servicios de la aplicación.

## R13. Integración continua (FR-009)

**Decision**: un job nuevo, `image`, en `.github/workflows/ci.yml`.

- Ejecuta `docker build --build-arg ... -t mangateca-api:ci .`, sin publicar la imagen.
- Hace un humo con `docker run`:
  1. sin secretos, comprueba que el arranque falla y el log nombra la variable;
  2. comprueba con `docker inspect` el usuario (`10001`) y el `HEALTHCHECK`;
  3. comprueba que la imagen no contiene `src/` ni `pom.xml` (`ls /opt/mangateca`) y que su
     `application.jar` no contiene `db/seed` ni `*.pem` (`docker cp` y `unzip -l`).
- Corre en paralelo a los 4 fragmentos de `verify`, sin bloquearlos.

**Rationale**: FR-009 solo exige construir y fallar si la construcción falla. El humo cuesta segundos y
cubre FR-001, FR-003 y el escenario 3 de US1.

## R14. ADR y documentación (FR-033)

**Decision**:

- **ADR nuevos**:
  - `ADR-015-container-image.md`: Dockerfile multi-etapa, base Temurin, sonda sin `curl`, AOT cache
    pospuesta.
  - `ADR-016-multi-instance-coordination.md`: Redis (`spring-boot-starter-data-redis`, Lettuce) para la
    generación y la cuota, degradación, ShedLock 7.x con JDBC, y la salida de la republicación al
    arrancar.
  - `ADR-017-distributed-tracing.md`: `spring-boot-starter-opentelemetry`, datasource-micrometer,
    `opentelemetry-sdk-testing` y Grafana Tempo.
  - Cada uno evalúa necesidad, alternativa nativa, mantenimiento, licencia (todas Apache-2.0) y
    compatibilidad con Java 25 y Boot 4 (Constitución III).
- **Actualizar**:
  - `ADR-009`: retira "Límite conocido" y apunta a ADR-016;
  - `ADR-004`: Redis en `compose.yaml` y Tempo en `observability`;
  - `docs/security.md`: cuota conjunta, degradación, cabeceras de proxy;
  - `docs/observability.md`: trazas, nuevos campos de log, métricas nuevas, `max()` para los gauges de
    eventos, reenvío periódico, de log o métrica a traza;
  - `docs/deployment.md` (nuevo, enlazado desde `README.md`): construir, variables, sondas, apagado,
    entorno de dos instancias.
