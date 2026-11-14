package com.mangateca.api.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.mail.config.MailConfiguration;
import com.mangateca.api.mail.config.MailProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** US5-3, FR-025, research R8: sin servidor de correo o remitente la aplicación no arranca y lo dice. */
class MailStartupTests {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(MailConfiguration.class);

  @Test
  @DisplayName("Sin spring.mail.host el contexto falla con el mensaje exacto")
  void failsWithoutAMailHost() {
    runner
        .withPropertyValues("mangateca.mail.from=no-reply@mangateca.test")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootMessage(context.getStartupFailure()))
                  .isEqualTo("mangateca.mail: spring.mail.host no está configurado");
            });
  }

  @Test
  @DisplayName("Un spring.mail.host en blanco también falla")
  void failsWithABlankMailHost() {
    runner
        .withPropertyValues("spring.mail.host= ", "mangateca.mail.from=no-reply@mangateca.test")
        .run(context -> assertThat(context).hasFailed());
  }

  @Test
  @DisplayName("Sin mangateca.mail.from el contexto falla nombrando la propiedad")
  void failsWithoutAFromAddress() {
    runner
        .withPropertyValues("spring.mail.host=localhost")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(context.getStartupFailure()).hasStackTraceContaining("mangateca.mail.from");
            });
  }

  @Test
  @DisplayName("Con host y remitente el contexto arranca")
  void startsWithHostAndFrom() {
    runner
        .withPropertyValues("spring.mail.host=localhost", "mangateca.mail.from=no-reply@mangateca.test")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(MailProperties.class).from())
                  .isEqualTo("no-reply@mangateca.test");
            });
  }

  private static String rootMessage(Throwable failure) {
    Throwable root = failure;
    while (root.getCause() != null) {
      root = root.getCause();
    }
    return root.getMessage();
  }
}
