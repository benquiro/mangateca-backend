---
description: "Task list for 019-admin-audit-log"
---

# Tasks: Admin Audit Log

**Input**: Design documents from `/specs/019-admin-audit-log/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/admin-audit-entries.yaml](contracts/admin-audit-entries.yaml),
[quickstart.md](quickstart.md)

**Constitución**: v6.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los obligatorios y los que fija el plan:
  - Invariantes de dominio de `AdminAuditEntry` y de los constructores compactos de los eventos
    nuevos o cambiados, como tests unitarios sin Spring ni BD (VI.2).
  - Seguridad: 401 sin token y 403 para `CUSTOMER` en la consulta; sin operaciones de escritura
    (VI.3, FR-009, FR-010).
  - Flujo feliz de cada tipo de cambio y un test por cada escenario Given-When-Then de `spec.md`
    (tabla «Trazabilidad escenarios → tests»), más atomicidad (FR-007) y rendimiento (SC-003).
  - Sin tests de mappers, DTO ni getters. Sin objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests` y `SchemaDriftIT` **ya existen**: no se genera tarea;
  corren en cada checkpoint y MUST seguir en verde (el módulo `audit` incluido).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las de implementación que
  cubren y deben fallar (o no compilar) hasta que esa implementación exista.
- **IT con HTTP**: `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@AutoConfigureRestTestClient`
  + `@Import({TestcontainersConfiguration.class, TestSecurityConfiguration.class})` + `RestTestClient`,
  como los IT existentes de `inventory` y `order`. Los tokens de administrador se acuñan con
  `TestTokens.token(subject, List.of("ADMIN"), email)` (sobrecarga **con** claim `email`, ya existe);
  el escenario de cuentas (US2) usa login real con `IdentityTestClient.registerAdminAndLogin()`.
- **La BD se comparte entre IT**: cada IT crea sus propios productos, órdenes y cuentas y filtra la
  auditoría por **sus** recursos o por un `actorId` aleatorio propio; ningún test cuenta entradas
  globales salvo `AdminAuditPerformanceIT`, que filtra por sus propios ids.
- **Autor**: siempre `sub` + claim `email` del JWT (research R4). Sin claim `email`, las operaciones
  administrativas de catálogo responden 401 como ya hace inventario (`AdminTokenException`).
  ⚠️ Los IT de catálogo existentes que llaman a `POST`/`PUT /api/v1/admin/products` con
  `TestTokens.token(subject, roles)` (sin `email`) MUST pasar a la sobrecarga con `email` en T018.
- **Atomicidad (research R2)**: oyentes `@EventListener` **síncronos** en `AdminAuditRecorder`, con
  `@Transactional(propagation = Propagation.MANDATORY)`. **Nunca** `@ApplicationModuleListener`,
  `@TransactionalEventListener` ni `@Async`. Cada servicio productor publica **después** de aplicar
  el cambio efectivo y **antes** de salir del método transaccional.
- **Nombres de la API** (contrato): filtros → `changeType`, `actorId`, `resourceType`, `resourceId`,
  `from`, `to`, `page`, `size`; respuesta → `id`, `changeType`, `actor {id, email}`,
  `resource {type, id}`, `previousValue`, `newValue`, `reason`, `note`, `refundReference`,
  `occurredAt`; página → `PageResponse(content, page{size, number, totalElements, totalPages})`.
- **Tipo de problema** (`urn:mangateca:problem:`): `invalid-audit-filter` (400, detalle constante
  «El filtro de auditoría no es válido.»). Errores de tipo, UUID, fecha o `size` siguen el manejo
  existente de `GlobalExceptionHandler` (400).
- **Formato de valores** (research R8): precio `"{amount} CLP"` sin decimales (p. ej. `"12990 CLP"`);
  stock: cantidades como entero en texto; estados, motivos y roles: nombre del enum.
- **Archivos que no se modifican** (plan): `GlobalExceptionHandler`, `SecurityConfiguration`,
  `ProductCreated`, `StockLevelInitializer`, `InventoryReservations`, `OrderCancellationService`,
  V1–V10, semilla V1–V5, `pom.xml` ni los contratos HTTP de 004, 005, 008 y 010.
- **Sin PII en logs**: no se registra el contenido de las entradas (FR-011).
- **Fuera de alcance** (spec): exportación, alertas, retención, auditoría de datos de producto
  distintos del precio, estado de publicación, borrado y clasificaciones, copia retroactiva de las
  historias de stock y órdenes, interfaz visual.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas
  **una vez cumplidas sus dependencias**. **Nunca** en tareas que tocan `AdminAuditRecorder`.
- **[USn]**: historia de `spec.md` (US1–US4).
- **Tipo**: `[TEST]`, `[CODE]`, `[MIGRATION]`, `[SEED]` o `[DOC]`.
- «**Modifica (004)**» marca un archivo existente de la feature 004 (análogo para otras).
- Abreviaturas de ruta: `audit/` = `src/main/java/com/mangateca/api/audit/`,
  `taudit/` = `src/test/java/com/mangateca/api/audit/`, `api/` = `src/main/java/com/mangateca/api/`,
  `tapi/` = `src/test/java/com/mangateca/api/`. Las demás rutas son completas desde la raíz.

---

## Phase 1: Setup

**Purpose**: crear el módulo `audit` vacío y verificado por Modulith.

- [X] T001 [CODE] Crear `audit/package-info.java` con `@ApplicationModule(allowedDependencies = {"catalog", "inventory", "order", "identity"})` y `@NullMarked`, y `package-info.java` con `@NullMarked` en `audit/domain`, `audit/application` y `audit/web` (mismo estilo que `api/inventory/package-info.java`). `ModularityTests` en verde. — `audit/package-info.java`, `audit/{domain,application,web}/package-info.java` — research R1; Constitución I

---

## Phase 2: Foundational (bloquea todas las historias)

**Purpose**: tabla `admin_audit_entries`, dominio inmutable, repositorio sin borrado, oyente vacío
y endpoint de consulta completo. Al cerrar la fase la consulta responde (página vacía) pero ningún
cambio se audita todavía; 001–016 siguen en verde.

**⚠️ CRITICAL**: ninguna historia empieza antes de cerrar esta fase.

