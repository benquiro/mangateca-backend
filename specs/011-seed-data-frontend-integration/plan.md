# Implementation Plan: Seed Data & Frontend Integration

**Branch**: `011-seed-data-frontend-integration` | **Date**: 2026-11-11 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/011-seed-data-frontend-integration/spec.md`

**Constitución de referencia**: v5.0.0

## Summary

Cierra la integración con el frontend sin endpoints, tablas ni dependencias nuevas:

1. **Semilla**: scripts SQL versionados en `db/seed/`. Se cargan automáticamente al arrancar, sin
   pasos manuales (FR-001). Los aplica, solo con
   `mangateca.seed.enabled=true` (perfil `dev`), una segunda instancia de Flyway con historial propio,
   todas las versiones pendientes en una transacción. Usa IDs fijos y fechas relativas a `now()`. El
   stock se deriva de los movimientos y cada versión termina validando las invariantes entre tablas
   (R1–R9).
2. **Contrato**: copia versionada `docs/api/openapi.json` más `OpenApiContractIT`, que detecta la
   desviación y audita las respuestas de error y la seguridad de cada operación (R10).
3. **CORS**: expone `Location` y `Retry-After` y fija `max-age` de 1 h (R11).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.x, Flyway (API programática, ya presente),
springdoc-openapi 3.2.0, Spring Security 7. **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18. Ninguna migración de esquema nueva. En local: `flyway_seed_history` y el
esquema `seed`.

**Testing**: JUnit 5 + AssertJ; `@SpringBootTest` + Testcontainers `@ServiceConnection`. Cada contexto
tiene su propio contenedor, así que la semilla de `SeedDataIT` no afecta a los demás IT.

**Target Platform**: servidor Linux / contenedor OCI; frontend React en `http://localhost:5173`.

**Project Type**: web-service (monolito modular).

**Performance Goals**: la carga completa en el primer arranque tarda < 5 s; los arranques siguientes
solo consultan el historial.

**Constraints**: contratos 001–010 sin cambios de comportamiento; cero registros semilla fuera de
`dev`; sin PII en logs (el runner registra versiones y recuentos).

**Scale/Scope**: 5 versiones semilla, ~47 productos, 22 cuentas y ≥ 30 órdenes; 1 runner, 2 IT
nuevos y 1 IT ampliado; ~69 operaciones auditadas.

No quedan «NEEDS CLARIFICATION»: 5 clarificaciones en la spec y R1–R13 en research.md.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v5.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; límites verificados | `SeedDataRunner` en `platform`; no importa tipos de otros módulos; `ModularityTests` | ✅ |
| I | Solo API pública entre módulos | La semilla escribe por SQL en tablas de varios módulos, como hacen las migraciones (Complexity Tracking) | ⚠️ justificado |
| II | Invariantes en el dominio | El SQL no pasa por constructores: lo cubren restricciones de la BD, `seed.assert_invariants()` y `SeedDataIT` con los VO (R6) | ⚠️ justificado |
| II | Dinero | Importes `NUMERIC(12,0)` existentes; ningún tipo nuevo | ✅ |
| III | Sin dependencias nuevas | Flyway ya presente; sin plugin de springdoc (R10) | ✅ |
| III | `record` para DTO/VO | Sin DTO nuevos | N/A |
| IV | Flyway versionado; aplicadas inmutables | `db/migration` intacta; las versiones semilla también son versionadas e inmutables (`validateOnMigrate`) | ✅ |
| IV | `ddl-auto=validate` | El esquema `seed` y `flyway_seed_history` quedan fuera de las entidades | ✅ |
| IV | `ProblemDetail`; paginación | Sin cambios; la auditoría exige `application/problem+json` en las 4xx (FR-021) | ✅ |
| V | Deny-by-default; anónimos limitados | Sin rutas nuevas; `@SecurityRequirements` vacío solo documenta lo que ya es público (R10) | ✅ |
| VI | Tests obligatorios | Smoke + `ModularityTests`; `SeedDataIT` (FR-030, SC-003–SC-006, SC-011); `OpenApiContractIT` (SC-008, SC-009); CORS IT (SC-010) | ✅ |
| VI | Testcontainers; cero advertencias | Sí; sin cambios en el compilador | ✅ |
| VII | Simplicidad; sin interfaces | 1 clase concreta (`SeedDataRunner`); SQL plano; sin propiedades configurables nuevas salvo `mangateca.seed.enabled` | ✅ |
| Hig. | Secretos no versionados | La contraseña demo `Mangateca2026!` se documenta: no es un secreto, solo abre cuentas locales (Complexity Tracking) | ⚠️ justificado |
| Hig. | CORS explícito, sin `*` | `CorsProperties` intacto; solo `exposedHeaders` y `maxAge` | ✅ |
| DoD | OpenAPI | `docs/api/openapi.json` + control de desviación | ✅ |

