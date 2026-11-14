# Feature Specification: Higiene operacional e integración continua

**Feature Branch**: `027-operational-hygiene-ci`

**Created**: 2026-11-14

**Status**: Draft

**Input**: User description: "027-operational-hygiene-ci │ 1 + 2 (CI, perfil dev, cleanup jobs) │ platform, identity, cart"

## Contexto

Las features 001 a 026 completaron la plataforma, la seguridad, la observabilidad, el rendimiento y la documentación pública de la API, pero quedan tres brechas operacionales entre los módulos de plataforma (`platform`), identidad (`identity`) y carrito (`cart`):

1. **Sin verificación de compilación y pruebas en integración continua**: el repositorio ejecuta automáticamente el escaneo de dependencias (feature 020) y la publicación de la documentación (feature 026), pero ningún flujo automatizado compila el proyecto ni ejecuta la verificación completa (arquitectura modular, cero advertencias de compilación, pruebas unitarias y de integración, contrato OpenAPI y semilla) en cada cambio propuesto o integrado en la rama principal. La feature 020 dejó explícitamente fuera de alcance compilar y ejecutar las pruebas en integración continua.
2. **Fricción e inconsistencias en el perfil de desarrollo local (`dev`)**:
   - En el entorno de desarrollo local, el endpoint de métricas (`/actuator/prometheus`) permanece cerrado salvo que quien desarrolla exporte manualmente la contraseña del recolector antes de arrancar, lo que añade pasos manuales y provoca errores de autenticación si no coincide con el stack local de observabilidad.
   - Las cuotas por defecto del límite de peticiones (10 por minuto en autenticación, 120 por minuto en general) están dimensionadas para producción y pueden agotarse durante pruebas manuales repetidas o recorridos de integración local en `dev`.
   - No existe una salvaguarda que impida activar el perfil `dev` (que habilita carga de semilla de demostración, claves JWT efímeras, orígenes HTTP y valores locales) al mismo tiempo que otro perfil de despliegue, ni una verificación que garantice que todos los ajustes de conveniencia residen exclusivamente en `dev` sin alterar las exigencias de producción (incluyendo mantener la cookie de renovación con `HttpOnly`, `Secure` y `SameSite` explícito conforme a la Constitución V).
3. **Acumulación indefinida de registros transitorios en identidad y carrito**:
   - La plataforma ya limpia a diario las publicaciones de eventos completadas con más de 7 días (feature 016) y expira las órdenes impagas vencidas (feature 007), pero los tokens de renovación expirados o revocados en `identity` permanecen indefinidamente en la base de datos.
   - Los carritos abandonados o vacíos durante largo tiempo en `cart` tampoco se depuran nunca. La feature 006 dejó explícitamente fuera de alcance la expiración automática de carritos inactivos.

Esta feature cierra esos tres frentes sin alterar los contratos públicos de la API ni relajar las reglas de seguridad de producción ni la Constitución.

## Clarifications

### Session 2026-11-14

El usuario eligió las opciones recomendadas en las tres preguntas de alcance:

- Q: ¿Cómo debe comportarse la cookie `refresh_token` en el perfil `dev` respecto a la regla de la Constitución V (`cookies HttpOnly, Secure y SameSite explícito`) y los ajustes de `dev`? → A: Mantener `Secure=true`, `HttpOnly=true` y `SameSite` explícito siempre (cumplimiento estricto de la Constitución V sin enmienda) y centrar la mejora del perfil `dev` en la credencial local por defecto de métricas (`mangateca-local`), cuotas de límite de peticiones holgadas y salvaguardas de aislamiento del perfil `dev`.
- Q: ¿Qué criterio debe usar el trabajo de limpieza de `refresh_tokens` para no debilitar la detección de robo de sesión por reutilización de un token rotado (feature 002, FR-013)? → A: Eliminar los tokens cuya fecha de expiración (`expires_at`) sea anterior a `now - retention` (por defecto `retention = P7D`), estén o no revocados; así todo token rotado o revocado se conserva durante toda la vigencia de su generación más el margen de retención, preservando al 100 % la detección de robo de familia.
- Q: ¿Los carritos vacíos (sin líneas en `cart_items`, como quedan tras vaciar el carrito o completar un checkout) deben limpiarse con el mismo umbral que los carritos con productos abandonados, o con un umbral distinto? → A: Un único criterio uniforme: eliminar todo carrito cuya última modificación (`updated_at`) sea anterior a `now - retention` (por defecto `P30D`), tenga o no líneas (en cascada con `cart_items`).
- Q: ¿Qué cuotas por minuto del límite de peticiones (`auth` y `general`) debe definir por defecto el perfil de desarrollo local `dev`? → A: `auth = 60` y `general = 600` peticiones por minuto en `dev` (producción conserva `10/min` y `120/min`).
- Q: ¿Cómo debe resolverse la autorreferencia `replaced_by` en `refresh_tokens` cuando se eliminan tokens expirados de una cadena de rotación? → A: Poner en `NULL` la referencia `replaced_by` de cualquier fila que apunte a un token que se va a eliminar (`ON DELETE SET NULL` o desvinculación equivalente en el esquema/consulta), para no fallar por integridad referencial ni borrar tokens más recientes que aún están dentro de su ventana de retención.
- Q: ¿Cómo deben comportarse los trabajos de limpieza de tokens y carritos con las Operaciones concurrentes de usuarios y las métricas de observabilidad? → A: Ejecutar un borrado directo acotado por predicado temporal sin bloquear filas activas (`expires_at < cutoff` y `updated_at < cutoff`) y exponer contadores de registros eliminados en `/actuator/prometheus` (`mangateca_identity_refresh_tokens_cleaned_total` y `mangateca_cart_abandoned_carts_cleaned_total`), además del log estructurado con `requestId`.

## Actores

- **Desarrollador / Mantenedor**: miembro del equipo que levanta el entorno local en el perfil `dev`, ejecuta pruebas manuales e integra cambios mediante pull requests hacia la rama principal.
- **Pipeline de integración continua**: proceso automatizado que verifica cada pull request y cada cambio en la rama principal antes de darlo por bueno.
- **Operador**: responsable de que la base de datos y el proceso en ejecución mantengan un tamaño acotado y un comportamiento predecible en el tiempo.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Verificación automática de compilación, arquitectura y pruebas en integración continua (Priority: P1)

Un desarrollador abre o actualiza un pull request contra la rama principal, o integra un cambio en ella. Sin intervención manual, la integración continua compila el proyecto sin advertencias, verifica los límites modulares y ejecuta la suite completa de pruebas (incluidas las que requieren base de datos efímera, la verificación del contrato OpenAPI y la semilla). Si cualquier comprobación falla, el flujo marca el cambio como fallido e identifica la causa.

**Why this priority**: sin una puerta automática en cada cambio, las garantías de la Constitución (cero advertencias, límites modulares, pruebas vitales y fidelidad del contrato) dependen de que cada persona recuerde ejecutar la verificación en su máquina antes de fusionar.

**Independent Test**: abrir un cambio o disparar el flujo de integración continua sobre la rama actual y comprobar que ejecuta la verificación completa de principio a fin y reporta éxito; introducir un fallo deliberado (una advertencia de compilación o un test fallido) y comprobar que el flujo falla.

**Acceptance Scenarios**:

1. **Given** un pull request abierto o actualizado contra la rama principal, **When** se ejecuta el flujo de integración continua, **Then** compila sin advertencias y ejecuta todas las pruebas unitarias, de arquitectura y de integración contra una base de datos efímera, reportando el resultado en el pull request.
2. **Given** un cambio que llega a la rama principal o una ejecución lanzada a demanda, **When** se ejecuta el flujo de integración continua, **Then** corre la misma verificación completa que en un pull request.
3. **Given** un cambio con una advertencia de compilación, una violación de límites entre módulos, una desviación del contrato OpenAPI o un test fallido, **When** se ejecuta el flujo de integración continua, **Then** el flujo termina en error y deja visible qué comprobación falló.
4. **Given** varias actualizaciones seguidas sobre la misma rama de un pull request, **When** se lanza una nueva ejecución, **Then** la ejecución anterior en curso de esa misma rama se cancela para no desperdiciar recursos, sin cancelar ejecuciones de la rama principal.