### Migración V11 (test-first)

- [X] T002 [TEST] Crear `AdminAuditMigrationIT` (JDBC directo, como `InventoryMigrationIT`): V11 aplicada; columnas, tipos y nulabilidad exactamente como en data-model («`id uuid` no nulo PK; `change_type varchar(20)` no nulo; `actor_id uuid` no nulo; `actor_email varchar(254)` no nulo; `resource_type varchar(10)` no nulo; `resource_id uuid` no nulo; `previous_value varchar(64)` nulo; `new_value varchar(64)` no nulo; `reason varchar(10)` nulo; `note varchar(500)` nulo; `refund_reference varchar(64)` nulo; `occurred_at timestamptz` no nulo»); se rechazan con `DataIntegrityViolationException`/`SQLException`: `change_type` desconocido, `resource_type` desconocido, `previous_value = new_value`, `previous_value` nulo con `change_type <> 'PRODUCT_PRICE'`, `STOCK_ADJUSTMENT` con `resource_type = 'ORDER'`; se acepta `PRODUCT_PRICE` con anterior nulo; existen los 4 índices de T003 por nombre. Debe fallar hasta T003. — `tapi/persistence/AdminAuditMigrationIT.java` — data-model «Tabla»; Constitución IV
- [X] T003 [MIGRATION] Crear `V11__admin_audit_log.sql`: tabla `admin_audit_entries` con las columnas de data-model; `CHECK`s con nombre: `admin_audit_entries_change_type_ck` (`IN ('PRODUCT_PRICE','STOCK_ADJUSTMENT','ORDER_STATUS','ACCOUNT_ROLE','ACCOUNT_STATUS')`), `admin_audit_entries_resource_type_ck` (`IN ('PRODUCT','ORDER','ACCOUNT')`), `admin_audit_entries_values_ck` (`previous_value IS DISTINCT FROM new_value`), `admin_audit_entries_previous_ck` (`previous_value IS NOT NULL OR change_type = 'PRODUCT_PRICE'`), `admin_audit_entries_resource_match_ck` (`PRODUCT_PRICE`/`STOCK_ADJUSTMENT` → `PRODUCT`; `ORDER_STATUS` → `ORDER`; `ACCOUNT_ROLE`/`ACCOUNT_STATUS` → `ACCOUNT`); sin FK (las entradas sobreviven a productos borrados y cuentas cambiadas). Índices: `admin_audit_entries_occurred_idx (occurred_at DESC, id DESC)`, `admin_audit_entries_resource_idx (resource_type, resource_id, occurred_at DESC)`, `admin_audit_entries_actor_idx (actor_id, occurred_at DESC)`, `admin_audit_entries_change_type_idx (change_type, occurred_at DESC)`. V1–V10 intactas. — `src/main/resources/db/migration/V11__admin_audit_log.sql` — FR-003, FR-003a, FR-005; research R7, R10

### Dominio (tests obligatorios VI.2, test-first)

- [X] T004 [TEST] Crear `AdminAuditEntryTests` (sin Spring ni BD): (1) `AdminAuditEntry.record(...)` válido para cada uno de los 5 tipos devuelve la entrada con `resourceType` derivado del tipo (`PRODUCT_PRICE`/`STOCK_ADJUSTMENT` → `PRODUCT`, `ORDER_STATUS` → `ORDER`, `ACCOUNT_*` → `ACCOUNT`) e `id` no nulo; (2) `IllegalArgumentException` si `previous.equals(current)`, si `previous == null` y el tipo no es `PRODUCT_PRICE`, si `current` está en blanco o supera 64 caracteres, si `reason` viene en un tipo distinto de `STOCK_ADJUSTMENT`, si `note` viene en `PRODUCT_PRICE`/`ACCOUNT_*`, si `refundReference` viene en un tipo distinto de `ORDER_STATUS`, si `note` supera 500 o `refundReference` 64 caracteres; (3) `NullPointerException` con tipo, actor, `resourceId` u `occurredAt` nulos; (4) `AuditActor` rechaza id nulo y correo en blanco o de más de 254 caracteres. Debe no compilar hasta T005–T006. — `taudit/domain/AdminAuditEntryTests.java` — FR-003, FR-003a, FR-004, FR-005; data-model «Dominio»; Constitución II
- [X] T005 [P] [CODE] Crear `enum AuditResourceType { PRODUCT, ORDER, ACCOUNT }`, `enum AuditChangeType { PRODUCT_PRICE, STOCK_ADJUSTMENT, ORDER_STATUS, ACCOUNT_ROLE, ACCOUNT_STATUS }` con `AuditResourceType resourceType()` según FR-003a, `record AuditActor(UUID id, String email)` y `record AuditContext(@Nullable String reason, @Nullable String note, @Nullable String refundReference)` con `AuditContext.NONE`; constructores compactos según T004 (4). — `audit/domain/AuditResourceType.java`, `audit/domain/AuditChangeType.java`, `audit/domain/AuditActor.java`, `audit/domain/AuditContext.java` — FR-003a; data-model
- [X] T006 [CODE] Crear entidad `AdminAuditEntry` (`@Entity @Table(name = "admin_audit_entries") @org.hibernate.annotations.Immutable`; `implements Persistable<UUID>` con `isNew()` como `api/inventory/domain/StockMovement.java` (`:26`, `:95`) para que `save` haga `persist` y no `merge` con `SELECT` previo; Lombok solo `@Getter` y `@NoArgsConstructor(access = PROTECTED)`; sin setters; enums con `@Enumerated(STRING)`; `actor` mapeado a `actor_id`/`actor_email` y `context` a `reason`/`note`/`refund_reference` como columnas planas) con la fábrica `static AdminAuditEntry record(AuditChangeType type, AuditActor actor, UUID resourceId, @Nullable String previous, String current, AuditContext context, Instant occurredAt)` que valida T004 (2)–(3) y genera `id = UUID.randomUUID()`. — `audit/domain/AdminAuditEntry.java` — FR-003, FR-004, FR-005, FR-009; data-model; research R7; depende de T003, T005

### Repositorio y oyente

