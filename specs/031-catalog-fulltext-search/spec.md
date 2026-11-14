# Feature Specification: Catalog Full-Text Search

**Feature Branch**: `031-catalog-fulltext-search`

**Created**: 2026-11-14

**Status**: Draft

**Input**: User description: "031-catalog-fulltext-search │ 9 (Full-Text Search + ranking) │ catalog"

## Contexto

La feature 003 definió la búsqueda por texto del catálogo: cada palabra debe aparecer, de forma parcial y sin distinguir mayúsculas ni tildes, en el título o en el nombre de algún autor, o el texto completo debe ser el ISBN. Esa búsqueda **filtra** pero no **ordena**: los resultados salen en el orden pedido (por defecto, los más recientes primero), de modo que un producto cuyo título es exactamente lo buscado puede quedar en la página 3 detrás de productos que solo lo mencionan de pasada. Esta feature añade relevancia a la búsqueda y amplía dónde se busca, sin perder ningún resultado que hoy se encuentra.

## Clarifications

### Session 2026-11-14

- Q: ¿Qué campos, además del título y los autores, abarca la búsqueda? → A: La sinopsis y el nombre de la serie.
- Q: ¿Se ordena por relevancia por defecto cuando hay texto de búsqueda? → A: Sí, cuando hay `q` y no se pide `sort`; sin `q` el orden por defecto sigue siendo `createdAt,desc`.
- Q: ¿Se toleran los errores de escritura? → A: Solo si la búsqueda normal no da resultados; entonces se devuelven productos de título parecido.
- Q: ¿Cómo coincide una palabra con la sinopsis y con el nombre de la serie? → A: La serie, por fragmento (como el título); la sinopsis, solo por palabra completa, sin distinguir mayúsculas ni tildes.
- Q: ¿Qué relevancia tiene un producto cuyas palabras coinciden en campos distintos? → A: Cada palabra toma el mejor nivel en que aparece y el producto se clasifica por el peor de esos niveles.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Resultados más relevantes primero (Priority: P1)

Como visitante, quiero que al buscar un texto los productos que mejor coinciden aparezcan primero, para encontrar lo que busco en la primera página sin recorrer el listado.

**Why this priority**: Es el valor central de la feature; sin orden por relevancia, buscar en un catálogo grande obliga a paginar o a afinar con filtros.

**Independent Test**: Con un catálogo semilla que contiene un título exacto, títulos que lo contienen y productos que solo coinciden por autor, buscar el texto y comprobar el orden de la primera página.

**Acceptance Scenarios**:

1. **Given** existen «Monster» (título exacto), «Monster Hunter Stories» (título que empieza con el texto) y un producto cuyo autor se llama «Monsterini», **When** un visitante busca `monster` sin indicar orden, **Then** recibe primero «Monster», luego «Monster Hunter Stories» y después el producto del autor.
2. **Given** un producto cuyo ISBN es el texto buscado, **When** un visitante busca ese ISBN (con o sin guiones) sin indicar orden, **Then** ese producto aparece en primera posición.
3. **Given** varios productos con la misma relevancia, **When** un visitante pide páginas sucesivas, **Then** el orden es estable: ningún producto se repite ni se pierde entre páginas.
4. **Given** una búsqueda combinada con filtros (tipo, género, autor, editorial, serie, precio), **When** se ordena por relevancia, **Then** solo aparecen los productos que cumplen la búsqueda y todos los filtros, en orden de relevancia.

---

### User Story 2 - Encontrar productos por su contenido (Priority: P2)

Como visitante, quiero encontrar un producto aunque lo que recuerdo no esté en el título ni en el autor, para dar con obras que conozco por su tema o por su serie.

**Why this priority**: Amplía el alcance de la búsqueda, pero el visitante ya encuentra la mayoría de los productos por título o autor.

**Independent Test**: Con un producto cuya palabra distintiva solo aparece en los campos nuevos de búsqueda, buscar esa palabra y comprobar que aparece, por debajo de los que coinciden en el título.

**Acceptance Scenarios**:

1. **Given** un producto cuya sinopsis menciona «piratas» y cuyo título y autores no, **When** un visitante busca `piratas`, **Then** el producto aparece en los resultados.
2. **Given** un producto cuya sinopsis contiene «mañana» pero ningún campo contiene la palabra `ana`, **When** un visitante busca `ana`, **Then** ese producto no aparece por su sinopsis.
3. **Given** un volumen cuyo título no contiene el nombre de su serie «Dragon Ball», **When** un visitante busca `dragon ball`, **Then** el volumen aparece en los resultados.
4. **Given** un producto que contiene el texto en el título y otro que solo lo contiene en la sinopsis o en el nombre de su serie, **When** se ordena por relevancia, **Then** el del título aparece antes.

