# ADR-010: Pruebas de carga con Gatling

- **Estado**: Aceptado (feature 025)
- **Fecha**: 2026-11-13

## Contexto y problema

La feature 025 pide una prueba de carga repetible que el equipo ejecuta bajo demanda, fuera del build
habitual (FR-011). Debe simular una mezcla configurable de navegación del catálogo y compra
(FR-012), producir por tipo de petición los percentiles 50, 95 y 99, la tasa de errores y las
peticiones por segundo, y fallar si no se cumplen los objetivos (FR-013). La Constitución (III) exige
un ADR para toda dependencia externa nueva.

## Alternativas consideradas

- **Arnés propio** con `java.net.http.HttpClient` e hilos virtuales (sin dependencia): habría que
  construir mezcla de escenarios, rampas, histogramas, informe y aserciones, y medir bien bajo carga
  (omisión coordinada) es lo más difícil de hacer bien. Descartado.
- **k6**: buen informe y aserciones, pero los escenarios se escriben en JavaScript, corre como un
  binario fuera del build y su licencia es AGPL. Descartado.
- **Apache JMeter**: planes en XML difíciles de revisar en un PR y de mantener. Descartado.

## Decisión

1. **`io.gatling.highcharts:gatling-charts-highcharts`** en scope `test`, con la simulación escrita
   en el DSL de Java (`com.mangateca.api.loadtest`). Licencia Apache 2.0; soporta JDK 11–25.
2. **`io.gatling:gatling-maven-plugin`** **sin ejecuciones enlazadas**, igual que
   `dependency-check-maven` (ADR-008): no corre en `./mvnw verify`; se invoca con
   `./mvnw -B gatling:test -Dgatling.simulationClass=…`.
3. Versiones fijadas en propiedades del `pom.xml`, en la última estable publicada hace más de dos
   semanas al implementar: Gatling 3.16.0 y gatling-maven-plugin 4.21.12 (Caffeine la fija el BOM de Boot).
4. Surefire no ejecuta la simulación: su nombre no termina en `Tests` ni `IT`.
5. Los objetivos de rendimiento de la spec se expresan como aserciones de la simulación, de modo que
   la ejecución falla si no se cumplen.

## Consecuencias

- La simulación compila con el resto de tests (`-Xlint:all`, `failOnWarning`) y no puede quedar
  rota sin que el build lo detecte.
- El escaneo de dependencias (ADR-008, CVSS ≥ 7) analiza también las dependencias de Gatling; una
  vulnerabilidad se resuelve fijando versión o con una supresión justificada.
- Los informes HTML quedan en `target/gatling/` (no se versionan); el resumen comparable entre
  ejecuciones se registra en `docs/performance.md`.
