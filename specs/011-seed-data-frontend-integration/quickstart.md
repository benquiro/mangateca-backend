# Quickstart: Seed Data & Frontend Integration

Guía de validación de punta a punta. Contratos: [contracts/](contracts/); modelo:
[data-model.md](data-model.md); decisiones: [research.md](research.md).

## Prerrequisitos

- Docker en ejecución (PostgreSQL vía `compose.yaml` y Testcontainers).
- Java 25 y Maven Wrapper.
- Contraseña de demostración: `Mangateca2026!`.

## 1. Build y tests

```bash
./mvnw -q verify
./mvnw -q test -Dtest='SeedDataIT,OpenApiContractIT,CorsIT'
```

Esperado: todo en verde.

- `SeedDataIT` carga la semilla completa contra el esquema vigente y valida invariantes, cobertura de
  estados y paginación (FR-030; SC-003 a SC-006).
- `OpenApiContractIT` confirma que el documento publicado coincide con `docs/api/openapi.json` y pasa
  la auditoría (SC-008).
- `CorsIT` cubre las cabeceras expuestas y el `max-age` (SC-010).

## 2. Arranque local con base vacía (US1, SC-001)

```bash
docker compose down -v
./mvnw spring-boot:run
```

Esperado: el log indica 5 versiones semilla aplicadas.

```bash
curl -s 'localhost:8080/api/v1/products' | jq '.page.totalElements, (.content|length)'   # 44, 20
curl -s 'localhost:8080/api/v1/products?type=LIBRO' | jq '.content|length'                # > 0
```

## 3. Cuentas (US2, SC-006)

```bash
login() { curl -s -i localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d "{\"email\":\"$1\",\"password\":\"Mangateca2026!\"}"; }
login admin@mangateca.com      | head -1   # 200; token con roles=[ADMIN]
login cliente@mangateca.com    | head -1   # 200; roles=[CUSTOMER]
login bloqueado@example.com    | head -1   # rechazo de cuenta bloqueada
```

## 4. Flujos transaccionales (US3, SC-003, SC-004, SC-007)

Con el token del cliente principal (`$C`) y el de un administrador (`$A`):

| Comprobación | Llamada | Esperado |
|--------------|---------|----------|
| Historial del cliente | `GET /api/v1/orders` | ≥ 2 páginas; estados variados |
| Órdenes por estado | `GET /api/v1/admin/orders?status=<cada estado>` | ≥ 1 por estado |
| Pagar la pendiente (en los 30 min tras la carga) | `POST /api/v1/orders/{id}/payments` | pago aprobado |
| Avanzar una pagada | `PUT /api/v1/admin/orders/{id}/status` → `SHIPPED`, luego `DELIVERED` | 200 en ambas |
| Stock vs movimientos | `GET /api/v1/admin/products/{berserk-1}/stock-movements` | ≥ 2 páginas; Σ delta = stock actual |
| Checkout feliz | `POST /api/v1/orders` como `cliente@mangateca.com` | 201 + `Location` |
| Checkout sin stock | ídem como `lectora@example.com` | 409 Problem Details |

Las rutas exactas siguen el contrato publicado (`docs/api/openapi.json`).

## 5. Reinicio idempotente (US1-5, SC-005)

Detener y volver a ejecutar `./mvnw spring-boot:run`. Esperado: `0` versiones aplicadas y los mismos
recuentos; los cambios hechos en el paso 4 se conservan.

## 6. CORS desde el navegador (US4, SC-010)

```bash
curl -s -i -X OPTIONS localhost:8080/api/v1/orders -H 'Origin: http://localhost:5173' \
  -H 'Access-Control-Request-Method: POST' | grep -i 'access-control'
# Allow-Origin: http://localhost:5173, Allow-Credentials: true, Max-Age: 3600
curl -s -i localhost:8080/api/v1/products -H 'Origin: http://localhost:5173' | grep -i expose
# Access-Control-Expose-Headers: Location, Retry-After
curl -s -i localhost:8080/api/v1/products -H 'Origin: http://evil.example' | head -1   # rechazado
```

## 7. Producción sin semilla (SC-011)

Lo cubre el caso de `SeedDataIT` que arranca sin la propiedad (incluido en el paso 1).

Esperado: con `mangateca.seed.enabled` ausente, la tabla `flyway_seed_history` no existe y no hay
ningún registro con prefijo `5eed0000-`.

## 8. Regenerar el contrato tras un cambio de API

```bash
./mvnw test -Dtest=OpenApiContractIT -Dmangateca.openapi.update=true
git diff docs/api/openapi.json
```
