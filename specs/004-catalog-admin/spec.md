# Feature Specification: Catalog Admin

**Feature Branch**: `004-catalog-admin`

**Created**: 2026-11-07

**Status**: Draft

**Input**: User description: "004 - Catalog Admin: el administrador gestiona el catálogo desde la API: clasificaciones (autores, editoriales, géneros y series), productos como borrador, edición con control de concurrencia, publicación y despublicación, listado y detalle administrativos y eliminación de borradores."

## Contexto

La plataforma base (feature 001), la identidad con roles CUSTOMER y ADMIN y un administrador inicial (feature 002) y el catálogo público de solo lectura (feature 003) ya existen. Hoy los productos y clasificaciones solo existen si se insertan directamente en la base de datos. Esta feature permite que el administrador gestione el catálogo desde la API: clasificaciones, productos y su publicación.

Sin administración, el catálogo no puede crecer ni corregirse sin tocar la base de datos. El administrador necesita preparar productos antes de mostrarlos, retirarlos de la venta sin perder su información y trabajar sin pisar los cambios de otro administrador.

**Actores**:

- **Administrador**: único actor con acceso a esta feature.
- **Cliente e Invitado**: no pueden usar ninguna operación de esta feature; solo ven el resultado en el catálogo público (feature 003).
- **Consumidor de la API**: el panel de administración del frontend React.

## Clarifications

### Session 2026-11-07

- Q: Al eliminar un borrador, ¿se exige la versión actual del producto? → A: Sí; eliminar exige la versión actual y, si es distinta, responde 409 por versión obsoleta sin eliminar nada.
- Q: ¿Las clasificaciones también llevan versión para rechazar ediciones concurrentes? → A: No; las clasificaciones no tienen versión y gana la última edición. El control de concurrencia (FR-011, SC-002) se limita a productos.
- Q: Los productos no publicados que ya existen en la base, ¿pasan a BORRADOR o a DESPUBLICADO? → A: A BORRADOR, sin fecha de primera publicación. Los publicados pasan a PUBLICADO con su fecha de creación como fecha de primera publicación.

## User Scenarios & Testing *(mandatory)*

> **Tests**: cada escenario de aceptación de esta sección MUST tener un test automatizado. Es la petición explícita que la Constitución VI exige para generar tests más allá de los obligatorios.

### User Story 1 - Gestionar clasificaciones (Priority: P1)

Como administrador, quiero crear, editar, consultar y eliminar autores, editoriales, géneros y series, para poder clasificar los productos.

**Why this priority**: Un producto exige al menos un autor, un género y una editorial; sin clasificaciones no se puede crear ningún producto.

**Independent Test**: Con una sesión de administrador, crear, renombrar, listar, consultar y eliminar clasificaciones de cada tipo, y comprobar unicidad de nombres y bloqueo de eliminación cuando están en uso.

**Acceptance Scenarios**:

```gherkin
Scenario: Nombre de género repetido con otra capitalización o sin tilde
  Given existe el género "Acción"
  When el administrador crea el género "accion"
  Then la solicitud es rechazada como conflicto de nombre duplicado

Scenario: Renombrar un género al nombre de otro existente
  Given existen los géneros "Acción" y "Drama"
  When el administrador renombra "Drama" a "ACCIÓN"
  Then la solicitud es rechazada como conflicto de nombre duplicado
  And el género "Drama" conserva su nombre

Scenario: Autores con el mismo nombre
  When el administrador crea dos autores llamados "Juan Pérez"
  Then ambos autores se crean con identificadores distintos

Scenario: Eliminar un género en uso por un borrador
  Given un producto en BORRADOR con el género "Acción"
  When el administrador elimina el género "Acción"
  Then la solicitud es rechazada como conflicto de clasificación en uso
  And el género sigue existiendo

Scenario: Eliminar un género sin productos
  Given un género que ningún producto usa
  When el administrador lo elimina
  Then el género deja de existir

Scenario: Serie sin volúmenes publicados en el listado administrativo
  Given una serie cuyo único volumen está en BORRADOR
  When el administrador consulta el listado administrativo de series
  Then la serie aparece en el listado
  And el administrador puede consultar su detalle administrativo
  But el listado público de series no la muestra y su detalle público responde "no encontrado"

Scenario Outline: Listados administrativos de clasificaciones
  When el administrador consulta el listado administrativo de <clasificación>
  Then recibe una página ordenada alfabéticamente por nombre
  And la página incluye las clasificaciones sin productos publicados
  And la respuesta incluye los metadatos de paginación

  Examples:
    | clasificación |
    | autores       |
    | editoriales   |
    | géneros       |
    | series        |

Scenario: Serie sin descripción
  When el administrador crea una serie sin descripción
  Then la solicitud es rechazada con un error de validación que indica el campo descripción
```

