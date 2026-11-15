package com.mangateca.api.mail;

import com.mangateca.api.mail.config.MailConfiguration;
import com.mangateca.api.mail.config.MailProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import jakarta.mail.internet.MimeMessage;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.DependsOn;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Único canal de correo saliente (FR-022, research R1/R4/R5). Con una transacción activa el envío se entrega al
 * {@code applicationTaskExecutor} solo tras el commit; sin ella, directamente. Un fallo nunca llega al llamador
 * (FR-023): se registra con el tipo y la clase de la excepción, sin destinatario, asunto, cuerpo ni mensaje (FR-024).
 */
@Component
@DependsOn(MailConfiguration.HOST_CHECK_BEAN)
public class EmailSender {

  private static final Logger log = LoggerFactory.getLogger(EmailSender.class);

  private static final String SEND_OBSERVATION = "mangateca.mail.send";

  private final JavaMailSender mailSender;
  private final MailProperties properties;
  private final Executor executor;
  private final ObservationRegistry observations;
  private final Map<EmailType, Counter> sent = new EnumMap<>(EmailType.class);
  private final Map<EmailType, Counter> failures = new EnumMap<>(EmailType.class);

  EmailSender(
      JavaMailSender mailSender,
      MailProperties properties,
      MeterRegistry registry,
      @Qualifier("applicationTaskExecutor") Executor executor) {
    this(mailSender, properties, registry, executor, ObservationRegistry.NOOP);
  }

  @Autowired
  EmailSender(
      JavaMailSender mailSender,
      MailProperties properties,
      MeterRegistry registry,
      @Qualifier("applicationTaskExecutor") Executor executor,
      ObservationRegistry observations) {
    this.mailSender = mailSender;
    this.properties = properties;
    this.executor = executor;
    this.observations = observations;
    for (EmailType type : EmailType.values()) {
      sent.put(
          type,
          Counter.builder("mangateca.mail.sent")
              .description("Correos entregados al servidor SMTP, por tipo")
              .tag("type", type.metricTag())
              .register(registry));
      failures.put(
          type,
          Counter.builder("mangateca.mail.failures")
              .description("Correos que fallaron al enviarse, por tipo")
              .tag("type", type.metricTag())
              .register(registry));
    }
  }

  /** Encola el envío; con transacción activa, solo si esta confirma. Nunca lanza por un fallo de entrega. */
  public void send(OutgoingEmail email) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              dispatch(email);
            }
          });
    } else {
      dispatch(email);
    }
  }

  private void dispatch(OutgoingEmail email) {
    try {
      executor.execute(() -> deliver(email));
    } catch (RuntimeException ex) {
      recordFailure(email.type(), ex);
    }
  }

  private void deliver(OutgoingEmail email) {
    Observation observation =
        Observation.createNotStarted(SEND_OBSERVATION, observations)
            .lowCardinalityKeyValue("type", email.type().metricTag())
            .start();
    Observation.Scope scope = observation.openScope();
    try {
      MimeMessage message = mailSender.createMimeMessage();
      MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
      helper.setFrom(properties.from());
      helper.setTo(email.to());
      helper.setSubject(email.subject());
      helper.setText(email.textBody(), email.htmlBody());
      mailSender.send(message);
      sent.get(email.type()).increment();
    } catch (Exception ex) {
      observation.error(ex);
      recordFailure(email.type(), ex);
    } finally {
      scope.close();
      observation.stop();
    }
  }

  private void recordFailure(EmailType type, Exception ex) {
    failures.get(type).increment();
    log.atWarn()
        .addKeyValue("emailType", type.name())
        .addKeyValue("exceptionClass", ex.getClass().getName())
        .log("No se pudo enviar un correo ({}): {}", type, ex.getClass().getName());
  }
}