- [X] T007 [CODE] Crear `AdminAuditEntryRepository extends Repository<AdminAuditEntry, UUID>` con **solo** `AdminAuditEntry save(AdminAuditEntry entry)` y `Page<AdminAuditEntry> findAll(Specification<AdminAuditEntry> spec, Pageable pageable)`; ningún método `delete*`. Crear `AuditEntrySpecifications` (`changeType`, `actor`, `resource` (tipo e id juntos), `from` → `occurredAt >= from`, `to` → `occurredAt < to`; `null` = sin filtro). **Verificar** (research R7) que Spring Data enlaza `findAll(Specification, Pageable)` declarado en un `Repository`; si el arranque falla, extender `JpaSpecificationExecutor<AdminAuditEntry>` y anotar la desviación en «Notas de implementación». — `audit/domain/AdminAuditEntryRepository.java`, `audit/domain/AuditEntrySpecifications.java` — FR-009, FR-013; research R7; depende de T006
- [X] T008 [CODE] Crear `AdminAuditRecorder` (`@Component`, `@Transactional(propagation = Propagation.MANDATORY)` a nivel de clase) con un único método privado `save(AuditChangeType, UUID actorId, String actorEmail, UUID resourceId, @Nullable String previous, String current, AuditContext, Instant occurredAt)` que construye la entrada con `AdminAuditEntry.record` y la guarda; los oyentes `@EventListener` se añaden en cada historia. Javadoc: síncrono por FR-007; no registra el contenido en logs. — `audit/application/AdminAuditRecorder.java` — FR-007, FR-011; research R2; depende de T007

### Consulta (base de todas las historias)

- [X] T009 [CODE] Crear `record AuditEntryFilter(@Nullable AuditChangeType changeType, @Nullable UUID actorId, @Nullable AuditResourceType resourceType, @Nullable UUID resourceId, @Nullable Instant from, @Nullable Instant to)`: constructor compacto lanza `InvalidAuditFilterException` si solo uno de `resourceType`/`resourceId` está presente (FR-013: el recurso se filtra por tipo e identificador juntos) o si `from` y `to` existen y `!from.isBefore(to)`. Crear `InvalidAuditFilterException extends ErrorResponseException` (400, `type = urn:mangateca:problem:invalid-audit-filter`, detalle «El filtro de auditoría no es válido.», mismo estilo que `api/catalog/application/StaleProductVersionException.java`). — `audit/application/AuditEntryFilter.java`, `audit/application/InvalidAuditFilterException.java` — FR-013, FR-014; research R9
- [X] T010 [CODE] Crear `AdminAuditQueryService` con `@PreAuthorize("hasRole('ADMIN')")` y `@Transactional(readOnly = true)`: `Page<AdminAuditEntry> list(AuditEntryFilter filter, int page, int size)` → `findAll(spec, PageRequest.of(page, size, Sort.by(DESC, "occurredAt").and(Sort.by(DESC, "id"))))`. — `audit/application/AdminAuditQueryService.java` — FR-010, FR-012, FR-013, FR-015; research R9, R11; depende de T007, T009
- [X] T011 [P] [CODE] Crear en `audit.web`: `PageParams` y `PageResponse` copiados de `api/identity/web/` (mismos límites: `size` 1–100 con `@Max(100)` → 400, por defecto 20; `page` 0–1 000 000); `record AuditEntrySearchParams(@Nullable AuditChangeType changeType, @Nullable UUID actorId, @Nullable AuditResourceType resourceType, @Nullable UUID resourceId, @Nullable @DateTimeFormat(iso = DATE_TIME) Instant from, @Nullable @DateTimeFormat(iso = DATE_TIME) Instant to)` con `toFilter()`; `record AdminAuditEntryResponse(UUID id, AuditChangeType changeType, Actor actor, Resource resource, @Nullable String previousValue, String newValue, @Nullable String reason, @Nullable String note, @Nullable String refundReference, Instant occurredAt)` con records anidados `Actor(UUID id, String email)` y `Resource(AuditResourceType type, UUID id)`; `AdminAuditEntryMapper` (MapStruct). — `audit/web/PageParams.java`, `audit/web/PageResponse.java`, `audit/web/AuditEntrySearchParams.java`, `audit/web/AdminAuditEntryResponse.java`, `audit/web/AdminAuditEntryMapper.java` — FR-012, FR-013; contrato `AdminAuditEntryResponse`; depende de T005
- [X] T012 [CODE] Crear `AdminAuditController` (`@RestController @RequestMapping("/api/v1/admin/audit-entries")`): solo `@GetMapping` con `@Valid AuditEntrySearchParams` y `@Valid PageParams` → `PageResponse<AdminAuditEntryResponse>`; `operationId = adminListAuditEntries` y tag `Admin Audit` en anotaciones springdoc; ninguna otra operación HTTP (FR-009). — `audit/web/AdminAuditController.java` — FR-009, FR-010, FR-012–FR-015; contrato; depende de T010, T011

### Soporte de tests

- [X] T013 [TEST] Crear `AuditTestClient` (consulta `GET /api/v1/admin/audit-entries` con un token y parámetros, devuelve el cuerpo deserializado) y `AuditTestData` (`JdbcTemplate`: `insert(type, actorId, actorEmail, resourceType, resourceId, previous, current, reason, note, refundReference, occurredAt)` para escenarios de consulta, e `insertMany(int n, UUID actorId, UUID resourceId)` con `generate_series` para rendimiento). — `taudit/support/AuditTestClient.java`, `taudit/support/AuditTestData.java` — research R10; depende de T003, T012

**Checkpoint**: `./mvnw verify` en verde: T002 y T004 pasan; `ModularityTests` sin violaciones;
`GET /api/v1/admin/audit-entries` con token `ADMIN` → 200 con página vacía.

---

## Phase 3: User Story 1 - Saber quién cambió un precio (Priority: P1) 🎯 MVP

**Goal**: cada creación de producto y cada reemplazo que cambia el precio deja una entrada
`PRODUCT_PRICE` con autor, instante, anterior y nuevo.

**Independent Test**: un administrador cambia el precio de un producto; otro consulta la auditoría
filtrando por ese producto y ve la entrada con autor, fecha, anterior y nuevo.

### Tests for User Story 1

