# Feature Specification: Admin Dashboard

**Feature Branch**: `021-admin-dashboard`

**Created**: 2026-11-12

**Status**: Draft

**Input**: User description: "021 Admin Dashboard: Ventas por período, más vendidos, stock bajo, órdenes pendientes"

## Contexto

Hoy el administrador puede listar órdenes con filtros (features 007 y 008) y listar stocks filtrando por stock bajo (feature 005), pero no tiene ninguna vista que resuma cómo va la tienda. Para saber cuánto se vendió el mes pasado o qué productos se venden más, tendría que recorrer órdenes una a una y sumar a mano.

Esta feature entrega al administrador un **panel de indicadores** de solo lectura con cuatro bloques: ventas por período, productos más vendidos, productos con stock bajo y órdenes pendientes. No crea ni modifica datos: solo resume los que ya existen en órdenes, pagos e inventario.

**Reglas heredadas** que esta feature reutiliza sin cambiarlas:

- Estados de orden: PENDIENTE_PAGO, PAGADA, ENVIADA, ENTREGADA y CANCELADA (feature 007, FR-016). Una orden PAGADA cancelada por el administrador se reembolsa (feature 008).
- Las líneas de orden congelan título, precio unitario, cantidad y subtotal al crear la orden (feature 007, FR-003).
- La tienda opera en una sola moneda, CLP sin decimales, sin impuestos, envíos ni descuentos (feature 007).
- Zona horaria de la tienda: America/Santiago; las fechas de calendario se interpretan en ella, incluso en días de cambio de horario (feature 008).
- Stock bajo: cantidad menor o igual que el umbral global configurable (por defecto 5); stock 0 siempre es stock bajo (feature 005, FR-013).

## Clarifications

### Session 2026-11-12

- Q: ¿Qué son las órdenes pendientes del panel? → A: Las PAGADA (por despachar) y las PENDIENTE_PAGO (por pagar), con conteos separados; la lista las mezcla ordenadas por tiempo de espera (FR-015, FR-016). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Cómo cuenta en las ventas una orden pagada y luego cancelada con reembolso? → A: Se excluye de las ventas y de los más vendidos, aunque eso cambie las cifras de un período ya cerrado (FR-005). (Respuesta recomendada aceptada por el usuario.)
- Q: ¿Hasta qué rango de fechas puede pedir el administrador según cómo agrupe las ventas? → A: Por día hasta 366 días; por semana y por mes hasta 3 años (1.096 días) (FR-009). (Respuesta recomendada aceptada por el usuario.)

## Actores

- **Administrador**: usuario con rol ADMIN; consulta el panel.
- **Cliente** y **visitante anónimo**: no tienen acceso al panel.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ver las ventas de un período (Priority: P1)

Como administrador, quiero ver cuánto vendió la tienda en un rango de fechas, agrupado por día, semana o mes, para saber si las ventas suben o bajan.

**Why this priority**: es la pregunta más frecuente sobre el negocio ("¿cuánto vendimos este mes?") y hoy no tiene respuesta sin sumar a mano.

**Independent Test**: con órdenes pagadas en distintos días, pedir las ventas de un rango agrupadas por día y comprobar los totales de cada día y del rango contra el cálculo manual.

**Acceptance Scenarios**:

1. **Given** una orden pagada el 2026-11-03 con total 10000 y 2 unidades, y otra pagada el 2026-11-05 con total 5000 y 1 unidad, **When** el administrador pide las ventas del 2026-11-01 al 2026-11-07 agrupadas por día, **Then** recibe 7 intervalos; el del 2026-11-03 tiene 10000, 1 orden y 2 unidades; el del 2026-11-05 tiene 5000, 1 orden y 1 unidad; los demás tienen 0; y el total del rango es 15000, 2 órdenes, 3 unidades y ticket promedio 7500.
2. **Given** una orden creada el 2026-10-31 y pagada el 2026-11-01 a las 00:30 hora de Santiago, **When** el administrador pide las ventas de noviembre, **Then** la orden cuenta en noviembre.
3. **Given** una orden en PENDIENTE_PAGO y otra CANCELADA por expiración, **When** el administrador pide las ventas del período en que se crearon, **Then** ninguna de las dos cuenta como venta.
4. **Given** una orden pagada y luego ENVIADA y ENTREGADA, **When** el administrador pide las ventas del día de su pago, **Then** cuenta una sola vez, en el día del pago.
5. **Given** una orden pagada y luego cancelada por el administrador con reembolso, **When** el administrador pide las ventas del período de su pago, **Then** la orden no cuenta como venta en ningún período, ni sus líneas en los más vendidos.
6. **Given** que el administrador no indica rango ni agrupación, **When** pide las ventas, **Then** recibe los últimos 30 días, incluido hoy, agrupados por día.
7. **Given** un rango con "desde" posterior a "hasta", o mayor que el máximo permitido, **When** el administrador pide las ventas, **Then** la petición se rechaza indicando el campo inválido.
8. **Given** un rango de 2 años, **When** el administrador pide las ventas agrupadas por mes o por semana, **Then** recibe la serie completa; **When** las pide agrupadas por día, **Then** la petición se rechaza por superar 366 días.

