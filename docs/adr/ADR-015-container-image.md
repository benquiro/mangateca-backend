# ADR-015: Imagen de contenedor multi-etapa

- **Estado**: Aceptado (feature 032)
- **Fecha**: 2026-11-14

## Contexto y problema

La aplicación solo se ejecuta desde el código fuente (`./mvnw spring-boot:run`) o compilando localmente. Para desplegar siempre el mismo artefacto verificado en cualquier entorno (FR-001..FR-007), hace falta construir una imagen OCI reproducible con un único comando (`docker build`), sin código fuente, herramientas de compilación, dependencias de desarrollo/prueba, secretos ni datos semilla, que no se ejecute como superusuario, exponga su versión y commit en `/actuator/info`, responda a la sonda de liveness y realice un apagado ordenado.

## Alternativas consideradas

1. **`spring-boot:build-image` (Cloud Native Buildpacks / Paketo)**: evita mantener un `Dockerfile`, pero descarga el builder Paketo en cada entorno limpio o CI (mayor tamaño y tiempo de descarga) y ofrece menos control directo sobre el UID de sistema, la sonda sin utilidades adicionales y la exclusión selectiva de recursos. Descartado.
2. **Construir el JAR fuera del `Dockerfile` y copiarlo en una sola etapa**: requiere dos pasos separados y acopla la imagen al JDK y entorno de la máquina anfitriona, rompiendo la construcción reproducible desde un clon limpio. Descartado.
3. **`gcr.io/distroless/java25-debian12`**: superficie mínima, pero no incluye `bash` para ejecutar la sonda de liveness contra `/actuator/health/liveness` ni coincide con la distribución Temurin 25 usada en desarrollo y CI. Descartado.

## Decisión

1. **`Dockerfile` multi-etapa en la raíz del repositorio**:
   - **Etapa `build`** (`eclipse-temurin:25-jdk`): copia el wrapper de Maven, `pom.xml`, `src/` y `.git/`, compila con `./mvnw -B -Pcontainer-image -DskipTests package` y extrae el artefacto por capas con `java -Djarmode=tools -jar target/*.jar extract --layers --launcher --destination /extracted`.
   - **Etapa final** (`eclipse-temurin:25-jre`, Ubuntu 26.04): crea el grupo y usuario de sistema `mangateca` con UID/GID `10001`, copia en `/opt/mangateca` (`WORKDIR`) las capas `dependencies`, `spring-boot-loader`, `snapshot-dependencies` y `application` junto con `docker/healthcheck.sh`, fija las etiquetas OCI `org.opencontainers.image.version` y `org.opencontainers.image.revision` mediante `ARG`, ejecuta con `USER 10001`, expone `8080` y arranca con `ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "application.jar"]` en forma exec para que Java sea PID 1 y reciba `SIGTERM`.
2. **Perfil Maven `container-image`**: redefine `<resources>` de `src/main/resources` excluyendo `db/seed/**`, `**/application-dev.*` y `**/*.pem`, de modo que la semilla y configuraciones de desarrollo no viajan dentro de la imagen (FR-001, H07) mientras el JAR estándar y `SeedDataIT` permanecen intactos. `git-commit-id-maven-plugin` mantiene `failOnNoGitDirectory=false`.
3. **`.dockerignore`**: excluye `target/`, `load-test/`, `observability/`, `docs/`, `specs/`, `deploy/`, `*.pem` y `.env*`. No excluye `.git/` porque la etapa `build` la necesita para poblar `git.commit.id` en `/actuator/info`; como `.git/` solo existe en la etapa `build`, la imagen final no la contiene.
4. **Sonda `docker/healthcheck.sh`**: la imagen base `eclipse-temurin:25-jre` incluye `bash` pero no `curl` ni `wget` (verificado en contenedor). Para no instalar paquetes extra ni aumentar la superficie de ataque, la sonda realiza `GET /actuator/health/liveness` contra `127.0.0.1:8080` usando únicamente `bash` y `/dev/tcp`, devolviendo `0` solo si la respuesta HTTP es `200` y contiene `"UP"`.
5. **Apagado ordenado y configuración**: `server.shutdown: graceful` y `spring.lifecycle.timeout-per-shutdown-phase: ${MANGATECA_SHUTDOWN_TIMEOUT:30s}` (el perfil `test` mantiene `immediate`), sin perfil `prod` aparte; `management.info.env/os/java/process` desactivados.
6. **AOT cache (`-XX:AOTCache`)**: pospuesta como mejora futura porque el entrenamiento con `spring.context.exit=onRefresh` requiere conexiones activas a PostgreSQL y Redis durante la construcción de la imagen.

## Consecuencias

- Un único `docker build -t mangateca-api:<version> .` desde un clon limpio genera la imagen lista para cualquier entorno con toda su configuración por variables de entorno.
- El trabajo `image` de CI valida la construcción, el usuario `10001`, el `HEALTHCHECK`, la ausencia de `src/`, `pom.xml`, `db/seed` y `*.pem`, y el fallo temprano sin secretos.
- El orquestador que detenga el contenedor debe configurar un `stop_grace_period` mayor que `MANGATECA_SHUTDOWN_TIMEOUT` (45 s con el defecto de 30 s).
