# Research: Inventory

**Feature**: `005-inventory` | **Fecha**: 2026-11-07 | **Constitución**: v5.0.0

Fuentes: el código de las features 001–004 (rama `main` en `4fdb3ae`), `research.md` de la 003
(R4, R8, R9, R10, R11) y de la 004 (R4, R5, R8, R9, R16–R18), y `data-model.md` de la 004. El MCP
Documentación consultada con Context7 (Spring Modulith 2.1, Hibernate ORM 7.2, Spring Framework)
y comprobada contra los jars locales que usa el proyecto (Spring Framework 7.0.10, Spring
Modulith 2.1.2, Hibernate 7.4.13): firmas con `javap` y conversión de parámetros ejecutando el
`DefaultConversionService` real (2026-11-07). Cada comportamiento del que depende el diseño tiene
además un test que lo cubre (R15).

## R0. Conflictos entre el plan pedido y la spec (resueltos con el usuario el 2026-11-07)

La spec y sus Clarifications prevalecen sobre el plan pedido. Cuatro puntos eran incompatibles y
se resolvieron con el usuario antes de diseñar:

| # | Conflicto | Decisión | Detalle |
|---|-----------|----------|---------|
| 1 | Clarify 2 pide guardar **identificador y correo** del administrador; el plan guardaba solo `admin_id`, y el access token solo lleva `sub` y `roles` | `identity` añade el claim `email` al access token; `inventory` lo copia a `stock_movements.admin_email` | R10 |
| 2 | FR-014 filtra por **estado de publicación** y pagina por cantidad; el estado vive en `catalog` y una fachada por lotes solo enriquece una página ya hecha | La fachada añade una segunda lectura: los IDs de los productos en un estado; `inventory` filtra por esos IDs (un solo parámetro `uuid[]`, `product_id = ANY (…)`) antes de paginar | R8 |
| 3 | FR-002: la fecha de modificación de un stock **nunca ajustado** es la de creación del producto; el plan ponía `now()` en el listener y en el backfill | `ProductCreated` lleva `occurredAt` (= `createdAt` del producto), V5 usa `products.created_at` y la fachada devuelve `createdAt` para las lecturas sin fila | R2, R3, R4 |
| 4 | Edge Cases: a igual fecha, **el movimiento posterior primero**; el desempate por `id` (UUID aleatorio) es estable pero no cronológico | Columna `stock_version` (versión del stock tras el ajuste) con `UNIQUE (product_id, stock_version)`; el historial ordena por `stock_version DESC` | R7 |

Puntos menores resueltos sin cambiar decisiones:

- **Orden de la disponibilidad**: el plan pide el orden de la petición; la spec no lo garantizaba.
  Se actualiza FR-017 (primera aparición de cada identificador). «Sin duplicados» se entiende como
  en la spec: los repetidos se tratan como uno (no se rechazan) y el máximo de 100 se cuenta sobre
  la lista enviada (Clarify 5).
- **Nombres de los motivos**: el contrato de la 004 usa inglés (`DRAFT`, `PUBLISHED`,
  `UNPUBLISHED`), así que la API usa `RESTOCK`, `CORRECTION` y `LOSS`. En la spec siguen como
  REPOSICION, CORRECCION y PERDIDA, igual que la 004 nombra BORRADOR en su spec.
- **Límite de ±100 000** (Clarify 4): se valida en la web, en el dominio y con un `CHECK` en
  `stock_movements.delta`.

## R1. Módulo `inventory` y dependencias

- **Decision**: módulo nuevo `com.mangateca.api.inventory` con `package-info.java`:
  `@NullMarked @ApplicationModule(displayName = "Inventory", allowedDependencies = "catalog")`.
  Subpaquetes `domain`, `application`, `web` y `config`, cada uno con `@NullMarked`, igual que
  `catalog` (R17 de la 004).
- `inventory` usa de `catalog` **solo** tipos del paquete raíz (R2). `catalog` no importa nada
  de `inventory`. `ModularityTests.verifiesModularStructure()` (existente) detecta ciclos y
  accesos a tipos internos.
- El `Clock` se inyecta por tipo (`java.time.Clock`, bean de `identity.config`), como hace
  `catalog`: no es una dependencia de módulo por tipos.
- `platform` participa por mecanismo, no por tipos: `GlobalExceptionHandler` traduce las
  `ErrorResponseException` y la regla `/api/v1/admin/**` de la cadena por defecto exige ADMIN.
- `allowedDependencies = "catalog"` hace explícito el único consumo permitido. Modulith solo cuenta
  como dependencia las referencias a tipos de otro módulo (y los beans de otro módulo inyectados
  por tipo propio de ese módulo); `Clock`, `Jwt` y las clases de Spring no pertenecen a ningún
  módulo, así que no hace falta declarar `platform` ni `identity`. `ModularityTests` falla si
  aparece cualquier otra dependencia.

## R2. API pública de `catalog` (primer consumidor real)

- **Decision**: en el paquete raíz `com.mangateca.api.catalog`:

  | Tipo | Forma | Uso |
  |------|-------|-----|
  | `ProductCreated` | `record (UUID productId, Instant occurredAt)`, con `requireNonNull` | Evento publicado por `ProductAdminService.create` |
  | `ProductStatus` | `enum { DRAFT, PUBLISHED, UNPUBLISHED }` | Estado visible para otros módulos |
  | `ProductSnapshot` | `record (UUID id, String title, ProductStatus status, Instant createdAt)` | Resultado de la lectura en lote |
  | `CatalogProducts` | clase concreta `@Service`, `@Transactional(readOnly = true)` | Fachada de lectura |

  `CatalogProducts` tiene dos operaciones:
  1. `List<ProductSnapshot> findAllById(Collection<UUID> ids)`: los existentes, en cualquier
     estado; una sola sentencia (proyección JPQL, sin grafo ni colecciones).
  2. `Set<UUID> findIdsByStatus(ProductStatus status)`: IDs de los productos en un estado (R8,
     decisión R0-2). Una sentencia que solo lee `id`.
