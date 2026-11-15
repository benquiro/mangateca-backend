# ADR-013: Correo saliente con spring-boot-starter-mail

- **Estado**: Aceptado (feature 012)
- **Fecha**: 2026-11-14

## Contexto y problema

La feature 012 envía correo por primera vez: recuperación de contraseña, aviso de contraseña cambiada y
aviso de reposición de la lista de deseos (FR-022). La Constitución (III) exige un ADR para toda
dependencia externa nueva.

## Alternativas consideradas

- **Cliente HTTP de un proveedor (SendGrid, SES)**: ata el código a un proveedor; el SMTP lo aporta la
  infraestructura. Descartado.
- **Interfaz propia `EmailSender` con implementación SMTP**: una sola implementación real; el puerto de
  salida ya existe (`JavaMailSender`). Descartado por especulativo (VII).
- **`@ApplicationModuleListener` para enviar**: el registro de publicaciones persistiría en claro el enlace
  con el token de recuperación. Descartado.

## Decisión

1. **`org.springframework.boot:spring-boot-starter-mail`**, sin versión explícita: la gestiona el BOM de
   Spring Boot 4.1 (Jakarta Mail vía Eclipse Angus; licencia EPL 2.0 / EDL 1.0, compatible).
2. Módulo Modulith `mail` con la clase concreta `EmailSender`, el record `OutgoingEmail` y el enum
   `EmailType`; el transporte es `JavaMailSender`, interno al módulo. Sin interfaz propia.
3. El envío ocurre tras el commit de la transacción activa y en el `applicationTaskExecutor`; no se
   persiste ningún evento ni cola (el token no queda en claro en reposo). Un fallo se registra con el tipo
   de correo y la clase de la excepción, nunca con destinatario, asunto, cuerpo ni mensaje.
4. Plantillas en código (text blocks); sin motor de plantillas.

## Consecuencias

- Un correo se pierde si el proceso cae abruptamente (SIGKILL/OOM) tras el commit; la spec excluye reintentos y cola persistente. Ante un apagado ordenado (SIGTERM), Boot 4.1 fija `spring.task.execution.shutdown.await-termination` en `false` por defecto (el delegado `SmartLifecycle` solo espera tareas ya iniciadas y `shutdownNow()` descarta las encoladas), por lo que `application.yaml` habilita `await-termination: true` con `await-termination-period: 20s` (`2s` en `test`) para drenar la cola de `applicationTaskExecutor`.
- Es una dependencia más para el escaneo de ADR-008 (CVSS >= 7).
- Fuera de local hace falta `spring.mail.host` y `mangateca.mail.from`; sin ellos la aplicación no arranca (FR-025).
