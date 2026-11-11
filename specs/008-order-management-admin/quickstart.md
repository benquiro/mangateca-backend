# Quickstart: Order Management (admin)

Guía de validación de la feature 008. Contratos en
[contracts/orders-admin-delta.yaml](contracts/orders-admin-delta.yaml); modelo en
[data-model.md](data-model.md).

## Prerrequisitos

- Docker en marcha (Testcontainers y `compose.yaml`).
- Features 001–007 integradas; migraciones V1–V8 aplicadas al arrancar.
- Un token de ADMIN y uno de CUSTOMER (flujo de `/api/v1/auth/login` de la 002).

## 1. Suite automatizada

```bash
./mvnw -q verify
```

Esperado: compila sin advertencias, `ModularityTests` pasa y pasan los tests de 001–007 (con las
excepciones de SC-006) y los nuevos de la 008: un test por escenario de aceptación de las US1–US4.

Ejecución focalizada durante el desarrollo:

```bash
./mvnw -q test -Dtest='OrderTests,StatusNoteTests,AdminOrderControllerTests'
./mvnw -q verify -Dit.test='AdminOrderCancelIT,AdminOrderSearchIT,AdminOrderTraceIT,AdminOrderSecurityIT,AdminOrderConcurrencyIT'
```

## 2. Validación manual (perfil dev)

```bash
docker compose up -d && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

| # | Paso | Resultado esperado |
|---|------|--------------------|
| 1 | Cliente crea una orden y la paga (007) | `PAID` |
| 2 | `PUT /api/v1/admin/orders/{id}/status` `{"status":"CANCELLED","expectedStatus":"PAID","note":"  Pedido fraudulento  "}` | 200; `CANCELLED`, `cancellationReason = ADMIN`, `refund.amount = total`, último cambio con `note = "Pedido fraudulento"` y `adminEmail` |
| 3 | `GET /api/v1/admin/products/{id}/stock` y `.../stock-movements` (005) | Stock sube en las unidades de la línea; movimiento `RELEASE` con `orderId` |
| 4 | Cliente: `GET /api/v1/orders/{id}` | Ve `ADMIN`, la nota y `refund`; ningún campo `adminEmail` |
| 5 | Repetir el paso 2 | 409 `order-status-conflict`; stock sin cambios |
| 6 | Cancelar una orden `PENDING_PAYMENT` con `expectedStatus = PAID` | 409; la orden sigue pendiente |
| 7 | Cancelar sin `note` o con `note` en blanco | 400 con `errors[].field = note` |
| 8 | `GET /api/v1/admin/orders?status=PAID&status=SHIPPED&customer=ANA@&from=2026-11-01&to=2026-11-30` | Solo órdenes que cumplen los 4 filtros; `page.totalElements` coherente |
| 9 | `GET /api/v1/admin/orders?from=2026-11-10&to=2026-11-01` | 400 con `errors[].field = from` |
| 10 | Pasos 2 y 8 con token CUSTOMER / sin token | 403 / 401, sin cambios |

## 3. Rendimiento (SC-007)

Con la base del perfil dev, cargar 100 000 órdenes sintéticas (solo filas de `orders`; el listado no
lee las tablas hijas):

```sql
INSERT INTO orders (id, customer_id, customer_email, status, total, total_quantity,
    ship_recipient, ship_street, ship_commune, ship_region, ship_phone,
    created_at, payment_deadline, updated_at)
SELECT gen_random_uuid(), gen_random_uuid(), 'cliente' || g || '@example.com',
       (ARRAY['PAID','SHIPPED','DELIVERED'])[1 + g % 3], 1000, 1,
       'R', 'S', 'C', 'Reg', '+56900000000',
       now() - (g || ' minutes')::interval, now() - (g || ' minutes')::interval + interval '30 minutes',
       now()
FROM generate_series(1, 100000) g;
```

Luego, con un token ADMIN, medir la primera página de cada combinación (sin filtros; `status`;
`customer=cliente99`; `from`/`to`; los cuatro juntos), y revisar con `EXPLAIN ANALYZE` la consulta y el
`count` que registra Hibernate. Esperado: < 1 s por solicitud. Si el filtro de correo no lo cumple,
aplicar la alternativa de research R10 en una migración nueva.

Limpieza: borrar las filas sintéticas (`DELETE FROM orders WHERE customer_email LIKE 'cliente%@example.com'`).