- **Por qué `ProductStatus` y no `PublicationStatus`**: `PublicationStatus` vive en
  `catalog.domain` (interno) y tiene `canTransitionTo`, una regla del dominio de `catalog`.
  Exponerlo obligaría a moverlo al paquete raíz (cambia imports en 20+ archivos de 003/004) o a
  abrir `domain` como interfaz con nombre (expone entidades y repositorios). Un `enum` público de
  3 valores y un `switch` exhaustivo en la fachada cuestan menos y el compilador detecta un estado
  nuevo sin mapear.
- **Por qué `createdAt` en el snapshot**: FR-002 pide, para un stock nunca ajustado, la fecha de
  creación del producto. Mientras la fila no existe (R3), es la única fuente (decisión R0-3).
- **Consultas nuevas en `ProductRepository`** (004): `findHeadersByIdIn(Collection<UUID>)` →
  `List<ProductHeader>` (`select new …ProductHeader(p.id, p.title, p.status, p.createdAt)`) y
  `findIdsByStatus(PublicationStatus)` → `Set<UUID>`. `ProductHeader` es un record nuevo de
  `catalog.domain` (interno); la fachada lo traduce a `ProductSnapshot`.
- **Publicación del evento**: `ProductAdminService` recibe `ApplicationEventPublisher` y, tras el
  `saveAndFlush` de `create`, publica `new ProductCreated(product.getId(), product.getCreatedAt())`
  dentro de la misma transacción. Modulith registra la publicación en `event_publication` antes del
  commit y la entrega después (R3). Si `create` falla y hace rollback, la publicación tampoco queda.
  El contrato HTTP de la 004 no cambia.
- **Principio VII, punto 1**: la fachada y el evento son API pública de módulo **consumida** por
  `inventory` desde esta feature. Son clases concretas: no hay interfaz porque hay una sola
  implementación y Modulith no la exige.
- **Principio VII, OCP/DIP**: es la primera frontera de módulo de `catalog`; la exige el
  Principio I (no acceder a repositorios ajenos).
- **R11 de la 003 se actualiza**: `catalog` deja de no tener API pública. Ver la nota añadida en
  `specs/003-catalog-public-read/research.md`.
- **Alternatives considered**: interfaz `CatalogProducts` + `CatalogProductsImpl` (una sola
  implementación: VII lo prohíbe salvo fachada, y la clase concreta basta); que `inventory` lea
  `products` con SQL nativo (viola I); exponer `PublicationStatus` con `@NamedInterface` (abre
  `domain`).

## R3. Creación de la fila de stock: listener, lectura sin fila y carreras

- **Decision**:
  - **Creación idempotente en transacción propia**: `inventory.application.StockLevelCreator`
    (bean de aplicación) con un único método `@Transactional(propagation = REQUIRES_NEW)
    createIfAbsent(UUID productId, Instant at)` que llama a
    `StockLevelRepository.insertIfAbsent(productId, at)`:
    `INSERT INTO stock_levels (product_id, quantity, version, updated_at) VALUES (:id, 0, 0, :at)
    ON CONFLICT (product_id) DO NOTHING` (consulta nativa `@Modifying`). Es idempotente: una
    re-entrega del evento o una fila ya creada por un ajuste no hace nada. El `@Transactional` está
    en la capa de aplicación (IV), no en el repositorio.
  - **Listener**: `inventory.application.StockLevelInitializer` con `@ApplicationModuleListener`
    sobre `ProductCreated` (asíncrono, transacción `REQUIRES_NEW` por defecto, publicación
    registrada en `event_publication`). Llama a `creator.createIfAbsent(productId, occurredAt)`.
  - **Producto eliminado antes de que corra el listener** (borrador creado y eliminado enseguida):
    el listener corre tras el commit de la creación, así que la única causa posible de que falle
    `stock_levels_product_id_fkey` es que el producto ya se eliminó. Como el `INSERT` corre en su
    propia transacción, su fallo la revierte solo a ella y la transacción del listener sigue sana.
    El listener captura `DataIntegrityViolationException`, confirma con `ConstraintNames` (R11) que
    es esa FK y termina normalmente: **la publicación queda `COMPLETED`** (no hay nada que crear) y
    no queda ningún dato huérfano. Cualquier otra excepción se relanza y la publicación queda
    `FAILED`, que es lo correcto ante un error inesperado. Sin consulta previa a la fachada: no hay
    ventana de carrera que cubrir.
  - **Por qué una transacción propia**: en PostgreSQL un error dentro de una transacción la deja
    abortada; si el `INSERT` corriera en la del listener, capturar la excepción no bastaría (el
    commit fallaría con `UnexpectedRollbackException` y la publicación quedaría `FAILED`).
    `@ApplicationModuleListener` admite `propagation` (verificado en el jar de Modulith 2.1.2:
    atributos `readOnlyTransaction`, `id`, `condition`, `propagation`), pero cambiarla no evita el
    problema: hace falta separar la sentencia que puede fallar.
  - **Lecturas sin fila**: `StockQueryService` y `StockAvailabilityService` tratan la ausencia
    de fila como `quantity = 0`, `version = 0` y `updatedAt = snapshot.createdAt`. Para el admin,
    primero se comprueba con la fachada que el producto existe (404 si no). La fachada y la fila se
    leen en la misma instantánea (R14), así que no se puede ver un producto que existe con una fila
    de otro momento.
  - **Ajuste sin fila**: `StockAdjustmentService` comprueba que el producto existe (fachada); si la
    fila no existe llama a `creator.createIfAbsent(productId, snapshot.createdAt)` y la carga. Así la
    versión esperada es 0 (FR-007) aunque el listener aún no haya corrido. Si el borrador se eliminó
    entre la comprobación y el `INSERT`, la FK falla en la transacción del creador, el servicio la
    traduce a 404 y su propia transacción no queda abortada.