- [X] T014 [TEST] [US1] Crear `AdminAuditPriceIT` (dos administradores con `TestTokens.token(uuid, List.of("ADMIN"), email)`, productos propios vía `POST /api/v1/admin/products`): (1) US1-1: reemplazo 12990 → 14990 → una entrada `PRODUCT_PRICE`, `resource {PRODUCT, id}`, `actor` = id y correo del token, `previousValue "12990 CLP"`, `newValue "14990 CLP"`, `occurredAt` entre el antes y el después de la petición; consultada con el token del **otro** administrador; (2) US1-2: creación con 9990 → entrada con `previousValue null` y `newValue "9990 CLP"`; (3) US1-3: reemplazo cambiando solo título/descripción → ninguna entrada nueva; (4) US1-4: reemplazo con versión desactualizada → 409 y ninguna entrada nueva; (5) Edge Case concurrencia: dos reemplazos de precio en paralelo con la misma versión → uno 200 y uno 409, una sola entrada nueva cuyo `previousValue` es el precio que había; (6) Edge Case producto borrado: tras `DELETE` del producto, sus entradas siguen saliendo al filtrar por su id; (7) sin claim `email` → 401 y ninguna entrada. Debe fallar hasta T019. — `taudit/AdminAuditPriceIT.java` — US1-1…US1-4; FR-001, FR-001a, FR-003, FR-005, FR-006; Edge Cases
- [X] T015 [P] [TEST] [US1] Crear `ProductPriceChangedTests` (sin Spring): `NullPointerException` con `productId`, `newPrice`, `currency`, `changedBy`, `changedByEmail` u `occurredAt` nulos; `IllegalArgumentException` si `previousPrice` y `newPrice` son iguales por `compareTo` (12990 y 12990.0) o si `changedByEmail` está en blanco; `previousPrice` nulo aceptado. — `tapi/catalog/ProductPriceChangedTests.java` — FR-005; research R3; Constitución II

### Implementation for User Story 1

- [X] T016 [P] [CODE] [US1] Crear evento público `record ProductPriceChanged(UUID productId, @Nullable BigDecimal previousPrice, BigDecimal newPrice, String currency, UUID changedBy, String changedByEmail, Instant occurredAt)` en el paquete raíz `catalog` con el constructor compacto de T015. Javadoc: se publica dentro de la transacción del cambio; solo cambios administrativos. — `api/catalog/ProductPriceChanged.java` — FR-001, FR-001a, FR-005; research R3
- [X] T017 [CODE] [US1] Crear `record ProductAdmin(UUID id, String email)` en `catalog.application`. **Modifica (004)** `ProductAdminService`: `create(ProductCommand, ProductAdmin by)` publica `ProductPriceChanged(id, null, price, Money.CURRENCY, by.id(), by.email(), now)` junto a `ProductCreated` (sin cambiar `ProductCreated`); `replace(UUID, long, ProductCommand, ProductAdmin by)` guarda el precio anterior antes de aplicar el comando y publica solo si `!previous.equals(newPrice)`, **después** de las dos comprobaciones de versión (`:101-103`, `:112`). `changeStatus` y `delete` no cambian (FR-002). Actualizar los tests unitarios de catálogo que llamen a `create`/`replace`. — `api/catalog/application/ProductAdmin.java`, `api/catalog/application/ProductAdminService.java`, tests de `tapi/catalog/` afectados — FR-001, FR-001a, FR-002, FR-005, FR-006; research R4, R5; depende de T016
- [X] T018 [CODE] [US1] **Modifica (004)** `AdminProductController`: `POST` y `PUT /{id}` reciben `@AuthenticationPrincipal Jwt jwt` y construyen `ProductAdmin(UUID.fromString(sub), email)`; sin claim `email` → 401 con una `CatalogAdminTokenException` nueva en `catalog.web` (mismo tipo de problema y detalle que `api/inventory/web/AdminTokenException.java`). **Modifica (004)** los IT de catálogo que hacen `POST`/`PUT` administrativos para usar `TestTokens.token(subject, roles, email)`. — `api/catalog/web/AdminProductController.java`, `api/catalog/web/CatalogAdminTokenException.java`, IT de `tapi/catalog/` afectados — FR-003; research R4; Constitución V; depende de T017
- [X] T019 [CODE] [US1] En `AdminAuditRecorder`: `@EventListener void on(ProductPriceChanged e)` → `save(PRODUCT_PRICE, e.changedBy(), e.changedByEmail(), e.productId(), format(e.previousPrice()), format(e.newPrice()), AuditContext.NONE, e.occurredAt())` con `format = amount.toPlainString() + " " + currency` (nulo → nulo). — `audit/application/AdminAuditRecorder.java` — FR-001, FR-001a, FR-007; research R8; depende de T008, T016

**Checkpoint**: T014 y T015 pasan; IT de catálogo 004 en verde.

---

## Phase 4: User Story 2 - Saber quién cambió el rol o el estado de una cuenta (Priority: P1)

**Goal**: cada cambio de rol y cada bloqueo o desbloqueo efectivo deja una entrada con autor,
anterior y nuevo.

**Independent Test**: un administrador promueve una cuenta a `ADMIN`; la auditoría filtrada por esa
cuenta muestra la entrada con autor, rol anterior y nuevo.

### Tests for User Story 2

- [X] T020 [TEST] [US2] Crear `AdminAuditAccountIT` (login real con `IdentityTestClient.registerAdminAndLogin()`, cuentas objetivo registradas con `IdentityTestClient`): (1) US2-1: `PUT /api/v1/admin/users/{id}/role` `CUSTOMER` → `ADMIN` → entrada `ACCOUNT_ROLE`, `resource {ACCOUNT, id}`, actor con id y correo del administrador, `"CUSTOMER"` → `"ADMIN"`; (2) US2-2: asignar el mismo rol → ninguna entrada; (3) US2-3: bloquear → `ACCOUNT_STATUS` `"ENABLED"` → `"BLOCKED"`; desbloquear → `"BLOCKED"` → `"ENABLED"`; bloquear una ya bloqueada → ninguna entrada nueva; (4) Edge Case autor que pierde su rol: tras bloquear al administrador autor A por otro administrador B, las entradas previas de A siguen con su `actor.email` original; (5) Edge Case propia cuenta: el intento sobre la propia cuenta responde 409 `self-administration` (regla de 010) y no deja entrada. Debe fallar hasta T024. — `taudit/AdminAuditAccountIT.java` — US2-1…US2-3; FR-001, FR-003, FR-005, FR-006; Edge Cases

