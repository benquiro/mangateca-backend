# Research: Seed Data & Frontend Integration

Decisiones de Phase 0. Cada una: **Decisión**, **Razón**, **Alternativas descartadas**.
Estado de partida verificado en el código el 2026-11-11.

## R1. Mecanismo de carga: segunda instancia de Flyway con historial propio

**Decisión**: la semilla son scripts SQL versionados en `src/main/resources/db/seed/`
(`V1__…`, `V2__…`). Los aplica un `ApplicationRunner` (`SeedDataRunner`, módulo `platform`) que
construye una instancia de Flyway programática, distinta de la del esquema:

- `locations("classpath:db/seed")`, `table("flyway_seed_history")`;
- `baselineOnMigrate(true)` + `baselineVersion("0")`: el esquema ya no está vacío, porque contiene
  `flyway_schema_history`. Con la línea base en 0 se aplican todas las versiones desde la V1.
- `group(true)`: todas las versiones pendientes se aplican en una sola transacción, así que un fallo
  no deja ninguna versión a medias (edge case «versión nueva incompatible»);
- `validateOnMigrate(true)` y `cleanDisabled(true)`, como la instancia principal.

Si la migración semilla falla, el runner relanza el error con el comando de recreación de la base
añadido (`docker compose down -v`, R12). Así el arranque nombra el conflicto e indica cómo
resolverlo, como pide el edge case de la spec.

La instancia no se registra como bean `Flyway`. Si se registrara, `FlywayAutoConfiguration`
(`@ConditionalOnMissingBean(Flyway.class)`) desactivaría la migración del esquema.

**Razón**: Flyway ya cubre FR-003: aplica cada versión una sola vez, registra las aplicadas y no
reaplica las ya aplicadas. Un historial separado evita mezclar las versiones de la semilla con las
del esquema. Si compartieran historial, una migración de esquema V11 posterior a una versión semilla
de numeración mayor fallaría por desorden (`outOfOrder`). Los IDs fijos y el `now()` de la
transacción dan FR-004 y FR-006 sin código propio.

**Alternativas descartadas**:

- *Mismo historial con rango de versiones alto (`V10000__seed`)*: rompe cuando llega la V11 del
  esquema (desorden) y obliga a `outOfOrder=true` también en producción.
- *Cargador Java que use la API pública de cada módulo*: las fachadas no permiten fijar IDs, fechas
  pasadas, estados intermedios ni historiales. Habría que añadir a cada módulo una API de
  «importación» que solo usaría la semilla (VII: código especulativo en producción).
- *Cargador Java por módulo que escriba sus propias tablas*: los movimientos de stock de las órdenes
  cruzan `order` e `inventory`. Coordinarlos exige eventos o un orden de arranque entre módulos, y
  multiplica las piezas para un dato de demostración.
- *`spring.sql.init` (`data.sql`)*: se ejecuta en cada arranque, sin versiones (FR-003).

## R2. Activación solo en local

**Decisión**: `SeedDataRunner` lleva `@ConditionalOnBooleanProperty("mangateca.seed.enabled")`. La
propiedad vale `true` solo en `application-dev.yaml`; no existe en `application.yaml`. El perfil `dev`
lo activa `./mvnw spring-boot:run` (configuración actual del `spring-boot-maven-plugin`). En los
tests la propiedad no se define (los IT existentes no se ven afectados), salvo en `SeedDataIT`, que
la activa con `@SpringBootTest(properties = …)`.

**Razón**: FR-002 y SC-011. Un arranque sin perfil `dev` no crea el bean y no lee `db/seed`.

**Alternativas descartadas**: `@Profile("dev")` (el IT necesitaría activar el perfil `dev` completo,
con Docker Compose); un perfil `seed` aparte (otra pieza de configuración sin uso nuevo).

## R3. Orden respecto al administrador inicial (FR-018)

