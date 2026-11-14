package com.mangateca.api.wishlist;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.StockReplenished;
import com.mangateca.api.inventory.support.InventoryTestData;
import com.mangateca.api.mail.support.RecordingMailSender;
import com.mangateca.api.order.support.MutableClock;
import com.mangateca.api.order.support.OrderTestClockConfiguration;
import com.mangateca.api.wishlist.support.WishlistClient;
import com.mangateca.api.wishlist.support.WishlistTestData;
import jakarta.mail.internet.MimeMessage;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/** 012 US4: correo de reposición con preferencia, cuentas bloqueadas, límite de 24 h y fallo de envío (FR-026…FR-031). */
@Import({
  TestcontainersConfiguration.class,
  TestSecurityConfiguration.class,
  OrderTestClockConfiguration.class
})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ExtendWith(OutputCaptureExtension.class)
class RestockEmailIT {

  private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

  @Autowired private RestTestClient restClient;
  @Autowired private TestTokens tokens;
  @Autowired private JdbcClient jdbc;
  @Autowired private MutableClock clock;
  @Autowired private WishlistTestData wishlist;
  @Autowired private RecordingMailSender mailSender;
  @Autowired private ApplicationEventPublisher publisher;
  @Autowired private TransactionTemplate transaction;

  private WishlistClient client;
  private CatalogTestData catalog;
  private InventoryTestData inventory;
  private UUID publisherId;
  private UUID adminId;
  private UUID ana;
  private UUID bruno;
  private UUID carla;

  @BeforeEach
  void setUp() {
    clock.set(NOW);
    client = new WishlistClient(restClient);
    catalog = new CatalogTestData(jdbc);
    inventory = new InventoryTestData(jdbc);
    clearAll();
    mailSender.clear();
    publisherId = catalog.publisher("Editorial " + UUID.randomUUID());
    adminId = wishlist.admin("admin@example.com");
    ana = wishlist.customer("ana@example.com");
    bruno = wishlist.customer("bruno@example.com");
    carla = wishlist.customer("carla@example.com");
  }

  @AfterEach
  void tearDown() {
    clearAll();
  }

  private void clearAll() {
    wishlist.clear();
    catalog.clear();
  }

  private UUID soldOut(String title, PublicationStatus status) {
    UUID id = catalog.product(title, publisherId).status(status).insert();
    inventory.stock(id, 0, 0);
    return id;
  }

  private void adjust(UUID product, int delta, String reason, long version) {
    String token = tokens.token(adminId.toString(), List.of("ADMIN"), wishlist.email(adminId));
    EntityExchangeResult<String> result =
        client.exchange(
            HttpMethod.POST,
            "/api/v1/admin/products/" + product + "/stock-movements",
            """
            {"delta":%d,"reason":"%s","version":%d}"""
                .formatted(delta, reason, version),
            token);
    assertThat(result.getStatus().value()).isEqualTo(201);
  }

  private void settle() {
    wishlist.awaitReplenishmentsCompleted(NOW);
  }