- **Carrera listener ↔ primer ajuste**: los dos hacen `INSERT … ON CONFLICT DO NOTHING`.
  PostgreSQL serializa las inserciones con la misma clave: la segunda espera al commit de la
  primera y no inserta. Después, el ajuste aplica sobre la fila con bloqueo optimista (R6): si el
  listener insertó primero, la fila tiene versión 0 y el ajuste continúa; el listener nunca
  modifica una fila existente, así que no puede pisar un ajuste. El creador hace commit antes de
  que el ajuste bloquee nada, así que no hay interbloqueo; si el ajuste se rechaza después, la fila
  con 0 queda creada, que es el estado que el listener habría dejado igual.
- **Carrera ajuste ↔ eliminación del borrador** (fila ya existente): si el borrador se elimina
  entre la comprobación y el `UPDATE`, la cascada borró la fila y el `UPDATE` con versión no
  afecta filas → `ObjectOptimisticLockingFailureException`. El servicio comprueba de nuevo con la
  fachada **en una transacción nueva** (R6): si el producto ya no existe responde 404; si existe,
  409 de versión. El `INSERT` del
  movimiento puede fallar por `stock_movements_product_id_fkey` → 404. Nunca queda un stock o
  movimiento huérfano (Edge Cases).
- **Por qué asíncrono y no `@EventListener` síncrono** (decisión del usuario): la creación del
  producto no depende de `inventory` ni falla por él. Durante los milisegundos sin fila, las
  lecturas responden stock 0 y el producto no aparece aún en el listado de stocks (R8).
- **Espera en tests** (verificado en el jar `spring-modulith-test-2.1.2`): `@EnableScenarios`
  existe en `org.springframework.modulith.test` y registra `ScenarioParameterResolver`, así que un
  `@SpringBootTest` puede recibir `Scenario` como parámetro; en `@ApplicationModuleTest` es
  automático (lo usa `UserRegisteredIT`). `Scenario.stimulate(Supplier)` ejecuta el estímulo en
  una transacción (`TransactionTemplate`) y espera con Awaitility. Forma:
  `scenario.stimulate(() -> productAdminService.create(…)).andWaitForStateChange(() ->
  stockLevels.findById(id))` (un `Optional` vacío no es concluyente; un `Boolean false` sí lo
  sería, por eso no se usa `existsById` sin predicado). Sin `Thread.sleep`.
- **Alternatives considered**: `@TransactionalEventListener(BEFORE_COMMIT)` síncrono (sin ventana,
  pero acopla la creación del producto a `inventory`); crear la fila solo con el primer ajuste (el
  listado de stocks no mostraría productos nunca ajustados).

## R4. Migración `V5__create_inventory.sql` y FK hacia `catalog`

- **Decision**: ver `data-model.md` §1–§2. Dos tablas, FK `ON DELETE CASCADE` hacia
  `products(id)` en ambas, `CHECK` de todas las invariantes y backfill
  `INSERT INTO stock_levels (product_id, quantity, version, updated_at) SELECT id, 0, 0, created_at
  FROM products` (`created_at`, no `now()`: decisión R0-3). V1–V4 no se tocan.
- **La FK cruza al esquema de `catalog` y no viola el Principio I**: el Principio I prohíbe a un
  módulo acceder a **repositorios, entidades JPA o tipos internos** de otro. `inventory` no tiene
  ningún tipo Java de `catalog.domain` ni ejecuta SQL contra `products`; la FK es una restricción
  de la base de datos, que es una sola (IV: PostgreSQL único motor). Es la forma de cumplir FR-012
  (al eliminar un borrador desaparecen su stock y su historial, en la misma operación) **sin que
  `catalog` conozca `inventory`**: `ProductAdminService.delete` no cambia y el `DELETE` de
  `products` arrastra las filas por cascada en la misma sentencia.
- **Por qué no un evento `ProductDeleted`**: un listener asíncrono no cumple «en la misma
  operación» (FR-012) y dejaría stock huérfano si falla; uno síncrono obliga a `catalog` a publicar
  y esperar a `inventory`.
- **`CatalogTestData.clear()`** borra `products`; la cascada vacía `stock_levels` y
  `stock_movements`. No hace falta cambiarlo (se verifica con un IT, R15).

## R5. Dominio: `StockLevel`, `StockMovement` y `AdjustmentReason`

- **`AdjustmentReason`** (`enum RESTOCK, CORRECTION, LOSS`) con `boolean accepts(int delta)` por
  `switch` exhaustivo: `RESTOCK → delta > 0`, `LOSS → delta < 0`, `CORRECTION → delta != 0`.
  Variantes cerradas: `enum` + `switch`, no Strategy (VII).
- **`StockLevel`** (entidad, `@Getter` de Lombok, sin setters):
  - `static StockLevel initial(UUID productId, Instant at)`: cantidad 0, versión 0 (solo para
    tests de dominio; en producción la fila nace por `insertIfAbsent`).
  - `StockMovement adjust(AdjustmentReason reason, int delta, @Nullable String note, AdminRef by,
    Clock clock)`:
    1. `delta == 0`, `|delta| > 100 000` o `!reason.accepts(delta)` → `IllegalArgumentException`
       (la web lo rechaza antes con 400; si llegara, sería un error de programación).
    2. `quantity + delta < 0` → `InsufficientStockException` de dominio (`inventory.domain`,
       `RuntimeException` sin estado HTTP). El servicio la traduce a la de aplicación (R11).
    3. Aplica: `quantity += delta`, `updatedAt = clock.instant()`.
    4. Devuelve `StockMovement.record(this, delta, reason, note, by, at, version + 1)`.
  - `boolean isLow(int threshold)`: `quantity <= threshold` (FR-013; con 0 siempre es bajo porque
    el umbral es ≥ 0).
  - La suma usa `Math.addExact` para que un desborde sea excepción y no un número negativo
    silencioso (con el límite de ±100 000 y cantidades `int`, el desborde exige más de 21 000
    reposiciones máximas; queda cubierto igual).
