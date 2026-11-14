# ADR-012: Validación de ejemplos con json-schema-validator

- **Estado**: Aceptado (feature 026)
- **Fecha**: 2026-11-13

## Contexto y problema

La feature 026 exige que cada ejemplo del contrato público cumpla el esquema de su petición,
respuesta o parámetro (FR-026) y que los recorridos validen cada respuesta real contra su esquema
(FR-030). El contrato es OpenAPI 3.1, cuyos esquemas son JSON Schema 2020-12 con `$ref` a
`#/components/schemas/…`. La Constitución (III) exige un ADR para toda dependencia externa nueva.

## Alternativas consideradas

- **Deserializar cada ejemplo en el DTO con Jackson estricto**: valida tipos Java, no el esquema
  publicado (`required`, `maxLength`, `enum`, `format`). Descartado.
- **Validador propio de JSON Schema**: reimplementa 2020-12 con más riesgo del que justifica un test.
  Descartado.
- **`swagger-request-validator` (Atlassian)**: orientado a OpenAPI 3.0 y a validar peticiones HTTP, no
  ejemplos sueltos. Descartado.

## Decisión

1. **`com.networknt:json-schema-validator` 2.0.8** en scope `test`, con el dialecto OpenAPI 3.1,
   resolviendo `#/components/schemas/X` contra el propio `docs/api/openapi.json`. Licencia Apache 2.0.
2. Versión fijada en la propiedad `json-schema-validator.version` del `pom.xml`: la última estable
   publicada hace más de dos semanas al implementar (2.0.8, 2026-10-02).
3. Solo se usa desde `com.mangateca.api.apidocs` (código de test): no entra en el artefacto de la API.

## Consecuencias

- La validación de ejemplos y la de respuestas de los recorridos comparten el mismo validador, así
  que no pueden divergir.
- Es una dependencia de test más para el escaneo de ADR-008 (CVSS ≥ 7); una vulnerabilidad se
  resuelve fijando versión o con una supresión justificada.
- Cambiar de dialecto o de versión mayor obliga a volver a ejecutar `ApiExamplesSchemaTests` y
  `WalkthroughsIT`.
