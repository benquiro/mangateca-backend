# Quickstart & Validation Guide: Higiene operacional e integración continua

**Feature**: `027-operational-hygiene-ci`  
**Date**: 2026-11-14  
**Spec**: [spec.md](spec.md) | **Contracts**: [contracts/operations.md](contracts/operations.md) | **Data Model**: [data-model.md](data-model.md)

## Prerrequisitos

- Java 25 LTS (`java --version`)
- Docker en ejecución (para Testcontainers PostgreSQL 18 y/o `compose.yaml`)
- Maven Wrapper (`./mvnw`)

---

## 1. Verificación completa automatizada (US1 / SC-001)

Ejecutar exactamente el mismo comando que corre el flujo `.github/workflows/ci.yml`:

```bash
./mvnw -B verify
```

**Resultado esperado**:
- Compilación con `-Xlint:all,-processing` y `failOnWarning=true` sin advertencias.
- `ModularityTests` aprueba los límites de módulos de Spring Modulith.
- `IndexReviewMigrationIT` aprueba la migración `V16__cleanup_indexes.sql` y confirma cero índices redundantes.
- Todos los tests unitarios (`*Tests`) y de integración (`*IT`) pasan con `BUILD SUCCESS`.

---

## 2. Validación de pruebas específicas de la feature (US1, US2, US3)

### 2.1 Workflow de CI y aislamiento del perfil `dev` (US1, US2)

```bash
./mvnw -B test -Dtest=CiWorkflowTests,DevProfileIsolationTests,ProductionCorsStartupTests,IdentityPropertiesTests,CartCleanupPropertiesTests
```

**Resultado esperado**:
- `CiWorkflowTests` comprueba que `.github/workflows/ci.yml` dispara en `pull_request` y `push` a `main` y `workflow_dispatch`, fija acciones por SHA completo de 40 caracteres, declara `contents: read`, cancela ejecuciones previas en curso solo en PRs y ejecuta `./mvnw -B verify`.
- `DevProfileIsolationTests` comprueba que activar `dev` en solitario funciona, pero combinar `dev` con cualquier otro perfil (`dev,prod`, `dev,staging`, `dev,test`) lanza `IllegalStateException` antes de servir tráfico o sembrar datos, y que los valores por defecto de `application-dev.yaml` (`mangateca-local`, `60/min`, `600/min`) no contaminan `application.yaml`.

### 2.2 Limpieza de tokens de renovación y carritos obsoletos e índices `V16` (US3)

```bash
./mvnw -B verify -Dit.test=RefreshTokenCleanupIT,AbandonedCartCleanupIT,IndexReviewMigrationIT
```

**Resultado esperado**:
- `RefreshTokenCleanupIT` confirma que solo se eliminan los tokens con `expires_at < now - P7D` (incluidos los encadenados mediante `replaced_by`, desvinculando referencias sin violar la clave foránea), que los tokens vigentes y los revocados o rotados recientemente (`expires_at >= now - P7D`) se conservan para la detección de robo de sesión, que el contador `mangateca_identity_refresh_tokens_cleaned_total` suma los eliminados y que el log estructurado incluye `requestId` sin datos personales ni tokens.
- `AbandonedCartCleanupIT` confirma que se eliminan los carritos (con líneas y vacíos) con `updated_at < now - P30D` junto con sus `cart_items` en cascada, que los carritos activos o recientes (como los de la semilla de hasta 13 días) permanecen intactos, que el contador `mangateca_cart_abandoned_carts_cleaned_total` se incrementa y que el log estructurado incluye `requestId` sin PII.

---

## 3. Verificación manual del perfil `dev` con un solo comando (US2 / SC-002)

1. Arrancar la aplicación en el perfil `dev` sin exportar ninguna variable de entorno previa:

   ```bash
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```

2. Consultar el endpoint de métricas con la credencial local por defecto (`metrics:mangateca-local`):

   ```bash
   curl -i -u metrics:mangateca-local http://localhost:8080/actuator/prometheus | grep -E "mangateca_(identity_refresh_tokens_cleaned_total|cart_abandoned_carts_cleaned_total)"
   ```

   **Resultado esperado**: HTTP `200 OK` y presencia de ambas series inicializadas en `0.0`:
   ```text
   mangateca_identity_refresh_tokens_cleaned_total 0.0
   mangateca_cart_abandoned_carts_cleaned_total 0.0
   ```

3. Comprobar que combinar `dev` con otro perfil aborta el arranque inmediatamente (SC-003):

   ```bash
   SPRING_PROFILES_ACTIVE=dev,prod ./mvnw spring-boot:run
   ```

   **Resultado esperado**: el proceso termina con error (`IllegalStateException`) antes de abrir el puerto HTTP ni ejecutar la semilla.
