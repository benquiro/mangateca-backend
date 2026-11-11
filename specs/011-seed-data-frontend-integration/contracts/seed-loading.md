# Contrato: carga de datos semilla

Interfaz operativa para quien levanta el backend en local. Decisiones: [research.md](../research.md)
R1–R5, R8, R12. Contenido: [data-model.md](../data-model.md).

## Activación

| Propiedad | Dónde | Valor | Efecto |
|-----------|-------|-------|--------|
| `mangateca.seed.enabled` | `application-dev.yaml` | `true` | `SeedDataRunner` aplica las versiones pendientes de `classpath:db/seed` |
| `mangateca.seed.enabled` | cualquier otro perfil | ausente | El bean no existe; no se lee `db/seed` (FR-002, SC-011) |

## Comportamiento al arrancar

| Situación | Resultado |
|-----------|-----------|
| Base vacía | Esquema V1–V10 y después semilla V1–V5, en una transacción |
| Base ya sembrada, sin versiones nuevas | No se escribe nada; el log indica `0` versiones aplicadas |
| Base sembrada y versión nueva `Vn` | Solo se aplica `Vn`; los registros existentes y modificados se conservan |
| Cuenta con el correo de una cuenta semilla ya existente | Se conserva la existente; se omiten la cuenta semilla y sus dependientes (FR-018) |
| Una invariante falla | El arranque falla con `seed invariant <regla> violated by <tabla> <id>`; no se aplica ninguna versión pendiente |
| Versión semilla aplicada y luego editada | El arranque falla por checksum de Flyway; el mensaje incluye el comando de recreación |
| Versión nueva incompatible con datos editados a mano | El arranque falla nombrando el conflicto (restricción o regla de `seed.assert_invariants()` y fila) **y el comando de recreación** `docker compose down -v` (edge case de la spec, FR-003a) |

`SeedDataRunner` captura la `FlywayException` de la migración semilla y la relanza como
`IllegalStateException` con el mensaje original más
`Recreate the local database with: docker compose down -v`.

## Log

Una línea `INFO` por arranque con la versión semilla actual y el número de versiones aplicadas. Nunca
se registran correos, contraseñas ni hashes.

## Restablecimiento (FR-003a)

```bash
docker compose down -v      # borra contenedor y volumen
./mvnw spring-boot:run      # base nueva: esquema + todas las versiones semilla
```

La aplicación no expone ninguna operación de restablecimiento.

## Credenciales de demostración (FR-010)

Todas las cuentas semilla usan la contraseña `Mangateca2026!`. El catálogo de cuentas y escenarios se
publica en `docs/seed-data.md` (FR-029).

## Añadir una versión (features futuras, FR-031)

1. Crear `src/main/resources/db/seed/V<n>__<descripcion>.sql`; nunca editar una versión aplicada.
2. Usar IDs con el patrón `5eed0000-EEEE-4000-8000-NNNNNNNNNNNN` y fechas `now() - interval '…'`.
3. Si hay invariantes nuevas, reemplazar `seed.assert_invariants()` (`CREATE OR REPLACE`).
4. Terminar con `SELECT seed.assert_invariants();`.
5. Añadir los escenarios nuevos a `docs/seed-data.md` y a las aserciones de cobertura de `SeedDataIT`.
