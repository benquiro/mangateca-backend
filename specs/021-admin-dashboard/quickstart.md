# Quickstart: Admin Dashboard

**Feature**: `021-admin-dashboard` | Contrato: [contracts/admin-reports.yaml](contracts/admin-reports.yaml)
| Modelo: [data-model.md](data-model.md)

## Prerrequisitos

- Java 25, Docker (PostgreSQL 18 con `docker compose` y Testcontainers).
- Rama `021-admin-dashboard`.

## 1. Build y tests

```bash
./mvnw verify
```

Esperado: compila sin advertencias; pasan `ModularityTests`, los unitarios de `ReportPeriod` y
`SalesSeries`, los IT de los cuatro informes, la seguridad (401/403), `SeedDataIT` y
`AdminReportPerformanceIT`.

## 2. Arrancar con semilla

Si la base local ya tenía la semilla, no hace falta recrearla: la feature no añade versiones semilla
(solo la migración `V12` con un índice).

```bash
./mvnw spring-boot:run
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@mangateca.com","password":"Mangateca2026!"}' | jq -r .access_token)
H="Authorization: Bearer $TOKEN"
```

## 3. Escenarios

| # | Petición | Esperado |
|---|----------|----------|
| 1 | `GET /api/v1/admin/reports/sales` | 30 intervalos diarios terminando hoy; totales > 0 (órdenes 1018–1028 y 3–4 recientes). |
| 2 | `GET /api/v1/admin/reports/sales?from=<hoy−119>&to=<hoy>&groupBy=MONTH` | 4 o 5 meses, el primero y el último recortados; las órdenes 1017 y 1027 (reembolsadas) no suman. |
| 3 | `GET /api/v1/admin/reports/sales?from=<hoy−119>&to=<hoy>&groupBy=WEEK` | Semanas de lunes a domingo; las de los extremos recortadas. |
| 4 | `GET /api/v1/admin/reports/sales?from=2026-11-07&to=2026-11-01` | 400 `invalid-report-period` en `from`. |
| 5 | `GET /api/v1/admin/reports/sales?from=2024-11-12&to=2026-11-12&groupBy=DAY` | 400 en `from` (más de 366 días); con `groupBy=MONTH`, 200. |
| 6 | `GET /api/v1/admin/reports/best-sellers?from=<hoy−119>&to=<hoy>` | Hasta 10 productos; *Berserk, Vol. 1* primero. `limit=51` → 400 en `limit`. |
| 7 | `GET /api/v1/admin/reports/pending-orders` | `paidCount` 5 (4, 1018, 1020, 1024, 1028); `pendingPaymentCount` 2 durante los 30 minutos posteriores a la carga y luego 0; la más antigua primero. |
| 8 | `GET /api/v1/admin/reports/low-stock-products` | `threshold` 5; `outOfStockCount` ≥ 2 (*The Walking Dead, Vol. 1*, *Saga, Vol. 2*); *Tokyo Ghoul, Vol. 1* en la lista; ningún borrador ni despublicado. |
| 9 | Cualquiera de las rutas sin token / con `cliente@mangateca.com` | 401 / 403. |

Ejemplo: `curl -s -H "$H" 'localhost:8080/api/v1/admin/reports/sales?groupBy=WEEK' | jq .totals`

Cifras exactas de la semilla: `SeedDataIT` las cruza con un cálculo SQL independiente (SC-002); ver la
sección «Panel de administración» de `docs/seed-data.md`.

## 4. Solo lectura (SC-005)

Tomar `SELECT md5(string_agg(o::text, '' ORDER BY id)) FROM orders o` (y lo mismo para
`stock_levels`) antes y después de llamar a las cuatro rutas: el resultado es idéntico. El IT de cada
informe lo comprueba automáticamente.

## 5. Rendimiento (SC-003)

```bash
./mvnw verify -Dit.test=AdminReportPerformanceIT
```

Esperado: con 100.000 órdenes y 10.000 productos, cada informe responde en menos de 2 s (rango de
1.096 días para ventas por mes y más vendidos; 366 días para ventas por día).
