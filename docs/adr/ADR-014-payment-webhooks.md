# ADR-014: Notificaciones de pago firmadas, pasarela simulada asíncrona e idempotencia

- **Estado**: Aceptado (feature 028; enmendado por H01/H02 en 033-auditoria-remediation)
- **Fecha**: 2026-11-14 (enmendado 2026-11-15)

## Contexto y problema

La feature 028 sustituye la pasarela simulada síncrona por una asíncrona que imita el contrato de
Mercado Pago: el cobro queda pendiente y el resultado llega por una notificación (webhook). La API
necesita una ruta que la pasarela pueda llamar sin token de usuario, y el principio V solo admitía
JWT y la credencial del recolector de métricas. Además, el cliente y la pasarela pueden reenviar
peticiones, y ninguna debe provocar un cobro doble ni cambiar una orden dos veces. Detalle en
`specs/028-payment-gateway-idempotency/research.md`.

## Alternativas consideradas

- **JWT para la pasarela**: ningún proveedor real firma sus notificaciones con un token emitido por la
  API. Descartado.
- **Lista de IP permitidas**: frágil detrás de proxies y no imita el contrato real. Descartado.
- **`AuthenticationProvider` o filtro servlet propio para la firma**: añade piezas de seguridad y
  roza la prohibición de filtros manuales de autenticación (V). Descartado.
- **Biblioteca de idempotencia o servidor de simulación (WireMock)**: dependencias nuevas para lo que
  resuelven PostgreSQL y una clase en memoria. Descartado.
- **Filtro servlet genérico de idempotencia**: alcance mayor que la única operación que lo pide (VII).
  Descartado.

## Decisión

1. **Ruta** `POST /api/v1/webhooks/payments?data.id=<id>`, `permitAll` en `SecurityFilterChain`, sin
   crear ninguna identidad autenticada. La firma se verifica en la capa web del módulo `order` antes de
   leer el contenido: cabecera `x-signature: ts=<epoch ms>,v1=<hex>`, `v1 = HMAC-SHA256(secreto,
   "id:<data.id>;request-id:<x-request-id>;ts:<ts>;")`, `javax.crypto.Mac` y `MessageDigest.isEqual`,
   ventana de 5 minutos con el `Clock` del sistema. Sin firma, firma incorrecta o fuera de la ventana →
   401.
2. **Secretos** `MANGATECA_PAYMENTS_WEBHOOK_SECRET` (firma de webhooks) y
   `MANGATECA_PAYMENTS_FINGERPRINT_SECRET` (huellas HMAC de idempotencia, H28), ambos de ≥ 32 caracteres y
   validados al arrancar: sin ellos la aplicación no arranca en producción. Solo `application-dev.yaml` y
   el perfil de pruebas fijan valores locales no secretos; rotar el secreto de webhooks no invalida huellas
   almacenadas.
3. **La notificación no es fuente del resultado**: solo identifica el pago; la API consulta su estado
   con `PaymentGateway.findPayment` y actúa bajo el bloqueo de la orden. Un intento final no cambia.
4. **Pasarela simulada** (`order.payment`), única implementación del puerto: estado en memoria,
   escenarios por medio de pago, clave de cobro y clave de reembolso determinista deduplicadas.
   Requiere explícitamente `mangateca.payments.gateway=simulated` (fijado solo en `application-dev.yaml`
   y `application-test.yaml`); sin un adaptador real ni esa propiedad en producción, la aplicación falla
   al arrancar (`H01`). Firma y envía sus notificaciones por HTTP con `RestClient` (`spring-web`) a
   la misma ruta, con retraso y hasta 3 reintentos; en pruebas, la cola se drena a mano y se entrega
   con `MockMvc`.
5. **Idempotencia cliente → API**: tabla `payment_idempotency_keys` (cliente, clave), respuesta JSON
   exacta guardada 24 h, huella HMAC con una clave derivada de `fingerprintSecret` (sin medio de pago en claro).
   **API → pasarela**: tanto el cobro (`ChargeRequest`) como el reembolso (`RefundRequest`, H02)
   envían una clave de idempotencia determinista (`chargeKey` o `UUID.nameUUIDFromBytes("refund:" + attemptId)`).

Sin dependencias nuevas.

## Consecuencias

- La ruta de notificaciones es pública; su seguridad depende del secreto. Filtrarlo permitiría
  provocar consultas a la pasarela, pero no fijar un resultado (punto 3).
- Rotar el secreto invalida las huellas de las claves de idempotencia vigentes (como mucho 24 h): un
  reenvío con la misma clave tras la rotación responde 422. Se acepta.
- Los pagos pendientes del simulador se pierden al reiniciar; sus órdenes expiran por plazo.
- Un adaptador real (Mercado Pago) se añade implementando el puerto y retirando el simulador, sin
  cambiar el dominio ni la ruta.
