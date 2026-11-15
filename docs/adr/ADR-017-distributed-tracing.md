# ADR-017: Trazas distribuidas con OpenTelemetry y Grafana Tempo

- **Estado**: Aceptado (feature 032)
- **Fecha**: 2026-11-14

## Contexto y problema

La aplicación cuenta con correlación de logs mediante `X-Request-Id` (`requestId` en MDC, feature 016) y métricas en Prometheus, pero carece de trazas distribuidas para desglosar el tiempo de cada petición entre entrada HTTP, consultas SQL, operaciones Redis, envíos de correo, pasarela de pago y oyentes asíncronos (US3, FR-022..FR-032). La solución debe evitar exponer datos sensibles en atributos o errores, excluir rutas operativas (`/actuator/**`, OpenAPI/Swagger) y no degradar disponibilidad ni latencia si el recolector no responde.

## Alternativas consideradas

- **Agente Java de OpenTelemetry (`-javaagent`)**: instrumenta sin código, pero opera fuera del ciclo de Spring, duplica observaciones de Micrometer/Boot y dificulta redactar atributos de excepciones y rutas de forma uniforme con `ObservationRegistry`. Descartado.
- **Jaeger como visor**: requiere una interfaz separada de Grafana y no enlaza directamente desde los exemplars de los paneles de métricas ya existentes. Descartado.
- **Recolector OpenTelemetry local delante de Tempo**: añade un servicio intermedio innecesario en desarrollo porque Tempo recibe OTLP/HTTP directamente en el puerto `4318`. En producción el operador puede colocar cualquier recolector compatible con OTLP. Descartado en local.
- **Decorar `SpanExporter` para limpiar mensajes de error y atributos**: Boot autoconfigura el exportador OTLP; registrar otro bean duplicaría la exportación o competiría con la autoconfiguración. Descartado en favor de un `ObservationHandler` propio (`RedactingTracingObservationHandler`).

## Decisión

1. **`org.springframework.boot:spring-boot-starter-opentelemetry` (versión gestionada por el BOM de Spring Boot `4.1.2`)**:
   - **Necesidad**: puente Micrometer Tracing → OpenTelemetry (`micrometer-tracing-bridge-otel`), propagación W3C `traceparent`/`tracestate`, correlación automática `traceId`/`spanId` en MDC (ECS) y exportador OTLP/HTTP con envío por lotes asíncrono y cola acotada.
   - **Alternativa nativa**: Micrometer Observation sin puente OTel no genera trazas distribuidas ni exporta OTLP.
   - **Mantenimiento y licencia**: starter oficial de Spring Boot `4.1.2`; licencia **Apache-2.0**.
   - **Compatibilidad**: integrado de forma nativa en Spring Boot 4.1.x y Java 25.
   - Se desactiva la exportación OTLP de métricas (`management.otlp.metrics.export.enabled: false`) y no se exportan logs por OTLP (las métricas permanecen en Prometheus y los logs ECS en stdout).
2. **`net.ttddyy.observation:datasource-micrometer-spring-boot` (`2.2.x`, `2.2.1`)**:
   - **Necesidad**: instrumentar consultas JDBC como pasos hijos (`query`) dentro de la traza actual usando la API Micrometer Observation recomendada por Spring Boot.
   - **Alternativa nativa**: Spring Data JPA y `JdbcTemplate` no emiten spans por consulta SQL en Boot 4 sin esta extensión.
   - **Mantenimiento y licencia**: proyecto oficial de `jdbc-observations` para Spring Boot 4 (`2.2.x`); licencia **Apache-2.0**.
   - **Compatibilidad**: línea `2.2.x` diseñada para Spring Boot 4 / Java 17+ (Java 25).
   - Se restringe `jdbc.includes: QUERY` y se mantienen desactivados los valores de parámetros (`jdbc.params[*]`).
3. **`io.opentelemetry:opentelemetry-sdk-testing` (`scope test`, versión gestionada por el BOM de Boot)**:
   - **Necesidad**: capturar trazas en memoria (`InMemorySpanExporter`) en las pruebas de integración sin depender de un recolector externo ni afectar al artefacto empaquetado.
   - **Licencia y compatibilidad**: artefacto oficial del SDK OpenTelemetry gestionado por el BOM de Boot; licencia **Apache-2.0**; no forma parte del runtime de producción.
4. **Visor local `grafana/tempo`**: añadido al perfil `observability` de `compose.yaml` (y a `deploy/compose.multi-instance.yaml`) escuchando OTLP/HTTP en `4318`, conectado como fuente de datos en Grafana y enlazado con los exemplars de Prometheus (`--enable-feature=exemplar-storage`).
5. **Higiene y propagación**:
   - `ServerRequestObservationConvention` propia que omite `http.url` (conservando método, plantilla `uri`, estado y resultado).
   - `ObservationPredicate` que excluye `/actuator/**`, `/v3/api-docs/**` y `/swagger-ui/**`, junto con `management.observations.enable.spring.security: false`.
   - `RedactingTracingObservationHandler` (subclase de `DefaultTracingObservationHandler`) que sustituye la excepción por una marca con el nombre completo de clase (`exception.type`) sin mensaje ni pila; `GlobalExceptionHandler` propaga el error `500` al contexto de observación del servidor.
   - `CompositeTaskDecorator` (`CorrelationTaskDecorator` + `ContextPropagatingTaskDecorator`) para mantener `requestId`, `traceId` y `spanId` en oyentes asíncronos.
   - Observaciones manuales mínimas en `EmailSender` (`mangateca.mail.send{type}`) y `SimulatedPaymentGateway` (`mangateca.payment.gateway{operation}`).

## Consecuencias

- Cada petición, consulta SQL, comando Redis, correo, llamada de pasarela, oyente asíncrono y tarea programada queda trazado sin exponer secretos, parámetros ni PII, y correlacionado con los logs ECS y los exemplars de Prometheus.
- Si el recolector OTLP no está configurado o no responde, la aplicación descarta trazas en segundo plano sin devolver errores ni añadir latencia apreciable a los clientes.
- `/actuator/**`, `/v3/api-docs/**` y `/swagger-ui/**` dejan de registrar `http.server.requests` para no saturar trazas ni métricas con el propio raspado.
