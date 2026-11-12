# Quickstart: Admin Audit Log

Guía de validación de extremo a extremo. Contrato: [contracts/admin-audit-entries.yaml](contracts/admin-audit-entries.yaml);
modelo: [data-model.md](data-model.md).

## Prerrequisitos

- Docker en marcha (Testcontainers y PostgreSQL local).
- Semilla local habilitada (perfil `dev`, `mangateca.seed.enabled: true`); credenciales en
  `docs/seed-data.md`.

## 1. Build y tests

```bash
./mvnw verify
```

Esperado: compila sin advertencias; pasan `ModularityTests` (módulo `audit` con dependencias solo
hacia `catalog`, `inventory`, `order` e `identity`), `AdminAuditMigrationIT` (V11), `SeedDataIT` (V6 de
la semilla) y los IT de auditoría.

## 2. Arrancar con semilla

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Obtener un token de administrador (`POST /api/v1/auth/login` con una cuenta `ADMIN` de la semilla) y
exportarlo como `ADMIN_TOKEN`; uno de cliente como `CUSTOMER_TOKEN`.

## 3. Escenarios

| # | Paso | Resultado esperado |
|---|------|--------------------|
| 1 | `GET /api/v1/admin/audit-entries` con `ADMIN_TOKEN` | 200; entradas de los 5 tipos de la semilla (SC-005), de la más reciente a la más antigua |
| 2 | `PUT /api/v1/admin/products/{id}` cambiando el precio; luego `GET ...?resourceType=PRODUCT&resourceId={id}` | Primera entrada `PRODUCT_PRICE` con autor, anterior y nuevo (US1-1) |
| 3 | `PUT` del mismo producto sin cambiar el precio | Ninguna entrada nueva (US1-3) |
| 4 | `PUT` con versión desactualizada | 409; ninguna entrada nueva (US1-4) |
| 5 | `POST /api/v1/admin/products`; filtrar por el nuevo id | `PRODUCT_PRICE` con `previousValue: null` (US1-2) |
| 6 | `PUT /api/v1/admin/users/{id}/role` a `ADMIN`; filtrar por la cuenta | `ACCOUNT_ROLE` `CUSTOMER` → `ADMIN` (US2-1); repetir con el mismo rol no añade entrada (US2-2) |
| 7 | Bloquear y desbloquear una cuenta | Dos entradas `ACCOUNT_STATUS` `ENABLED` → `BLOCKED` y la inversa (US2-3) |
| 8 | Ajuste de stock −2 por `LOSS` con nota; filtrar por el producto | `STOCK_ADJUSTMENT` con cantidades, motivo y nota (US3-1), junto a sus `PRODUCT_PRICE` |
| 9 | Cancelar una orden `PAID` como administrador | `ORDER_STATUS` `PAID` → `CANCELLED` con `refundReference`; ninguna entrada de stock por la liberación (US3-3, FR-008) |
| 10 | `GET ...?actorId={id}&from=...&to=...` | Solo entradas de ese autor en el rango (US3-4) |
| 11 | `GET ...?from=2026-11-12T00:00:00Z&to=2026-11-11T00:00:00Z` | 400 `invalid-audit-filter` (FR-014) |
| 12 | `GET ...?resourceType=ACCOUNT&resourceId={uuid inexistente}` | 200 con página vacía (FR-015) |
| 13 | `GET ...` con `CUSTOMER_TOKEN` / sin token | 403 / 401 (US4-3) |
| 14 | `PUT`/`PATCH`/`DELETE /api/v1/admin/audit-entries/{id}` | Sin operación (405/404); la entrada no cambia (US4-1) |

## 4. Atomicidad (US4-2)

Cubierta por IT: con la inserción de auditoría forzada a fallar, el cambio de precio responde error y
el producto conserva su precio y versión. No se reproduce a mano.

## 5. Rendimiento (SC-003)

IT con 100.000 entradas insertadas por `generate_series`: cada combinación de filtros responde su
página en menos de 1 segundo.