---

### User Story 2 - Crear productos (Priority: P1)

Como administrador, quiero crear productos como borrador, para prepararlos antes de mostrarlos en la tienda.

**Why this priority**: Es la forma de incorporar productos al catálogo sin tocar la base de datos.

**Independent Test**: Con clasificaciones existentes, crear productos válidos e inválidos y comprobar el estado inicial, la respuesta y la invisibilidad en el catálogo público.

**Acceptance Scenarios**:

```gherkin
Scenario: Crear un producto válido
  Given existen un autor, un género y una editorial
  When el administrador crea un producto con todos los datos obligatorios
  Then el producto queda en estado BORRADOR
  And la respuesta incluye su identificador y su versión
  And el producto no aparece en ningún endpoint del catálogo público

Scenario Outline: Producto con datos inválidos
  When el administrador crea un producto <defecto>
  Then la solicitud es rechazada con un error de validación que indica el campo afectado

  Examples:
    | defecto                                         |
    | sin autores                                     |
    | con precio cero                                 |
    | con portada http                                |
    | con un ISBN de dígito verificador inválido      |

Scenario: ISBN ya usado
  Given existe un producto con un ISBN conocido
  When el administrador crea otro producto con ese ISBN
  Then la solicitud es rechazada como conflicto de ISBN duplicado

Scenario: Número de volumen repetido en la serie
  Given existe el volumen 3 de una serie
  When el administrador crea otro producto como volumen 3 de esa serie
  Then la solicitud es rechazada como conflicto de volumen duplicado

Scenario: Editorial inexistente
  When el administrador crea un producto con una editorial que no existe
  Then la solicitud es rechazada con un error de validación que indica el campo editorial
```

---

### User Story 3 - Editar productos (Priority: P1)

Como administrador, quiero corregir los datos de un producto sin pisar los cambios que otro administrador haya hecho al mismo tiempo.

**Why this priority**: Los errores de datos en un producto publicado afectan directamente a la venta; y con varios administradores, una edición perdida en silencio es un defecto grave.

**Independent Test**: Editar un producto con la versión vigente y con una versión obsoleta, y verificar el resultado y el catálogo público.

**Acceptance Scenarios**:

```gherkin
Scenario: Edición concurrente con versión obsoleta
  Given dos administradores leen el mismo producto en la versión N
  When el primero lo edita con la versión N
  And el segundo intenta editarlo con la versión N
  Then la edición del segundo es rechazada como conflicto de versión
  And el producto conserva los cambios del primero

Scenario: Editar el precio de un producto publicado
  Given un producto PUBLICADO con precio 9990
  When el administrador cambia su precio a 12990 con la versión vigente
  Then el catálogo público muestra el precio 12990 en la siguiente consulta

Scenario: Edición válida actualiza versión y fecha de modificación
  When el administrador edita un producto con la versión vigente
  Then la respuesta incluye una versión distinta de la anterior
  And la fecha de última modificación queda actualizada

Scenario: El producto no es duplicado de sí mismo
  Given un producto con un ISBN y un número de volumen en su serie
  When el administrador lo edita manteniendo el mismo ISBN y el mismo volumen
  Then la edición se acepta
```

---

### User Story 4 - Publicar y despublicar (Priority: P1)

Como administrador, quiero decidir qué productos se muestran en la tienda, para retirar uno sin perder su información.

**Why this priority**: Sin publicación, ningún producto creado desde la API llega a la tienda.

**Independent Test**: Recorrer el ciclo BORRADOR → PUBLICADO → DESPUBLICADO → PUBLICADO comprobando el catálogo público y la fecha de incorporación en cada paso, e intentar transiciones prohibidas.

**Acceptance Scenarios**:

