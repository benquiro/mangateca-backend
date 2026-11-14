package com.mangateca.api.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.mail.support.RecordingMailSender;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.util.List;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

/** FR-022…FR-024, research R4/R5: envío tras el commit, sin propagar fallos y sin PII en logs. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class EmailSenderIT {

  private static final String TO = "cliente.privado@mangateca.test";
  private static final String SUBJECT = "Asunto reservado 7731";
  private static final String TEXT = "Cuerpo de texto reservado 9921";
  private static final String HTML = "<p>Cuerpo html reservado 9921</p>";

  @Autowired private EmailSender emailSender;
  @Autowired private RecordingMailSender mailSender;
  @Autowired private TransactionTemplate transactions;
  @Autowired private MeterRegistry meters;

  @BeforeEach
  void clearMailbox() {
    mailSender.clear();
  }

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  @DisplayName("Dentro de una transacción solo envía tras el commit")
  void sendsOnlyAfterCommit() {
    transactions.executeWithoutResult(
        status -> {
          emailSender.send(email(EmailType.PASSWORD_RECOVERY));
          assertThat(mailSender.messages()).isEmpty();
        });

    assertThat(mailSender.awaitMessages(1)).hasSize(1);
  }

  @Test
  @DisplayName("Con rollback no envía nada")
  void sendsNothingOnRollback() {
    transactions.executeWithoutResult(
        status -> {
          emailSender.send(email(EmailType.PASSWORD_RECOVERY));
          status.setRollbackOnly();
        });

    Awaitility.await()
        .during(Duration.ofMillis(500))
        .atMost(Duration.ofSeconds(5))
        .until(() -> mailSender.messages().isEmpty());
  }

  @Test
  @DisplayName("Sin transacción envía igual")
  void sendsWithoutTransaction() {
    emailSender.send(email(EmailType.PASSWORD_CHANGED));

    assertThat(mailSender.awaitMessages(1)).hasSize(1);
  }

  @Test
  @DisplayName("El mensaje lleva remitente configurado, texto plano y HTML en UTF-8")
  void buildsMultipartMessage() throws Exception {
    emailSender.send(email(EmailType.RESTOCK_ALERT));

    MimeMessage message = mailSender.awaitMessages(1).getFirst();
    assertThat(message.getFrom()[0].toString()).isEqualTo("no-reply@mangateca.test");
    assertThat(message.getAllRecipients()[0].toString()).isEqualTo(TO);
    assertThat(message.getSubject()).isEqualTo(SUBJECT);
    assertThat(RecordingMailSender.text(message)).contains(TEXT);
    assertThat(RecordingMailSender.html(message)).contains(HTML);
  }

  @Test
  @DisplayName("Un fallo no propaga, se registra sin PII, con tipo, clase y correlación, y cuenta")
  void failureIsSwallowedAndLoggedWithoutPii(CapturedOutput output) {
    double failuresBefore = counter("mangateca.mail.failures", "password_recovery");
    mailSender.failAlways(true);
    MDC.put("requestId", "corr-mail-1");

    assertThatCode(() -> emailSender.send(email(EmailType.PASSWORD_RECOVERY)))
        .doesNotThrowAnyException();

    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> counter("mangateca.mail.failures", "password_recovery") > failuresBefore);
    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> output.getAll().contains("\"emailType\":\"PASSWORD_RECOVERY\""));
    assertThat(output.getAll())
        .contains("exceptionClass")
        .contains("MailSendException")
        .contains("corr-mail-1")
        .doesNotContain(TO)
        .doesNotContain(SUBJECT)
        .doesNotContain(TEXT)
        .doesNotContain("secret-person@example.org");
    assertThat(mailSender.messages()).isEmpty();
  }

  @Test
  @DisplayName("Un envío correcto suma mangateca.mail.sent{type}")
  void successCountsSent() {
    double sentBefore = counter("mangateca.mail.sent", "restock_alert");

    emailSender.send(email(EmailType.RESTOCK_ALERT));

    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> counter("mangateca.mail.sent", "restock_alert") > sentBefore);
  }

  @Test
  @DisplayName("OutgoingEmail.toString() no contiene la dirección")
  void toStringHidesRecipient() {
    assertThat(email(EmailType.PASSWORD_RECOVERY).toString()).doesNotContain(TO);
  }

  @Test
  @DisplayName("OutgoingEmail rechaza campos vacíos")
  void rejectsBlankFields() {
    assertThat(
            List.of(
                new Throwing(() -> new OutgoingEmail(null, TO, SUBJECT, TEXT, HTML)),
                new Throwing(() -> new OutgoingEmail(EmailType.PASSWORD_CHANGED, " ", SUBJECT, TEXT, HTML)),
                new Throwing(() -> new OutgoingEmail(EmailType.PASSWORD_CHANGED, TO, "", TEXT, HTML)),
                new Throwing(() -> new OutgoingEmail(EmailType.PASSWORD_CHANGED, TO, SUBJECT, "", HTML)),
                new Throwing(() -> new OutgoingEmail(EmailType.PASSWORD_CHANGED, TO, SUBJECT, TEXT, " "))))
        .allSatisfy(t -> assertThat(t.throwsIllegalArgument()).isTrue());
  }

  private double counter(String name, String type) {
    var counter = meters.find(name).tag("type", type).counter();
    return counter == null ? 0 : counter.count();
  }

  private static OutgoingEmail email(EmailType type) {
    return new OutgoingEmail(type, TO, SUBJECT, TEXT, HTML);
  }

  private record Throwing(Runnable action) {
    boolean throwsIllegalArgument() {
      try {
        action.run();
        return false;
      } catch (IllegalArgumentException e) {
        return true;
      }
    }
  }
}