---

### User Story 2 - Perfil de desarrollo local completo, aislado y sin fricción manual (Priority: P1)

Un desarrollador arranca la aplicación en modo desarrollo (`dev`) con un único comando y sin definir variables de entorno previas. Puede consultar las métricas locales con la credencial de desarrollo por defecto y probar repetidamente la API y los flujos de autenticación sin sufrir bloqueos accidentales por cuotas de producción, mientras que cualquier entorno fuera de `dev` y `test` conserva intactas todas las exigencias de producción y el sistema impide mezclar por error el perfil `dev` con otros perfiles.

**Why this priority**: el perfil `dev` es la herramienta diaria del equipo y de quien integra el frontend; eliminar pasos manuales innecesarios y blindar que `dev` no se combine con perfiles productivos refuerza el arranque local de un solo comando establecido desde la feature 001.

**Independent Test**: arrancar la aplicación con el perfil `dev` sin variables de entorno adicionales, verificar que las métricas locales responden con la credencial de desarrollo documentada, que las cuotas ampliadas de `dev` están activas, que las reglas estrictas siguen activas cuando no se declara `dev` ni `test`, y que combinar `dev` con otro perfil aborta el arranque.

**Acceptance Scenarios**:

1. **Given** la aplicación arrancada en el perfil `dev` sin variables de entorno adicionales, **When** el desarrollador o el stack local de observabilidad consulta el endpoint de métricas con la credencial local por defecto de `dev`, **Then** obtiene las métricas sin haber tenido que exportar variables antes de arrancar.
2. **Given** la aplicación arrancada en un entorno de producción (sin perfil `dev` ni `test`) sin la variable de entorno de la contraseña de métricas, **When** alguien consulta el endpoint de métricas, **Then** el endpoint permanece cerrado y rechaza todo acceso, igual que hoy.
3. **Given** la aplicación arrancada en el perfil `dev`, **When** el desarrollador repite inicios de sesión y llamadas desde el entorno local durante sus pruebas manuales, **Then** dispone de cuotas de desarrollo holgadas que evitan bloqueos accidentales por límite de peticiones, sin desactivar el mecanismo ni alterar los valores por defecto de producción.
4. **Given** un intento de arrancar la aplicación combinando el perfil `dev` con cualquier otro perfil (por ejemplo, `dev,prod` o `dev,staging`), **When** se inicializa la aplicación, **Then** el arranque falla de inmediato con un mensaje claro que impide ejecutar datos semilla o claves efímeras junto a otro perfil.
5. **Given** cualquier entorno (`dev`, `test` o producción), **When** se emite o borra la cookie del token de renovación, **Then** conserva siempre los atributos `HttpOnly`, `Secure` y `SameSite` explícito exigidos por la Constitución.

---

### User Story 3 - Limpieza periódica de tokens de renovación y carritos obsoletos (Priority: P2)

El sistema ejecuta tareas programadas de limpieza que eliminan de la base de datos los tokens de renovación cuyo vencimiento superó el periodo de retención y los carritos cuya inactividad superó el umbral configurado, dejando trazabilidad en los logs con identificador de correlación y sin afectar jamás a las sesiones vigentes, a la detección de robo de sesión ni a los carritos activos.

**Why this priority**: evita el crecimiento ilimitado de las tablas transitorias de identidad y carrito en producción y mantiene la higiene operacional al mismo nivel que la tabla de publicaciones de eventos, sin bloquear el desarrollo diario.

**Independent Test**: insertar tokens de renovación vigentes, recién revocados (con expiración futura o reciente) y antiguos (con expiración anterior al umbral de retención, incluidos los encadenados por rotación), así como carritos activos y carritos inactivos (con y sin líneas) más allá del umbral de 30 días, ejecutar las tareas de limpieza y comprobar que solo se eliminan los registros vencidos y que los activos permanecen intactos.

**Acceptance Scenarios**:

1. **Given** tokens de renovación cuya fecha de expiración es anterior al horizonte de retención (tanto expirados sin revocar como revocados o rotados) y tokens vigentes o con fecha de expiración dentro del horizonte de retención, **When** se ejecuta la limpieza de identidad, **Then** se eliminan únicamente los tokens cuya expiración superó la retención (resolviendo sin error las referencias entre tokens rotados) y los demás se conservan intactos.
2. **Given** un token de renovación revocado o rotado recientemente cuya fecha de expiración aún no supera el horizonte de retención, **When** se ejecuta la limpieza de identidad, **Then** el token se conserva para que la detección de robo por reutilización (feature 002, FR-013) siga funcionando durante toda la vida útil de la sesión.
3. **Given** carritos (con líneas o vacíos) cuya última modificación supera el periodo de inactividad configurado (30 días por defecto) y carritos modificados dentro de ese periodo (incluidos todos los de la semilla de demostración), **When** se ejecuta la limpieza de carritos, **Then** se eliminan únicamente los carritos inactivos junto con sus líneas y los carritos recientes se conservan intactos.
4. **Given** cualquier ejecución programada de limpieza de identidad o de carrito, **When** corre, **Then** genera su propio identificador de correlación en los logs estructurados, informa el resultado de la ejecución con el número de registros eliminados y sin incluir datos personales ni tokens, y puede desactivarse por configuración en el perfil de pruebas.

---

### Edge Cases

- **Cadena de rotación de tokens (`replaced_by`)**: un token de renovación rotado es referenciado por su predecesor mediante `replaced_by`. Si un token antiguo elegible para borrado es referenciado por otro, o referencia a un token más nuevo que aún está dentro de la ventana de retención, la limpieza debe desvincular o eliminar sin fallar por restricción de clave foránea y sin borrar el token más nuevo que aún debe conservarse.
- **Detección de robo de sesión (reutilización de token revocado)**: como el corte se evalúa sobre la fecha de expiración (`expires_at < now - retention`, con 7 días de retención por defecto), un token rotado o revocado nunca se borra mientras su generación original siga vigente ni durante los 7 días posteriores a su expiración.
- **Carrito modificado justo mientras corre la limpieza**: si un cliente agrega o modifica su carrito al mismo tiempo que se ejecuta la tarea de limpieza, su marca de última modificación se actualiza y no cumple la condición de borrado por antigüedad.
- **Carritos de la semilla de demostración en `dev`**: los carritos de la semilla tienen fechas relativas de hasta 13 días de antigüedad (`now() - interval '13 days'`, `'10 days'`, `'3 days'`). Con el umbral por defecto de 30 días de inactividad (`P30D`), la tarea programada nunca borra los escenarios de demostración recién sembrados.
- **Entorno de pruebas (`test`)**: igual que la expiración de órdenes y la limpieza de eventos, las tareas programadas de limpieza de tokens y carritos están desactivadas en segundo plano en el perfil `test` para evitar interferencias no deterministas; las pruebas las invocan de forma explícita.
- **Combinación accidental del perfil `dev` con otros perfiles**: si alguien arranca con `SPRING_PROFILES_ACTIVE=dev,prod` (o cualquier perfil adicional junto a `dev`), la aplicación aborta el arranque antes de servir tráfico ni ejecutar la semilla.
- **Fuga accidental de valores de `dev` a producción**: ningún valor relajado de `dev` (contraseña local de métricas, cuotas ampliadas, semilla, claves efímeras) reside en la configuración base compartida; todos viven exclusivamente en el perfil `dev`.

## Requirements *(mandatory)*

### Functional Requirements

**Integración continua (`platform`)**

- **FR-001**: El repositorio MUST contar con un flujo de integración continua que ejecute la verificación completa del proyecto en cada pull request hacia `main`, en cada push a `main` y de forma manual (`workflow_dispatch`).
- **FR-002**: El flujo de verificación MUST disponer de un entorno de contenedores funcional para que las pruebas de integración con base de datos efímera se ejecuten exactamente igual que en local, sin omitir tests ni usar bases de datos en memoria.
- **FR-003**: El flujo de verificación MUST fallar si ocurre cualquiera de las siguientes condiciones: advertencia de compilación, violación de límites modulares, fallo de una prueba unitaria o de integración, desviación del contrato OpenAPI versionado o violación de invariantes de la semilla.
- **FR-004**: Las acciones usadas en el flujo de integración continua MUST fijarse por hash de commit inmutable (SHA completo), declarando permisos mínimos de solo lectura sobre el contenido (`contents: read`), un tiempo máximo de ejecución acotado y cancelación de ejecuciones previas en curso para la misma rama de un pull request (sin cancelar las de `main`).

