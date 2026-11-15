package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.application.auth.AuthenticationService;
import com.mangateca.api.identity.application.password.PasswordChangeService;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.security.test.context.support.WithMockUser;

@ApplicationModuleTest(mode = ApplicationModuleTest.BootstrapMode.DIRECT_DEPENDENCIES)
@Import(TestcontainersConfiguration.class)
class PasswordChangedIT {

  private static final String PASSWORD = "S3cret-pass-123";

  @Autowired private AuthenticationService authenticationService;

  @Autowired private PasswordChangeService passwordChangeService;

  @Test
  @WithMockUser(roles = "CUSTOMER")
  @DisplayName("FR-022: cambiar la contrasena publica PasswordChanged con el userId y el instante")
  void shouldPublishPasswordChangedWhenPasswordChanges(Scenario scenario) {
    UUID userId =
        authenticationService
            .register("u" + UUID.randomUUID() + "@example.com", "Evento", PASSWORD)
            .getId();

    scenario
        .stimulate(() -> passwordChangeService.change(userId, PASSWORD, "Nueva-secreta-22"))
        .andWaitForEventOfType(PasswordChanged.class)
        .matching(event -> event.userId().equals(userId))
        .toArriveAndVerify(event -> assertThat(event.occurredAt()).isNotNull());
  }

  @Test
  @DisplayName("FR-022: PasswordChanged no tiene mas componentes que userId y occurredAt")
  void shouldExposeOnlyUserIdAndInstant() {
    assertThat(
            Arrays.stream(PasswordChanged.class.getRecordComponents())
                .map(RecordComponent::getName))
        .containsExactly("userId", "occurredAt");
  }
}
