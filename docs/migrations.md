# Política de migraciones en PostgreSQL

Guía operativa para evolucionar el esquema en producción sin bloqueos prolongados y manteniendo la inmutabilidad del registro de auditoría.

## Reglas base (Flyway)

- **Migraciones versionadas inmutables**: una migración `V<N>__descripcion.sql` aplicada nunca se reescribe; cualquier corrección requiere una versión posterior (`V<N+1>`).
- **Validación estricta**: `spring.flyway.validate-on-migrate=true`, `spring.flyway.clean-disabled=true` y `spring.flyway.ignore-migration-patterns=[]`. Si una migración aplicada falta localmente o cambia su checksum, el arranque se detiene.
- **Bloqueo no transaccional en PostgreSQL**: `spring.flyway.postgresql.transactional-lock=false` es obligatorio para que las migraciones que desactivan su transacción individual (por ejemplo, `CREATE INDEX CONCURRENTLY`) no fallen por el bloqueo consultivo de sesión de Flyway.

## Patrones seguros en tablas activas

### 1. Índices sin bloqueo (`CONCURRENTLY`)

PostgreSQL prohíbe ejecutar `CREATE INDEX CONCURRENTLY` o `DROP INDEX CONCURRENTLY` dentro de una transacción. En Flyway 12:

1. Crear el script `src/main/resources/db/migration/V<N>__nombre.sql` con una única operación idempotente (`CREATE INDEX CONCURRENTLY IF NOT EXISTS ...`).
2. Crear el descriptor adjunto `src/main/resources/db/migration/V<N>__nombre.sql.conf` con:

```properties
executeInTransaction=false
```

Si una creación concurrente falla a mitad de ejecución dejando un índice marcado `INVALID` en `pg_index`, eliminar primero el índice inválido (`DROP INDEX CONCURRENTLY IF EXISTS ...`) antes de reintentar.

### 2. Restricciones `CHECK` y claves foráneas en dos pasos

Evitar añadir restricciones validadas de forma bloqueante sobre tablas con tráfico:

1. Añadir la restricción sin validar (`NOT VALID` solo toma un lock breve sobre el catálogo, sin escanear filas existentes):

```sql
ALTER TABLE orders
  ADD CONSTRAINT orders_total_non_negative_ck CHECK (total >= 0) NOT VALID;
```

2. Validar en un segundo paso con `SHARE UPDATE EXCLUSIVE`, compatible con lecturas y escrituras concurrentes:

```sql
ALTER TABLE orders
  VALIDATE CONSTRAINT orders_total_non_negative_ck;
```

## Separación de privilegios (H14)

- **Inmutabilidad en base de datos**: la migración `V22__protect_audit_append_only.sql` instala el trigger `admin_audit_entries_append_only_tr` (`BEFORE UPDATE OR DELETE OR TRUNCATE ... FOR EACH STATEMENT`), garantizando que la tabla `admin_audit_entries` sea estrictamente *append-only*.
- **Principio de mínimo privilegio**: en producción se recomienda ejecutar el script idempotente [`deploy/db/create-runtime-role.sql`](../deploy/db/create-runtime-role.sql) con el propietario del esquema para crear el rol de ejecución `mangateca_app` (sin `UPDATE`/`DELETE`/`TRUNCATE` sobre `admin_audit_entries` ni escritura en `flyway_schema_history`) y configurar:
  - `SPRING_DATASOURCE_USERNAME=mangateca_app` / `SPRING_DATASOURCE_PASSWORD=...` para el tráfico de la aplicación.
  - `SPRING_FLYWAY_USER=<owner>` / `SPRING_FLYWAY_PASSWORD=...` para ejecutar las migraciones de arranque sin ceder DDL al runtime.
  - Cuando `SPRING_FLYWAY_USER` no está definido (`dev`, `test` o despliegue con rol único), Flyway reutiliza `SPRING_DATASOURCE_*`.