**Decisión**: `BootstrapAdminRunner` recibe `@Order(0)` y `SeedDataRunner` recibe
`@Order(Ordered.LOWEST_PRECEDENCE)`: primero el administrador configurado y después la semilla. Toda
cuenta semilla se inserta con `ON CONFLICT DO NOTHING` (choque de `users_email_lower_uk` o de `id`).
Los datos dependientes se insertan con `JOIN users u ON u.id = <id semilla>`, así que si la cuenta
semilla no se creó, sus direcciones, carritos y órdenes se omiten.

**Razón**: si la semilla corriera antes, el bootstrap vería un administrador y no crearía el
configurado por el desarrollador. Con este orden se respetan ambos: la cuenta configurada se conserva
(US2-5) y, si su correo coincide con una cuenta semilla, esta se omite.

**Alternativas descartadas**: no fijar orden (dos `ApplicationRunner` sin `@Order` empatan en
`LOWEST_PRECEDENCE` y el orden depende del registro); que la semilla actualice la cuenta existente
(viola «no sobrescribe»).

## R4. Identificadores deterministas (FR-004)

**Decisión**: UUID literales con un patrón legible, válidos como UUID v4 (versión `4`, variante `8`):

```text
5eed0000-EEEE-4000-8000-NNNNNNNNNNNN
         │                └ secuencia decimal de 12 dígitos dentro de la entidad
         └ código de entidad (data-model.md, «Códigos de entidad»)
```

Ejemplo: el producto semilla 3 es `5eed0000-0005-4000-8000-000000000003`. El número conserva el `id`
del JSON del frontend cuando existe, así que la correspondencia de identificadores (Key Entity) se
lee en el propio UUID.

**Razón**: estable entre instalaciones, sin tabla de correspondencias y fácil de reconocer en logs y
peticiones.

**Alternativas descartadas**: `uuid_generate_v5`/`uuid-ossp` (extensión nueva, IDs ilegibles);
tabla de correspondencias (otra tabla que solo usaría la semilla).

## R5. Fechas relativas a la carga (FR-006)

**Decisión**: toda fecha se escribe como `now() - interval '…'`. Dentro de la transacción agrupada
`now()` es constante, así que todas las fechas comparten el mismo ancla. Las fechas se reparten en los
120 días previos. Las órdenes pendientes se crean en `now()` con `payment_deadline = now() + 30 min`
(`Order.PAYMENT_WINDOW`). Las fechas de publicación de productos (`publication_date`) son fechas
editoriales reales y se mantienen absolutas.

**Razón**: SC-007. La orden pendiente es pagable durante sus 30 minutos normales tras la carga y luego
la expira el proceso automático como a cualquier otra (edge case «expiración automática»). El
catálogo de escenarios documenta cómo obtener otra (crear una orden nueva o recrear la base).

**Alternativas descartadas**: fechas absolutas (caducan); plazo de pago mayor solo para la semilla
(violaría la invariante `payment_deadline = created_at + PAYMENT_WINDOW`).

## R6. Invariantes de dominio en datos insertados por SQL (FR-005)

El SQL no pasa por los constructores del dominio, así que la garantía se apoya en tres capas:

1. **Restricciones de la BD** ya existentes (`CHECK`, `UNIQUE`, `EXCLUDE`, FK): precio > 0, formato
   de ISBN, volumen único por serie, `subtotal = unit_price * quantity`, consistencia de cancelación,
   un solo pago aprobado, una dirección predeterminada, `quantity_after >= 0`… PostgreSQL nombra la
   restricción y la fila en el error.
2. **`seed.assert_invariants()`**: función PL/pgSQL creada por la V1 de la semilla en un esquema
   propio, `seed`, que no existe en producción y que Hibernate no valida. Verifica las invariantes
   entre filas y entre tablas que la BD no expresa (lista en data-model.md, «Invariantes
   verificadas»). Ante la primera violación lanza
   `RAISE EXCEPTION 'seed invariant <regla> violated by <tabla> <id>'`. **Toda versión semilla
   termina con `SELECT seed.assert_invariants();`**. Como las versiones van agrupadas en una
   transacción, el fallo revierte todo lo pendiente. Una feature futura que añada una invariante
   reemplaza la función (`CREATE OR REPLACE`) en su propia versión semilla.