- **`StockMovement`** (entidad inmutable: campos `final`-like sin setters, constructor
  `protected` para JPA, fábrica package-private `record(...)`): `id` (UUID aleatorio asignado en la
  fábrica), `productId`, `delta`, `quantityAfter`, `reason`, `note` (recortada; vacía → `null`;
  > 500 tras recortar → `IllegalArgumentException`), `adminId`, `adminEmail`, `stockVersion`,
  `createdAt`.
- **`AdminRef`** (record de dominio `(UUID id, String email)`, con `requireNonNull` y email no
  vacío): quién hace el ajuste; lo construye la web desde el token (R10).
- **`stockVersion = version + 1`**: Hibernate incrementa un `@Version Long` de 1 en 1 en cada
  `UPDATE` (verificado en el bytecode de `LongJavaType.next` de Hibernate 7.4.13: `current + 1`;
  `seed` = 0). El movimiento anota la versión que tendrá el stock tras el `flush`. Como red de
  seguridad, el servicio comprueba tras el `flush` que `stock.getVersion()` coincide con
  `movement.getStockVersion()` (si no, `IllegalStateException`: error de programación, nunca un
  dato inconsistente guardado, porque la transacción se revierte). La restricción única
  `(product_id, stock_version)` impide dos movimientos con la misma versión aunque falle la
  comparación optimista (R6, R7). El IT de concurrencia comprueba la secuencia 1..N.
- Tests unitarios sin Spring (VI.2): signo por motivo (tabla completa), cantidad 0, límite
  ±100 000, resultado negativo rechazado sin cambiar la cantidad, resultado exactamente 0
  aceptado, contenido del movimiento (`quantityAfter`, `stockVersion`, nota recortada), `isLow`
  en 0, en el umbral y en umbral + 1.

## R6. Concurrencia optimista (FR-007, SC-003)

- **Decision**: el patrón de R4 de la 004:
  1. `StockLevel` lleva `@Version private Long version` (no nulo: la fila siempre nace en SQL con
     `version = 0`).
  2. El servicio carga la fila y, si `command.version() != stock.getVersion()`, lanza
     `StaleStockVersionException` (409) **antes** de aplicar el ajuste. Así, con versión obsoleta y
     stock insuficiente a la vez, gana la versión (Clarify 3).
  3. `stock.adjust(...)` → `stockLevels.saveAndFlush(stock)` → `stockMovements.saveAndFlush(movement)`
     dentro de un `try`: la violación de `stock_movements_product_version_uk` →
     `StaleStockVersionException`; `ObjectOptimisticLockingFailureException` → 404 si la fachada ya
     no encuentra el producto (la cascada borró la fila, R3) o `StaleStockVersionException` si
     existe. El `flush` explícito
     evita que el conflicto salte en el commit como 500.
     **La comprobación de existencia tras el fallo optimista no usa la sesión que lo lanzó**:
     Hibernate considera inutilizable una sesión tras una excepción (el `flush` fallido deja el
     contexto de persistencia inconsistente y la transacción marcada para rollback). El servicio
     la hace con un `TransactionTemplate` propio (`PROPAGATION_REQUIRES_NEW`, `readOnly`, creado
     desde el `PlatformTransactionManager` inyectado), que abre otra sesión y otra conexión. No hay
     interbloqueo: el `UPDATE` con versión que no afectó filas no deja ningún bloqueo de fila y el
     movimiento aún no se insertó. Después, la transacción externa se revierte al propagarse la
     excepción 404/409.
  4. Orden de comprobaciones: cuerpo (MVC) → token con `email` (401) → producto existe (404) →
     versión (409 `stale-stock-version`) → stock suficiente (409 `insufficient-stock`).
- **Sin fila** (listener pendiente): la versión esperada es 0 y el ajuste crea la fila antes de
  cargarla (R3).
- La versión del stock es **independiente** de la del producto (Clarify 1): ninguna operación de
  la 004 toca `stock_levels.version` y ningún ajuste toca `products.version`.
- **Alternatives considered**: `@Lock(PESSIMISTIC_WRITE)` (no detecta la versión vieja del
  cliente); `UPDATE … SET quantity = quantity + :delta WHERE version = :v` en SQL (salta las
  invariantes del dominio, II).

## R7. Historial: orden estricto con `stock_version`

- **Decision** (R0-4): `stock_movements.stock_version BIGINT NOT NULL CHECK (stock_version > 0)` y
  `CONSTRAINT stock_movements_product_version_uk UNIQUE (product_id, stock_version)`. El
  historial ordena por `stock_version DESC`: es estrictamente decreciente por producto, así que
  «el registrado después aparece primero» incluso con la misma fecha o con un reloj que retrocede.
  El índice único sirve la consulta paginada (recorrido hacia atrás) y sustituye al índice
  `(product_id, created_at DESC, id)` del plan pedido.
- Beneficio adicional: la secuencia `1..N` sin huecos por producto es la prueba de SC-003 (ningún
  ajuste aceptado se pierde) y el IT de concurrencia la comprueba.
- `stock_version` **no** se expone en la respuesta del historial: el orden lo garantiza el
  servidor y el campo no aporta al panel (VII).
- `GET /api/v1/admin/products/{id}/stock-movements` no admite `sort`: el orden es fijo.
- **Alternatives considered**: `(created_at DESC, id)` (desempate no cronológico); UUIDv7 como
  `id` (la JDK no lo genera; dos UUIDv7 del mismo milisegundo no son monótonos sin un generador con
  estado); una secuencia global (`BIGSERIAL`): funciona, pero `stock_version` ya existe y además
  prueba la ausencia de pérdidas.

## R8. Listado de stocks (FR-014)