```gherkin
Scenario: Publicar un borrador
  Given un producto en BORRADOR
  When el administrador lo publica con la versión vigente
  Then el producto aparece en el catálogo público
  And su fecha de incorporación al catálogo queda registrada

Scenario: Orden de novedades por fecha de primera publicación
  Given un producto A en BORRADOR creado antes que un producto B
  And el producto B ya está publicado
  When el administrador publica el producto A
  Then en el orden "novedades" del catálogo público A aparece antes que B

Scenario: Despublicar un producto publicado
  Given un producto PUBLICADO que es el único producto publicado de su autor y volumen de una serie
  When el administrador lo despublica con la versión vigente
  Then su detalle público responde "no encontrado" igual que un producto inexistente
  And deja de aparecer en el listado y la búsqueda públicos
  And deja de aparecer entre los volúmenes de su serie
  And su autor deja de aparecer en el listado público de autores

Scenario: Volver a publicar un producto despublicado
  Given un producto DESPUBLICADO que fue publicado por primera vez en la fecha F
  When el administrador lo vuelve a publicar
  Then reaparece en el catálogo público
  And su fecha de incorporación sigue siendo F

Scenario Outline: Transiciones de estado no permitidas
  Given un producto en estado <actual>
  When el administrador pide cambiarlo a <destino> con la versión vigente
  Then la solicitud es rechazada como conflicto de transición de estado
  And el producto conserva su estado y su versión

  Examples:
    | actual       | destino      |
    | PUBLICADO    | BORRADOR     |
    | PUBLICADO    | PUBLICADO    |
    | DESPUBLICADO | BORRADOR     |
    | BORRADOR     | DESPUBLICADO |

Scenario: Cambio de estado con versión obsoleta
  Given un producto en BORRADOR editado después de que el administrador lo leyó
  When el administrador lo publica con la versión que leyó
  Then la solicitud es rechazada como conflicto de versión
  And el producto sigue en BORRADOR
```

---

### User Story 5 - Listado y detalle administrativos de productos (Priority: P1)

Como administrador, quiero ver todos los productos en cualquier estado, para encontrar y gestionar borradores y productos retirados.

**Why this priority**: Sin una vista administrativa, los borradores y los productos despublicados son inalcanzables desde el panel.

**Independent Test**: Con productos en los tres estados, consultar el listado administrativo con y sin filtro de estado, y el detalle administrativo de cada uno.

**Acceptance Scenarios**:

```gherkin
Scenario: Listado administrativo con todos los estados
  Given productos en BORRADOR, PUBLICADO y DESPUBLICADO
  When el administrador consulta el listado administrativo sin filtros
  Then recibe productos de los tres estados, paginados

Scenario: Filtrar por estado BORRADOR
  Given productos en BORRADOR, PUBLICADO y DESPUBLICADO
  When el administrador filtra el listado administrativo por estado BORRADOR
  Then solo recibe productos en BORRADOR

Scenario: Orden por fecha de incorporación en el listado administrativo
  When el administrador ordena el listado administrativo por fecha de incorporación
  Then los productos aparecen ordenados por su fecha de creación

Scenario: Detalle administrativo de un borrador
  Given un producto en BORRADOR que nunca se publicó
  When el administrador consulta su detalle administrativo
  Then recibe los datos públicos del producto, su estado y su versión
  And las fechas de creación y última modificación
  And la fecha de primera publicación vacía
```

---

### User Story 6 - Eliminar borradores (Priority: P3)

Como administrador, quiero eliminar un borrador creado por error.

**Why this priority**: Es una limpieza conveniente; un borrador olvidado no afecta a la tienda porque nunca es visible.

**Independent Test**: Eliminar un borrador y comprobar que sus clasificaciones siguen existiendo; intentar eliminar productos en otros estados.

**Acceptance Scenarios**:

```gherkin
Scenario: Eliminar un borrador
  Given un producto en BORRADOR con un autor, un género y una editorial
  When el administrador lo elimina con la versión vigente
  Then el producto deja de existir
  And el autor, el género y la editorial siguen existiendo

Scenario: Eliminar un borrador con versión obsoleta
  Given un producto en BORRADOR editado después de que el administrador lo leyó
  When el administrador lo elimina con la versión que leyó
  Then la solicitud es rechazada como conflicto de versión
  And el borrador sigue existiendo con los cambios de la edición

Scenario Outline: Eliminar un producto que no es borrador
  Given un producto en estado <estado>
  When el administrador lo elimina con la versión vigente
  Then la solicitud es rechazada como conflicto de producto no eliminable
  And el producto sigue existiendo

  Examples:
    | estado       |
    | PUBLICADO    |
    | DESPUBLICADO |
```

---

### User Story 7 - Acceso restringido al administrador (Priority: P1)

