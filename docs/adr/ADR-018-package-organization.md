# ADR-018: Organización de paquetes dentro de cada módulo

- **Estado**: Aceptado
- **Fecha**: 2026-11-15

## Contexto y problema

Cada módulo de negocio repetía `application / domain / web / config`, pero `application` crecía como un paquete plano (45 archivos en `order`, 29 en `identity`, 25 en `catalog`) y `config` mezclaba configuración con tareas programadas. Localizar un caso de uso exigía recorrer decenas de archivos, y cuatro módulos (`catalog`, `identity`, `mail`, `platform`) no declaraban `allowedDependencies`, de modo que Spring Modulith les permitía depender de cualquier otro módulo sin que `ModularityTests` lo detectara.

## Alternativas consideradas

- **Subpaquetes por tipo técnico (`exceptions/`, `dto/`, `services/`)**: separa archivos que cambian juntos y obliga a abrir varias carpetas para entender un flujo. Descartado.
- **Dejar `application` plano**: Java exige un archivo por tipo público, así que el número de archivos crece con cada excepción y comando. Aceptable hasta unas dos decenas de clases, no más.
- **Separar `domain` de una capa `infrastructure/persistence`**: duplicaría entidades y mapeadores en un monolito con una sola base de datos. Fuera de alcance; las anotaciones JPA siguen en `domain`.

## Decisión

1. **`application` se subdivide por caso de uso o subdominio** cuando supera unas dos decenas de archivos. Cada subpaquete agrupa servicio, comandos, resultados y excepciones de un mismo flujo (`order.application.checkout`, `identity.application.password`, `catalog.application.query`...). Los tipos compartidos por varios flujos se quedan en la raíz de `application` (por ejemplo `OrderDetail`, `OrderNotFoundException`, `UserNotFoundException`).
2. **Las tareas programadas viven en `<modulo>.scheduling`**, junto con la `@Configuration` que las registra. `<modulo>.config` queda solo para `@Configuration` de infraestructura y `@ConfigurationProperties`.
3. **Todo módulo declara `allowedDependencies`** en su `package-info.java`; un array vacío significa que no puede depender de ningún otro módulo.
4. **Los tests reflejan el paquete de la clase que prueban**, de modo que mantienen acceso a los miembros package-private.

Los subpaquetes de `application` son internos del módulo: la API pública sigue siendo únicamente la raíz del módulo y los eventos.

## Consecuencias

- Es más rápido localizar un archivo: el nombre del subpaquete responde a "¿qué flujo es?".
- Las clases públicas con miembros package-private deben exponer lo que usen sus vecinos de otros subpaquetes (caso de `OrderMetrics`).
- `ModularityTests` falla si un módulo añade una dependencia no declarada.
- `com.mangateca.drift` permanece fuera de `com.mangateca.api` a propósito: su entidad de prueba no debe entrar en el escaneo de los demás tests.