---

### User Story 2 - Ver las órdenes pendientes (Priority: P1)

Como administrador, quiero ver cuántas órdenes esperan una acción y cuáles llevan más tiempo esperando, para no dejar ninguna sin atender.

**Why this priority**: una orden pagada sin despachar es un cliente esperando; es el indicador que exige acción diaria.

**Independent Test**: con órdenes en cada estado, consultar las órdenes pendientes y comprobar el conteo y que las más antiguas aparecen primero.

**Acceptance Scenarios**:

1. **Given** órdenes en cada estado, **When** el administrador consulta las órdenes pendientes, **Then** ve el conteo de órdenes PAGADA (por despachar), el de PENDIENTE_PAGO (por pagar) y el total, y no se cuentan las ENVIADA, ENTREGADA ni CANCELADA.
2. **Given** 15 órdenes pendientes, **When** el administrador consulta el bloque, **Then** ve las 10 que llevan más tiempo esperando, de la más antigua a la más reciente, cada una con su identificador, estado, total, cantidad de unidades y desde cuándo espera.
3. **Given** que no hay órdenes pendientes, **When** el administrador consulta el bloque, **Then** ve conteo 0 y una lista vacía.

---

### User Story 3 - Ver los productos más vendidos (Priority: P2)

Como administrador, quiero ver qué productos vendieron más unidades en un período, para decidir qué reponer y qué destacar.

**Why this priority**: orienta las compras y el catálogo, pero no exige acción inmediata como las órdenes pendientes.

**Independent Test**: con ventas de varios productos en un rango, pedir el ranking y comprobar el orden y las cifras de cada producto.

**Acceptance Scenarios**:

1. **Given** en el período se vendieron 5 unidades de A (total 50000), 8 de B (total 40000) y 5 de C (total 60000), **When** el administrador pide los más vendidos, **Then** el orden es B, C, A: primero por unidades y, a igual cantidad, por monto vendido.
2. **Given** un producto que cambió de título después de venderse, **When** aparece en el ranking, **Then** se agrupa por su identificador y se muestra su título actual en el catálogo; si ya no existe en el catálogo, el último título con que se vendió dentro del período consultado.
3. **Given** que el administrador no indica cuántos productos ver, **When** pide los más vendidos, **Then** recibe como máximo 10; puede pedir hasta 50.
4. **Given** las mismas reglas de venta de la historia 1, **When** el administrador pide los más vendidos de un período, **Then** solo cuentan las líneas de órdenes que cuentan como venta en ese período.

---

### User Story 4 - Ver los productos con stock bajo (Priority: P2)

Como administrador, quiero ver cuántos productos tienen stock bajo y cuáles son los más críticos, para reponerlos antes de que se agoten.

**Why this priority**: el listado filtrado ya existe en inventario; el panel aporta el resumen y el acceso rápido a los casos más urgentes.

**Independent Test**: con productos publicados por encima, en y por debajo del umbral, consultar el bloque y comprobar el conteo y el orden.

**Acceptance Scenarios**:

1. **Given** el umbral de stock bajo es 5 y hay productos publicados con stock 0, 3, 5 y 6, **When** el administrador consulta el bloque, **Then** ve 3 productos con stock bajo, cuántos de ellos están agotados (1) y el umbral vigente.
2. **Given** más de 10 productos publicados con stock bajo, **When** el administrador consulta el bloque, **Then** ve los 10 con menor cantidad, de menor a mayor y, a igual cantidad, por identificador de producto, cada uno con su identificador, título y cantidad.
3. **Given** un producto en BORRADOR o DESPUBLICADO con stock 0, **When** el administrador consulta el bloque, **Then** no se cuenta ni aparece en la lista.

---

### Edge Cases

- Rango de un solo día ("desde" igual a "hasta"): incluye el día completo en America/Santiago, aunque tenga 23 o 25 horas por cambio de horario.
- Agrupación por semana: las semanas empiezan el lunes; la primera y la última semana del rango se recortan a los días del rango.
- Agrupación por mes: el primer y el último mes se recortan a los días del rango.
- Intervalos sin ventas: aparecen con 0 para que la serie no tenga huecos.
- Período sin ventas: totales en 0, ticket promedio 0 y ranking de más vendidos vacío.
- Fechas futuras dentro del rango: se aceptan y sus intervalos quedan en 0.
- Una orden pagada justo en la medianoche de Santiago pertenece al día que empieza a esa hora.
- Una orden reembolsada después de consultar un período: la consulta siguiente de ese período ya no la incluye.
- Una orden PENDIENTE_PAGO que expira deja de contarse como pendiente a más tardar cuando pasa a CANCELADA (feature 007, FR-014).
- Un producto eliminado del catálogo sigue apareciendo en ventas y en más vendidos con el título congelado en su última venta.
- Cambios simultáneos (una orden que se paga mientras se consulta el panel): cada consulta refleja un estado consistente; la orden aparece en la consulta siguiente.

## Requirements *(mandatory)*

### Functional Requirements

**Acceso**

- **FR-001**: Solo un administrador MUST poder consultar el panel. Una petición sin autenticar MUST rechazarse como no autenticada y una de un cliente como prohibida.
- **FR-002**: El panel MUST ser de solo lectura: ninguna consulta MUST crear, modificar ni borrar datos.
- **FR-003**: Cada bloque (ventas, más vendidos, stock bajo, órdenes pendientes) MUST poder consultarse por separado.

**Definición de venta**

- **FR-004**: Una orden MUST contar como venta cuando fue pagada, es decir, cuando está en PAGADA, ENVIADA o ENTREGADA. Su fecha de venta MUST ser el instante en que pasó a PAGADA. Las órdenes en PENDIENTE_PAGO y las canceladas sin haber sido pagadas MUST NOT contar.
- **FR-005**: Una orden pagada y luego cancelada con reembolso MUST NOT contar como venta en ningún período, ni sus líneas en los más vendidos. Las cifras de un período ya consultado pueden bajar si una de sus órdenes se reembolsa después.
- **FR-006**: Los montos MUST calcularse con los totales y subtotales congelados en la orden, en CLP sin decimales.

**Ventas por período**

- **FR-007**: El administrador MUST poder pedir las ventas de un rango de fechas de calendario ("desde" y "hasta", inclusivas, en America/Santiago) agrupadas por día, semana (lunes a domingo) o mes. Sin rango, MUST usarse los últimos 30 días incluido hoy; si solo se indica "desde", "hasta" MUST ser hoy; si solo se indica "hasta", "desde" MUST ser 29 días antes; sin agrupación, por día.
- **FR-008**: La respuesta MUST incluir, para cada intervalo del rango, incluidos los que no tienen ventas: su fecha de inicio y de fin, el monto vendido, la cantidad de órdenes y la cantidad de unidades. MUST incluir además los totales del rango y el ticket promedio (monto total dividido por cantidad de órdenes, redondeado al peso más cercano; 0 si no hay órdenes).
- **FR-009**: El rango MUST rechazarse, indicando el campo inválido, si "desde" es posterior a "hasta" o si supera el máximo de su agrupación: 366 días por día; 1.096 días (3 años) por semana y por mes. Ambos extremos cuentan en la duración.

**Más vendidos**