Como responsable de la tienda, quiero que solo los administradores puedan modificar el catálogo, y que el catálogo público no exponga datos de administración.

**Why this priority**: Es un requisito transversal de seguridad (Constitución V) y de compatibilidad con la feature 003.

**Independent Test**: Invocar las operaciones administrativas sin token, con un cliente y con un administrador; y revisar las respuestas públicas.

**Acceptance Scenarios**:

```gherkin
Scenario: Invitado intenta crear un producto
  Given un visitante sin token
  When intenta crear un producto
  Then recibe 401

Scenario Outline: Cliente intenta crear un producto
  Given un usuario autenticado con rol CUSTOMER
  When intenta crear un producto con un cuerpo <cuerpo>
  Then recibe 403

  Examples:
    | cuerpo   |
    | válido   |
    | inválido |

Scenario: El catálogo público no expone datos administrativos
  Given un producto PUBLICADO
  When un visitante consulta el listado y el detalle públicos
  Then las respuestas no incluyen estado, versión ni fechas de creación, modificación o primera publicación
```

### Edge Cases

- Nombres de clasificaciones con espacios al inicio o al final: se recortan antes de validar y comparar; un nombre que queda vacío es un error de validación.
- Nombres que solo difieren en mayúsculas, tildes o espacios externos ("Acción", "accion", " ACCION "): son el mismo nombre para géneros, editoriales y series.
- Renombrar una clasificación a su propio nombre con otra capitalización ("acción" → "Acción"): se acepta; la propia clasificación no es duplicado de sí misma.
- Renombrar una clasificación usada por productos publicados: el nuevo nombre se refleja en el catálogo público en la siguiente consulta.
- Eliminar una clasificación usada solo por productos DESPUBLICADOS: conflicto (FR-004 no distingue estados).
- Eliminar o consultar una clasificación o un producto inexistente: 404.
- Editar o cambiar de estado sin enviar la versión: error de validación (la versión es obligatoria).
- Editar o cambiar de estado un producto inexistente con un cuerpo válido: 404.
- Cuerpo inválido sobre un producto o clasificación inexistente: error de validación (el cuerpo se valida antes de buscar el recurso).
- Un mismo autor o género repetido en la lista de un producto: se trata como uno solo.
- Un ISBN enviado con guiones o espacios: se normaliza antes de validar y comparar unicidad, igual que en la búsqueda de la feature 003.
- Serie sin número de volumen, o número de volumen sin serie: error de validación.
- Mover un producto a otra serie o a otro número de volumen ya ocupado: conflicto de volumen duplicado.
- Dos solicitudes concurrentes que crean el mismo ISBN, el mismo volumen o el mismo nombre de género: solo una se acepta; la otra recibe el conflicto correspondiente, nunca un error interno.
- Eliminar un borrador que otro administrador editó después de leerlo: conflicto de versión; el borrador no se elimina.
- Editar un borrador que otro administrador ya eliminó: 404.
- Eliminar sin enviar la versión: error de validación (la versión es obligatoria).
- Una página de listado administrativo fuera de rango: página vacía con metadatos, no error (igual que FR-004 de la 003).

## Requirements *(mandatory)*

### Functional Requirements

**Clasificaciones**

- **FR-001**: El administrador MUST poder crear, editar, consultar y listar autores, editoriales, géneros y series. Todas tienen nombre obligatorio; las series tienen además una descripción obligatoria. Longitud máxima del nombre: 100 caracteres en géneros y 200 en autores, editoriales y series. Las clasificaciones no tienen versión: ante ediciones concurrentes, gana la última.
- **FR-002**: Los listados administrativos de clasificaciones MUST ser paginados (tamaño por defecto 20, máximo 100), ordenados alfabéticamente por nombre (y, a igual nombre, por identificador) e incluir también las clasificaciones sin productos o solo con productos no publicados. El detalle administrativo de una serie MUST existir aunque no tenga volúmenes publicados.
- **FR-003**: Los nombres de géneros, editoriales y series MUST ser únicos dentro de su tipo sin distinguir mayúsculas, tildes ni espacios externos ("Acción" y "accion" son el mismo nombre), tanto al crear como al editar. Los autores MAY repetir nombre, porque dos personas distintas pueden llamarse igual.
- **FR-004**: Una clasificación MUST poder eliminarse solo si ningún producto la usa, sin importar el estado del producto. Si está en uso, la eliminación MUST rechazarse como conflicto.

**Creación de productos**

