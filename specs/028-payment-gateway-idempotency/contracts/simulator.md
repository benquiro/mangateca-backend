# Contrato de la pasarela simulada

Comportamiento observable de `SimulatedPaymentGateway` (adaptador del puerto `PaymentGateway`) y de
su entrega de notificaciones. Decisiones en [research.md](../research.md) R2, R3 y R8.

## Escenarios por medio de pago (FR-031)

| `paymentToken` | `charge` | Estado al consultar | Notificaciones |
|----------------|----------|---------------------|----------------|
| `tok_declined` | `PENDING` | `DECLINED` | 1 |
| `tok_timeout` | `PaymentGatewayUnavailableException` (API → 503) | — (no se registra) | 0 |
| `tok_pending` | `PENDING` | `PENDING` siempre | 0 |
| `tok_duplicate_webhook` | `PENDING` | `APPROVED` | 2, con `x-request-id` distintos |
| cualquier otro | `PENDING` | `APPROVED` | 1 |

- Clave de cobro repetida → devuelve el mismo `paymentId`, no cobra ni notifica otra vez (FR-019).
- `findPayment` de un id desconocido → vacío. `refund` → siempre aprobado (FR-036).
- El simulador nunca registra el medio de pago.

## Notificación

```http
POST {webhook-url}?data.id=sim_7f1c…&type=payment
Content-Type: application/json
x-request-id: 4b0e…
x-signature: ts=1763125200000,v1=<hex HMAC-SHA256(secret, "id:sim_7f1c…;request-id:4b0e…;ts:1763125200000;")>

{"action":"payment.updated","type":"payment","data":{"id":"sim_7f1c…"}}
```

## Entrega

| Propiedad | Por defecto | Perfil `test` |
|-----------|-------------|---------------|
| `mangateca.payments.simulator.auto-deliver` | `true` | `false` (la prueba drena `SimulatedNotificationQueue`) |
| `mangateca.payments.simulator.delivery-delay` | `PT2S` | — |
| `mangateca.payments.simulator.webhook-url` | sin valor: se arma al enviar como `http://localhost:<local.server.port>/api/v1/webhooks/payments` | — |
| `mangateca.payments.simulator.max-redeliveries` | `3` (esperas 2 s, 4 s, 8 s) | — |

- Respuesta 2xx → entregada. Otra respuesta o error de red → reintento hasta agotar
  `max-redeliveries`; después, un `WARN` con `paymentId` y `requestId` (sin firma).
- Cada reenvío conserva `x-request-id` y vuelve a firmar con un `ts` nuevo (como una pasarela
  real; si no, un reenvío tardío caería fuera de la ventana de 5 minutos).