**Resultado pre-Phase 0**: PASS, con 3 desviaciones justificadas.

**Resultado post-Phase 1**: PASS. data-model.md no añade tablas de dominio; contracts/ no cambia
ninguna operación.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Segunda instancia de Flyway | FR-003: versiones aplicadas una vez, sin mezclarse con el esquema (R1) | Historial compartido (falla con la próxima V11) o `data.sql` (sin versiones) | 1 runner de ~30 líneas |
| `seed.assert_invariants()` | FR-005 sin datos parciales: los callbacks no comparten transacción (R6) | Comprobar solo en el IT (en local se cargaría un dato inválido) | 1 función PL/pgSQL que se mantiene con la semilla |
| Stock derivado por funciones de ventana | SC-004 por construcción, aunque FR-018 omita órdenes (R7) | Cadenas de `quantity_after` a mano | SQL de inventario menos obvio |
| `@Order` en ambos runners | FR-018 con orden determinista (R3) | Sin orden (empate en `LOWEST_PRECEDENCE`) | 1 anotación en `identity` |

## Escenarios semilla (regla de CLAUDE.md)

Añade el catálogo inicial de escenarios: todos los de data-model.md («Contenido mínimo por entidad»)
y su documentación en `docs/seed-data.md` (FR-029). Las features posteriores añaden versiones `V6+`.

## Project Structure

### Documentation (this feature)

```text
specs/011-seed-data-frontend-integration/
├── plan.md, research.md, data-model.md
├── quickstart.md
├── contracts/             # seed-loading.md, cors.md, openapi-contract.md
└── tasks.md               # /speckit-tasks
```

### Source Code (repository root)

```text
src/main/resources/
├── application.yaml                 # + springdoc.writer-with-order-by-keys / pretty-printer
├── application-dev.yaml             # + mangateca.seed.enabled: true
└── db/seed/V1__seed_support.sql … V5__carts.sql   # nuevos
src/main/java/com/mangateca/api/
├── platform/seed/SeedDataRunner.java              # nuevo
├── platform/security/SecurityConfiguration.java   # exposedHeaders + maxAge
├── identity/application/BootstrapAdminRunner.java # @Order(0)
└── */web/*Controller.java                         # solo anotaciones OpenAPI si la auditoría lo pide
src/test/java/com/mangateca/api/
├── platform/seed/SeedDataIT.java                  # nuevo (FR-030)
├── platform/web/OpenApiContractIT.java            # nuevo (FR-019–FR-023)
└── platform/security/*Cors*IT.java                # ampliado (FR-025–FR-028)
docs/api/openapi.json, docs/seed-data.md, README.md  # nuevos / actualizado
CLAUDE.md                                           # FR-031 (ya redactado, sin commit)
```

**Structure Decision**: monolito existente; la semilla vive junto a las migraciones y su runner en
`platform`.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| SQL semilla escribe tablas de varios módulos | Fijar IDs, fechas e historiales que ninguna API pública permite (R1) | APIs de importación por módulo: código de producción solo para demo |
| Esquema `seed`, funciones PL/pgSQL y `flyway_seed_history` fuera de `db/migration` (Principio IV) | Aislar la semilla del esquema y de sus versiones; no existen en producción (SC-011) | Mezclarlos en `db/migration` los llevaría a producción |
| Datos sin pasar por constructores de dominio | Mismo motivo | Mitigado con tres capas de validación (R6) |
| Contraseña demo en el repositorio | FR-010 la exige documentada | No es un secreto: solo abre cuentas de la base local |
