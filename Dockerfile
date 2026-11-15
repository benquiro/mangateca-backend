# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY src src
COPY .git .git

RUN ./mvnw -B -Pcontainer-image -DskipTests package \
 && java -Djarmode=tools -jar target/*.jar extract --layers --application-filename application.jar --destination /extracted

FROM eclipse-temurin:25-jre

ARG IMAGE_VERSION=dev
ARG IMAGE_REVISION=unknown

LABEL org.opencontainers.image.version="${IMAGE_VERSION}" \
      org.opencontainers.image.revision="${IMAGE_REVISION}"

RUN groupadd -r -g 10001 mangateca \
 && useradd -r -u 10001 -g 10001 -s /usr/sbin/nologin mangateca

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