### Implementation for User Story 2

- [X] T021 [TEST] [US2] **Modifica (010)** `UserAdministrationTests` (6): `UserStatusChanged` y `UserRoleChanged` rechazan además `changedByEmail` nulo (`NullPointerException`) o en blanco (`IllegalArgumentException`). Debe no compilar hasta T022. — `tapi/identity/domain/UserAdministrationTests.java` — FR-003; research R3, R4
- [X] T022 [CODE] [US2] **Modifica (010)** `UserStatusChanged` y `UserRoleChanged`: nuevo componente `String changedByEmail` después de `changedBy` (validado como en T021). Actualizar todos los constructores en código y tests (`AdminEventRecorder` y asserts de eventos en `tapi/identity/`). — `api/identity/UserStatusChanged.java`, `api/identity/UserRoleChanged.java`, `tapi/identity/support/AdminEventRecorder.java`, tests de `tapi/identity/` afectados — FR-003; research R3; depende de T021
- [X] T023 [CODE] [US2] **Modifica (002/010)** `CurrentUser`: añade `static String email(Jwt jwt)` (claim `email`; ausente o en blanco → 401 `ProblemDetail` con una `IdentityAdminTokenException` nueva en `identity.web`, mismo tipo de problema y detalle que `api/inventory/web/AdminTokenException.java`). **Modifica (010)** `AdminUserController` y `UserAdministrationService.changeStatus`/`changeRole`: reciben y pasan el correo del actor al construir los eventos. Sin cambios en respuestas HTTP. — `api/identity/web/CurrentUser.java`, `api/identity/web/AdminUserController.java`, `api/identity/application/UserAdministrationService.java` — FR-003; research R4; Constitución V; depende de T022
- [X] T024 [CODE] [US2] En `AdminAuditRecorder`: `@EventListener on(UserRoleChanged e)` → `ACCOUNT_ROLE` con `e.previous().name()` → `e.current().name()`; `@EventListener on(UserStatusChanged e)` → `ACCOUNT_STATUS` igual; recurso `e.userId()`, autor `e.changedBy()`/`e.changedByEmail()`, `AuditContext.NONE`. — `audit/application/AdminAuditRecorder.java` — FR-001, FR-007; research R8; depende de T008, T022

**Checkpoint**: T020 y T021 pasan; IT de 010 (`UserAdministrationIT`, `UserAdministrationSecurityIT`,
`UserAdministrationConcurrencyIT`) en verde.

---

## Phase 5: User Story 3 - Revisar la actividad administrativa en una sola vista (Priority: P2)

**Goal**: ajustes de stock y cambios administrativos de estado de orden también quedan registrados,
y la consulta transversal filtra, ordena y pagina.

**Independent Test**: tras un ajuste de stock, un envío, un cambio de precio y un cambio de rol de
distintos administradores, la consulta sin filtros los lista en orden cronológico inverso y cada
filtro devuelve solo los suyos.

### Tests for User Story 3

- [X] T025 [TEST] [US3] Crear `AdminAuditActivityIT` (datos con `InventoryTestData`, `OrderTestData`/`OrderClient`, `CatalogTestData`): (1) US3-1: ajuste −2 `LOSS` con nota → `STOCK_ADJUSTMENT`, `resource {PRODUCT, id}`, cantidades anterior/nueva en texto, `reason "LOSS"`, `note`; (2) Edge Case filtro por producto: devuelve juntos su `PRODUCT_PRICE` de creación y su `STOCK_ADJUSTMENT`; (3) US3-2: orden `PAID` → `SHIPPED` con nota → `ORDER_STATUS`, `resource {ORDER, id}`, `"PAID"` → `"SHIPPED"`, `note`, `refundReference null`; y `SHIPPED` → `DELIVERED`; (4) US3-3: cancelación administrativa de una orden `PAID` → `"PAID"` → `"CANCELLED"` con `refundReference` igual a la `gateway_reference` del reembolso (prefijo `sim_`), y **ninguna** entrada `STOCK_ADJUSTMENT` por la liberación (FR-008); cancelación de una `PENDING` → sin `refundReference`; (5) FR-008: reserva de stock al crear una orden, cancelación por el cliente, expiración y pago aprobado no generan ninguna entrada para esa orden ni su producto; (6) FR-006: transición no permitida (409 de 008) → ninguna entrada. Debe fallar hasta T030. — `taudit/AdminAuditActivityIT.java` — US3-1…US3-3; FR-001, FR-004, FR-006, FR-008; Edge Cases
- [X] T026 [TEST] [US3] Crear `AdminAuditQueryIT` (entradas insertadas con `AuditTestData`, con `actorId` y recursos aleatorios propios): (1) US3-4: entradas de dos autores en tres días; filtro `actorId` + `from`/`to` → solo las del autor dentro del rango, `occurredAt` descendente; `from` inclusivo y `to` exclusivo; (2) cada filtro por separado (`changeType`, `actorId`, `resourceType`+`resourceId`) y combinados; (3) a igual `occurredAt`, orden por `id` descendente; (4) US3-5: `size=2` → páginas con `page.totalElements` y `page.totalPages` correctos; `size=101` → 400; (5) FR-014: `from` posterior o igual a `to` → 400 con `type` `urn:mangateca:problem:invalid-audit-filter`; `resourceId` sin `resourceType` y `resourceType` sin `resourceId` → 400 con el mismo tipo; `changeType=FOO` → 400; (6) FR-015 / Edge Case: `resourceType=ACCOUNT&resourceId=<uuid inexistente>` y `actorId=<uuid sin entradas>` → 200 con `content` vacío. — `taudit/AdminAuditQueryIT.java` — US3-4, US3-5; FR-012–FR-015; Edge Cases
- [X] T027 [P] [TEST] [US3] Crear `AdminAuditPerformanceIT`: `AuditTestData.insertMany(100_000, ...)` con varios actores y recursos propios; para sin filtros, `actorId`, `resourceType`+`resourceId`, `changeType` y `actorId`+`from`/`to`, la petición HTTP de la primera página tarda menos de 1 s (medida tras una petición de calentamiento). — `taudit/AdminAuditPerformanceIT.java` — SC-003; research R10
- [X] T028 [P] [TEST] [US3] Crear `StockAdjustedTests` y `OrderStatusChangedByAdminTests` (sin Spring): nulos obligatorios → `NullPointerException`; `previousQuantity == newQuantity`, `previousStatus.equals(newStatus)`, estado/motivo/correo en blanco → `IllegalArgumentException`; `note`/`refundReference` nulos aceptados. — `tapi/inventory/StockAdjustedTests.java`, `tapi/order/OrderStatusChangedByAdminTests.java` — FR-005; research R3

