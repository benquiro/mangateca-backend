# Contrato: comandos del mantenedor y mensajes de fallo

## Comandos

| Comando | Efecto |
|---------|--------|
| `./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true` | Regenera `docs/api/openapi.json` (sin cambios desde 011); incluye ejemplos, guía y recorridos |
| `./mvnw verify` | Verificación habitual: además de lo existente, FR-025–FR-030 y las comprobaciones de inmutabilidad y compatibilidad (fixtures) |
| `./mvnw test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish=X.Y.Z -Dmangateca.apidocs.output=<dir>` | Publicación de prueba: escribe la versión en `<dir>` (partiendo de una copia de las publicadas) sin tocar `docs/api/` ni exigir árbol limpio; sirve para ensamblar y revisar el sitio antes de publicar |
| `scripts/publish-api-docs.sh X.Y.Z` | Publica la versión: árbol limpio → `./mvnw verify` → `./mvnw test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish=X.Y.Z` → archivos listos para commit |

`scripts/publish-api-docs.sh` sale con código distinto de 0 y no deja archivos nuevos si cualquier
paso falla.

## Mensajes (la verificación los muestra en el fallo de la aserción)

| Caso | Mensaje (forma) | Requisito |
|------|-----------------|-----------|
| Contrato generado ≠ versionado | `El documento publicado difiere de docs/api/openapi.json en <puntero>. Regenerar con: …` (existente) | FR-025 |
| Ejemplo no cumple esquema | `Ejemplo <operationId>/<request\|código>/<nombre> no cumple <esquema>: <errores>` | FR-026 |
| Falta descripción/ejemplo/rol | `<operationId>: sin descripción` · `sin ejemplo de petición` · `sin ejemplo de éxito <código>` · `sin ejemplo de error <código>` · `sin rol requerido` · `Área <tag>: sin descripción` | FR-014–FR-016, FR-027 |
| Secreto | `Ejemplo <ubicación> contiene <patrón>: <fragmento enmascarado>` | FR-028 |
| Dato inexistente en la semilla | `Ejemplo <ubicación> referencia <uuid\|correo> que no existe en la semilla` | FR-029 |
| Listado sin resultados | `Ejemplo de parámetros <operationId>/<nombre> no devuelve resultados sobre la semilla` | FR-020, FR-029 |
| Recorrido roto | `Recorrido <id>, paso <n> (<operationId>/<ejemplo>): <estado esperado/obtenido \| puntero que difiere \| valor sin origen>` | FR-030 |
| Operación de administración o ruta interna en el contrato público | `Contrato público contiene <MÉTODO ruta>` | FR-013, FR-023 |
| Deprecación incompleta | `<operationId> deprecada sin x-deprecated-since o x-replaced-by` | FR-012 |
| Versión publicada alterada | `docs/api/published/<v>/<archivo> no coincide con su hash en index.json` | FR-008 |

## Mensajes de publicación

| Caso | Mensaje | Requisito |
|------|---------|-----------|
| Formato inválido o `SNAPSHOT` | `Versión '<v>' inválida: se espera 1.MENOR.PARCHE` | FR-007 |
| Versión existente o no mayor | `La versión <v> ya está publicada` · `<v> debe ser mayor que <última>` | FR-007, FR-008 |
| Incompatibles sin reconocer | `Cambios incompatibles sin reconocer respecto a <última>:` + una línea por cambio en formato `--err-ignore` + `Resolverlos o reconocerlos en docs/api/acknowledgements/<v>.md` | FR-010, FR-011 |
| Reconocimiento obsoleto | `Línea de reconocimiento sin cambio correspondiente: <línea>` | FR-011 |
| Primera versión | `Versión inicial: sin comparación de compatibilidad` (informativo) | FR-009 |