- **Decision**: `GET /api/v1/admin/stock-levels?lowStock=&status=&page=&size=`.
  1. Si hay `status`: `ids = catalogProducts.findIdsByStatus(status)`; vacío → página vacía con
     metadatos, sin más consultas.
  2. Página de `stock_levels` con una **consulta nativa sobre la tabla propia** (con su
     `countQuery`):
     ```sql
     SELECT * FROM stock_levels
      WHERE quantity <= :maxQuantity
        AND (:allProducts OR product_id = ANY (CAST(:productIds AS uuid[])))
      ORDER BY quantity, product_id
     ```
     Ningún parámetro es `null`: `maxQuantity` = umbral si `lowStock=true` o `Integer.MAX_VALUE`
     si no; `allProducts` = `true` sin filtro de estado; `productIds` = literal de arreglo
     PostgreSQL (`{uuid1,uuid2,…}`) con los `UUID` de la fachada, o `{}` sin filtro de estado. El orden usa el índice `stock_levels_quantity_idx (quantity, product_id)`.
     `lowStock=false` u omitido no filtra (no existe «solo los que no están bajos»: la spec no lo
     pide). `StockLevelRepository.findPage(@Nullable Integer, @Nullable Set<UUID>, Pageable)` es un método
     `default` que traduce los `null` a esos valores neutros, arma el literal y delega en la consulta
     nativa, así el servicio no ve SQL ni literales.
  3. `catalogProducts.findAllById(idsDeLaPágina)` (1 sentencia) para título y estado.
  Total: 2 sentencias (página + `count`) + 1 de la fachada (+1 si hay `status`). Sin N+1.
- **Por qué un literal de arreglo y no `IN (:ids)`**: un `IN` con colección se expande a un
  parámetro JDBC por elemento (Hibernate, `setParameterList`), y PostgreSQL rechaza más de 65 535
  parámetros por sentencia: el listado fallaría con un catálogo grande. El literal viaja como **un
  único parámetro de texto** y PostgreSQL lo convierte a `uuid[]`; no hay límite por número de IDs.
  Es seguro: el literal se construye solo con `UUID.toString()` de valores ya tipados (sin texto
  del usuario), y va como parámetro, no concatenado en el SQL.
- **Alternativa descartada por la Constitución III**: `HibernateCriteriaBuilder.arrayContains`
  (Hibernate 7.4.13) liga el arreglo como un solo parámetro, pero está anotado
  `@org.hibernate.Incubating` (verificado con `javap -v`), y III prohíbe APIs experimentales. La
  consulta nativa usa solo SQL estándar de PostgreSQL y la API estable de Spring Data
  (`@Query(nativeQuery = true, countQuery = …)`).
- **Sin parámetros `null`** a propósito: en una consulta nativa, Hibernate puede ligar un `null`
  sin tipo, y PostgreSQL responde «could not determine data type of parameter» o no puede
  convertirlo. Con valores neutros (`Integer.MAX_VALUE`, `true`, `{}`) cada parámetro llega
  siempre con su tipo (`integer`, `boolean`, `varchar`).
- **Comprobado en `postgres:18`** (2026-11-08, sentencia preparada con parámetros `integer`,
  `boolean` y `varchar`, como los liga JDBC): sin filtro → 70 000; `quantity <= 5` → 42 000;
  literal con los 70 000 UUID → 70 000; `{}` con filtro → 0. En la misma base,
  `INSERT … ON CONFLICT (product_id) DO NOTHING` repetido deja la fila original intacta (R3).
- Un IT lo prueba con 70 000 productos en un mismo estado (insertados con `generate_series`).
- **Costo de `findIdsByStatus`** (decisión R0-2): carga en memoria los IDs del estado pedido
  (≈ 16 bytes por producto: 70 000 productos ≈ 1,1 MB). A la escala de la 004 (~10 000) es
  despreciable; si el catálogo creciera dos órdenes de magnitud, la alternativa es una copia del
  estado en `stock_levels` mantenida por eventos (descartada hoy por VII).
- **Producto recién creado** (listener aún sin correr): aparece en el listado en cuanto el listener
  crea su fila, milisegundos después del commit; hasta entonces, la consulta individual (FR-002) ya
  responde stock 0. Es la consistencia que implica el listener asíncrono decidido por el usuario;
  los tests del listado esperan al listener con `Scenario` (R3).
- **Instantánea única**: el listado lee los IDs por estado, la página de stocks y la fachada en
  una transacción `REPEATABLE READ` (R14). Un borrador eliminado a mitad de la consulta no produce
  una página con huecos ni un elemento sin título: o se ve entero o no se ve.
- Filtro `status` con valor desconocido: fallo de enlace → 400 con `errors: [{field: "status"}]`
  (handler existente, R9 de la 003).

## R9. Disponibilidad pública (US5, FR-015–FR-018)

- **Ruta**: `GET /api/v1/stock-availabilities?productIds=a,b,c`. Colección en plural, sin verbo
  (IV). Vive en `inventory` (decisión del usuario): la disponibilidad se deriva del stock.
- **Enlace**: `@Valid @ModelAttribute StockAvailabilityQuery(@NotEmpty @Size(max = 100)
  List<@NotNull UUID> productIds)`. El `DataBinder` convierte `a,b,c` y también
  `productIds=a&productIds=b` a `List<UUID>`, con los repetidos incluidos, así que `@Size` cuenta
  la lista enviada (Clarify 5). Mismo patrón que `AdminVersionParam` (R5 de la 004).
  Comportamiento del conversor comprobado ejecutando el `DefaultConversionService` de Spring
  Framework 7.0.10 (el del proyecto):

  | Entrada | Resultado de la conversión | Respuesta |
  |---------|----------------------------|-----------|
  | parámetro ausente | `null` | 400, `errors: [{field: productIds}]` (`@NotEmpty`) |
  | `productIds=` | `[]` | 400, `errors: [{field: productIds}]` (`@NotEmpty`) |
  | `productIds=a,,b` | `[a, null, b]` | 400, `errors: [{field: "productIds[1]"}]` (`@NotNull` del elemento) |
  | `productIds=a, b` | `[a, b]` (recorta espacios) | 200 |
  | `productIds=a&productIds=` | `[a, null]` | 400 (`@NotNull` del elemento) |
  | `productIds=abc` | fallo de conversión | 400, mensaje fijo «Formato de valor inválido.», `field: productIds` (handler de la 003) |
  | 101 identificadores | lista de 101 | 400, `errors: [{field: productIds}]` (`@Size`) |

  Sin `@NotNull` en el elemento, un hueco llegaría como `null` hasta el servicio; por eso es
  obligatorio.
