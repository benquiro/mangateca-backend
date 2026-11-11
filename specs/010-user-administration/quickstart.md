# Quickstart: User Administration

Guía de validación de punta a punta. Contrato: [contracts/admin-users.yaml](contracts/admin-users.yaml);
modelo: [data-model.md](data-model.md); decisiones: [research.md](research.md).

## Prerrequisitos

- Docker en ejecución (PostgreSQL vía `compose.yaml` y Testcontainers).
- Java 25 y Maven Wrapper.
- Administrador inicial provisionado por configuración (`mangateca.identity.bootstrap-admin.*`,
  feature 002).

## 1. Build y tests

```bash
./mvnw -q verify            # compila sin advertencias, ModularityTests, unitarios e IT
./mvnw -q test -Dtest='UserAdministrationTests'
./mvnw -q verify -Dit.test='UserAdministrationIT,UserAdministrationSecurityIT,UserAdministrationConcurrencyIT'
```

Esperado: todo en verde; `FlywayMigrationIT` aplica V1–V10; los IT de 002–009 siguen pasando
(tokens sin claim `token_version` = versión 0).

## 2. Arranque manual

```bash
docker compose up -d
./mvnw spring-boot:run
BASE=http://localhost:8080/api/v1
ADMIN=$(curl -s -X POST $BASE/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"<admin-inicial>","password":"<clave>"}' | jq -r .access_token)
curl -s -X POST $BASE/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"ana.perez@mail.cl","displayName":"Ana Pérez","password":"secreta123"}'
ANA=$(curl -s -c ana.txt -X POST $BASE/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ana.perez@mail.cl","password":"secreta123"}' | jq -r .access_token)
```

## 3. Escenarios

| # | Paso | Esperado |
|---|------|----------|
| 1 | `GET $BASE/admin/users?q=PEREZ` con `ADMIN` | 200; Ana en `content`, sin hash ni teléfono (US1-4, FR-005) |
| 2 | `GET $BASE/admin/users?role=ADMIN&size=500` | 200; solo administradores; `page.size = 100` (US1-2, US1-5) |
| 3 | `GET $BASE/admin/users?status=FOO` | 400 con `errors[].field = status` |
| 4 | `GET $BASE/admin/users` con `ANA` / sin token | 403 / 401 (FR-017) |
| 5 | `PUT $BASE/admin/users/{ana}/status` `{"status":"BLOCKED"}` | 200, `status = BLOCKED` |
| 6 | `GET $BASE/users/me` con `ANA` (token previo) | 401 (FR-016) |
| 7 | Login de Ana / `POST $BASE/auth/refresh -b ana.txt` | 401 como credenciales inválidas / 401 (FR-007, FR-008) |
| 8 | Repetir el paso 5 | 200 sin cambios (FR-010) |
| 9 | `PUT .../status` `{"status":"ENABLED"}` y login de Ana | 200 / 200 con tokens nuevos |
| 10 | `PUT .../role` `{"role":"ADMIN"}`; token previo de Ana en `GET $BASE/users/me` | 200 / 401; tras nuevo login, Ana accede a `/admin/users` (US3-1, US3-3) |
| 11 | `PUT $BASE/admin/users/{admin-propio}/status` `{"status":"BLOCKED"}` | 409 `self-administration` (FR-014) |
| 12 | Con Ana `ADMIN` y el inicial como únicos administradores, ambos se bloquean mutuamente a la vez | Exactamente uno queda habilitado; la otra petición se rechaza sin cambios con 401 o 403 (409 `last-admin` es defensa en profundidad) (FR-015) |
| 13 | `PUT .../role` `{"role":"ROOT"}` / `{"role":"ADMIN","password":"x"}` | 400 en `role` / 400 en `password`, sin cambios |
| 14 | `GET $BASE/admin/users/{uuid-inexistente}` | 404 `user-not-found` |

El escenario 12 se valida de forma determinista en `UserAdministrationConcurrencyIT`.