**Perfil de desarrollo local (`platform`, `identity`)**

- **FR-005**: En el perfil `dev`, la configuración MUST proveer valores por defecto listos para usar en desarrollo local sin requerir variables de entorno manuales previas: contraseña local por defecto para el endpoint de métricas (`mangateca-local`, coherente con el stack local de observabilidad) y cuotas del límite de peticiones de `60` peticiones por minuto en `auth` y `600` peticiones por minuto en `general`, manteniendo intactos en la configuración base los valores de producción (`10` y `120` por minuto).
- **FR-006**: El sistema MUST rechazar el arranque si el perfil `dev` se activa simultáneamente con cualquier otro perfil, evitando que las facilidades de desarrollo local (semilla de demostración, claves efímeras, orígenes HTTP o credencial local de métricas) se combinen con otro entorno.
- **FR-007**: Ningún ajuste del perfil `dev` MUST relajar el comportamiento por defecto fuera de `dev` y `test`: sin perfil activo, la aplicación MUST seguir exigiendo orígenes CORS `https`, claves JWT explícitas y contraseña de métricas explícita para habilitar `/actuator/prometheus`; y en todos los entornos la cookie del token de renovación MUST mantener `HttpOnly`, `Secure` y `SameSite` explícito.

**Trabajos programados de limpieza (`platform`, `identity`, `cart`)**

- **FR-008**: El módulo `identity` MUST incluir un trabajo programado diario (por ejemplo `0 30 3 * * *`) que elimine de la base de datos los tokens de renovación cuya fecha de expiración (`expires_at`) sea estrictamente anterior al instante actual menos un periodo de retención configurable (`mangateca.identity.refresh-tokens.retention`, por defecto `P7D`, que debe ser positivo), conservando todos los tokens vigentes y los expirados o revocados dentro de esa ventana para preservar la detección de robo de sesión por reutilización.
- **FR-009**: Al eliminar tokens de renovación antiguos que formen parte de una cadena de rotación (`replaced_by`), el sistema MUST poner en `NULL` cualquier referencia `replaced_by` que apunte a un token eliminado, de modo que la purga nunca falle por restricción de clave foránea ni arrastre tokens cuya fecha de expiración aún no haya superado el periodo de retención.
- **FR-010**: El módulo `cart` MUST incluir un trabajo programado diario (por ejemplo `0 45 3 * * *`) que elimine los carritos (con líneas o vacíos) cuya última modificación (`updated_at`) sea estrictamente anterior al instante actual menos un periodo de inactividad configurable (`mangateca.cart.cleanup.retention`, por defecto `P30D`, que debe ser positivo), junto con todas sus líneas asociadas en cascada.
- **FR-011**: Cada trabajo de limpieza (`identity` y `cart`) MUST poder activarse o desactivarse por propiedad booleana (`mangateca.identity.refresh-tokens.cleanup-enabled` y `mangateca.cart.cleanup.enabled`, `true` por defecto y `false` en el perfil `test`), MUST ejecutarse con su propio identificador de correlación en los logs estructurados (reutilizando la infraestructura de correlación de tareas programadas de `platform`), MUST registrar al finalizar cuántas filas fueron eliminadas y la retención aplicada sin exponer datos personales ni valores de tokens, y MUST incrementar un contador de métricas con el total de registros eliminados (`mangateca_identity_refresh_tokens_cleaned_total` y `mangateca_cart_abandoned_carts_cleaned_total`).
- **FR-012**: Los índices adicionales necesarios para que las consultas de limpieza por fecha de expiración (`refresh_tokens.expires_at`) y fecha de actualización (`carts.updated_at`) y las referencias de rotación (`refresh_tokens.replaced_by`) se ejecuten sin recorridos secuenciales innecesarios MUST añadirse mediante una nueva migración versionada e inmutable sin modificar migraciones existentes.
- **FR-013**: El README y la documentación técnica (`docs/`) MUST actualizarse para documentar el flujo de integración continua de compilación y pruebas, los valores por defecto y restricciones del perfil `dev`, y la configuración y programación de los trabajos de limpieza de identidad y carrito.

