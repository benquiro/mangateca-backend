# ADR-019: Excepciones de dominio puras y mapeo HTTP en la capa web

- **Estado**: Aceptado
- **Fecha**: 2026-11-15

## Contexto y problema

Los módulos existentes definen decenas de excepciones en `application` que heredan directamente de `org.springframework.web.ErrorResponseException` (junto con `HttpStatus` y `ProblemDetail`), acoplando la lógica de aplicación al contrato HTTP de Spring MVC. Refactorizar retroactivamente todas las excepciones existentes introduciría churn innecesario sin beneficio inmediato sobre el comportamiento en producción. Sin embargo, para código nuevo conviene preservar la separación entre reglas de negocio y transporte HTTP (H27).

## Alternativas consideradas

- **Refactorizar las 56 excepciones existentes de una vez**: alto riesgo de regresiones en las pruebas de contrato e integración con beneficio nulo para la operación actual. Descartado.
- **Seguir acoplando código nuevo a `ErrorResponseException`**: mantiene la deuda técnica indefinidamente y dificulta reutilizar casos de uso fuera de MVC (tareas programadas, listeners de eventos, mensajería). Descartado.

## Decisión

1. **Regla para código nuevo**: las excepciones nuevas de dominio y aplicación se definen como excepciones Java estándar (sin importar `org.springframework.web.*` ni fijar `HttpStatus` o `ProblemDetail`), expresando únicamente el hecho de negocio y el contexto mínimo necesario (sin datos sensibles).
2. **Traducción en la frontera web**: el mapeo de esas excepciones nuevas hacia `HttpStatus` y `ProblemDetail` (`urn:mangateca:problem:<tipo>`) se concentra en `GlobalExceptionHandler` (`platform.web`) o en `@RestControllerAdvice` específico del módulo cuando deba permanecer encapsulado, respetando la normalización común descrita en [`GlobalExceptionHandler`](../../src/main/java/com/mangateca/api/platform/web/GlobalExceptionHandler.java).
3. **Código legado intacto**: las subclases existentes de `ErrorResponseException` permanecen sin cambios mientras no se rediseñe el flujo que las origina.

## Consecuencias

- Los módulos nuevos mantienen `domain` y `application` agnósticos del protocolo HTTP y reducen el acoplamiento hacia `spring-webmvc`.
- Las tareas programadas y listeners de Spring Modulith no arrastran metadatos HTTP desde excepciones de negocio.
- Convive temporalmente el estilo histórico en los módulos 001–032 con la regla estricta para nuevas capacidades.