3. **`SeedDataIT`** (FR-030, SC-012): reconstruye con los VO del dominio (`Isbn`, `Email`, `Money`…)
   los valores semilla que tienen VO y comprueba por la API la cobertura de estados y de paginación.
   También comprueba que el catálogo público contiene los 44 títulos activos del JSON del frontend
   (SC-002). La lista de títulos va fija en el test, porque el JSON no se lee del otro repositorio.

**Razón**: los callbacks de Flyway no pueden ejecutarse en la transacción de la migración
(documentación de Flyway, *Group setting*). Por eso la comprobación vive dentro de cada script.

**Alternativas descartadas**: callback `afterMigrate.sql` (corre después del commit: dejaría datos
parciales); comprobar solo en el IT (en local un dato inválido se cargaría igualmente).

## R7. Stock derivado de los movimientos (FR-009, FR-016, SC-004)

**Decisión**: el script de inventario declara, por producto, el **stock objetivo** y los movimientos
explícitos: correcciones, pérdidas y reposiciones posteriores. Los movimientos `ORDER` y `RELEASE` se
generan desde las líneas de las órdenes insertadas. Después, en SQL:

1. inserta una reposición inicial de balance (`RESTOCK`, 120 días antes de la carga) con
   `delta = objetivo − Σ(resto de deltas)`, solo si es > 0;
2. calcula `quantity_after` (suma acumulada) y `stock_version` (`row_number()`) con funciones de
   ventana ordenadas por `(created_at, id)`;
3. fija `stock_levels.quantity = Σ delta` y `stock_levels.version = nº de movimientos`.

**Razón**: el stock cuadra con los movimientos por construcción, aunque una orden se omita por
FR-018. El autor de la semilla solo razona en «stock final deseado».

**Alternativas descartadas**: escribir `quantity_after` y versiones a mano (cientos de valores
acoplados; cualquier cambio en una orden obliga a recalcular la cadena).

## R8. Contraseña de demostración común (FR-010)

**Decisión**: `Mangateca2026!` (14 caracteres; cumple `PasswordPolicy`: 8–64 puntos de código y
≤ 72 bytes). Se guarda un único hash `{bcrypt}$2a$10$…`, generado una vez con
`PasswordEncoderFactories.createDelegatingPasswordEncoder()`, el mismo codificador que la aplicación.
El hash se escribe como literal en el script de cuentas. `SeedDataIT` inicia sesión con cada cuenta
documentada (SC-006).

**Razón**: el texto en claro de los hashes del JSON del frontend no está documentado. Una contraseña
única es la que se pidió en la clarificación. No es un secreto en el sentido de la Higiene
Operacional: solo abre cuentas que existen en la base local (Complexity Tracking, plan.md).

**Alternativas descartadas**: `pgcrypto` `crypt()` (extensión nueva y hash `$2a$` sin el prefijo
`{bcrypt}` del codificador delegante); una contraseña por cuenta (no pedida).

## R9. Volumen para la paginación (FR-006a)

**Decisión**: el tamaño por defecto es 20 en todos los `PageParams`. La semilla asegura ≥ 21 registros
en cada listado exigido: 47 productos (44 publicados), 22 cuentas, 22 órdenes del cliente principal
(≥ 30 en total) y ≥ 21 movimientos de «Berserk, Vol. 1».

**Razón**: SC-003a pide al menos dos páginas, sin más volumen.

## R10. Contrato OpenAPI versionado y control de desviación (FR-019–FR-024)

**Decisión**:

- Copia versionada en `docs/api/openapi.json`, generada desde `/v3/api-docs` con
  `springdoc.writer-with-order-by-keys=true` y `springdoc.writer-with-default-pretty-printer=true`
  (salida determinista y legible en los diffs). Las dos propiedades van en `application.yaml`. Solo
  cambian el formato y el orden de claves, no el contenido: la ruta y el documento siguen siendo
  compatibles (FR-024).