- **Servicio** (`StockAvailabilityService`, `@Transactional(readOnly = true)`, sin
  `@PreAuthorize`):
  1. `LinkedHashSet` para quitar repetidos conservando el orden.
  2. `catalogProducts.findAllById(ids)` y filtro `status == PUBLISHED` (1 sentencia).
  3. `stockLevels.findAllById(publicados)` (1 sentencia); sin fila → stock 0 (R3).
  4. Respuesta en el orden de la petición: `[{productId, available}]` con `available = quantity >
     0`. Ni cantidades, ni versión, ni umbral, ni `lowStock` (FR-015).
  Inexistentes, borradores y despublicados se omiten igual: los tres casos salen del mismo filtro
  (FR-016).
- **Consistencia** (FR-018, SC-001): sin caché. Ajustes, publicaciones y despublicaciones son
  síncronos en su transacción, así que la siguiente consulta los ve.
- **Seguridad**: `inventory.config.InventorySecurityConfiguration` define un `SecurityFilterChain`
  `@Order(3)` con la forma exacta de `CatalogSecurityConfiguration` (R8 de la 003):
  `securityMatcher` para `GET`, `HEAD` y `OPTIONS` sobre la ruta exacta
  `/api/v1/stock-availabilities`, `permitAll`, sin sesión, CSRF deshabilitado, CORS por defecto y
  **sin `oauth2ResourceServer`** (un token caducado no produce 401; invitado, cliente y admin ven lo
  mismo). Un `POST` anónimo cae en la cadena por defecto → 401.
- **Constitución V** («acceso anónimo limitado a lectura de catálogo y reseñas públicas»): la
  disponibilidad es **lectura del catálogo**: informa, solo para productos publicados (los mismos
  que el catálogo público muestra), un dato que el visitante ve junto al producto en la tienda
  (disponible o agotado). No revela nada que no sea público (ni cantidades ni productos no
  publicados), es de solo lectura y no es un recurso de usuario. Que la ruta no cuelgue de
  `/api/v1/products` es una consecuencia de la frontera de módulo (la ruta pertenece a
  `inventory`), no un cambio de naturaleza. **Cabe en el texto vigente; no se propone enmienda.**
- **Por qué `GET` con parámetros y no `POST` con cuerpo**: es una lectura idempotente y cacheable;
  100 UUID ocupan ~3,7 KB de URL, por debajo de los 8 KB que Tomcat admite por defecto en la línea
  de petición. Un `POST` de lectura exigiría otra excepción en V.
- **Alternatives considered**: añadir `available` a las respuestas del catálogo público (lo prohíbe
  FR-021); `GET /api/v1/products/{id}/availability` por producto (no cumple SC-004: una petición por
  página); `POST /api/v1/stock-availabilities` (lectura con verbo de escritura).

## R10. Identidad del administrador: claim `email` (decisión R0-1)

- **Decision**:
  - `identity.application.AccessTokenIssuer.issue(UUID userId, Role role, String email)` añade
    `.claim("email", email)`. Sus dos llamadas (`AuthenticationService` en el login y
    `RefreshTokenService` en la rotación) pasan `user.getEmail()`. El cuerpo HTTP de la 002 no
    cambia (sigue siendo `{access_token, token_type, expires_in}`); el token lleva un claim más.
    `AuthFlowIT` comprueba `roles` y sigue pasando. La descripción del token en
    `identity.web.TokenResponse` (`@Schema`) y en `specs/002-identity-access/contracts/openapi.yaml`
    pasa de «claims `sub`, `roles`, `iss`, `iat`, `exp`» a incluir `email` (solo documentación).
  - `inventory.web` construye `AdminRef` desde `@AuthenticationPrincipal Jwt`: `id =
    UUID.fromString(jwt.getSubject())`, `email = jwt.getClaimAsString("email")`. Si falta el claim
    o el `sub` no es un UUID → `AdminTokenException` (401, `type` `about:blank`, `detail`
    constante). Solo afecta a tokens emitidos antes del despliegue (vigencia de 15 min).
  - El correo se copia al movimiento en ese momento y no se actualiza (Clarify 2).
- **Por qué no una fachada en `identity`**: añade una dependencia `inventory → identity` y una
  consulta por ajuste, para un dato que el token ya puede llevar.
- **Privacidad**: el correo ya es del propio usuario que tiene el token; el JWT no se registra en
  logs (Higiene) y `stock_movements.admin_email` solo lo leen administradores. El evento
  `UserRegistered` sigue sin PII.
- **Test support** (`TestSecurityConfiguration.TestTokens`, 001): se añade una sobrecarga
  `token(String subject, List<String> roles, String email)`. Los métodos existentes no cambian.
- **Alternatives considered**: guardar solo `admin_id` (contradice Clarify 2); una fachada
  `identity.UserDirectory` (dependencia nueva).

## R11. Errores

- **Decision**: en `inventory.application`, con el patrón de `StaleProductVersionException`:

  | Clase | Estado | `type` | `detail` |
  |-------|--------|--------|----------|
  | `InsufficientStockException` | 409 | `urn:mangateca:problem:insufficient-stock` | El ajuste dejaría el stock bajo cero. |
  | `StaleStockVersionException` | 409 | `urn:mangateca:problem:stale-stock-version` | El stock cambió desde la última lectura. |
  | `InventoryNotFoundException` | 404 | `about:blank` | Recurso no encontrado. |

  En `inventory.web`: `AdminTokenException` (401, `about:blank`, «Token de acceso inválido.»).
- `stale-stock-version` es un tipo **distinto** de `stale-version` (productos, 004): el panel sabe
  qué recargar. FR-020 exige que difiera de `insufficient-stock`; diferirlo también del de producto
  es gratis y evita ambigüedad.
