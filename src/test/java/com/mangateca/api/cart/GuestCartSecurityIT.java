package com.mangateca.api.cart;

import static com.mangateca.api.cart.support.CartClient.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.domain.GuestCartToken;
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.cart.support.GuestCartClient;
import com.mangateca.api.catalog.support.CatalogTestData;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/** US7 / R12, R13, FR-027: la credencial de invitado no es una autenticación y no sustituye al token. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class GuestCartSecurityIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private GuestCartClient guests;

	private CartTestData carts;

	@BeforeEach
	void setUp() {
		this.guests = new GuestCartClient(this.restClient);
		this.carts = new CartTestData(this.jdbc);
		this.carts.clear();
		new CatalogTestData(this.jdbc).clear();
	}

	@Test
	@DisplayName("POST /carts/me/merges sin token ⇒ 401 y con rol distinto de CUSTOMER ⇒ 403")
	void mergeRequiresACustomerToken() {
		String token = GuestCartToken.generate().value();
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));

		assertThat(this.guests.merge(token, null).getStatus().value()).isEqualTo(401);
		assertThat(this.guests.merge(token, admin).getStatus().value()).isEqualTo(403);
	}

	@Test
	@DisplayName("la credencial de otro carrito ⇒ 404 y el carrito de ese otro invitado queda intacto")
	void aForeignOrUnknownCredentialIsNotFound() {
		String owner = json(this.guests.create(null, 0)).path("guestCartToken").asString();
		String bearer = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));

		assertThat(this.guests.merge(GuestCartToken.generate().value(), bearer).getStatus().value()).isEqualTo(404);
		assertThat(this.carts.hasGuestCart(GuestCartToken.hash(owner))).isTrue();
	}

	@Test
	@DisplayName("cabecera mal formada o ausente ⇒ 400 antes de la aplicación; cuerpo de fusión mal formado ⇒ 400")
	void malformedCredentialIsRejectedBeforeTheApplication() {
		assertThat(this.guests.get("demasiado-corta").getStatus().value()).isEqualTo(400);
		assertThat(this.guests.get("*".repeat(GuestCartToken.LENGTH)).getStatus().value()).isEqualTo(400);
		assertThat(this.guests.get(null).getStatus().value()).isEqualTo(400);
		String bearer = this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));
		assertThat(this.guests.merge("corta", bearer).getStatus().value()).isEqualTo(400);
		assertThat(this.guests.merge(null, bearer).getStatus().value()).isEqualTo(400);
	}

	@Test
	@DisplayName("la credencial no crea Authentication: /carts/me con solo Guest-Cart-Token ⇒ 401")
	void theCredentialDoesNotAuthenticate() {
		String token = json(this.guests.create(null, 0)).path("guestCartToken").asString();

		EntityExchangeResult<String> response = this.guests.exchange(HttpMethod.GET, CartClient.CART_URI, null, token,
				null);

		assertThat(response.getStatus().value()).isEqualTo(401);
	}

}
