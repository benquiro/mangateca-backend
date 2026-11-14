# Quickstart: Order Shipping Tracking

Guía de validación. Contratos: [contracts/shipping.yaml](contracts/shipping.yaml),
[contracts/emails.md](contracts/emails.md). Modelo: [data-model.md](data-model.md).

## Requisitos

- Docker en marcha (PostgreSQL y SMTP de prueba con Testcontainers; entorno local con
  `docker compose`, ADR-004).
- Credenciales y cuentas semilla: `docs/seed-data.md` → «Credenciales» y «Envío y seguimiento».
- Configuración por defecto: `mangateca.shipping.flat-rate=3990`, `mangateca.shipping.free-threshold=50000`.

## Verificación automática

```bash
# Invariantes de dominio (sin Spring ni BD)
./mvnw test -Dtest='ShippingPolicyTests,TrackingNumberTests,OrderShippingTests'

# Flujos HTTP con PostgreSQL y SMTP de prueba
./mvnw verify -Dit.test='OrderShippingCostIT,OrderShipmentIT,ShipmentCorrectionIT,OrderShipmentSecurityIT,SalesReportIT'

# Semilla completa, ejemplos y recorridos de la documentación
./mvnw verify -Dit.test='SeedDataIT,ApiExamplesSeedIT,WalkthroughsIT,ApiCompatibilityIT'

# Puerta completa (DoD): sin advertencias, Modulith, todos los tests
./mvnw verify
```

## Escenarios manuales (entorno local con semilla)

| # | Paso | Resultado esperado |
|---|------|--------------------|
| 1 | `GET /api/v1/carts/me` como cliente con carrito < 50.000 | `shippingCost=3990`, `total=productsSubtotal+3990`, `missingForFreeShipping>0` |
| 2 | Igual con carrito ≥ 50.000 | `shippingCost=0`, `missingForFreeShipping=0` |
| 3 | `POST /api/v1/orders` con `expectedTotal` = `total` del paso 1 | 201; orden con `productsSubtotal`, `shippingCost=3990`, `total` = suma |
| 4 | Pagar la orden (flujo de la 028) | El intento de pago es por el `total` con envío |
| 5 | `PUT /api/v1/admin/orders/{id}/status` `{status: SHIPPED}` sin guía | 400 en `trackingNumber`/`carrier`; orden sigue `PAID`; 0 correos |
| 6 | Mismo PUT con `carrier=CHILEXPRESS`, `trackingNumber=" 99123456789 "` | 200; `shipment.trackingNumber="99123456789"`, `trackingUrl` con la guía; 1 correo en el SMTP local |
| 7 | `GET /api/v1/orders/{id}` como dueño / como otro cliente | `shipment` visible sin correcciones / 404 |
| 8 | `PUT /api/v1/admin/orders/{id}/shipment` con otra guía | 200; `shipmentCorrections` con 1 entrada; `shippedAt` igual; 1 correo; auditoría `ORDER_SHIPMENT` |
| 9 | Repetir el paso 8 con los mismos valores | 200; sin entrada nueva ni correo |
| 10 | Marcar `DELIVERED` y repetir el paso 8 | 409 `order-status-conflict` |
| 11 | Cancelar como admin una orden `PAID` con envío | Reembolso por el `total` con envío |
| 12 | Consultar una orden de la semilla V4 | `shippingCost=0`, `total` sin cambios, sin `shipment` |
| 13 | Reporte de ventas del periodo | El monto suma solo productos |
| 14 | Arrancar con `MANGATECA_SHIPPING_FREE_THRESHOLD=0` | La aplicación no arranca |
