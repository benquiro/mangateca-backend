# Contrato de correos y enlaces al frontend

Todos los correos salen por `mail.EmailSender` (FR-022), con remitente `mangateca.mail.from`, en
español, en texto plano y HTML. Los valores interpolados se escapan en HTML. `{base}` =
`mangateca.frontend.base-url` (dev: `http://localhost:5173`).

## Rutas del frontend que el backend enlaza

| Uso | URL | Notas |
|-----|-----|-------|
| Restablecer contraseña | `{base}/reset-password#token={token}` | Token en el fragmento: no viaja al servidor del frontend ni en `Referer` (R9). La página envía `POST /api/v1/auth/password-resets`. |
| Página del producto | `{base}/products/{productId}` | `productId` UUID |
| Preferencia de correos | `{base}/account/notifications` | Requiere sesión; sin tokens en la URL (FR-030) |

El frontend debe servir estas tres rutas; cambiarlas es un cambio de contrato.

## PASSWORD_RECOVERY

- **Asunto**: `Recupera el acceso a tu cuenta de Mangateca`
- **Contenido**: enlace de restablecimiento; validez de 30 minutos y un solo uso; si no lo pediste,
  ignora el mensaje y tu contraseña no cambia.
- **Cuenta para el límite** de 3 por hora (FR-007).

## PASSWORD_CHANGED

- **Asunto**: `Tu contraseña de Mangateca ha cambiado`
- **Contenido**: instante del cambio (zona `America/Santiago`, formato `dd-MM-yyyy HH:mm`); se
  cerraron todas las sesiones; si no fuiste tú, solicita una recuperación desde "Olvidé mi
  contraseña" y contacta con soporte.
- **Prohibido**: enlaces de restablecimiento y tokens (FR-020). No cuenta para el límite.
- Solo tras restablecer por recuperación; nunca tras el cambio desde el perfil.

## RESTOCK_ALERT

- **Asunto**: `{título} vuelve a estar disponible`
- **Contenido**: título del producto, enlace a su página y enlace a la página de preferencia para
  dejar de recibir estos correos (FR-030).
- **Prohibido**: precio y unidades en stock (FR-027).
- Máximo 1 por cliente y producto cada 24 h (FR-029); nunca a cuentas bloqueadas (FR-031) ni con la
  preferencia desactivada (FR-028).

## Registro y métricas

- Fallo: `WARN` con `emailType` y `exceptionClass`, más el identificador de correlación del MDC. Sin
  destinatario, asunto, cuerpo, enlaces, tokens ni mensaje de la excepción (FR-024).
- Métricas: `mangateca.mail.sent{type}` y `mangateca.mail.failures{type}`, `type` ∈
  `password_recovery`, `password_changed`, `restock_alert`.
