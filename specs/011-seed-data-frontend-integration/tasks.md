---
description: "Task list for 011-seed-data-frontend-integration"
---

# Tasks: Seed Data & Frontend Integration

**Input**: Design documents from `/specs/011-seed-data-frontend-integration/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/seed-loading.md](contracts/seed-loading.md),
[contracts/cors.md](contracts/cors.md), [contracts/openapi-contract.md](contracts/openapi-contract.md),
[quickstart.md](quickstart.md)

**Constitución**: v5.0.0

## Reglas de esta lista

- **Tests (Principio VI)**: solo los que fija el plan:
  - `SeedDataIT` (nuevo): carga la semilla completa (FR-030), valida invariantes, cobertura de
    estados y paginación por la API (SC-002–SC-007), idempotencia (SC-005), ausencia fuera de `dev`
    (SC-011) y un caso negativo por cada regla de `seed.assert_invariants()` (FR-005).
  - `OpenApiContractIT` (nuevo): desviación del contrato y auditoría de cada operación (SC-008, SC-009).
  - `CorsIT` (existente, se amplía): cabeceras expuestas y `max-age` (SC-010).
  - Sin tests de los scripts SQL fila por fila ni objetivo de cobertura.
- `ModularityTests`, `ApiApplicationTests`, `SchemaDriftIT` y los IT de 001–010 **ya existen**: no se
  genera tarea; corren en cada checkpoint y MUST seguir en verde **sin cambios**. Ninguno define
  `mangateca.seed.enabled`, así que ninguno ve datos semilla (research R2).
- **Test-first**: dentro de cada fase, las tareas `[TEST]` van antes que las que cubren y deben fallar
  (o no compilar) hasta que esa implementación exista.
- **Contexto de `SeedDataIT`**: `@SpringBootTest(webEnvironment = RANDOM_PORT, properties =
  "mangateca.seed.enabled=true")` + `@AutoConfigureRestTestClient` + `@Import(TestcontainersConfiguration.class)`
  + `RestTestClient`; `JdbcTemplate` para las comprobaciones por SQL. Cada contexto tiene su propio
  contenedor (plan «Testing»). `@TestMethodOrder(OrderAnnotation.class)`: primero las lecturas, al
  final los flujos que mutan datos (pagar, enviar, checkout, quitar rol), cada uno sobre registros
  distintos. Los logins usan la contraseña común `Mangateca2026!`.
- **Formato de scripts semilla** (`src/main/resources/db/seed/`), para todas las tareas `[SEED]`:
  - IDs `5eed0000-EEEE-4000-8000-NNNNNNNNNNNN` con el código de entidad de data-model («Códigos de
    entidad»): el `NNNN…` conserva el `id` del JSON del frontend; los registros nuevos empiezan en
    `1001` (productos, usuarios, direcciones, órdenes, carritos, ítems) o son secuenciales (líneas,
    historiales, pagos, reembolsos, movimientos).
  - Fechas `now() - interval '…'` repartidas en los 120 días previos (research R5); `publication_date`
    absoluta. Nunca `CURRENT_DATE` ni literales de fecha para fechas de negocio.
  - Cuentas con `ON CONFLICT DO NOTHING`; todo dato dependiente de una cuenta con
    `INSERT … SELECT … FROM users u WHERE u.id = '<id semilla>'` (o `JOIN users`) para que FR-018
    omita los dependientes (research R3).
  - Cada script termina con `SELECT seed.assert_invariants();`.
  - Nunca se siembran `refresh_tokens`, `event_publication`, `locked_until` ni
    `failed_login_attempts > 0` (data-model).
  - Una versión ya aplicada en una base local no se edita: durante la implementación, tras cambiar un
    script, recrear la base con `docker compose down -v` (research R12).
- **Conversión del JSON** (research R13): los datos se toman **una vez** de
  `../Proyecto-Mangateca/db/*.json` con un script desechable en un directorio temporal fuera del
  repositorio; el script **no** se versiona. Reglas: data-model «Correspondencia con el JSON del
  frontend».
- **Archivos que no se modifican**: `db/migration` V1–V10, `pom.xml`, `CorsProperties`,
  `GlobalExceptionHandler`, `OpenApiConfiguration` (salvo que la auditoría de T033 lo exija sin cambiar
  la ruta ni el esquema bearer), y el comportamiento de cualquier endpoint (spec «Assumptions»).
- **Sin PII en logs**: `SeedDataRunner` registra solo la versión semilla y el número de versiones
  aplicadas; nunca correos, contraseñas ni hashes.

## Format: `- [ ] [ID] [P?] [USn?] [Tipo] Descripción — ruta(s) — requisito / escenario`

- **[P]**: no comparte archivos con otra `[P]` de la misma fase y puede ir en paralelo con ellas una
  vez cumplidas sus dependencias. **Nunca** en tareas que tocan `SeedDataIT` o
  `V1__seed_support.sql`.
- **[USn]**: historia de `spec.md` (US1–US5).
- **Tipo**: `[TEST]`, `[CODE]`, `[SEED]` (script de `db/seed`), `[CONFIG]` o `[DOC]`.
- «**Modifica (00n)**» marca un archivo existente de esa feature.
- Abreviaturas de ruta: `seed/` = `src/main/resources/db/seed/`,
  `main/` = `src/main/java/com/mangateca/api/`, `test/` = `src/test/java/com/mangateca/api/`. Las
  demás rutas son completas desde la raíz del repositorio.

---

## Phase 1: Setup

**Purpose**: ninguno. Sin módulo, dependencia Maven, ADR ni migración de esquema nuevos (plan
«Technical Context»). Flyway y springdoc ya están presentes.

Sin tareas.

---

## Phase 2: Foundational (bloquea US1–US3)

**Purpose**: mecanismo de carga versionada (R1–R3), función de invariantes (R6) y esqueleto de
`SeedDataIT`. Al cerrar la fase, en `dev` se aplica la V1 (sin datos) y fuera de `dev` no existe nada.

**⚠️ CRITICAL**: US1, US2 y US3 no empiezan antes de cerrar esta fase. US4 y US5 no dependen de ella.

- [X] T001 [TEST] Crear `SeedDataIT` (contexto descrito en «Reglas») con: (1) `flyway_seed_history`
  existe, su línea base es `0` y todas las versiones de `classpath:db/seed` figuran con `success =
  true` (FR-001, FR-003); (2) invocar de nuevo `SeedDataRunner.run(...)` dos veces aplica `0`
  versiones y los recuentos de todas las tablas de data-model («Versiones semilla») son idénticos
  antes y después (SC-005, US1-5). El arranque inicial más las dos invocaciones equivalen a los tres
  arranques de SC-005: en cada arranque, lo único que la semilla ejecuta es esta misma migración de
  Flyway; (3) `@Nested` con `@NestedTestConfiguration(OVERRIDE)`, que redeclara
  `@SpringBootTest(properties = "mangateca.seed.enabled=false")` e
  `@Import(TestcontainersConfiguration.class)` para no heredar la propiedad `true` de la clase
  externa (contexto y contenedor propios): no existe el bean
  `SeedDataRunner`, no existen `flyway_seed_history` ni el esquema `seed`, y ninguna tabla tiene un
  `id::text LIKE '5eed0000-%'` (FR-002, SC-011, US1-6); (4) con
  `SeedDataRunner.migrate(dataSource, "classpath:db/seed-faulty", "flyway_seed_faulty_history")`
  (ubicación solo de test, T002) la llamada lanza `IllegalStateException` cuyo mensaje contiene
  `seed invariant test-rule violated by test_table 1` **y** `Recreate the local database with: docker
  compose down -v`, y `flyway_seed_faulty_history` no registra ninguna versión aplicada con éxito (edge case «versión
  nueva incompatible», FR-003a; contracts/seed-loading.md). Debe no compilar hasta T004. —
  `test/platform/seed/SeedDataIT.java` — FR-001–FR-003a, FR-030; SC-005, SC-011; research R1, R2
- [X] T002 [P] [TEST] Crear la ubicación de prueba `db/seed-faulty` con
  `V1__faulty.sql` que ejecuta `DO $$ BEGIN RAISE EXCEPTION 'seed invariant test-rule violated by
  test_table 1'; END $$;`. Usa su propia tabla de historial (`flyway_seed_faulty_history`, parámetro
  de `migrate`) para no interferir con la real. —
  `src/test/resources/db/seed-faulty/V1__faulty.sql` — FR-003a; research R1
- [X] T003 [SEED] Crear `V1__seed_support.sql`: `CREATE SCHEMA seed;` y `CREATE FUNCTION
  seed.assert_invariants() RETURNS void LANGUAGE plpgsql` con **todas** las reglas de data-model
  («Invariantes verificadas por `seed.assert_invariants()`»), cada una como una consulta que busca la
  primera fila ofensora (orden por `id`) y lanza exactamente `RAISE EXCEPTION 'seed invariant % violated
  by % %', '<regla>', '<tabla>', <id>`: `isbn-checksum` (ISBN-10 con `X` y ISBN-13, mismo algoritmo que
  `Isbn`), `email-format`, `password-hash` (`{bcrypt}`), `default-address`, `stock-sum`, `stock-chain`
  (orden `(created_at, id)`), `order-total`, `order-deadline` (`created_at + interval '30 minutes'`,
  `Order.PAYMENT_WINDOW`), `order-history` (transiciones de `OrderStatus.canTransitionTo` más la
  cancelación administrativa de `PAID`; primera fila `PENDING_PAYMENT` en `created_at`; último paso =
  `status`/`cancellation_reason`), `order-payment`, `order-refund`, `order-customer`, `order-stock` y
  `admin-actor`. Termina con `SELECT seed.assert_invariants();` (sobre tablas vacías no lanza). No
  repite lo que ya cubren restricciones de la BD (lista en data-model). — `seed/V1__seed_support.sql` —
  FR-005; research R6
- [X] T004 [CODE] Crear `SeedDataRunner` (`@Component`, `implements ApplicationRunner`,
  `@ConditionalOnBooleanProperty("mangateca.seed.enabled")`,
  `@Order(Ordered.LOWEST_PRECEDENCE)`; recibe `DataSource`): `run` llama a `migrate(dataSource,
  "classpath:db/seed", "flyway_seed_history")`; `static` package-private `migrate(DataSource, String
  location, String table)` construye `Flyway.configure().dataSource(ds).locations(location)
  .table(table).baselineOnMigrate(true).baselineVersion("0").group(true).validateOnMigrate(true)
  .cleanDisabled(true).load().migrate()`; **no** se registra como bean `Flyway` (desactivaría la
  migración del esquema, research R1). Captura `FlywayException` y relanza `IllegalStateException(
  e.getMessage() + System.lineSeparator() + "Recreate the local database with: docker compose down
  -v", e)`. Log `INFO` único: versión semilla actual, `migrationsExecuted` y duración en ms (objetivo
  del plan: < 5 s en el primer arranque). ~30 líneas, sin
  interfaces (VII). — `main/platform/seed/SeedDataRunner.java` — FR-001–FR-003a; research R1–R3;
  contracts/seed-loading.md; depende de T003
- [X] T005 [P] [CODE] **Modifica (002)** `BootstrapAdminRunner`: añadir `@Order(0)` (con su import)
  para que el administrador configurado se cree antes que la semilla (FR-018). Sin otros cambios. —
  `main/identity/application/BootstrapAdminRunner.java` — FR-018; US2-5; research R3
- [X] T006 [P] [CONFIG] **Modifica (001)** `application-dev.yaml`: añadir `mangateca.seed.enabled:
  true`. La propiedad **no** se añade a `application.yaml` ni a `application-test.yaml`. —
  `src/main/resources/application-dev.yaml` — FR-001, FR-002; research R2
- [X] T007 [TEST] **Modifica** `SeedDataIT`: `@Nested InvariantRules` con un caso por regla de T003
  (14 casos): dentro de una transacción con `TransactionTemplate` + `setRollbackOnly()`, insertar o
  alterar la mínima fila ofensora (p. ej. un ISBN-13 con dígito verificador incorrecto; un
  `stock_levels.quantity` distinto de `Σ delta`; un `orders.total` distinto de `Σ subtotal`) y
  ejecutar `SELECT seed.assert_invariants()`; esperar una excepción cuyo mensaje es exactamente
  `seed invariant <regla> violated by <tabla> <id>`. Sin datos semilla previos: los casos crean sus
  propias filas con IDs fuera del patrón `5eed0000-`. — `test/platform/seed/SeedDataIT.java` —
  FR-005; Edge Cases (datos que violan una invariante); research R6; depende de T003

**Checkpoint**: `./mvnw verify` en verde con T001–T007; `ModularityTests` sin violaciones
(`SeedDataRunner` en `platform` no importa tipos de otros módulos); 001–010 sin cambios.

---

## Phase 3: User Story 1 - Catálogo de demostración en local (Priority: P1) 🎯 MVP

**Goal**: el catálogo público y el de administración muestran los títulos del JSON del frontend con
editorial, autores, géneros y serie, y cada estado de publicación tiene ejemplo.

**Independent Test**: arrancar con base vacía y consultar `/api/v1/products`: aparecen los 44
títulos activos, los tres tipos y una serie de varios volúmenes. US1-4 necesita datos de fases
posteriores: los estados `DRAFT`/`UNPUBLISHED` vistos por el administrador necesitan la cuenta
`admin@mangateca.com` (V3), así que se verifican en US2 (T010 (6)); el stock agotado/bajo/holgado
necesita los movimientos de V4, así que se verifica en US3 (T012 (8)).

### Tests for User Story 1

- [X] T008 [US1] [TEST] **Modifica** `SeedDataIT` (lecturas, `@Order` bajo): (1) `GET
  /api/v1/products` con `size=100` devuelve exactamente los 44 títulos activos del JSON del frontend
  (lista fija en el test, research R6; SC-002, US1-1); (2) la ficha de «Berserk, Vol. 1» muestra
  editorial, autor, géneros, serie «Berserk» con número de volumen, precio y disponibilidad (US1-2);
  (3) `?type=MANGA`, `?type=LIBRO` y `?type=COMIC` devuelven resultados; `GET
  /api/v1/series/{berserk}/volumes` devuelve 3 volúmenes consecutivos ordenados (US1-3, FR-008); (4)
  por SQL, recuentos de data-model sobre los 47 productos: estados 44 `PUBLISHED`/1 `UNPUBLISHED`/2
  `DRAFT`; tipos 17 `LIBRO`/16 `MANGA`/14 `COMIC`; 26 con serie y 21 sin serie (FR-008); (5)
  paginación: `GET /api/v1/products` devuelve `page.totalPages ≥ 2` con el tamaño por defecto (20)
  (FR-006a, SC-003a); (6) cada ISBN semilla se construye con el VO `Isbn` del catálogo sin excepción
  (research R6, capa 3). Debe fallar hasta T009. — `test/platform/seed/SeedDataIT.java` — US1
  escenarios 1–3; FR-006a, FR-007, FR-008; SC-002, SC-003a

### Implementation for User Story 1

- [X] T009 [US1] [SEED] Crear `V2__catalog.sql` a partir de `publishers.json` (12), `authors.json`
  (41), `categories.json` (17 → `genres`), `series.json` (17) y `products.json` (45), con las reglas de
  data-model («Correspondencia con el JSON del frontend»): `BOOK` → `LIBRO`; `active: true` →
  `PUBLISHED`, `false` → `UNPUBLISHED`; `description` → `synopsis`; `imageUrl` → `cover_url`; todos
  los `contributors` → `product_authors`; `categoryIds` → `product_genres`; se descartan `slug`,
  `compareAtPrice`, el rol del colaborador y los campos de serie `type`, `status`, `totalVolumes`,
  `imageUrl`, `slug`; se completan `language` y `page_count` con valores realistas por producto; se
  corrigen los ISBN con dígito verificador inválido. Añadir 2 productos nuevos en `DRAFT`, sin serie y
  sin `first_published_at`: `…000000001001` de tipo `MANGA` y `…000000001002` de tipo `COMIC`
  (data-model: 17 `LIBRO`/16 `MANGA`/14 `COMIC`). «Berserk» con 3 volúmenes consecutivos.
  `first_published_at`/`created_at` relativos a `now()`. Una fila `stock_levels` por producto con
  `quantity = 0` y `version = 0` (el stock final lo fija V4, research R7). Anotar, como comentario al
  inicio del script, el `stock` del JSON de cada producto: es el **stock objetivo** que usará T021.
  Termina con `SELECT seed.assert_invariants();`. — `seed/V2__catalog.sql` — FR-004, FR-006, FR-007,
  FR-008, FR-017; research R4, R5, R13; depende de T003

**Checkpoint**: T008 en verde; arrancar con `./mvnw spring-boot:run` tras `docker compose down -v`
muestra el catálogo (quickstart §2).

---

## Phase 4: User Story 2 - Cuentas de demostración con estados distintos (Priority: P1)

**Goal**: las 5 cuentas del JSON más un segundo administrador, un cliente bloqueado y 15 clientes de
volumen inician sesión con la contraseña común según su rol y estado.

**Independent Test**: login con `admin@mangateca.com` y `cliente@mangateca.com` (`Mangateca2026!`)
devuelve su rol; `bloqueado@example.com` se rechaza.

### Tests for User Story 2

- [X] T010 [US2] [TEST] **Modifica** `SeedDataIT`: (1) cada una de las 22 cuentas de data-model
  («Cuentas y perfil») inicia sesión con `Mangateca2026!` y obtiene el rol esperado; `bloqueado@example.com`
  recibe la misma respuesta que unas credenciales inválidas (SC-006, US2-1–US2-3, FR-010); (2) con
  `admin@mangateca.com`, `GET /api/v1/admin/users` → `page.totalPages ≥ 2` con tamaño 20 (FR-006a);
  (3) `GET /api/v1/users/me` y las direcciones: `cliente@mangateca.com` con teléfono y 3 direcciones,
  una predeterminada; `comiquero@example.com` sin direcciones; `otaku@example.com` sin teléfono
  (FR-011); (4) cada correo semilla se construye con el VO `Email` de `identity` (research R6, capa 3);
  (5) **(mutante, `@Order` alto)** `admin@mangateca.com` cambia el rol de `operaciones@mangateca.com` a
  `CUSTOMER` → 200 (US2-4), y a continuación intentar degradarse a sí mismo sigue respondiendo 409
  `self-administration` (la protección del último administrador sigue demostrable); (6) con token de
  `admin@mangateca.com`, el listado de productos de administración incluye ≥ 1 `DRAFT`, ≥ 1
  `PUBLISHED` y ≥ 1 `UNPUBLISHED`, y devuelve `page.totalPages ≥ 2` con tamaño 20 (US1-4 primera
  mitad, FR-008, FR-006a). — Además
  `@Nested BootstrapCollision` con `@NestedTestConfiguration(OVERRIDE)`, que redeclara
  `@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {"mangateca.seed.enabled=true",
  "mangateca.identity.bootstrap-admin.email=lectora@example.com",
  "mangateca.identity.bootstrap-admin.password=<otra válida>"})`, `@AutoConfigureRestTestClient` e
  `@Import(TestcontainersConfiguration.class)` (contexto y contenedor propios):
  `lectora@example.com` existe una sola vez, es `ADMIN` y entra con la contraseña de bootstrap (no con
  la común); no tiene direcciones, carrito ni órdenes semilla; `seed.assert_invariants()` no lanza y
  el stock sigue cuadrando (US2-5, FR-018, research R3, R7). Debe fallar hasta T011. —
  `test/platform/seed/SeedDataIT.java` — US2 escenarios 1–5; US1 escenario 4; FR-006a, FR-008,
  FR-010, FR-011, FR-018; SC-006

### Implementation for User Story 2

- [X] T011 [US2] [SEED] Crear `V3__accounts.sql`: las 22 cuentas de data-model («Cuentas y perfil»)
  con `INSERT … ON CONFLICT DO NOTHING`. Las 5 del JSON conservan correo y nombre (`firstName lastName`
  → `display_name`), `admin` → `ADMIN`, `client` → `CUSTOMER`; nuevas: `operaciones@mangateca.com`
  (`ADMIN`), `bloqueado@example.com` (`enabled = false`) y `cliente01…15@example.com`. Todas con el
  **mismo** literal `password_hash` `{bcrypt}$2a$10$…` de `Mangateca2026!`, generado una sola vez con
  `PasswordEncoderFactories.createDelegatingPasswordEncoder().encode("Mangateca2026!")` (jshell o test
  desechable, no versionado; research R8). `created_at` repartidos en los 120 días previos y
  distintos entre sí. Teléfonos y `shipping_addresses` según la tabla de data-model
  (`addresses.json`: `street number` → `street`, `apartment` → `complement`, región → código, `label`
  descartado), insertados con `JOIN users` (FR-018). La dirección 5 del JSON (de `comiquero`,
  usuario 5) se inserta con `user_id` de `bloqueado@example.com` (`…000000001002`), para que
  `comiquero@example.com` quede sin direcciones (FR-011). `cliente@mangateca.com` recibe una tercera
  dirección nueva (`…000000001001`), no predeterminada. Termina con `SELECT seed.assert_invariants();`. —
  `seed/V3__accounts.sql` — FR-004, FR-010, FR-011, FR-018; research R3, R4, R8; depende de T003

**Checkpoint**: T010 en verde; quickstart §3.

---

## Phase 5: User Story 3 - Flujos transaccionales completos (Priority: P1)

**Goal**: órdenes en cada estado y motivo con historial, pagos y reembolso; stock derivado de los
movimientos; carritos para checkout feliz y rechazado.

**Independent Test**: con cada cliente semilla consultar perfil, carrito e historial; con un
administrador, órdenes por estado e inventario. Cada estado/motivo de FR-011–FR-015 tiene ejemplo y los
totales y el stock cuadran.

### Tests for User Story 3

- [X] T012 [US3] [TEST] **Modifica** `SeedDataIT` (lecturas): (1) `cliente@mangateca.com` en `GET
  /api/v1/orders`: `page.totalPages ≥ 2`, estados variados, cada detalle con líneas, dirección de
  envío e historial cronológico (US3-1, FR-006a, FR-015); (2) `GET /api/v1/admin/orders?status=<s>`
  devuelve ≥ 1 para `PENDING_PAYMENT`, `PAID`, `SHIPPED`, `DELIVERED` y `CANCELLED`; ≥ 30 órdenes en
  total y `page.totalPages ≥ 2` (US3-2, FR-013, FR-006a); (3) entre las canceladas hay `CUSTOMER`,
  `EXPIRED` y `ADMIN` con reembolso de `amount = total` (US3-5, FR-014); (4) existe una orden con un
  pago `DECLINED` seguido de uno `APPROVED` y una `PENDING_PAYMENT` con un `DECLINED` (FR-015); (5)
  toda orden `PENDING_PAYMENT` tiene `payment_deadline > now()` y `= created_at + 30 min` (FR-006,
  research R5); (6) por SQL, para el 100 % de los productos `stock_levels.quantity = Σ delta` y para el
  100 % de las órdenes `total = Σ subtotal` (SC-004); (7) `GET
  /api/v1/admin/products/{berserk-1}/stock-movements` → `page.totalPages ≥ 2`, y existen movimientos
  de cada motivo `RESTOCK`, `CORRECTION`, `LOSS`, `ORDER` y `RELEASE`, los manuales atribuidos a
  `operaciones@mangateca.com` (US3-6, FR-009, FR-016); (8) entre los publicados hay ≥ 1 agotado
  (disponible 0), ≥ 1 bajo (1–5) y ≥ 1 holgado (> 5) (US1-4 segunda mitad, FR-008); (9) carritos:
  `cliente@mangateca.com` con 3 ítems, `lectora@example.com` con un ítem que supera el stock,
  `otaku@example.com` carrito vacío, `comiquero@example.com` sin carrito (FR-012); (10) los importes
  semilla se construyen con el VO `Money` sin excepción (research R6). Debe fallar hasta T015–T016. —
  `test/platform/seed/SeedDataIT.java` — US3 escenarios 1, 2, 5, 6; FR-006, FR-008, FR-009,
  FR-012–FR-016; SC-003, SC-003a, SC-004
- [X] T013 [US3] [TEST] **Modifica** `SeedDataIT` (flujos mutantes, `@Order` alto, registros
  distintos): (1) el cliente de la orden «Pendiente vigente» la paga por `POST
  /api/v1/orders/{id}/payments` → pago aprobado y estado `PAID` (US3-3, SC-007); (2) un administrador
  avanza una orden semilla `PAID` a `SHIPPED` y luego a `DELIVERED` → 200 en ambas (US3-4, SC-007);
  (3) `cliente@mangateca.com` hace checkout → 201 con `Location` (US3-7); (4) `lectora@example.com`
  hace checkout → 409 `ProblemDetail` de stock insuficiente (US3-7). Rutas y cuerpos exactos según
  `docs/api/openapi.json` / controladores existentes. — `test/platform/seed/SeedDataIT.java` — US3
  escenarios 3, 4, 7; SC-007

### Implementation for User Story 3

- [X] T014 [US3] [SEED] Crear `V4__orders_and_inventory.sql`, parte **órdenes**: las 6 órdenes y 9
  líneas del JSON (estado conservado; `total = Σ líneas`, sin `shippingCost`; dirección congelada desde
  `shippingAddress`; la orden 5, `CANCELLED` sin motivo en el JSON, recibe `cancellation_reason =
  CUSTOMER` y cubre «Cancelada por el cliente») más órdenes nuevas (ids desde `1001`) hasta tener 22 de
  `cliente@mangateca.com` (mayoría `DELIVERED`, repartidas en 120 días) y ≥ 30 en total, cubriendo
  **cada** fila de la tabla «Órdenes» de data-model con su historial (`order_status_changes`
  secuencia 1…n desde `PENDING_PAYMENT` en `created_at`; transiciones administrativas con
  `operaciones@mangateca.com` y nota), `payment_attempts` (referencia `sim_` + UUID semilla fijo;
  incluye «Rechazado y luego aprobado» y «Pendiente con pago rechazado») y `refunds` (solo
  «Cancelada por admin tras pago», `amount = total`, referida al pago aprobado). Pendientes con
  `created_at = now()` y `payment_deadline = now() + interval '30 minutes'`; la expirada con
  cancelación en su `payment_deadline`. `unit_price` congelado = precio del producto; `subtotal =
  unit_price × quantity`; `customer_email` = correo de la cuenta. Todo con `JOIN users` (FR-018). —
  `seed/V4__orders_and_inventory.sql` — FR-004, FR-006, FR-013–FR-015, FR-018; research R4, R5; depende
  de T009, T011
- [X] T015 [US3] [SEED] Completar `V4__orders_and_inventory.sql`, parte **inventario** (research R7):
  (1) movimientos explícitos con `admin_id`/`admin_email` de `operaciones@mangateca.com`: ≥ 1
  `RESTOCK` posterior, ≥ 1 `CORRECTION` y ≥ 1 `LOSS`; «Berserk, Vol. 1» con suficientes
  `RESTOCK`/`CORRECTION` y órdenes para ≥ 21 movimientos; (2) `ORDER` (`delta = −quantity`, en
  `created_at` de la orden, con `order_id`, sin administrador) y `RELEASE` (`delta = +quantity`, en la
  fecha de cancelación) generados con `INSERT … SELECT` desde `order_lines` de las órdenes insertadas;
  (3) por producto publicado, la reposición inicial de balance (`RESTOCK`, `now() - interval '120
  days'`) con `delta = objetivo − Σ(resto)` solo si > 0, donde el objetivo es el stock anotado en T009
  ajustado para que haya agotados, bajos (1–5) y holgados (> 5); los `DRAFT` sin movimientos; (4)
  `UPDATE` de `quantity_after` y `stock_version` con `sum(delta)`/`row_number()` `OVER (PARTITION BY
  product_id ORDER BY created_at, id)`; (5) `stock_levels.quantity = Σ delta`, `version = nº de
  movimientos`. Termina con `SELECT seed.assert_invariants();`. — `seed/V4__orders_and_inventory.sql`
  — FR-008, FR-009, FR-016; SC-004; research R7; depende de T014
- [X] T016 [US3] [SEED] Crear `V5__carts.sql`: `carts.json` (2) + `cartItems.json` (3) (`position`
  por orden de `addedAt`) adaptados a la tabla «Carritos» de data-model: `cliente@mangateca.com` con 3
  ítems publicados con stock suficiente; `lectora@example.com` con un ítem cuya cantidad supera el
  stock final de T015; `otaku@example.com` con carrito sin ítems; el resto sin carrito. Con `JOIN
  users`. Termina con `SELECT seed.assert_invariants();`. — `seed/V5__carts.sql` — FR-012, FR-018;
  research R4; depende de T015

**Checkpoint**: T012 y T013 en verde (y T001–T010); quickstart §4 y §5; carga completa < 5 s en el
primer arranque (log de `SeedDataRunner`).

---

## Phase 6: User Story 4 - Consumo desde el navegador (Priority: P2)

**Goal**: el navegador en un origen permitido lee `Location` y `Retry-After` y reutiliza el preflight
1 h. Independiente de las fases 2–5.

**Independent Test**: preflight con `Max-Age: 3600`; respuesta real con
`Access-Control-Expose-Headers: Location, Retry-After`; origen no permitido sigue rechazado.

- [X] T017 [US4] [TEST] **Modifica (001)** `CorsIT`: (1) preflight `OPTIONS` con origen permitido y
  `Access-Control-Request-Method: POST` → `Access-Control-Max-Age: 3600`, además de lo que ya
  comprueba (US4-3, FR-026); (2) petición real con origen permitido → `Access-Control-Expose-Headers`
  contiene `Location` y `Retry-After` (FR-025); (3) con un usuario registrado y su token, `POST
  /api/v1/users/me/addresses` con origen permitido → 201 con `Location` y la cabecera de exposición
  (US4-1; `AuthController.register` responde 201 sin `Location`, así que no sirve para este caso); (4) 5 logins fallidos y un sexto
  con origen permitido → respuesta con `Retry-After` y la cabecera de exposición (US4-2); (5) los
  casos existentes de origen no permitido, sin origen configurado y refresh con cookie siguen
  intactos (US4-4, US4-5, FR-027, FR-028). Debe fallar hasta T018. —
  `test/platform/security/CorsIT.java` — US4 escenarios 1–5; FR-025–FR-028; SC-010
- [X] T018 [US4] [CODE] **Modifica (001)** `SecurityConfiguration.corsFilter`: añadir
  `configuration.setExposedHeaders(List.of("Location", "Retry-After"));` y
  `configuration.setMaxAge(Duration.ofHours(1));`. Orígenes, credenciales, métodos, cabeceras de
  petición y `CorsProperties` sin cambios. — `main/platform/security/SecurityConfiguration.java` —
  FR-025–FR-028; research R11; contracts/cors.md

**Checkpoint**: `CorsIT` y `CorsPropertiesTests` en verde; quickstart §6.

---

## Phase 7: User Story 5 - Contrato OpenAPI versionado y fiel (Priority: P2)

**Goal**: `docs/api/openapi.json` versionado, idéntico al publicado, con errores y seguridad
declarados en cada operación; la desviación falla la verificación. Independiente de las fases 2–6
(regenerar al final si T018 o T033 cambian el documento).

**Independent Test**: `./mvnw test -Dtest=OpenApiContractIT` en verde; cambiar una anotación sin
regenerar lo hace fallar nombrando el puntero JSON.

- [X] T019 [US5] [CONFIG] **Modifica (001)** `application.yaml`: `springdoc.writer-with-order-by-keys:
  true` y `springdoc.writer-with-default-pretty-printer: true`. Ruta `/v3/api-docs` sin cambios
  (FR-024). — `src/main/resources/application.yaml` — FR-019, FR-024; research R10
- [X] T020 [US5] [TEST] Crear `OpenApiContractIT` (`@SpringBootTest(webEnvironment = RANDOM_PORT,
  properties = "springdoc.paths-to-exclude=/api/v1/probes/**")` + `@Import(TestcontainersConfiguration.class)`,
  sin semilla; la exclusión quita `ProbeController`, controlador solo de test que el escaneo de
  componentes registra en todo contexto de test): obtiene `/v3/api-docs` y lo compara **como árbol
  JSON** (Jackson `JsonNode`) con `docs/api/openapi.json`, ignorando **solo** `/servers` (URL con
  puerto aleatorio). `/info/version` se compara: un cambio de versión es un cambio de contrato que se
  regenera. Si difieren: falla nombrando el
  primer puntero JSON distinto y el comando `./mvnw test -Dtest=OpenApiContractIT
  -Dmangateca.openapi.update=true`. Con `System.getProperty("mangateca.openapi.update")` = `true`
  reescribe el archivo (sin `servers`, con el mismo formato ordenado e indentado) y pasa. Auditoría
  sobre cada operación bajo `/api/v1` (contracts/openapi-contract.md): ≥ 1 respuesta 2xx; ≥ 1 4xx y
  **toda** 4xx con contenido `application/problem+json`; exactamente las operaciones anónimas
  esperadas (lista fija del contrato) declaran `security: []` y el resto no declara `security` propio
  (hereda `bearerAuth`) (FR-021, FR-022, SC-008, US5-3, US5-4). Las violaciones se reportan todas
  juntas (`SoftAssertions`), una línea por `METHOD path`. — `test/platform/web/OpenApiContractIT.java`
  — FR-019–FR-022, FR-024; SC-008, SC-009; US5 escenarios 1–4; research R10
- [X] T021 [US5] [TEST] Comprobar que Surefire propaga `-Dmangateca.openapi.update=true` al JVM de
  test (research R10): ejecutar el comando de regeneración y confirmar que reescribe el archivo. Si no
  se propaga, **Modifica (001)** `pom.xml` añadiendo en `systemPropertyVariables`
  `<mangateca.openapi.update>${mangateca.openapi.update}</mangateca.openapi.update>` (sin dependencia
  ni plugin nuevos) y anotarlo en el Log. — `pom.xml` (solo si hace falta) — FR-020; research R10;
  depende de T020
- [X] T022 [US5] [CODE] Cerrar los huecos que reporte la auditoría de T020 **solo con anotaciones**:
  `@SecurityRequirements` vacío en operaciones públicas que falten (ya lo tienen `AuthController`,
  `ProductController`, `ClassificationController`, `SeriesController`,
  `StockAvailabilityController`), `@ApiResponse(responseCode = "4xx", content = @Content(mediaType =
  "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))` donde falte y
  restricciones de Bean Validation que springdoc no derive (FR-023). Ningún comportamiento ni ruta
  cambia; los IT de 001–010 siguen en verde. — `main/*/web/*Controller.java` (los que reporte la
  auditoría) — FR-021–FR-023; research R10; depende de T020
- [X] T023 [US5] [DOC] Generar `docs/api/openapi.json` con el comando de regeneración y revisar el
  diff: contiene todas las operaciones bajo `/api/v1`, ninguna de `/api/v1/probes`, sin `servers`.
  `OpenApiContractIT` pasa sin la propiedad; cambiar temporalmente un `@Operation(summary)` lo hace
  fallar nombrando el puntero (revertir) (SC-009, US5-2). — `docs/api/openapi.json` — FR-019, FR-020;
  SC-008, SC-009; depende de T019, T021, T022

**Checkpoint**: `OpenApiContractIT` en verde; quickstart §8.

---

## Phase 8: Polish & Cross-Cutting Concerns

- [X] T024 [P] [DOC] Crear `docs/seed-data.md` (FR-029): (1) catálogo de escenarios semilla: tabla por
  cuenta con correo, contraseña `Mangateca2026!`, rol, estado y flujos que permite visualizar o probar
  (p. ej. «cliente con orden pendiente de pago», «checkout rechazado por stock»), con el id de la orden,
  producto o carrito de cada escenario; incluye que la orden pendiente vence 30 min tras la carga y cómo
  obtener otra (crear una orden o recrear la base); (2) cómo se cargan (perfil `dev`,
  `mangateca.seed.enabled`); (3) cómo añadir una versión (los 5 pasos de contracts/seed-loading.md
  «Añadir una versión»); (4) restablecer con `docker compose down -v`; (5) patrón de IDs y códigos de
  entidad. — `docs/seed-data.md` — FR-003a, FR-029, FR-031; research R4, R12
- [X] T025 [P] [DOC] **Modifica** `README.md`: sección breve que enlaza `docs/seed-data.md`, el
  comando de regeneración del contrato (`./mvnw test -Dtest=OpenApiContractIT
  -Dmangateca.openapi.update=true`), `docs/api/openapi.json` y cómo configurar
  `MANGATECA_CORS_ALLOWED_ORIGINS` para el frontend (sin `*`). — `README.md` — FR-029
- [X] T026 [DOC] Revisar que `CLAUDE.md` («Datos semilla (desde la feature 011)», ya redactado sin
  commit) cumple FR-031 y enlaza `docs/seed-data.md`; incluirlo en el commit de la fase. — `CLAUDE.md`
  — FR-031
- [X] T027 [DOC] Ejecutar [quickstart.md](quickstart.md) §1–§8 (`./mvnw -q verify` sin advertencias;
  arranque local con base vacía, reinicio idempotente, CORS con `curl`); anotar la duración de la carga
  semilla que registra el log de T004 (objetivo < 5 s); marcar tareas completadas y anotar
  desviaciones. Ejecutar `spec-reviewer` sobre la fase y comprobar que los escenarios semilla
  cubren lo nuevo (CLAUDE.md). — `specs/011-seed-data-frontend-integration/tasks.md` — SC-001–SC-012

---

## Dependencies & Execution Order

### Grafo de dependencias entre fases

```text
Phase 2 (Foundational: T001–T007)
   └─▶ Phase 3 US1 (T008–T009)  🎯 MVP
          └─▶ Phase 4 US2 (T010–T011)          (V3 sigue a V2; T010 (6) verifica US1-4 con admin real)
                 └─▶ Phase 5 US3 (T012–T016)   (órdenes e inventario necesitan productos y cuentas)

Phase 6 US4 (T017–T018)   ─┐ independientes de las fases 2–5
Phase 7 US5 (T019–T023)   ─┤ (US5 se regenera al final si cambian anotaciones)
                           └─▶ Phase 8 Polish (T024–T027) tras todas
```

US1→US2→US3 es secuencial porque las versiones semilla V2→V3→V4→V5 se apoyan en los registros de las
anteriores (FK). US4 y US5 no tocan la semilla.

### Dentro de cada fase

- Phase 2: T001 → (T002, T003, T005, T006 en paralelo) → T004 → T007.
- US1: T008 → T009.
- US2: T010 → T011.
- US3: (T012, T013) → T014 → T015 → T016.
- US4: T017 → T018.
- US5: T019 → T020 → T021 → T022 → T023.
- Polish: T024 y T025 en paralelo → T026 → T027.

## Parallel Opportunities

- Phase 2: T002 (recurso de test), T003 (V1), T005 (`BootstrapAdminRunner`) y T006
  (`application-dev.yaml`) tocan archivos distintos.
- Entre historias: US4 y US5 pueden ir en paralelo con las fases 2–5 (archivos disjuntos:
  `SecurityConfiguration`/`CorsIT` y `application.yaml`/`OpenApiContractIT`/controladores frente a
  `db/seed`/`SeedDataIT`).
- Polish: T024 y T025.
- No hay paralelismo dentro de US1–US3: todas tocan `SeedDataIT` o se apoyan en el script anterior.

### Parallel Example: tras cerrar Phase 2

```text
Equipo A: T008 → T009 → T010 → T011 → T012 … T016   (db/seed/*, SeedDataIT)
Equipo B: T017 → T018                                (CorsIT, SecurityConfiguration)
Equipo C: T019 → T020 → T021 → T022 → T023          (application.yaml, OpenApiContractIT, controladores, docs/api)
```

## Implementation Strategy

1. **MVP (Phase 2 + US1)**: catálogo semilla visible en local; el frontend ya puede navegar y buscar.
2. **US2**: cuentas con la contraseña común; habilita los flujos autenticados.
3. **US3**: órdenes, inventario y carritos; cierra el objetivo principal de la feature.
4. **US4 + US5** (en paralelo o después): CORS y contrato versionado.
5. **Polish**: documentación y validación del quickstart.

Commits sugeridos (agrupados): Phase 2 + US1 · US2 + US3 · US4 + US5 · Polish.

## Trazabilidad FR → tareas

| FR | Implementación | Test |
|----|----------------|------|
| FR-001 | T004, T006 | T001 |
| FR-002 | T004, T006 | T001 (3) |
| FR-003 | T004 | T001 (1), (2) |
| FR-003a | T004, T024 | T001 (4) |
| FR-004 | T009, T011, T014 | T001 (3), T008 |
| FR-005 | T003 | T007, T012 (6) |
| FR-006 | T009, T011, T014 | T012 (5) |
| FR-006a | T009, T011, T014, T015 | T008 (5), T010 (2), (6), T012 (1), (2), (7) |
| FR-007 | T009 | T008 (1) |
| FR-008 | T009, T015 | T008 (3), (4), T010 (6), T012 (8) |
| FR-009 | T015 | T012 (7) |
| FR-010 | T011 | T010 (1) |
| FR-011 | T011 | T010 (3) |
| FR-012 | T016 | T012 (9), T013 (3), (4) |
| FR-013 | T014 | T012 (2) |
| FR-014 | T014 | T012 (3) |
| FR-015 | T014 | T012 (1), (4) |
| FR-016 | T015 | T012 (7) |
| FR-017 | T009 (no se cargan reseñas ni favoritos) | — |
| FR-018 | T005, T011, T014, T016 | T010 `BootstrapCollision` |
| FR-019 | T019, T023 | T020 |
| FR-020 | T020, T021 | T023 |
| FR-021 | T022 | T020 |
| FR-022 | T022 | T020 |
| FR-023 | T022 | T020 (revisión del diff en T023) |
| FR-024 | T019 | T020 |
| FR-025 | T018 | T017 (2)–(4) |
| FR-026 | T018 | T017 (1) |
| FR-027 | — (sin cambios) | T017 (5), `CorsPropertiesTests` |
| FR-028 | — (sin cambios) | T017 (5) |
| FR-029 | T024, T025 | T027 |
| FR-030 | T001, T007 | `SeedDataIT` en `./mvnw verify` |
| FR-031 | T026 | — |

## Trazabilidad escenarios → tests

| Escenario | Test |
|-----------|------|
| US1-1 … US1-3 | T008 (1)–(3) |
| US1-4 | T010 (6) (publicación vista por el administrador), T012 (8) (stock) |
| US1-5, US1-6 | T001 (2), (3) |
| US2-1 … US2-3 | T010 (1) |
| US2-4 | T010 (5) |
| US2-5 | T010 `BootstrapCollision` |
| US3-1, US3-2, US3-5, US3-6 | T012 (1), (2), (3), (7) |
| US3-3, US3-4, US3-7 | T013 (1)–(4) |
| US4-1 … US4-5 | T017 (1)–(5) |
| US5-1 … US5-4 | T020, T023 |
| Edge Cases (invariante violada, versión incompatible, fechas relativas, base parcialmente sembrada) | T007, T001 (4), T012 (5), T010 `BootstrapCollision` |

## Notas de implementación (desviaciones y evidencia)

- **T017 (4)**: el bloqueo por intentos fallidos de *login* responde 401 idéntico, sin `Retry-After`
  (`AuthFlowIT`). `Retry-After` solo sale en el 429 de `PUT /api/v1/users/me/password` con la cuenta
  bloqueada. `CorsIT` bloquea la cuenta con 5 logins fallidos y comprueba la cabecera y su exposición en ese 429.
- **T021**: Surefire propaga `-Dmangateca.openapi.update=true` al JVM de test (el archivo se reescribió);
  `pom.xml` no cambió.
- **T022**: la auditoría solo reportó 11 operaciones: 10 declaraban `bearerAuth` explícito (redundante con el
  requisito global; se quitó la anotación en `AddressController`, `ProfileController` y `/auth/me`) y
  `POST /auth/logout` sin 4xx (se declaró el 403 de CORS en `problem+json`). Ningún comportamiento cambió.
- **T023**: cambiar un `@Operation(summary)` hace fallar `OpenApiContractIT` nombrando
  `/paths/~1api~1v1~1auth~1logout/post/summary` (revertido).
- **Test-first**: T001, T007 y T017 se observaron en rojo (no compilaban / fallaban). T008, T010, T012, T013 se
  escribieron después de generar V2–V5, así que no hubo rojo previo.
- **T027**: `./mvnw verify` completo en verde (1669 tests, 0 fallos, sin advertencias de compilación). La carga
  semilla completa tarda ~113 ms (log de `SeedDataRunner` en `SeedDataIT`, objetivo < 5 s). No se arrancó la
  aplicación real ni se ejecutaron los `curl` del quickstart §2, §3, §5 y §6 (decisión del usuario): los cubren
  `SeedDataIT` y `CorsIT`.