- **FR-010**: El administrador MUST poder pedir los productos más vendidos en un rango de fechas con los mismos valores por defecto que FR-007; como el ranking no se agrupa, el rango MUST rechazarse si "desde" es posterior a "hasta" o si supera 1.096 días.
- **FR-011**: El ranking MUST ordenarse por unidades vendidas descendente, luego por monto vendido descendente y luego por identificador de producto ascendente. Cada elemento MUST incluir el identificador del producto, su título (el actual del catálogo o, si ya no existe, el último congelado en una venta del rango), las unidades vendidas y el monto vendido.
- **FR-012**: La cantidad de productos del ranking MUST ser 10 por defecto, con un máximo de 50; un valor fuera de 1..50 MUST rechazarse.

**Stock bajo**

- **FR-013**: El bloque MUST informar, para los productos PUBLICADOS, cuántos tienen stock bajo según la regla de la feature 005, cuántos de ellos están agotados y el umbral vigente.
- **FR-014**: El bloque MUST listar como máximo los 10 productos PUBLICADOS con stock bajo de menor cantidad, ordenados por cantidad ascendente y luego por identificador, con su identificador, título y cantidad.

**Órdenes pendientes**

- **FR-015**: Son órdenes pendientes las que están en PAGADA (esperan el despacho) y en PENDIENTE_PAGO (esperan el pago). El bloque MUST informar el conteo de cada estado y el total.
- **FR-016**: El bloque MUST listar como máximo las 10 órdenes pendientes que más tiempo llevan esperando, de la más antigua a la más reciente, con su identificador, estado, total, cantidad de unidades y el instante desde el que esperan (creación si esperan el pago; pago si esperan el despacho).

**Consistencia**

- **FR-017**: Cada consulta MUST reflejar las órdenes, pagos y stocks vigentes en el momento de la consulta, sin retraso.

### Key Entities

Esta feature no crea entidades. Lee:

- **Orden**: estado, total, cantidad de unidades, fecha de creación e historial de estados (de donde sale el instante de pago y, si aplica, el de cancelación con reembolso).
- **Línea de orden**: producto, título, precio unitario, cantidad y subtotal congelados.
- **Stock**: cantidad por producto y umbral global de stock bajo.
- **Producto**: título actual y estado de publicación.

Y produce estas vistas calculadas, no persistidas:

- **Resumen de ventas**: rango, agrupación, intervalos (inicio, fin, monto, órdenes, unidades) y totales con ticket promedio.
- **Producto más vendido**: producto, título, unidades y monto en el rango.
- **Resumen de stock bajo**: umbral, conteo, conteo de agotados y los productos más críticos.
- **Resumen de órdenes pendientes**: conteo y las órdenes que más esperan.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un administrador obtiene las ventas del mes anterior en una sola consulta, en menos de 30 segundos desde que abre el panel.
- **SC-002**: Las cifras de ventas y de más vendidos coinciden al 100 % con el cálculo manual sobre los datos semilla, en todos los escenarios de aceptación.
- **SC-003**: Cada bloque del panel responde en menos de 2 segundos con 100.000 órdenes y 10.000 productos.
- **SC-004**: El 100 % de las consultas de un cliente o de un visitante anónimo son rechazadas.
- **SC-005**: Ninguna consulta del panel cambia datos: el estado de órdenes, pagos y stocks es idéntico antes y después de consultarlo.

## Assumptions

- El panel es una API para el frontend; los gráficos y la presentación visual quedan fuera de esta feature.
- Fuera de alcance: exportar a archivo, comparar contra el período anterior, filtrar por género, editorial o serie, métricas de clientes y alertas o notificaciones.
- El umbral de stock bajo es el mismo umbral global de la feature 005; esta feature no lo cambia ni lo hace editable.
- Los productos en BORRADOR o DESPUBLICADO quedan fuera del bloque de stock bajo porque no se venden; el listado completo de stocks de la feature 005 sigue disponible para verlos.
- Las listas del panel (más vendidos, stock bajo, órdenes pendientes) son resúmenes acotados; los listados completos y paginados siguen siendo los de inventario y órdenes.
- Datos semilla: la feature no añade entidades, estados ni migraciones, pero la semilla MUST contener órdenes pagadas repartidas en varios días, semanas y meses, al menos un producto con stock bajo y uno agotado publicados, y órdenes en cada estado pendiente, para que cada bloque muestre datos al probarlo. El plan anotará qué escenarios semilla añade (`docs/seed-data.md`).