- `OpenApiContractIT` (Testcontainers, sin semilla): obtiene `/v3/api-docs` y lo compara como árbol
  JSON con la copia versionada. Si difieren, falla con un mensaje que nombra el primer puntero JSON
  distinto y el comando de regeneración. Con `-Dmangateca.openapi.update=true` reescribe la copia en
  lugar de fallar. Surefire propaga las propiedades de usuario de Maven al JVM de test; esto se
  comprueba en la tarea correspondiente.
- El mismo IT audita el documento (FR-021, FR-022):
  - toda operación bajo `/api/v1` declara una respuesta 2xx y al menos una 4xx con contenido
    `application/problem+json`;
  - las operaciones anónimas declaran `security: []` y el resto hereda `bearerAuth`. El conjunto
    anónimo esperado se escribe explícito en el test: los 4 endpoints de `/api/v1/auth/` y los `GET`
    públicos de catálogo y disponibilidad que hoy abren `CatalogSecurityConfiguration` e
    `InventorySecurityConfiguration`.
- Los huecos que revele la auditoría se cierran **solo con anotaciones**. Por ejemplo,
  `@SecurityRequirements` vacío en los controladores públicos, como ya hace `AuthController`, o
  `@ApiResponse` de error que falten. Ningún comportamiento cambia.

**Razón**: no hace falta dependencia nueva (III). El
`springdoc-openapi-maven-plugin` exigiría un ADR y levantar la aplicación en la fase
`integration-test`. Un IT ya forma parte de la verificación (SC-009).

**Alternativas descartadas**: plugin Maven de springdoc (dependencia y ciclo de vida nuevos);
comparar texto (frágil ante el orden de claves); YAML (springdoc lo publica, pero el frontend genera
el cliente desde JSON).

## R11. CORS (FR-025–FR-028)

**Decisión**: en `SecurityConfiguration.corsFilter` se añaden
`setExposedHeaders(List.of("Location", "Retry-After"))` y `setMaxAge(Duration.ofHours(1))`. Los
orígenes, las credenciales, los métodos, las cabeceras de petición y la validación de
`CorsProperties` (sin `*`) no cambian.

**Razón**: es el cambio mínimo que cierra US4-1 a US4-3. Una hora es un valor habitual: los navegadores
limitan `Access-Control-Max-Age` por su cuenta (Chromium a 2 h), así que un valor mayor no aporta nada.

**Alternativas descartadas**: hacer configurables las cabeceras expuestas o el `max-age` (no se pidió;
VII).

## R12. Restablecimiento (FR-003a)

**Decisión**: `docker compose down -v` borra el contenedor y su volumen anónimo. El siguiente
`./mvnw spring-boot:run` crea una base vacía y aplica el esquema y todas las versiones semilla. La
aplicación no expone ninguna operación de restablecimiento.

**Razón**: `compose.yaml` no declara volúmenes con nombre. Docker Compose (`start-and-stop`) solo
detiene el contenedor al cerrar la aplicación, así que los datos persisten entre arranques y solo
`down -v` los elimina.

## R13. Origen y transformación de los datos del frontend (FR-007, FR-017)

**Decisión**: los `db/*.json` del frontend se convierten **una vez**, durante la implementación, a los
scripts SQL. El script de conversión no se versiona. Desde ese momento la fuente es el SQL (Assumption
de la spec). Reglas de conversión en data-model.md, «Correspondencia con el JSON del frontend».

**Razón**: la semilla diverge del JSON a propósito (estados, volumen, flujos). Mantener un convertidor
vivo duplicaría la fuente de verdad.

**Alternativas descartadas**: leer el JSON en tiempo de ejecución (spec: no se lee del otro
repositorio); versionar el JSON y un convertidor Java (dos fuentes que pueden divergir).
