package com.mangateca.api.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.identity.support.IdentityTestClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * US5-1, US5-2, SC-010, research R16: entrega SMTP real contra Mailpit (misma imagen que {@code compose.yaml}) y
 * fallo sin efecto sobre la respuesta cuando el servidor no está disponible.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import({
  TestcontainersConfiguration.class,
  TestSecurityConfiguration.class,
  MailpitDeliveryIT.RealSmtpConfiguration.class
})
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MailpitDeliveryIT {

  /** Misma versión fijada en {@code compose.yaml}. */
  private static final DockerImageName MAILPIT = DockerImageName.parse("axllent/mailpit:v1.33.1");

  private static final GenericContainer<?> CONTAINER =
      new GenericContainer<>(MAILPIT)
          .withExposedPorts(1025, 8025)
          .waitingFor(Wait.forHttp("/api/v1/info").forPort(8025));

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final HttpClient HTTP = HttpClient.newHttpClient();

  static {
    CONTAINER.start();
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class RealSmtpConfiguration {
    @Bean
    @Primary
    JavaMailSenderImpl mailpitSender() {
      JavaMailSenderImpl sender = new JavaMailSenderImpl();
      sender.setHost(CONTAINER.getHost());
      sender.setPort(CONTAINER.getMappedPort(1025));
      return sender;
    }
  }

  @Autowired private RestTestClient client;
  @Autowired private UserRepository userRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  @Test
  @Order(1)
  @DisplayName("US5-1 / SC-010: el correo llega a Mailpit con remitente, destinatario, asunto, texto y HTML")
  void deliversToMailpit() throws Exception {
    String email = "mailpit-" + UUID.randomUUID() + "@mangateca.test";
    new IdentityTestClient(client, userRepository, transactionTemplate).register(email, "Mailpit");

    assertThat(requestRecovery(email).getStatus().value()).isEqualTo(202);

    Awaitility.await()
        .atMost(Duration.ofSeconds(15))
        .until(() -> messagesTo(email).path("total").asInt() >= 1);
    JsonNode summary = messagesTo(email).path("messages").get(0);
    assertThat(summary.path("From").path("Address").asString()).isEqualTo("no-reply@mangateca.test");
    assertThat(summary.path("To").get(0).path("Address").asString()).isEqualTo(email);
    assertThat(summary.path("Subject").asString())
        .isEqualTo("Recupera el acceso a tu cuenta de Mangateca");
    JsonNode message = get("/api/v1/message/" + summary.path("ID").asString());
    assertThat(message.path("Text").asString()).contains("/reset-password#token=");
    assertThat(message.path("HTML").asString()).contains("/reset-password#token=");
  }

  @Test
  @Order(2)
  @DisplayName("US5-2: con el servidor de correo detenido la solicitud sigue respondiendo 202 y se registra el WARN")
  void staysNeutralWhenTheServerIsDown(CapturedOutput output) {
    String email = "down-" + UUID.randomUUID() + "@mangateca.test";
    new IdentityTestClient(client, userRepository, transactionTemplate).register(email, "Down");
    CONTAINER.stop();

    EntityExchangeResult<String> result = requestRecovery(email);

    assertThat(result.getStatus().value()).isEqualTo(202);
    Awaitility.await()
        .atMost(Duration.ofSeconds(30))
        .until(() -> output.getAll().contains("\"emailType\":\"PASSWORD_RECOVERY\""));
    assertThat(output.getAll()).doesNotContain(email);
  }

  private EntityExchangeResult<String> requestRecovery(String email) {
    return client
        .post()
        .uri("/api/v1/auth/password-recovery-requests")
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"email\":\"" + email + "\"}")
        .exchange()
        .returnResult(String.class);
  }

  private JsonNode messagesTo(String recipient) throws Exception {
    return get("/api/v1/search?query=" + java.net.URLEncoder.encode("to:" + recipient, "UTF-8"));
  }

  private JsonNode get(String path) throws Exception {
    URI uri = URI.create("http://" + CONTAINER.getHost() + ":" + CONTAINER.getMappedPort(8025) + path);
    HttpResponse<String> response =
        HTTP.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
    return MAPPER.readTree(response.body());
  }
}