### Key Entities *(include if feature involves data)*

- **Token de renovación (`RefreshToken` en `identity`)**: credencial opaca almacenada como hash SHA-256 con fecha de creación (`created_at`), fecha de expiración (`expires_at`), fecha de revocación opcional (`revoked_at`), identificador de familia (`family_id`) y referencia opcional al token que lo reemplazó (`replaced_by`). Es elegible para limpieza cuando `expires_at` es anterior a `now - retention` (7 días por defecto).
- **Carrito (`Cart` y `CartItem` en `cart`)**: contenedor de compra asociado a un cliente (`customer_id`), con marcas de tiempo `created_at` y `updated_at` y una colección de líneas (`cart_items`). Es elegible para limpieza (con o sin líneas) cuando `updated_at` es anterior a `now - retention` (30 días por defecto).
- **Trabajo programado de limpieza**: tarea periódica controlada por configuración que ejecuta la purga acotada de registros obsoletos dentro de su propio módulo (`platform`, `identity`, `cart`), trazada con un `requestId` propio por ejecución.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: El 100 % de los pull requests hacia `main` y de los pushes a `main` ejecutan automáticamente la verificación completa del proyecto y fallan si cualquier test, regla modular, validación del contrato OpenAPI, invariante de semilla o advertencia de compilación falla.
- **SC-002**: Un desarrollador que clona el repositorio y arranca en el perfil `dev` puede ejecutar la aplicación y consultar el endpoint de métricas local sin exportar ninguna variable de entorno en la terminal de la aplicación, y repetir más de 10 operaciones de autenticación por minuto durante pruebas manuales sin ser bloqueado por las cuotas de producción.
- **SC-003**: El 100 % de los arranques fuera de los perfiles `dev` y `test` mantienen cerradas las métricas si no se configura su credencial, aplican las cuotas y validaciones de producción, y el 100 % de los intentos de arrancar combinando `dev` con otro perfil son rechazados antes de atender peticiones.
- **SC-004**: Al ejecutarse los trabajos de limpieza sobre un conjunto de datos con registros obsoletos y registros vigentes, el 100 % de los tokens de renovación con `expires_at` anterior al corte (incluidos los encadenados por rotación) y el 100 % de los carritos con `updated_at` anterior al corte son eliminados, mientras que el 100 % de las sesiones activas, cadenas de detección de robo vigentes y carritos recientes (incluidos todos los de la semilla recién cargada) permanecen intactos.
- **SC-005**: Cada ejecución de los trabajos de limpieza deja una línea de log estructurado con `requestId` y el número de registros eliminados, incrementa el contador de métricas correspondiente y el 0 % de las líneas de log y dimensiones de métricas contiene correos, tokens ni otros datos personales.

## Assumptions

- El flujo de integración continua se ejecuta en el proveedor del repositorio sobre un entorno Linux con soporte de contenedores preinstalado, lo que permite levantar la base de datos efímera durante la verificación sin servicios externos adicionales.
- Los flujos existentes de escaneo de dependencias y de publicación de la documentación se conservan con su responsabilidad actual; el nuevo flujo se encarga de la compilación y verificación completa del proyecto.
- En el perfil `test`, las tareas programadas nuevas se desactivan por configuración en `src/test/resources/application-test.yaml`, siguiendo el mismo patrón ya establecido por la expiración de órdenes y las tareas de observabilidad.
- La limpieza de `refresh_tokens` y de `carts` opera exclusivamente dentro de sus respectivos módulos (`identity` y `cart`), respetando las fronteras modulares, mientras que `platform` provee la correlación de tareas programadas, el aislamiento del perfil `dev` y el flujo de integración continua.
- Esta feature añade una migración de esquema únicamente para optimizar índices de las consultas de limpieza (y actualizar la aserción de esquema correspondiente si aplica); no añade tablas de negocio nuevas, no cambia escenarios de la semilla y no modifica ningún endpoint HTTP ni el contrato OpenAPI (`/api/v1/**`).