- **FR-005**: Todo producto nuevo MUST crearse en estado BORRADOR y MUST NOT ser visible en ningún endpoint del catálogo público.
- **FR-006**: Al crear un producto MUST indicarse todos los datos que muestra su detalle público: título, tipo (MANGA, LIBRO o COMIC), sinopsis, autores, editorial, géneros, idioma, número de páginas, fecha de publicación, precio y portada. Solo el ISBN y la serie con su número de volumen son opcionales.
- **FR-007**: Todo producto, en cualquier estado, MUST cumplir siempre las reglas de dominio del catálogo:
  - título (máx. 300 caracteres), sinopsis e idioma (máx. 35 caracteres) no vacíos;
  - precio entero positivo en CLP;
  - número de páginas positivo;
  - al menos un autor y al menos un género;
  - exactamente una editorial;
  - portada como URL `https` (máx. 2048 caracteres);
  - ISBN-10 o ISBN-13 con dígito verificador válido, cuando existe;
  - serie y número de volumen juntos, con número positivo.
- **FR-008**: Referenciar una clasificación inexistente (autor, editorial, género o serie) MUST rechazarse con error de validación que indique el campo.
- **FR-009**: Un ISBN ya usado por otro producto, o un número de volumen ya usado dentro de la misma serie, MUST rechazarse como conflicto.

**Edición de productos**

- **FR-010**: El administrador MUST poder reemplazar todos los datos de un producto en cualquier estado. FR-006 a FR-009 se siguen cumpliendo; el propio producto no cuenta como duplicado de sí mismo.
- **FR-011**: Toda respuesta con un producto MUST incluir su versión actual, que cambia con cada modificación. Una edición, cambio de estado o eliminación enviado con una versión distinta de la actual MUST rechazarse como conflicto y MUST NOT aplicar ningún cambio.
- **FR-012**: Los cambios a un producto publicado MUST reflejarse en la siguiente consulta del catálogo público.
- **FR-013**: Toda modificación de un producto (edición o cambio de estado) MUST registrar su fecha de última modificación.

**Publicación**

- **FR-014**: Un producto MUST tener uno de tres estados: BORRADOR, PUBLICADO o DESPUBLICADO. Transiciones permitidas: BORRADOR → PUBLICADO, PUBLICADO → DESPUBLICADO y DESPUBLICADO → PUBLICADO. Cualquier otra, incluida pedir el estado actual, MUST rechazarse como conflicto. Un producto MUST NOT volver a BORRADOR.
- **FR-015**: La fecha de incorporación al catálogo MUST ser la de la primera publicación. Volver a publicar un producto despublicado MUST NOT cambiarla. El orden "novedades" del catálogo público MUST usar esa fecha. Esto reemplaza el supuesto de la feature 003 de que la fecha de incorporación es la de creación.
- **FR-016**: Despublicar un producto MUST ocultarlo de inmediato de todo el catálogo público (listados, búsqueda, detalle, volúmenes de serie y listados de clasificaciones), que responde igual que ante un producto inexistente.
- **FR-017**: El cambio de estado MUST exigir la versión actual del producto (FR-011).

**Listado y detalle administrativos**

- **FR-018**: El listado administrativo de productos MUST incluir productos en todos los estados, ser paginado (mismo tamaño por defecto y máximo que el catálogo público) y admitir la misma búsqueda, filtros y claves de orden del catálogo público, más un filtro opcional por estado. En el listado administrativo, el orden por fecha de incorporación MUST usar la fecha de creación, porque los borradores aún no tienen fecha de primera publicación. Sin orden explícito, se muestran primero los creados más recientemente.
- **FR-019**: El detalle administrativo de un producto MUST incluir, además de los datos públicos, el estado, la versión y las fechas de creación, última modificación y primera publicación (vacía si nunca se publicó). Los elementos del listado administrativo MUST incluir, además de los datos de la tarjeta pública, el estado y la versión.

**Eliminación**

- **FR-020**: Solo un producto en estado BORRADOR MUST poder eliminarse definitivamente; eliminar uno en otro estado MUST rechazarse como conflicto. Un producto publicado alguna vez nunca se elimina: para retirarlo de la tienda se despublica. La eliminación MUST exigir la versión actual del producto (FR-011). Eliminar un producto MUST NOT eliminar sus clasificaciones.

**Transversales**