---

### User Story 3 - Tolerancia a errores de escritura (Priority: P3)

Como visitante, quiero obtener resultados aunque escriba mal una palabra, para no quedarme con un listado vacío por un error de tipeo.

**Why this priority**: Mejora la experiencia en el caso de error, pero no cambia el caso principal.

**Independent Test**: Buscar un título con una letra cambiada, sin otras coincidencias, y comprobar que aparece; buscar un texto con coincidencias normales y comprobar que no se añaden títulos parecidos.

**Acceptance Scenarios**:

1. **Given** existe «Berserk» y ningún producto coincide con `berserc`, **When** un visitante busca `berserc`, **Then** recibe «Berserk» entre los resultados.
2. **Given** existe «Berserk» y otro producto coincide con `bers` según FR-001, **When** un visitante busca `bers`, **Then** solo recibe las coincidencias normales: los títulos parecidos no se mezclan.
3. **Given** ningún producto coincide ni se parece al texto, **When** un visitante busca, **Then** recibe una página vacía sin error.

---

### Edge Cases

- Texto vacío o solo con espacios: se trata como si no hubiera búsqueda (sin cambios respecto de 003).
- Orden por relevancia sin texto de búsqueda: no hay relevancia que calcular; se usa el orden por defecto del listado.
- Texto de búsqueda con un orden explícito (`sort=price`): se respeta el orden pedido; la relevancia solo se aplica por defecto o si se pide.
- Búsqueda sin coincidencias normales pero con filtros: los títulos parecidos también deben cumplir todos los filtros.
- Palabras muy comunes o de una sola letra (`de`, `la`, `a`): no deben dejar fuera productos que hoy coinciden.
- Caracteres especiales en el texto (`%`, `_`, `\`, comillas, `&`, `|`, `!`, `:`): se tratan como texto literal, nunca como operadores, y no provocan errores.
- Texto de 100 caracteres (máximo actual): responde normalmente; más de 100 se rechaza con el error actual.
- Producto con título editado: su relevancia refleja el título nuevo en la siguiente lectura (igual que el resto de cambios de catálogo de 025).
- Producto no publicado: nunca aparece en el catálogo público, sea cual sea su relevancia.
- Un producto que coincide a la vez por título y por autor: aparece una sola vez.
- Palabras que coinciden en campos distintos (una en el título y otra en el autor): el producto coincide y se clasifica según FR-005.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: Todo producto que la búsqueda de la feature 003 encuentra para un texto MUST seguir encontrándose con el mismo texto: coincidencia parcial, sin distinguir mayúsculas ni tildes, todas las palabras en cualquier orden, ISBN con o sin guiones, texto vacío ignorado y máximo de 100 caracteres.
- **FR-002**: La búsqueda MUST abarcar el título y los nombres de los autores y, además, la sinopsis y el nombre de la serie del producto. Cada palabra MUST coincidir en al menos uno de esos campos (no necesariamente el mismo para todas): en el nombre de la serie, de forma parcial como en el título; en la sinopsis, solo como palabra completa (sin distinguir mayúsculas ni tildes), de modo que `ana` no coincide con «mañana». La editorial no se busca por texto (ya existe su filtro).
- **FR-003**: El listado público MUST aceptar una nueva clave de orden `relevance`, escrita como `relevance` o `relevance,desc` (la relevancia siempre ordena de mayor a menor; `relevance,asc` MUST rechazarse con el error de parámetro inválido actual), además de las claves actuales `title`, `price`, `publicationDate` y `createdAt`.
- **FR-004**: Cuando hay texto de búsqueda y no se pide un orden explícito, el listado MUST ordenarse por relevancia. Sin texto de búsqueda, el orden por defecto sigue siendo `createdAt,desc`. Un orden explícito MUST respetarse siempre.
- **FR-005**: La relevancia MUST seguir esta jerarquía, de mayor a menor: (1) el texto es exactamente el ISBN del producto; (2) el título normalizado es igual al texto normalizado; (3) el título empieza con el texto; (4) todas las palabras aparecen como palabras completas en el título; (5) todas las palabras aparecen en el título de forma parcial; (6) las palabras aparecen en los autores; (7) las palabras aparecen en el nombre de la serie; (8) las palabras aparecen en la sinopsis. Un producto MUST clasificarse por la mejor coincidencia que tenga. Si las palabras coinciden en campos distintos, cada palabra toma el mejor nivel de (5) a (8) en que aparece y el producto se clasifica en el peor de esos niveles (por ejemplo, `monster urasawa`, con `monster` en el título y `urasawa` en el autor, queda en el nivel (6)).
- **FR-006**: A igual relevancia, el orden MUST desempatar por fecha de primera publicación descendente y luego por identificador, de modo que la paginación sea estable.
- **FR-007**: Pedir `relevance` sin texto de búsqueda MUST responder con el orden por defecto del listado (`createdAt,desc`), sin error.
- **FR-008**: El texto buscado MUST interpretarse siempre como texto literal; ningún carácter MUST actuar como operador de búsqueda ni provocar un error del servidor.
- **FR-009**: Solo cuando la búsqueda de FR-001/FR-002 no devuelve ningún producto (con los filtros aplicados), el listado público MUST devolver los productos publicados cuyo título se parece al texto, tolerando al menos una letra cambiada, añadida u omitida en palabras de 4 o más letras; deben cumplir todos los filtros y se ordenan de más a menos parecido, desempatando como en FR-006 (salvo que se pida un orden explícito). Si hay al menos una coincidencia normal, MUST NOT añadirse títulos parecidos.
- **FR-010**: El listado de administración MUST aplicar las mismas reglas de coincidencia (FR-001, FR-002, FR-008) que el público, sin filtro de estado de publicación; su orden por defecto no cambia y no aplica la tolerancia de FR-009.
- **FR-011**: Los resultados ordenados por relevancia MUST reflejar los cambios de catálogo en la siguiente lectura afectada, con las mismas garantías de vigencia que la feature 025.
- **FR-012**: La documentación pública de la API MUST describir la clave `relevance`, el orden por defecto con y sin texto, la tolerancia a errores de FR-009 y el mensaje de error de `sort` actualizado.
- **FR-013**: Los datos semilla MUST incluir productos que demuestren cada nivel de la jerarquía de FR-005 y un caso de FR-009 y el catálogo de escenarios semilla MUST documentar búsquedas de ejemplo con su orden esperado.

### Key Entities

- **Producto**: entidad existente del catálogo; esta feature no añade atributos visibles. Sus campos de texto (título, autores, nombre de la serie y sinopsis) son la base de la coincidencia y de la relevancia.
- **Relevancia**: valor calculado por búsqueda, no persistido ni expuesto en la respuesta; solo determina el orden.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: En un conjunto de al menos 20 búsquedas de referencia sobre los datos semilla (títulos exactos, inicios de título, autores e ISBN), el producto esperado aparece en la primera posición en el 100 % de las búsquedas por título exacto o ISBN, y entre las 3 primeras en el resto.
- **SC-002**: El 100 % de los escenarios de búsqueda de la feature 003 sigue devolviendo los mismos productos (sin pérdidas de resultados).
- **SC-003**: Con un catálogo de 10.000 productos publicados y la caché vacía, el 95 % de las búsquedas con texto ordenadas por relevancia responde en menos de 500 ms en las condiciones de medición de 003 (un solo cliente, peticiones secuenciales).
- **SC-004**: Con 100 visitantes concurrentes, el objetivo de lectura de la feature 025 (95 % por debajo de 300 ms) se sigue cumpliendo con búsquedas ordenadas por relevancia incluidas en la mezcla.
- **SC-005**: Ningún texto de búsqueda de hasta 100 caracteres, incluidos caracteres especiales, produce un error del servidor.
- **SC-006**: En las búsquedas de referencia con una letra cambiada en un título de los datos semilla y sin otras coincidencias, el producto buscado aparece entre los 3 primeros en el 100 % de los casos.

## Assumptions

- La búsqueda sigue siendo en español y sin distinguir tildes; no se añade soporte multilenguaje.
- La relevancia no se muestra al cliente; solo cambia el orden.
- La respuesta no indica si los resultados vienen de la tolerancia a errores de FR-009; el contrato de respuesta no cambia.
- Cambiar el orden por defecto al buscar (FR-004) es un cambio de comportamiento aceptado: el contrato admite el orden explícito para quien necesite el anterior.
- El listado de administración comparte las reglas de coincidencia pero no se le añade el orden por relevancia (fuera de alcance).
- No se añaden sugerencias de autocompletado, resaltado de coincidencias ni búsqueda facetada: quedan fuera de alcance.
- Las reglas de parámetros repetidos de 003 (`q=a&q=b` busca `a,b`) se mantienen.
- El tamaño máximo de página y los parámetros de paginación no cambian.