- **404 igual que `CatalogNotFoundException`**: `inventory` no puede usar esa clase (es interna de
  `catalog.application`), así que `InventoryNotFoundException` replica su contenido exacto (estado,
  `type`, `title` y `detail`). `GlobalExceptionHandler` normaliza `title` e `instance`, así que el
  cuerpo es idéntico. Un test compara ambos cuerpos.
- Ningún `detail` incluye el stock actual, la cantidad enviada ni la versión (FR-020).
- **Carreras por restricción** (R3): un helper package-private `inventory.application.ConstraintNames`
  (copia del de `catalog`, ~20 líneas; el de `catalog` es interno) da el nombre de la restricción
  violada sin leer mensajes. Traducciones:

  | Restricción | Dónde | Resultado |
  |-------------|-------|-----------|
  | `stock_levels_product_id_fkey` | listener (creador) | fin normal, publicación `COMPLETED` |
  | `stock_levels_product_id_fkey` | ajuste (creador) | 404 |
  | `stock_movements_product_id_fkey` | ajuste | 404 |
  | `stock_movements_product_version_uk` | ajuste | 409 `stale-stock-version` |
  | cualquier otra | — | se relanza (500: error de programación, p. ej. un `CHECK` que el dominio debía impedir) |
- `GlobalExceptionHandler` no cambia.

## R12. Paginación: `PageParams` y `PageResponse` replicados en `inventory.web`

- **Decision**: `inventory.web` define sus propios `PageParams` y `PageResponse` con las mismas
  reglas que los de `catalog.web` (R4 de la 003): `page` 0..1 000 000 (defecto 0), `size` 1..100
  (defecto 20), fuera de rango → 400; JSON `{content, page: {size, number, totalElements,
  totalPages}}`. No se importan desde `catalog.web` (interno).
- **Trade-off (VII)**: mover ambos records a `platform.web` como interfaz con nombre crearía la
  primera dependencia de `catalog` hacia `platform` por tipos y cambiaría imports en los 7
  controladores de 003/004 y sus tests, para dos records de ~40 líneas. La duplicación aparece por
  primera vez en esta feature (2 escenarios reales: VII permite extraer, no lo exige). Se acepta
  la copia y se fija el disparador: **cuando un tercer módulo (006 o 007) necesite paginar**, se
  mueven a `platform` en una tarea propia. Un test de contrato de `inventory` comprueba los mismos
  límites y mensajes que los de `catalog` para detectar divergencias.

## R13. Configuración del umbral

- **Decision**: `inventory.config.InventoryProperties` como `@ConfigurationProperties("mangateca.inventory")`
  `record (@DefaultValue("5") int lowStockThreshold)` con validación en el constructor compacto
  (`< 0` → `IllegalArgumentException` con el nombre de la propiedad), patrón de
  `IdentityProperties`. Registrado con `@EnableConfigurationProperties` en
  `inventory.config.InventoryConfiguration`. `application.yaml` añade
  `mangateca.inventory.low-stock-threshold: 5`. Un valor inválido impide arrancar (fail-fast).
- Los servicios reciben `InventoryProperties` (mismo módulo).
- Test unitario: valor por defecto, 0 aceptado, negativo rechazado. Un IT con
  `@TestPropertySource(properties = "mangateca.inventory.low-stock-threshold=5")` cubre el escenario
  0/5/6 de US4 con el valor explícito.

## R14. Transacciones

- `StockQueryService` (stock, historial, listado): `@Transactional(readOnly = true, isolation =
  REPEATABLE_READ)` y `@PreAuthorize("hasRole('ADMIN')")` en la clase.
- `StockAvailabilityService`: `@Transactional(readOnly = true, isolation = REPEATABLE_READ)`, sin
  `@PreAuthorize` (público).
- **Por qué `REPEATABLE_READ` en las lecturas**: cada operación combina sentencias de dos módulos
  (fachada de `catalog` + `stock_levels`). Con el `READ COMMITTED` por defecto de PostgreSQL, cada
  sentencia ve su propia instantánea, y un borrado o una publicación entre ambas daría una
  respuesta mezclada (un producto que existe con su fila ya borrada, un elemento del listado sin
  título). Con `REPEATABLE_READ` todas las sentencias ven la misma instantánea. En PostgreSQL, una
  transacción de solo lectura en ese nivel no bloquea ni falla por serialización, así que el costo
  es nulo. Spring lo aplica con `JpaTransactionManager` + `HibernateJpaDialect` (documentación de
  Spring Framework consultada): exige que Hibernate retenga la conexión durante la transacción
  (modo de liberación `ON_CLOSE`). `HibernateJpaVendorAdapter` de Spring ORM 7.0.10, que usa la
  autoconfiguración de Boot, fija `hibernate.connection.handling_mode =
  DELAYED_ACQUISITION_AND_HOLD` con `prepareConnection = true` por defecto (verificado en el
  bytecode), y el proyecto no lo cambia. Si alguien lo cambiara, `HibernateJpaDialect` lanzaría
  `InvalidIsolationLevelException` al empezar la transacción, y cualquier IT de lectura lo
  detectaría.
- `StockAdjustmentService`: `@Transactional` (aislamiento por defecto, `READ COMMITTED`) y
  `@PreAuthorize("hasRole('ADMIN')")`. No usa `REPEATABLE_READ`: debe ver la fila que el creador
  acaba de confirmar en su transacción propia (R3); la consistencia de la escritura la dan la
  versión, la FK y la restricción única.
- `StockLevelCreator.createIfAbsent`: `@Transactional(propagation = REQUIRES_NEW)` (R3).
- `StockLevelInitializer`: la transacción la abre `@ApplicationModuleListener` (`REQUIRES_NEW`).
- `CatalogProducts` (fachada): `@Transactional(readOnly = true)`; se une a la transacción del
  llamador y hereda su aislamiento.

## R15. Estrategia de pruebas