- **FR-021**: Todas las operaciones de esta feature MUST requerir el rol ADMIN. Sin autenticación MUST responder 401 y con rol CUSTOMER MUST responder 403, también cuando el cuerpo de la petición es inválido (la autorización se evalúa antes que la validación).
- **FR-022**: Todos los errores MUST responder en formato ProblemDetail: validación 400 (con el detalle de cada campo afectado), inexistente 404 y conflictos 409. Cada clase de conflicto MUST tener un tipo de problema distinto: nombre duplicado, clasificación en uso, ISBN duplicado, volumen duplicado, versión obsoleta, transición de estado no permitida y producto no eliminable. Las respuestas MUST NOT revelar los valores enviados ni detalles internos como nombres de restricciones de la base de datos.
- **FR-023**: El catálogo público MUST NOT cambiar su contrato: mismos endpoints, parámetros, claves de orden y campos de respuesta. Ningún dato administrativo (estado, versión, fechas de creación, modificación o primera publicación) MUST aparecer en sus respuestas.

### Key Entities *(include if feature involves data)*

- **Producto**: ítem vendible del catálogo (definido en la feature 003). Esta feature añade: estado (BORRADOR, PUBLICADO, DESPUBLICADO), versión (cambia con cada modificación), fecha de creación, fecha de última modificación y fecha de primera publicación (vacía hasta la primera publicación; es la fecha de incorporación al catálogo).
- **Autor**: persona que firma productos; tiene nombre, que puede repetirse.
- **Editorial**: empresa que publica productos; tiene nombre único sin distinguir mayúsculas ni tildes.
- **Género**: categoría temática; tiene nombre único sin distinguir mayúsculas ni tildes.
- **Serie**: agrupación de volúmenes; tiene nombre único sin distinguir mayúsculas ni tildes y descripción obligatoria.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un administrador puede crear y publicar un producto completo, con clasificaciones ya existentes, en menos de 2 minutos desde el panel.
- **SC-002**: Ninguna edición concurrente de un producto se pierde en silencio: el 100 % de las ediciones, cambios de estado y eliminaciones enviados con una versión obsoleta se rechaza sin modificar el producto.
- **SC-003**: El catálogo público refleja cualquier publicación, despublicación o cambio de precio en la siguiente consulta.
- **SC-004**: Todos los tests de la feature 003 siguen pasando sin cambiar sus aserciones (sus datos de prueba MAY ajustarse al nuevo modelo de estados).
- **SC-005**: El 100 % de las operaciones administrativas rechaza a invitados (401) y clientes (403).
- **SC-006**: Ninguna respuesta del catálogo público contiene datos administrativos.

## Assumptions

- Un borrador exige los mismos datos que un producto publicado; publicar no pide datos adicionales.
- La versión del producto viaja en el cuerpo de las peticiones y respuestas (en la eliminación, como parámetro de consulta, porque esa petición no lleva cuerpo), nunca en cabeceras HTTP.
- La fecha de última modificación solo se registra en productos, no en clasificaciones. Las clasificaciones no tienen versión (ver Clarifications).
- Los productos que ya existan en la base de datos al desplegar esta feature conservan su visibilidad: los publicados pasan a PUBLICADO con su fecha de creación como fecha de primera publicación (su orden en "novedades" no cambia), y los no publicados pasan a BORRADOR sin fecha de primera publicación (confirmado), por lo que pueden eliminarse.
- Las clasificaciones existentes no tienen nombres duplicados según FR-003 (hoy no hay datos reales; los de ejemplo llegan con la feature 012).
- La normalización de nombres para comparar unicidad es la misma que usa la búsqueda pública de la feature 003 (sin mayúsculas ni tildes).
- El listado administrativo de productos se ordena con las mismas claves que el público (título, precio, fecha de publicación, fecha de incorporación) y con el mismo desempate estable.
- La unicidad del ISBN compara el ISBN normalizado tal como se ingresa; un ISBN-10 y su equivalente ISBN-13 no se detectan como duplicados (limitación aceptada en la 003).

## Out of Scope

- Stock y disponibilidad (feature 005 - Inventory).
- Subida y almacenamiento de imágenes: la portada sigue siendo una URL.
- Importación masiva y datos de ejemplo (feature 012).
- Historial de cambios o auditoría por usuario.
- Precios con descuento y promociones (feature 015).
- Gestión de usuarios y roles (feature 010).
- Canonicalizar ISBN-10 a ISBN-13.
- Avisar a otros módulos de los cambios del catálogo: se definirá cuando exista un módulo que lo necesite.
