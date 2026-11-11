## Git
- Mensajes en Conventional Commits, con el ID de la tarea: "feat(catalog): add genre filter (T012)".
- No incluyas trailers `Co-Authored-By` en los commits; solo el mensaje.

## Datos semilla (desde la feature 011)
- Los datos semilla del entorno local representan flujos completos y sirven para probar y visualizar; ver `specs/011-seed-data-frontend-integration/spec.md`.
- Toda feature que añada o cambie entidades, estados, motivos, invariantes o migraciones MUST mantener la semilla alineada:
  - en `/speckit-plan`, anotar en el plan qué escenarios semilla añade o modifica;
  - en `/speckit-tasks`, incluir una tarea que actualice los datos semilla y el catálogo de escenarios semilla con al menos un ejemplo de cada estado o flujo nuevo;
  - en `/speckit-implement`, la verificación que carga la semilla completa MUST pasar antes del commit.
- Al revisar una fase (`spec-reviewer`), comprobar que los escenarios semilla cubren lo nuevo.
- Catálogo de escenarios, credenciales y cómo añadir una versión semilla: `docs/seed-data.md`.