### Implementation for User Story 3

- [X] T029 [P] [CODE] [US3] Crear evento público `record StockAdjusted(UUID productId, int previousQuantity, int newQuantity, String reason, @Nullable String note, UUID changedBy, String changedByEmail, Instant occurredAt)` en el paquete raíz `inventory` (constructor compacto de T028). **Modifica (005)** `StockAdjustmentService.adjust`: tras `saveAndFlush(movement)` publica `StockAdjusted(productId, movement.getQuantityAfter() - movement.getDelta(), movement.getQuantityAfter(), reason.name(), note, by.id(), by.email(), movement.getCreatedAt())` (getters Lombok de la entidad). `InventoryReservations` **no** publica (FR-008). — `api/inventory/StockAdjusted.java`, `api/inventory/application/StockAdjustmentService.java` — FR-001, FR-004, FR-008; research R3, R6
- [X] T030 [P] [CODE] [US3] Crear evento público `record OrderStatusChangedByAdmin(UUID orderId, String previousStatus, String newStatus, @Nullable String note, @Nullable String refundReference, UUID changedBy, String changedByEmail, Instant occurredAt)` en el paquete raíz `order` (constructor compacto de T028). **Modifica (008)** `AdminOrderService`: `advance` y `cancel` publican tras aplicar la transición, con el estado anterior capturado antes de la transición, la nota del comando y, en `cancel` de una orden `PAID`, la `gateway_reference` del `Refund` creado (`null` si no hubo reembolso); con `OrderStatusConflictException` no se publica. `OrderCancellationService` **no** publica (FR-008). — `api/order/OrderStatusChangedByAdmin.java`, `api/order/application/AdminOrderService.java` — FR-001, FR-004, FR-006, FR-008; research R3, R5, R6
- [X] T031 [CODE] [US3] En `AdminAuditRecorder`: `@EventListener on(StockAdjusted e)` → `STOCK_ADJUSTMENT`, valores `String.valueOf(previousQuantity/newQuantity)`, `AuditContext(e.reason(), e.note(), null)`; `@EventListener on(OrderStatusChangedByAdmin e)` → `ORDER_STATUS`, `AuditContext(null, e.note(), e.refundReference())`. — `audit/application/AdminAuditRecorder.java` — FR-001, FR-004, FR-007; research R8; depende de T008, T029, T030

**Checkpoint**: T025–T028 pasan; IT de 005 y 008 en verde.

---

## Phase 6: User Story 4 - Confiar en que la auditoría no se altera (Priority: P2)

**Goal**: la auditoría no se puede editar ni borrar, solo la leen administradores y ningún cambio
queda aplicado sin su entrada.

**Independent Test**: no existe operación de escritura; si el registro falla, el cambio no se aplica.

### Tests for User Story 4

- [X] T032 [TEST] [US4] Crear `AdminAuditAtomicityIT`: añade con JDBC `ALTER TABLE admin_audit_entries ADD CONSTRAINT admin_audit_entries_test_block_ck CHECK (false) NOT VALID` y lo elimina en `finally`/`@AfterEach` (fallo real de BD, sin mocks); con el bloqueo activo: (1) `PUT` de producto cambiando el precio → 5xx `ProblemDetail`, y el producto conserva precio y versión; (2) cambio de rol → error, la cuenta conserva su rol; (3) ajuste de stock → error, cantidad y movimientos intactos; (4) envío de orden → error, la orden sigue `PAID` y sin nueva fila de historial. Marcar la clase con `@Isolated` o equivalente si la suite corre IT en paralelo. — `taudit/AdminAuditAtomicityIT.java` — US4-2; FR-007; SC-001
- [X] T033 [TEST] [US4] Crear `AdminAuditSecurityIT`: (1) US4-3: `GET /api/v1/admin/audit-entries` sin token → 401 `ProblemDetail`; con token `CUSTOMER` → 403; (2) US4-1: `POST`, `PUT`, `PATCH` y `DELETE` sobre `/api/v1/admin/audit-entries` y `/api/v1/admin/audit-entries/{id}` con token `ADMIN`: sobre la colección → 405 `ProblemDetail`; sobre `/{id}` → 404 `ProblemDetail` (no existe ninguna ruta por id); en ambos casos la entrada existente no cambia; (3) `AdminAuditEntryRepository` no declara ningún método `delete*` ni `saveAll` (reflexión); (4) con `OutputCaptureExtension`: tras registrar y consultar entradas, los logs no contienen la nota ni el correo de las entradas. — `taudit/AdminAuditSecurityIT.java` — US4-1, US4-3; FR-009, FR-010, FR-011; SC-004; Constitución V, VI.3

**Checkpoint**: T032 y T033 pasan sin cambios de código (las propiedades vienen de Phase 2 y de
US1–US3); si fallan, se corrige el código de esas fases.

---

## Phase 7: Datos semilla (CLAUDE.md, desde 011)

**Purpose**: la semilla local muestra los cinco tipos de cambio (FR-016, SC-005).

