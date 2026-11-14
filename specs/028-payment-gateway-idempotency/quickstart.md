# Quickstart: Payment Gateway Idempotency

Guía de validación de la feature 028. Contratos en [contracts/](contracts/), modelo en
[data-model.md](data-model.md).

## Requisitos

- Docker en ejecución (PostgreSQL de `compose.yaml`, Testcontainers en las pruebas).
- Perfil `dev`: `application-dev.yaml` trae un `mangateca.payments.webhook-secret` local. Fuera de dev,
  exportar `MANGATECA_PAYMENTS_WEBHOOK_SECRET` (≥ 32 caracteres) o la aplicación no arranca.

## Pruebas automáticas

```bash
./mvnw verify                              # completo: compila sin advertencias, Modulith, IT, semilla
./mvnw test -Dtest='OrderPaymentTests,WebhookSignatureVerifierTests,SimulatedPaymentGatewayTests'
./mvnw verify -Dit.test='PaymentIdempotencyIT,PaymentWebhookIT,PaymentScenariosIT,SeedDataIT'
```

Esperado: todo en verde y ninguna prueba de pagos usa `Thread.sleep` (SC-006).

## Validación manual en local

```bash
docker compose up -d && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
TOKEN=$(curl -s localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"<cuenta semilla>","password":"<contraseña semilla>"}' | jq -r .accessToken)
ORDER=<id de una orden PENDING_PAYMENT propia>   # ver docs/seed-data.md
KEY=$(uuidgen)
```

| # | Paso | Esperado |
|---|------|----------|
| 1 | `curl -i -X POST localhost:8080/api/v1/orders/$ORDER/payments -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $KEY" -H 'Content-Type: application/json' -d '{"paymentToken":"tok_ok"}'` | `202` en < 1 s, intento `PENDING` (SC-004) |
| 2 | Repetir el paso 1 idéntico | `202`, mismo cuerpo, `Idempotent-Replayed: true`, sin segundo intento |
| 3 | Mismo `KEY` con `"tok_declined"` | `422 idempotency-key-reused` |
| 4 | `GET /api/v1/orders/$ORDER` tras ~2 s | orden `PAID`, un intento `APPROVED` (SC-005) |
| 5 | Otra orden, clave nueva, `tok_declined`; consultar tras ~2 s | orden `PENDING_PAYMENT`, intento `DECLINED` |
| 6 | Otra orden, `tok_timeout` | `503`, sin intento; reintento con la misma clave vuelve a cobrar |
| 7 | Otra orden, `tok_pending` | intento `PENDING` para siempre; la orden expira al vencer el plazo |
| 8 | Otra orden, `tok_duplicate_webhook` | dos notificaciones en el log (`applied`, `duplicate`), orden `PAID` una vez |
| 9 | Sin `Idempotency-Key` | `400 invalid-idempotency-key` |
| 10 | `curl -i -X POST 'localhost:8080/api/v1/webhooks/payments?data.id=x' -d '{}' -H 'Content-Type: application/json'` | `401` (sin firma) |
| 11 | `curl -s -u $COLLECTOR localhost:8080/actuator/prometheus \| grep mangateca_payments` | series `outcome="pending\|approved\|declined"` y notificaciones por resultado |

## Semilla

Tras cargar la semilla (`docs/seed-data.md`, sección «Pagos asíncronos»):

- una orden pendiente con un intento `PENDING`;
- una orden pagada cuya notificación se recibió dos veces (un intento `APPROVED`);
- una orden expirada con aprobación tardía y reembolso `LATE_APPROVAL` en el detalle administrativo.

`SeedDataIT` comprueba los tres escenarios y `seed.assert_invariants()`.
