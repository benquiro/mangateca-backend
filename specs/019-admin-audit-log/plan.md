# Implementation Plan: Admin Audit Log

**Branch**: `019-admin-audit-log` | **Date**: 2026-11-12 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/019-admin-audit-log/spec.md`

**Constitución de referencia**: v6.0.0

## Summary

Crea el módulo `audit`, que guarda en una tabla inmutable cada cambio administrativo efectivo de
precio, stock, estado de orden, rol y estado de cuenta, y lo expone a los administradores en
`GET /api/v1/admin/audit-entries` con filtros y paginación. Los módulos productores publican eventos
con el valor anterior y el nuevo; `audit` los consume de forma síncrona dentro de la misma
transacción, así que el cambio y su entrada se aplican juntos o no se aplican.

Decisiones clave (detalle en [research.md](research.md)):

1. **Módulo**: `audit` nuevo, que depende de `catalog`, `inventory`, `order` e `identity`; ninguno
   depende de él (R1).
2. **Atomicidad (FR-007)**: `@EventListener` síncrono con `@Transactional(propagation = MANDATORY)`;
   un fallo al insertar revierte el cambio (R2).
3. **Eventos**: nuevos `ProductPriceChanged`, `StockAdjusted` y `OrderStatusChangedByAdmin`;
   `UserRoleChanged` y `UserStatusChanged` ganan `changedByEmail` (R3).
4. **Autor**: `sub` y claim `email` del JWT; `catalog` empieza a recibir el autor (R4).
5. **Inmutabilidad**: entidad `@Immutable`, repositorio sin borrado, sin endpoint de escritura (R7).
6. **Consulta**: filtros combinables (el recurso, por tipo e identificador juntos), `from` inclusivo y
   `to` exclusivo, `size` máximo 100, 400 `invalid-audit-filter` (R9); 4 índices para 100.000 filas (R10).
7. **Semilla**: `db/seed/V6__admin_audit.sql` con los 5 tipos y varios autores y días (R12).

## Technical Context

**Language/Version**: Java 25 (LTS), `--release 25`

**Primary Dependencies**: Spring Boot 4.1.2 (Spring Data JPA, Hibernate 7, Security 7 con
`oauth2-resource-server`, MVC, Bean Validation), Spring Modulith 2.1.2 (`starter-jdbc`), MapStruct,
springdoc-openapi, Lombok (solo entidades). **Sin dependencias nuevas, sin ADR.**

**Storage**: PostgreSQL 18; migración nueva `V11__admin_audit_log.sql` (1 tabla, 4 índices); semilla
nueva `db/seed/V6__admin_audit.sql`. V1–V10 y semilla V1–V5 intactas.

**Testing**: JUnit 5 + AssertJ; unitarios de dominio sin Spring (`AdminAuditEntry`, constructores de
eventos); `@SpringBootTest` + Testcontainers `@ServiceConnection` para escenarios, atomicidad y
seguridad; `TestTokens` existente.

**Target Platform**: servidor Linux / contenedor OCI.

**Project Type**: web-service (monolito modular).

**Performance Goals**: SC-003, página en menos de 1 s con 100.000 entradas: consulta = 1 `select`
+ 1 `count` apoyados en índices (R10). Registro: +1 `insert` por cambio auditable.

**Constraints**: atomicidad con el cambio (FR-007); contratos HTTP de 004, 005, 008 y 010 sin
cambios (solo exigen el claim `email`, ya presente en todo token emitido); sin PII ni secretos en
logs; identidad solo del token.

**Scale/Scope**: 1 módulo, 1 tabla, 1 endpoint de lectura, 3 eventos nuevos, 2 eventos ampliados.

No quedan «NEEDS CLARIFICATION»: la spec tiene 4 clarificaciones y research.md (R1–R12) resuelve el
resto.

## Constitution Check

*GATE: pasar antes de Phase 0. Re-evaluado tras Phase 1. Constitución v6.0.0.*

| # | Regla | Cómo se cumple | Estado |
|---|-------|----------------|--------|
| I | Monolito modular; sin capas globales | `audit/{domain,application,web}` | ✅ |
| I | Límites verificados con Modulith | `audit` con `allowedDependencies = {catalog, inventory, order, identity}`; sin ciclos; `ModularityTests` | ✅ |
| I | Solo API pública o eventos entre módulos | `audit` solo consume eventos públicos de paquetes raíz; ningún módulo llama a `audit` (R2) | ✅ |
| I | Terceros como puerto | No hay integraciones nuevas | N/A |
| II | Invariantes en el dominio | `AdminAuditEntry.record` valida tipo ↔ recurso, anterior ≠ nuevo y contexto por tipo; eventos con constructor compacto; `CHECK` en tabla | ✅ |
| II | Dinero | `ProductPriceChanged` lleva `BigDecimal`; texto solo al formatear la entrada | ✅ |
| III | APIs estables; sin dependencias nuevas | `@EventListener`, `@Transactional(MANDATORY)`, `@Immutable`, `Specification`: estables y nativas | ✅ |
| III | DTO, comandos, eventos y VO como `record` | Eventos, `AuditActor`, `AuditContext`, `AuditEntryFilter`, `ProductAdmin`, `AdminAuditEntryResponse` | ✅ |
| III | Lombok solo en entidades | Solo en `AdminAuditEntry` (getters) | ✅ |
| IV | Flyway versionado | `V11__admin_audit_log.sql` nueva | ✅ |
| IV | Sin N+1 | Entidad sin asociaciones; 1 consulta + 1 `count` | ✅ |
| IV | `@Transactional` en aplicación | Consulta `readOnly = true`; oyente `MANDATORY` en `audit.application` | ✅ |
| IV | DTO + MapStruct | `AdminAuditEntryMapper` en `audit.web` | ✅ |
| IV | Rutas `/admin/` + plural | `/api/v1/admin/audit-entries` | ✅ |
| IV | Un único advice; `ProblemDetail` | `InvalidAuditFilterException` (`ErrorResponseException`, 400); advice sin cambios | ✅ |
| IV | Listados paginados con máximo | `PageParams` del módulo: máximo 100 | ✅ |
| IV | JSpecify | `@NullMarked` en paquetes nuevos; filtros y contexto `@Nullable` | ✅ |
| V | Deny-by-default + `@PreAuthorize` | `/api/v1/admin/**` ya exige `ADMIN` + `@PreAuthorize("hasRole('ADMIN')")` en `AdminAuditQueryService` | ✅ |
| V | Acceso anónimo limitado | Ninguna ruta anónima nueva | ✅ |
| V | Identidad del token | Autor = `sub` + claim `email` (R4) | ✅ |
| VI | Tests obligatorios | (1) `ModularityTests`; (2) unitarios de `AdminAuditEntry` y de los eventos; (3) 401/403 en la consulta; (4) flujo feliz de cada tipo + atomicidad + rechazos sin entrada | ✅ |
| VI | Testcontainers; mocks solo en I/O | IT con PostgreSQL real; fallo de inserción forzado con un `CHECK` (no con mocks) | ✅ |
| VI | Cero advertencias | Sin cambios en la configuración del compilador | ✅ |
| VII | Sin interfaces especulativas | Solo `Repository` de Spring Data y el mapper MapStruct | ✅ |
| VII | Sin requisitos no pedidos | Sin exportación, alertas, retención, auditoría de catálogo fuera del precio ni copia retroactiva | ✅ |
| VII | Trade-offs documentados | Tabla siguiente | ✅ |
| Hig. | DTO de entrada con `@Valid` | `AuditEntrySearchParams` y `PageParams` | ✅ |
| Hig. | Métricas finitas, sin PII | `DomainEventCounter` cuenta los 3 eventos nuevos por tipo (conjunto finito) | ✅ |
| Hig. | Sin PII en logs | No se registra el contenido de las entradas | ✅ |
| DoD | OpenAPI | [contracts/admin-audit-entries.yaml](contracts/admin-audit-entries.yaml) a contrastar con `/v3/api-docs` | ✅ |

**Resultado pre-Phase 0**: PASS, sin violaciones.

**Resultado post-Phase 1** (tras data-model y contracts): PASS. El diseño añade 1 módulo, 1 tabla,
1 entidad, 3 eventos, 1 oyente, 1 servicio de consulta, 1 controlador y sus DTO; ninguna dependencia
ni advice nuevo.

## Evaluación de trade-offs (Principio VII)

| Elemento | Problema real que resuelve hoy | Alternativa simple descartada | Costo aceptado |
|----------|--------------------------------|-------------------------------|----------------|
| Módulo `audit` nuevo | Vista transversal de 4 módulos sin ciclos (R1) | Tabla en un módulo existente (dependencias cíclicas) | 1 paquete de módulo más |
| Oyente síncrono en la transacción | FR-007: cambio y entrada juntos o ninguno (R2) | `@ApplicationModuleListener` (tras el commit; puede perder entradas) | El cambio de negocio falla si falla la auditoría (es lo que pide US4-2) |
| Eventos en vez de llamada directa | Los productores no conocen `audit` (Principio I) | Fachada `AdminAuditLog` llamada por cada servicio (4 dependencias entrantes) | 3 records de evento públicos |
| Estados y motivos como `String` en los eventos | `OrderStatus` y `AdjustmentReason` son internos (R3) | Hacerlos públicos | Sin tipado fuerte en el evento; el constructor compacto valida no vacío |
| `changedByEmail` en eventos de identity | FR-003: correo congelado sin consultar identity (R4) | Consultar el correo por id desde `audit` (fachada nueva + 1 consulta) | 2 records públicos cambian; ajustar sus usos en tests |
| `ProductAdmin` en catalog | Catalog no recibía autor (R4) | Reutilizar `AdminRef`/`AdminActor` de otros módulos (son internos) | 1 record; firma de `create`/`replace` |
| Repositorio `Repository` selectivo | FR-009: sin operaciones de borrado (R7) | `JpaRepository` (expone `delete*`) | Declarar a mano los 2 métodos |
| `AdminAuditEntry implements Persistable<UUID>` | Id asignado por la aplicación: sin él, `save` hace `merge` con `SELECT` previo sobre una entidad `@Immutable` | Dejar que Spring Data decida (`merge`) | 1 método `isNew()`, como `StockMovement` |
| `PageParams`/`PageResponse` copiados en `audit.web` | Convención vigente: cada módulo tiene los suyos | Moverlos a `platform` (cambio transversal no pedido) | 2 records duplicados más |

## Project Structure

### Documentation (this feature)

```text
specs/019-admin-audit-log/
├── plan.md                       # Este archivo
├── research.md                   # Phase 0 (R1–R12)
├── data-model.md                 # Phase 1
├── quickstart.md                 # Phase 1
├── contracts/
│   └── admin-audit-entries.yaml  # Phase 1: 1 operación nueva
├── checklists/
│   └── requirements.md           # /speckit-specify
└── tasks.md                      # Phase 2 (/speckit-tasks, aún no)
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V11__admin_audit_log.sql       # nuevo
src/main/resources/db/seed/V6__admin_audit.sql                 # nuevo
docs/seed-data.md                                              # modificado: sección Auditoría

src/main/java/com/mangateca/api/
├── audit/                                         # módulo nuevo
│   ├── package-info.java                          # @ApplicationModule(allowedDependencies=…), @NullMarked
│   ├── domain/
│   │   ├── AdminAuditEntry.java                   # entidad @Immutable + fábrica record(...)
│   │   ├── AuditChangeType.java, AuditResourceType.java
│   │   ├── AuditActor.java, AuditContext.java     # records
│   │   ├── AdminAuditEntryRepository.java         # Repository: save, findAll(Specification, Pageable)
│   │   └── AuditEntrySpecifications.java
│   ├── application/
│   │   ├── AdminAuditRecorder.java                # @EventListener × 5, @Transactional(MANDATORY)
│   │   ├── AdminAuditQueryService.java            # @PreAuthorize ADMIN, readOnly
│   │   ├── AuditEntryFilter.java                  # record con validación
│   │   └── InvalidAuditFilterException.java       # 400
│   └── web/
│       ├── AdminAuditController.java              # GET /api/v1/admin/audit-entries
│       ├── AuditEntrySearchParams.java, PageParams.java, PageResponse.java
│       ├── AdminAuditEntryResponse.java
│       └── AdminAuditEntryMapper.java             # MapStruct
├── catalog/
│   ├── ProductPriceChanged.java                   # nuevo evento
│   ├── application/ProductAdmin.java              # nuevo record
│   ├── application/ProductAdminService.java       # modificado: autor + publicación
│   └── web/AdminProductController.java            # modificado: autor desde el JWT
├── inventory/
│   ├── StockAdjusted.java                         # nuevo evento
│   └── application/StockAdjustmentService.java    # modificado: publica
├── order/
│   ├── OrderStatusChangedByAdmin.java             # nuevo evento
│   └── application/AdminOrderService.java         # modificado: publica (con refundReference)
└── identity/
    ├── UserRoleChanged.java, UserStatusChanged.java  # modificados: changedByEmail
    ├── application/UserAdministrationService.java    # modificado: pasa el correo
    └── web/CurrentUser.java, AdminUserController.java  # modificados: claim email

src/test/java/com/mangateca/api/
├── persistence/AdminAuditMigrationIT.java          # nuevo: tabla de V11 (patrón *MigrationIT por feature)
├── platform/seed/SeedDataIT.java                   # modificado: V6 de la semilla
├── identity/support/AdminEventRecorder.java (+ usos)  # modificado: nuevo campo de evento
├── catalog/…, identity/…                           # tests existentes: nueva firma de create/replace y de eventos
└── audit/
    ├── domain/AdminAuditEntryTests.java            # nuevo (invariantes)
    ├── AdminAuditRecordingIT.java                  # nuevo: los 5 tipos, sin efecto, rechazos, FR-008
    ├── AdminAuditAtomicityIT.java                  # nuevo: fallo de inserción revierte el cambio
    ├── AdminAuditQueryIT.java                      # nuevo: filtros, orden, 400, página vacía, 100.000 filas
    └── AdminAuditSecurityIT.java                   # nuevo: 401/403, sin operaciones de escritura
```

**Structure Decision**: módulo vertical nuevo `audit` con los paquetes habituales
(`domain`, `application`, `web`). `SecurityConfiguration` no cambia: `/api/v1/admin/**` ya exige
`ADMIN`.

### Archivos existentes que se modifican

| Archivo | Feature de origen | Cambio | ¿Cambia un contrato? |
|---------|-------------------|--------|----------------------|
| `catalog/application/ProductAdminService.java` | 004 | `create`/`replace` reciben `ProductAdmin`; publican `ProductPriceChanged` | No (interno) |
| `catalog/web/AdminProductController.java` | 004 | Autor desde `sub` + `email` | No (HTTP igual) |
| `inventory/application/StockAdjustmentService.java` | 005 | Publica `StockAdjusted` | No |
| `order/application/AdminOrderService.java` | 008 | Publica `OrderStatusChangedByAdmin` | No |
| `identity/UserRoleChanged.java`, `UserStatusChanged.java` | 010 | + `changedByEmail` | Sí, eventos públicos internos; solo los consume `audit` y los tests |
| `identity/web/CurrentUser.java`, `AdminUserController.java`, `application/UserAdministrationService.java` | 002/010 | Leer y pasar el correo del autor | No (HTTP igual) |
| `SeedDataIT.java`, tests de 004/010 | 004/010/011 | Semilla V6, firmas nuevas | No (test) |

## Escenarios semilla (CLAUDE.md, desde la feature 011)

`db/seed/V6__admin_audit.sql` añade entradas coherentes con la semilla existente:

- `PRODUCT_PRICE`: precio inicial de varios productos de `V2` (sin anterior) y al menos un cambio de
  precio posterior.
- `STOCK_ADJUSTMENT`: una entrada por cada ajuste manual de `V4` (autor `operaciones@mangateca.com`),
  con la misma cantidad, motivo y nota que su movimiento.
- `ORDER_STATUS`: una entrada por cada transición administrativa de `V4` (envío, entrega,
  cancelación con referencia de reembolso cuando la orden estaba pagada).
- `ACCOUNT_ROLE` y `ACCOUNT_STATUS`: al menos un cambio de rol y un bloqueo/desbloqueo coherentes con
  los roles y estados de `V3`.
- Autores: al menos dos administradores; instantes repartidos en varios días.

Se documentan en `docs/seed-data.md` y se verifican en `SeedDataIT`; la carga completa de la semilla
MUST pasar antes del commit.

## Complexity Tracking

Sin violaciones de la Constitución; no aplica.