- [X] T034 [SEED] Crear `V6__admin_audit.sql` tras leer `docs/seed-data.md` y `db/seed/V2__catalog.sql`, `V3__accounts.sql`, `V4__orders_and_inventory.sql`: inserta en `admin_audit_entries` (ids con el patrón `5eed0000-EEEE-4000-8000-NNNN…` y un código de entidad nuevo libre, p. ej. `0010`) al menos: `PRODUCT_PRICE` de creación (anterior nulo) para varios productos y un cambio de precio posterior coherente con el precio actual de la semilla; un `STOCK_ADJUSTMENT` por cada movimiento manual (`RESTOCK`/`CORRECTION`/`LOSS`) de `V4` con su autor, cantidades, motivo y nota; un `ORDER_STATUS` por cada transición administrativa de `V4` (con la `gateway_reference` del reembolso cuando la orden estaba pagada); al menos un `ACCOUNT_ROLE` y un `ACCOUNT_STATUS` coherentes con los roles y estados de `V3`; al menos dos administradores autores (`operaciones@mangateca.com` y otro `ADMIN` de `V3`) e instantes repartidos en varios días. **Instantes**: `occurred_at` de cada `STOCK_ADJUSTMENT` = `created_at` de su movimiento; de cada `ORDER_STATUS` = `changed_at` de su fila de historial; de cada `PRODUCT_PRICE` de creación = `created_at` del producto; el resto con `now() - interval '…'` como las demás versiones de la semilla, nunca en el futuro. Termina con `SELECT seed.assert_invariants();`. Semilla V1–V5 intactas. — `src/main/resources/db/seed/V6__admin_audit.sql` — FR-016; SC-005; research R12; depende de T003
- [X] T035 [TEST] **Modifica (011)** `SeedDataIT`: la semilla V6 se aplica; hay al menos una entrada de cada uno de los 5 tipos; al menos 2 `actor_id` distintos y 2 fechas distintas; cada `STOCK_ADJUSTMENT` coincide (producto, cantidad final, motivo, nota) con un movimiento manual de `stock_movements`; cada `ORDER_STATUS` coincide con una fila de historial administrativo de su orden. En ambos casos coincide también el instante (`occurred_at` = `created_at` del movimiento / `changed_at` del historial); ninguna entrada tiene `occurred_at` posterior a `now()`. — `tapi/platform/seed/SeedDataIT.java` — FR-016; SC-005; depende de T034
- [X] T036 [DOC] **Modifica (011)** `docs/seed-data.md`: sección «Auditoría» con la tabla de entradas semilla (tipo, recurso, autor, anterior → nuevo, fecha) y el código de entidad nuevo en la tabla de códigos. — `docs/seed-data.md` — FR-016; CLAUDE.md

---

## Phase 8: Polish & Cross-Cutting Concerns

- [X] T037 [DOC] Contrastar `/v3/api-docs` con [contracts/admin-audit-entries.yaml](contracts/admin-audit-entries.yaml): 1 operación, `operationId`, parámetros, códigos de estado y `required` de `AdminAuditEntryResponse`; corregir anotaciones springdoc (no el contrato) ante discrepancias, salvo error real del contrato, que se anota en «Notas de implementación». — `audit/web/AdminAuditController.java`, `specs/019-admin-audit-log/contracts/admin-audit-entries.yaml` — DoD OpenAPI
- [X] T038 [DOC] Ejecutar [quickstart.md](quickstart.md) §1 (`./mvnw verify` sin advertencias, carga completa de la semilla incluida) y §3 pasos 1–14; marcar tareas completadas y anotar desviaciones. — `specs/019-admin-audit-log/tasks.md` — SC-001–SC-005; CLAUDE.md (semilla antes del commit)

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 1 (T001)
   └─▶ Phase 2 Foundational (T002–T013)
          ├─▶ Phase 3 US1 precio (T014–T019)  🎯 MVP
          ├─▶ Phase 4 US2 cuentas (T020–T024)
          └─▶ Phase 5 US3 stock, órdenes y consulta (T025–T031)
                 (US1, US2 y US3 son independientes entre sí; solo comparten AdminAuditRecorder)
                        └─▶ Phase 6 US4 (T032–T033)   (necesita US1–US3 para probar cada productor)
                               └─▶ Phase 7 Semilla (T034–T036)
                                      └─▶ Phase 8 Polish (T037–T038)
```

`AdminAuditRecorder` (T019, T024, T031) es el único archivo compartido entre US1–US3: si se
implementan en paralelo, esas tres tareas se aplican en serie.

### Dentro de cada fase

- Phase 2: T002 → T003; T004 → (T005, T006); T003 + T005 → T006 → T007 → T008; T009 → T010;
  T005 → T011; (T010, T011) → T012 → T013.
- US1: (T014, T015) → T016 → T017 → T018; (T008, T016) → T019.
- US2: T020; T021 → T022 → T023; (T008, T022) → T024.
- US3: (T025, T026, T027, T028) → (T029, T030) → T031.
- US4: T032 y T033 tras US1–US3.
- Semilla: T034 → T035; T036 en paralelo con T035.

## Parallel Opportunities (por fase)

- Phase 2: T005 junto con T004; T011 junto con T009/T010.
- US1: T015 y T016.
- US3: T027 y T028 en paralelo con T025/T026; T029 y T030 (módulos distintos).
- Entre historias: US1, US2 y US3 en paralelo salvo sus tareas sobre `AdminAuditRecorder`.

### Parallel Example: User Story 3

```text
Tras T025–T028:
  T029 StockAdjusted + StockAdjustmentService           (api/inventory/…)
  T030 OrderStatusChangedByAdmin + AdminOrderService    (api/order/…)
Después:
  T031 oyentes de stock y orden                         (audit/application/AdminAuditRecorder.java)