  private List<MimeMessage> awaitMailsTo(UUID customer, int count) {
    String email = wishlist.email(customer);
    Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> mailSender.messagesTo(email).size() >= count);
    return mailSender.messagesTo(email);
  }

  /** Los envíos son asíncronos: espera un instante y comprueba que el cliente no recibió más de {@code expected}. */
  private void assertMailCount(UUID customer, int expected) {
    String email = wishlist.email(customer);
    Awaitility.await()
        .during(Duration.ofMillis(400))
        .atMost(Duration.ofSeconds(5))
        .until(() -> mailSender.messagesTo(email).size() == expected);
  }

  private void disableEmails(UUID customer) {
    jdbc.sql(
            "INSERT INTO restock_email_preferences (customer_id, enabled, updated_at) VALUES (:c, false, :at)"
                + " ON CONFLICT (customer_id) DO UPDATE SET enabled = false")
        .param("c", customer)
        .param("at", Timestamp.from(NOW))
        .update();
  }

  @Test
  @DisplayName("US4-1 / FR-026: A y B con P agotado reciben aviso en la tienda y un correo con título y enlaces")
  void sendsOneEmailPerWisher() throws Exception {
    UUID product = soldOut("Saga, Vol. 2", PublicationStatus.PUBLISHED);
    wishlist.item(ana, product, NOW);
    wishlist.item(bruno, product, NOW);

    adjust(product, 5, "RESTOCK", 0);
    settle();

    for (UUID customer : List.of(ana, bruno)) {
      assertThat(wishlist.alerts(customer)).hasSize(1);
      MimeMessage mail = awaitMailsTo(customer, 1).getFirst();
      assertThat(mail.getSubject()).isEqualTo("Saga, Vol. 2 vuelve a estar disponible");
      assertThat(RecordingMailSender.text(mail))
          .contains("http://frontend.test/products/" + product)
          .contains("http://frontend.test/account/notifications");
    }
    assertMailCount(carla, 0);
  }

  @Test
  @DisplayName("US4-2: con stock previo, producto no publicado o fuera de la lista no hay correo")
  void sendsNothingWhenThereIsNoAlert() {
    UUID withStock = catalog.product("Con stock", publisherId).status(PublicationStatus.PUBLISHED).insert();
    inventory.stock(withStock, 3, 1);
    UUID unpublished = soldOut("Borrador", PublicationStatus.UNPUBLISHED);
    UUID notWished = soldOut("Ajeno", PublicationStatus.PUBLISHED);
    wishlist.item(ana, withStock, NOW);
    wishlist.item(ana, unpublished, NOW);
    wishlist.item(bruno, notWished, NOW);

    adjust(withStock, 5, "RESTOCK", 1);
    adjust(unpublished, 5, "RESTOCK", 0);
    adjust(notWished, 5, "RESTOCK", 0);
    settle();

    assertMailCount(ana, 0);
    assertThat(wishlist.alerts(ana)).isEmpty();
    assertMailCount(carla, 0);
  }

  @Test
  @DisplayName("US4-3 / FR-023: si el envío falla, la reposición y el aviso quedan intactos y el WARN no lleva el correo")
  void aFailedSendDoesNotAffectTheAlert(CapturedOutput output) {
    UUID product = soldOut("Fallo", PublicationStatus.PUBLISHED);
    wishlist.item(ana, product, NOW);
    mailSender.failAlways(true);

    adjust(product, 5, "RESTOCK", 0);
    settle();

    assertThat(wishlist.alerts(ana)).hasSize(1);
    Awaitility.await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> output.getAll().contains("\"emailType\":\"RESTOCK_ALERT\""));
    assertThat(output.getAll()).doesNotContain(wishlist.email(ana));
  }

  @Test
  @DisplayName("US4-4 / FR-028: con la preferencia desactivada hay aviso en la tienda pero ningún correo")
  void honoursADisabledPreference() {
    UUID product = soldOut("Sin correo", PublicationStatus.PUBLISHED);
    wishlist.item(ana, product, NOW);
    wishlist.item(bruno, product, NOW);
    disableEmails(ana);

    adjust(product, 5, "RESTOCK", 0);
    settle();

    assertThat(wishlist.alerts(ana)).hasSize(1);
    awaitMailsTo(bruno, 1);
    assertMailCount(ana, 0);
  }

  @Test
  @DisplayName("US4-6 / FR-028: reactivar la preferencia no envía lo anterior; el siguiente aviso sí")
  void reEnablingOnlyAffectsFutureAlerts() {
    UUID product = soldOut("Reactivar", PublicationStatus.PUBLISHED);
    wishlist.item(ana, product, NOW);
    disableEmails(ana);
    adjust(product, 5, "RESTOCK", 0);
    settle();
    jdbc.sql("UPDATE restock_email_preferences SET enabled = true WHERE customer_id = :c")
        .param("c", ana)
        .update();
    assertMailCount(ana, 0);

    adjust(product, -5, "LOSS", 1);
    adjust(product, 5, "RESTOCK", 2);
    settle();

    assertThat(wishlist.alerts(ana)).hasSize(2);
    awaitMailsTo(ana, 1);
    assertMailCount(ana, 1);
  }

  @Test
  @DisplayName("US4-7 / FR-029: un segundo aviso a las 3 h no envía correo; pasadas 24 h sí")
  void limitsToOneEmailPerProductEvery24Hours() {
    UUID product = soldOut("Límite", PublicationStatus.PUBLISHED);
    wishlist.item(ana, product, NOW);
    adjust(product, 5, "RESTOCK", 0);
    settle();
    awaitMailsTo(ana, 1);

    clock.set(NOW.plus(Duration.ofHours(3)));
    adjust(product, -5, "LOSS", 1);
    adjust(product, 5, "RESTOCK", 2);
    settle();
    assertThat(wishlist.alerts(ana)).hasSize(2);
    assertMailCount(ana, 1);

    clock.set(NOW.plus(Duration.ofHours(25)));
    adjust(product, -5, "LOSS", 3);
    adjust(product, 5, "RESTOCK", 4);
    settle();
    assertThat(wishlist.alerts(ana)).hasSize(3);
    awaitMailsTo(ana, 2);
    assertMailCount(ana, 2);
  }

  @Test
  @DisplayName("US4-8 / FR-031: una cuenta bloqueada por un administrador recibe el aviso pero no el correo")
  void neverEmailsBlockedAccounts() {
    UUID product = soldOut("Bloqueo", PublicationStatus.PUBLISHED);
    wishlist.item(ana, product, NOW);
    wishlist.item(bruno, product, NOW);
    wishlist.block(ana);

    adjust(product, 5, "RESTOCK", 0);
    settle();

    assertThat(wishlist.alerts(ana)).hasSize(1);
    awaitMailsTo(bruno, 1);
    assertMailCount(ana, 0);
  }

  @Test
  @DisplayName("US4-9: el reintento del mismo evento no envía un segundo correo")
  void retryingTheEventDoesNotResend() {
    UUID product = soldOut("Reintento", PublicationStatus.PUBLISHED);
    wishlist.item(ana, product, NOW);
    adjust(product, 5, "RESTOCK", 0);
    settle();
    awaitMailsTo(ana, 1);

    transaction.executeWithoutResult(
        status -> publisher.publishEvent(new StockReplenished(product, 1L, NOW)));
    settle();

    assertThat(wishlist.alerts(ana)).hasSize(1);
    assertMailCount(ana, 1);
  }
}
