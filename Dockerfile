# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk@sha256:884a2f8692cc1e2c7e21f95914adf0ae0eafee9a7eb663a12169cc44468256ec AS build
WORKDIR /workspace

COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY src src
COPY .git .git

# Empty by default. The demo image passes -Dcontainer.image.seed.exclude=__no-exclude__ to ship db/seed.
ARG MAVEN_EXTRA_ARGS=""

RUN ./mvnw -B -Pcontainer-image ${MAVEN_EXTRA_ARGS} -DskipTests package \
 && java -Djarmode=tools -jar target/*.jar extract --layers --application-filename application.jar --destination /extracted

FROM eclipse-temurin:25-jre@sha256:945247f9d092703e0c6be92243ef3c51640229e23ab34d353c8dcdc73e6cd4e6

ARG IMAGE_VERSION=dev
ARG IMAGE_REVISION=unknown

LABEL org.opencontainers.image.version="${IMAGE_VERSION}" \
      org.opencontainers.image.revision="${IMAGE_REVISION}"

RUN groupadd -r -g 10001 mangateca \
 && useradd -r -u 10001 -g 10001 -s /usr/sbin/nologin mangateca

# The base image ships /usr/bin/pebble (Go stdlib 1.27.3, CVE-2026-97054, unfixed upstream). Nothing here runs it.
RUN rm -f /usr/bin/pebble

WORKDIR /opt/mangateca

COPY --from=build --chown=10001:10001 /extracted/dependencies/ ./
COPY --from=build --chown=10001:10001 /extracted/spring-boot-loader/ ./
COPY --from=build --chown=10001:10001 /extracted/snapshot-dependencies/ ./
COPY --from=build --chown=10001:10001 /extracted/application/ ./
COPY --chmod=0755 --chown=10001:10001 docker/healthcheck.sh /opt/mangateca/healthcheck.sh

USER 10001

EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=3 CMD ["/opt/mangateca/healthcheck.sh"]

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "application.jar"]