```

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T017, T019, T022–T024, T029–T031 | T014, T020, T025 |
| FR-001a | T017, T019 | T014 (2) |
| FR-002 | T017 (sin cambios en `changeStatus`/`delete`) | T014 (3) |
| FR-003 | T003, T006, T018, T022, T023 | T002, T004, T014, T020 |
| FR-003a | T003, T005, T006 | T002, T004 |
| FR-004 | T006, T029–T031 | T004, T025 |
| FR-005 | T003, T006, T016, T017, T022, T029, T030 | T002, T004, T014 (3), T015, T020 (2)(3), T028 |
| FR-006 | T017, T030 | T014 (4)(5), T020 (5), T025 (6) |
| FR-007 | T008 y oyentes | T032 |
| FR-008 | T029, T030 (sin publicar desde reservas ni cancelación del cliente) | T025 (4)(5) |
| FR-009 | T006, T007, T012 | T033 |
| FR-010 | T010, T012 | T033 |
| FR-011 | T008 | T033 (4) |
| FR-012 | T010–T012 | T026 |
| FR-013 | T007, T009, T011 | T026 |
| FR-014 | T009 | T026 (5) |
| FR-015 | T010 | T026 (6) |
| FR-016 | T034, T036 | T035 |

SC-002 (responder en menos de 30 s) es de experiencia de usuario: lo cubre la consulta filtrada por
recurso de T014 (1) y T020 (1); no requiere tarea propia.

## Trazabilidad escenarios → tests

| Escenario | Test |
|-----------|------|
| US1-1 … US1-4 | T014 (1)–(4) |
| US2-1 … US2-3 | T020 (1)–(3) |
| US3-1 … US3-3 | T025 (1), (3), (4) |
| US3-4, US3-5 | T026 (1), (4) |
| US4-1 | T033 (2), (3) |
| US4-2 | T032 |
| US4-3 | T033 (1) |
| Edge Cases: sin efecto, sistema, concurrencia, autor que pierde rol, recurso inexistente, rango invertido, propia cuenta, liberación de stock, filtro por producto, producto borrado | T014 (3), T020 (2)(3), T025 (5), T014 (5), T020 (4), T026 (6), T026 (5), T020 (5), T025 (4), T025 (2), T014 (6) |

## Implementation Strategy

### MVP (Setup + Foundational + US1)

Phase 1–3: los cambios de precio, el hueco más grave, quedan registrados y consultables.

### Entrega incremental

1. Setup + Foundational → `./mvnw verify` (001–016 en verde, consulta vacía).
2. US1 → precios.
3. US2 → roles y estado de cuentas.
4. US3 → stock, órdenes y vista transversal con filtros.
5. US4 → atomicidad y seguridad verificadas.
6. Semilla + Polish.

## Notes

- Commits sugeridos (agrupados por fase, Conventional Commits con IDs):
  1. `feat(audit): add admin audit module, table and query endpoint (T001–T013)`
  2. `feat(audit): record price, role and account status changes (T014–T024)`
  3. `feat(audit): record stock adjustments and admin order transitions (T025–T033)`
  4. `feat(seed): add admin audit seed scenarios (T034–T038)`
- El commit 2 cambia los eventos públicos de `identity` y la autenticación del autor en catálogo:
  revisarlo como unidad propia.

## Notas de implementación (desviaciones)

- **T007**: Spring Data enlaza `findAll(Specification, Pageable)` declarado en un `Repository` simple; no hizo
  falta `JpaSpecificationExecutor` (lo prueba `AdminAuditQueryIT`).
- **T026** se escribió en la fase 2 (solo necesita la consulta de la fase 2) y se marca en US3.
- **T018**: además de `TestTokens.token(subject, roles, email)`, los IT de catálogo existentes usaban el sujeto
  `"admin-1"`, que no es un UUID; pasaron a un UUID fijo (`AdminPublicVisibilityIT`, `AdminSecurityIT`,
  `ProductConcurrencyIT`, `ProductAdminIT`). También cambiaron las llamadas directas a `ProductAdminService.create`
  en `StockLevelInitializerIT` y `EventRepublicationIT`.
- **T023**: los cuerpos de `PUT /admin/users/{id}/role` y `/status` usan los campos `role` y `status`.
- **T032**: no se marcó `@Isolated`; la suite no ejecuta los IT en paralelo.
- **T034**: se audita todo movimiento de stock con administrador (los 20 ajustes explícitos y las reposiciones
  «Stock inicial»), que es la regla de `StockMovement` para un ajuste manual; `SeedDataIT` compara solo filas con
  el patrón de id de la semilla, porque otros tests de esa clase modifican órdenes por la API.
- **T037**: `docs/api/openapi.json` (011) se regeneró con `-Dmangateca.openapi.update=true` porque
  `OpenApiContractIT` compara el documento publicado con esa copia; no figuraba en la tabla de archivos del plan.
  Las anotaciones de `AdminAuditEntryResponse` declaran ahora los `required` del contrato.
- **T038**: `./mvnw verify` en verde (1825 tests, 0 fallos, sin advertencias del compilador). Los pasos 1–14 de
  quickstart §3 están cubiertos por los IT (`AdminAuditPriceIT`, `AdminAuditAccountIT`, `AdminAuditActivityIT`,
  `AdminAuditQueryIT`, `AdminAuditSecurityIT`, `SeedDataIT`); no se repitieron a mano contra una instancia `dev`.
  El primer `verify` falló en 4 tests ajenos por el mismo motivo (tokens sin `email` en `ObservabilityTestSupport`) y
  por la lista de tablas de `FlywayMigrationIT`; ambos se actualizaron.
- Revisión `spec-reviewer`: sin bloqueantes. Se añadieron los tests de 401 sin claim `email` para `PUT /admin/products`
  y para rol/estado de cuentas, y se quitó `PageParams.toPageRequest()` (sin uso). Pendiente como trade-off
  aceptado: la pasarela de pago simulada reembolsa antes de que se registre la entrada, y los tres
  `*AdminTokenException` son copias por aislamiento de módulos.
- **T039**: quickstart §2–§3 ejecutado contra la app real (perfil `dev`, base nueva con la semilla V1–V6, 0 errores
  de arranque): los 14 pasos pasan. La base de Compose habitual (`proyecto-mangateca-backend-postgres-1`) ya tenía
  datos de uso previo y V6 de la semilla falló en la invariante `order-stock` de una orden de V4 (la orden pendiente
  vence y la app la cancela con su liberación de stock). Es el comportamiento documentado de la 011 (una versión
  nueva sobre datos modificados exige recrear la base: `docker compose down -v`), no un defecto de V6; la prueba se
  hizo con un Postgres desechable en otro puerto, ya eliminado. En esa base habitual el arranque fallido sí dejó
  aplicada la migración de esquema V11 (la semilla V6 se revirtió).

## Phase 9: Convergence

- [X] T039 Ejecutar quickstart §2 (arranque con semilla, perfil `dev`) y los pasos 1–14 de §3 contra esa instancia real, y anotar en «Notas de implementación» cualquier desviación respecto del resultado esperado per T038 / quickstart §3 (partial)
