# Quickstart: Customer Profile

Guía de validación de punta a punta. Contrato: [contracts/profile.yaml](contracts/profile.yaml);
modelo: [data-model.md](data-model.md).

## Prerrequisitos

- Docker en ejecución (PostgreSQL vía `compose.yaml` y Testcontainers).
- Java 25 y Maven Wrapper.

## 1. Build y tests

```bash
./mvnw -q verify            # compila sin advertencias, ModularityTests, unitarios e IT
./mvnw -q test -Dtest='PhoneNumberTests,AddressBookTests,UserProfileTests,ChileanRegionTests'
./mvnw -q verify -Dit.test='ProfileIT,AddressBookIT,PasswordChangeIT,AddressConcurrencyIT,ProfileSecurityIT'
```

Esperado: todo en verde; `FlywayMigrationIT` aplica V1–V9.

## 2. Arranque manual

```bash
docker compose up -d
./mvnw spring-boot:run
```

Registrar e iniciar sesión (feature 002), guardando la cookie:

```bash
BASE=http://localhost:8080/api/v1
curl -s -X POST $BASE/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"ana@example.com","displayName":"Ana","password":"secreta123"}'
TOKEN=$(curl -s -c cookies.txt -X POST $BASE/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ana@example.com","password":"secreta123"}' | jq -r .access_token)
AUTH="Authorization: Bearer $TOKEN"
```

## 3. Escenarios

| # | Paso | Esperado |
|---|------|----------|
| 1 | `curl -s $BASE/users/me -H "$AUTH"` | 200, `phone: null`, sin hash ni datos de bloqueo |
| 2 | `PATCH /users/me` con `{"displayName":"Ana Pérez","phone":"+56 9 1234 5678"}` | 200, `phone: "+56912345678"`; `GET /auth/me` muestra "Ana Pérez" |
| 3 | `PATCH /users/me` con `{"displayName":"Ana"}` | Teléfono conservado |
| 4 | `PATCH /users/me` con `{"phone":""}` | `phone: null` |
| 5 | `PATCH /users/me` con `{"role":"ADMIN"}` o `{"displayName":"   "}` | 400 con `errors[].field`; perfil sin cambios |
| 6 | `POST /users/me/addresses` con dirección válida y `region: "RM"` | 201 + `Location`, `isDefault: true` |
| 7 | Segunda dirección con `makeDefault: true` | La nueva es predeterminada; la primera ya no |
| 8 | `GET /users/me/addresses` | Predeterminada primero, resto por creación descendente |
| 9 | `PUT /users/me/default-address` con `{"addressId":"<primera>"}` | 200; exactamente una predeterminada |
| 10 | `DELETE` de la predeterminada | 204; la más reciente restante pasa a predeterminada |
| 11 | Crear hasta 10 y una más | 409 `address-limit-reached` |
| 12 | Con el token de otro usuario, `GET/PUT/DELETE` una dirección de Ana | 404 `address-not-found`, idéntico a un UUID inexistente |
| 13 | `PUT /users/me/password` con actual incorrecta | 400 `invalid-current-password` |
| 14 | `PUT /users/me/password` con `newPassword` = actual | 400, `errors[].field = newPassword` |
| 15 | `PUT /users/me/password` válido | 204; `POST /auth/refresh -b cookies.txt` → 401; login con la vieja → 401, con la nueva → 200 |
| 16 | 5 cambios con actual incorrecta y un sexto | Sexto → 429 `account-locked` con `Retry-After` |
| 17 | Cualquier operación sin token | 401 con `WWW-Authenticate: Bearer` |

## 4. Comprobaciones transversales

- `/v3/api-docs` contiene las 9 operaciones de `contracts/profile.yaml` con sus códigos.
- Logs de los escenarios 13–16 sin contraseñas, hashes, teléfonos ni direcciones (SC-006).
- Escenarios 11 y 9 bajo concurrencia: cubiertos por `AddressConcurrencyIT` (SC-004).