- **Obligatorios (VI)**:
  1. `ModularityTests` existente (sin ciclos, `inventory → catalog` solo por API pública) y el
     smoke test existente.
  2. Unitarios sin Spring: `StockLevelTests`, `AdjustmentReasonTests`, `StockMovementTests`,
     `InventoryPropertiesTests`. Además `AccessTokenIssuerTests` (identity): es la única prueba de
     que el token **real** lleva el claim `email` del que depende Clarify 2 (los IT acuñan sus
     tokens con `TestTokens`, que no pasan por `AccessTokenIssuer`); sin ella, un emisor sin el
     claim solo fallaría en producción, con 401 en todo ajuste.
  3. Seguridad (`InventorySecurityIT`): las 4 operaciones admin con anónimo 401 y CUSTOMER 403
     (cuerpo válido e inválido en el `POST`); disponibilidad anónima 200 (también con un token
     caducado) y `POST`/`PUT`/`DELETE` anónimos a esa ruta → 401.
  4. Flujo feliz de cada endpoint.
- **Un test por escenario de `spec.md`** (pedido explícito de la spec), con Testcontainers:
  - `StockLevelInitializerIT` (`@SpringBootTest` + `@EnableScenarios`): crear un producto con
    `ProductAdminService` → `Scenario` espera la fila (`findById` no vacío) con cantidad 0 y
    `updated_at = created_at`; re-entrega del evento idempotente (sigue habiendo una fila, sin
    cambios); evento de un producto ya eliminado → sin fila, sin excepción y la publicación en
    `event_publication` con `completion_date` no nula.
  - `StockQueryIT`: US1 Escenario 1 (producto recién creado por la API con stock 0, stock bajo,
    versión 0 y `updatedAt` = `created_at` leído de la BD), con y sin fila de stock.
  - `InventoryMigrationIT`: V5 sobre una base con productos de V4 → una fila por producto con 0,
    versión 0 y `updated_at = created_at`.
  - `StockAdjustmentIT`: escenarios de US2 (incluido versión obsoleta + stock insuficiente) y
    ajuste sin fila (versión 0).
  - `StockConcurrencyIT`: dos ajustes con la misma versión en hilos (`CountDownLatch`) → uno 201 y
    otro 409; historial con `stock_version` 1..N sin huecos.
  - `StockHistoryIT`, `StockLevelListIT` (umbral 0/5/6, orden, filtros combinados).
  - `StockLevelLargeStatusFilterIT`: 70 000 productos en `DRAFT` (`generate_series` por SQL) →
    `GET /admin/stock-levels?status=DRAFT` responde 200 con `totalElements = 70 000` (prueba que
    el filtro viaja como un solo parámetro, R8).
  - `DraftDeletionCascadeIT`: eliminar un borrador con stock e historial → filas borradas (también
    verifica que `CatalogTestData.clear()` no necesita cambios).
  - `StockAvailabilityIT`: mezcla publicado/agotado/borrador/inexistente, repetidos, orden,
    despublicar, republicar, sin cantidades en el JSON.
  - `InventoryNotFoundIT`: el 404 de `inventory` es idéntico al de `catalog`.
- **`@WebMvcTest`** de los 3 controladores con la capa de aplicación mockeada: validación del
  cuerpo (signo, 0, ±100 000, nota de 501 caracteres tras recortar, motivo desconocido, versión
  ausente), `productIds` (cada fila de la tabla de R9: ausente, vacío, hueco `a,,b`, espacios,
  mal formado, 101) y token sin `email` → 401.
- **Datos**: `CatalogTestData` (sin cambios) para productos; helper nuevo
  `src/test/java/com/mangateca/api/inventory/support/InventoryTestData` (`JdbcClient`) para fijar
  stock y movimientos sin pasar por el servicio. Mocks solo de repositorios, `Clock`,
  `CatalogProducts` (en unitarios de servicio) y la capa de aplicación en `@WebMvcTest`.
- **Tests de 001–004**: no cambian sus aserciones. Cambios de soporte: la sobrecarga de
  `TestTokens` (R10). Los IT de la 004 que crean productos disparan ahora el listener en segundo
  plano; no afecta a sus aserciones (tablas distintas). Una entrega tardía tras
  `CatalogTestData.clear()` tampoco: `clear()` borra `products` (la cascada vacía las tablas de
  stock) y un `INSERT` posterior del listener viola la FK, se descarta en la transacción del
  creador y la publicación se completa (R3). No queda ninguna fila ni error entre tests.

## R16. Validación de entrada

- **`StockAdjustmentRequest`** `(Integer delta, String reason, @Nullable String note, Long version)`:
  - `@NotNull delta`, `@NotNull @Pattern("RESTOCK|CORRECTION|LOSS") reason` (como `String` para
    que un motivo desconocido sea un 400 **con** `errors: [{field: "reason"}]`, no el 400 sin
    detalle que da Jackson con un `enum`; FR-020 pide el detalle por campo),
    `@NotNull @PositiveOrZero version`.
  - Anotación de clase `@ValidStockAdjustment` (patrón `@ValidPriceRange` de la 003): `delta != 0`,
    `|delta| ≤ 100 000`, signo compatible con el motivo (registra el nodo `delta`) y nota ≤ 500
    caracteres tras `strip()` (registra el nodo `note`). Así los límites de la web y del dominio son
    los mismos: constantes en `StockLevel` (`MAX_ADJUSTMENT = 100_000`) y `StockMovement`
    (`MAX_NOTE_LENGTH = 500`), reutilizadas por el validador (mismo módulo).
- Cuerpo inválido sobre producto inexistente → 400 (el cuerpo se valida antes de buscar,
  Edge Cases), y CUSTOMER con cuerpo inválido → 403 (la cadena de seguridad va antes, R9 de la 004).

## R17. Fuera de alcance confirmado

- Reservas y descuentos (007), caché, notificaciones, bodegas, umbral por producto o editable por
  API, fijar stock absoluto, importación masiva (VII y Out of Scope de la spec).
- Re-publicación automática de eventos incompletos al arrancar.
- Mover `PageParams`/`PageResponse` a `platform` (R12, disparador definido).
