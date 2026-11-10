package com.mangateca.api.cart;

import static com.mangateca.api.cart.support.CartClient.item;
import static com.mangateca.api.cart.support.CartClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import tools.jackson.databind.JsonNode;

/** US4 / FR-002 / SC-001: el carrito sobrevive al cierre de sesión (flujo real de {@code /api/v1/auth}). */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CartPersistenceIT {

	private static final String PASSWORD = "S3cret-pass-123";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private JdbcClient jdbc;

	private CartClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	@BeforeEach
	void setUp() {
		this.client = new CartClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		new CartTestData(this.jdbc).clear();
		this.catalog.clear();
	}

	@Test
	@DisplayName("US4 escenario: El carrito sobrevive al cierre de sesión")
	void shouldKeepCartAcrossLogout() {
		UUID product = CartTestData.publishedProduct(this.catalog, this.inventory, "One Piece Vol. 1", 1050, 5);
		String email = "cart-" + UUID.randomUUID() + "@example.com";
		register(email);
		EntityExchangeResult<String> firstLogin = login(email);
		assertThat(this.client.add(product, 2, accessToken(firstLogin)).getStatus().value()).isEqualTo(200);

		EntityExchangeResult<String> logout = this.restClient.post()
			.uri("/api/v1/auth/logout")
			.header("Cookie", "refresh_token=" + refreshCookie(firstLogin))
			.exchange()
			.returnResult(String.class);
		assertThat(logout.getStatus().value()).isEqualTo(204);
		EntityExchangeResult<String> secondLogin = login(email);
		assertThat(refreshCookie(secondLogin)).isNotEqualTo(refreshCookie(firstLogin));

		EntityExchangeResult<String> result = this.client.get(accessToken(secondLogin));

		assertThat(result.getStatus().value()).isEqualTo(200);
		JsonNode cart = json(result);
		assertThat(cart.path("items")).hasSize(1);
		assertThat(item(cart, product).path("quantity").asInt()).isEqualTo(2);
	}

	private void register(String email) {
		EntityExchangeResult<String> result = this.restClient.post()
			.uri("/api/v1/auth/register")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + email + "\",\"displayName\":\"Cart\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(201);
	}

	private EntityExchangeResult<String> login(String email) {
		EntityExchangeResult<String> result = this.restClient.post()
			.uri("/api/v1/auth/login")
			.contentType(MediaType.APPLICATION_JSON)
			.body("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return result;
	}

	private static String accessToken(EntityExchangeResult<String> login) {
		return json(login).path("access_token").asString();
	}

	private static String refreshCookie(EntityExchangeResult<String> login) {
		String header = login.getResponseHeaders().getFirst("Set-Cookie");
		assertThat(header).isNotNull().startsWith("refresh_token=");
		return header.substring("refresh_token=".length(), header.indexOf(';'));
	}

}
