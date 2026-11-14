# Quickstart: Account Recovery

Guía de validación de extremo a extremo. Contratos en [contracts/](contracts/), modelo en
[data-model.md](data-model.md).

## Requisitos

- Docker en marcha; JDK 25.
- Base local nueva si ya existía (la semilla V9 se aplica sola, pero un estado editado a mano puede
  chocar): `docker compose down -v`.

## 1. Arrancar el entorno local

```bash
./mvnw spring-boot:run
```

Esperado: Docker Compose levanta `postgres` y `mailpit`; el buzón de pruebas responde en
<http://localhost:8025> (vacío). Arranque sin errores (incluida `seed.assert_invariants()`).

## 2. Solicitar la recuperación (US1, US5)

```bash
curl -i -X POST localhost:8080/api/v1/auth/password-recovery-requests \
  -H 'Content-Type: application/json' -d '{"email":"  Cliente@Mangateca.com "}'
curl -i -X POST localhost:8080/api/v1/auth/password-recovery-requests \
  -H 'Content-Type: application/json' -d '{"email":"nadie@example.com"}'
curl -i -X POST localhost:8080/api/v1/auth/password-recovery-requests \
  -H 'Content-Type: application/json' -d '{"email":"bloqueado@example.com"}'
```

Esperado: las tres responden `202` sin cuerpo. En Mailpit aparece **un** correo, para
`cliente@mangateca.com`, con un enlace `http://localhost:5173/reset-password#token=…`.

## 3. Restablecer (US2, US3)

1. Iniciar sesión con `cliente@mangateca.com` / `Mangateca2026!` y guardar el token de acceso y la
   cookie de renovación.
2. Copiar el token del enlace y restablecer:

   ```bash
   curl -i -X POST localhost:8080/api/v1/auth/password-resets \
     -H 'Content-Type: application/json' \
     -d '{"token":"<token>","newPassword":"NuevaClave2026"}'
   ```

   Esperado: `204` sin cookies; en Mailpit, un aviso «Tu contraseña de Mangateca ha cambiado» sin
   enlaces.
3. Repetir el mismo `POST` → `400` `urn:mangateca:problem:invalid-recovery-token`.
4. Usar el token de acceso del paso 1 en `GET /api/v1/users/me` → `401`; renovar con la cookie
   antigua → rechazo.
5. Login con la contraseña antigua → falla; con `NuevaClave2026` → `200`.

## 4. Límites (FR-007, FR-021)

- Pedir 4 veces la recuperación de `otaku@example.com` → 4 respuestas `202`, 3 correos en Mailpit.
- Desde el mismo origen, la 11.ª solicitud de la hora (cualquier correo) → `429` con `Retry-After`.
  Reiniciar la aplicación vacía el limitador en memoria.

## 5. Aviso de reposición por correo (US4)

1. Como `cliente02@example.com`: `GET /api/v1/users/me/restock-email-preference` →
   `{"enabled": false}` (semilla). Como `cliente01@example.com` → `{"enabled": true}`.
2. Como `admin@mangateca.com`, reponer *Saga, Vol. 2* (agotado) con el ajuste de stock de la
   feature 005.
3. Esperado: ambos clientes ven el aviso en la tienda (`GET /api/v1/users/me/restock-alerts`); en
   Mailpit solo hay correo para `cliente01@example.com`, con título, enlace al producto y enlace a
   `/account/notifications`, sin precio ni unidades.
4. Agotar y reponer de nuevo el producto → nuevo aviso en la tienda, sin segundo correo (24 h).

## 6. Fallo del servidor de correo (US5-2, SC-010)

```bash
docker compose stop mailpit
```

Repetir el paso 2 y una reposición: mismas respuestas; en el log, `WARN` con `emailType` y sin
destinatario ni enlaces; `mangateca.mail.failures` aumenta. `docker compose start mailpit` para
continuar.

## 7. Arranque sin correo fuera de local (US5-3)

```bash
java -jar target/api-*.jar   # sin perfil dev ni SPRING_MAIL_HOST
```

Esperado: el arranque falla con `mangateca.mail: spring.mail.host no está configurado`.

## 8. Suite

```bash
./mvnw verify
```

Esperado: compila sin advertencias; `ModularityTests` pasa con el módulo `mail`; pasan los IT de
recuperación, sesiones, preferencia, correo de reposición, limitador, Mailpit, semilla y docs
públicas.
