# Contrato de correo: orden enviada (`ORDER_SHIPPED`)

Canal, remitente y garantías: los de la feature 012 (`EmailSender`, ADR-013). Etiqueta de métrica
`type="order_shipped"` en `mangateca.mail.sent` y `mangateca.mail.failures`.

## Cuándo se envía

| Hecho | Correo |
|-------|--------|
| Despacho exitoso (`PAID → SHIPPED`) | 1, tras el commit (FR-018, FR-019) |
| Corrección efectiva del despacho | 1 con los datos corregidos (FR-024) |
| Corrección idéntica a los valores vigentes | 0 (FR-025) |
| Despacho o corrección rechazados (400/404/409) o revertidos | 0 (FR-019) |
| Marcar como entregada, cancelar | 0 (FR-021) |
| Fallo SMTP | La operación responde igual; solo log `emailType=ORDER_SHIPPED` y métrica de fallos, sin destinatario, asunto ni cuerpo (FR-020) |

## Contenido

- **Para**: correo guardado en la orden (`orders.customer_email`).
- **Asunto**: `Tu pedido de Mangateca va en camino`
- **Cuerpo** (texto plano y HTML mínimo, en español; valores interpolados escapados para HTML):

```text
Hola,

Tu pedido {orderId} salió de nuestra bodega.

Transportista: {carrierName}
Número de seguimiento: {trackingNumber}

Sigue tu envío aquí:
{trackingUrl}

Gracias por comprar en Mangateca.
```

En HTML, el enlace es `<a href="{trackingUrl}">Seguir mi envío</a>`. Un correo por corrección usa el
mismo asunto y cuerpo con los datos vigentes.
