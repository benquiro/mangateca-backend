package com.mangateca.api.cart;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.cart.support.GuestCartClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * US7 / R12, R17, FR-027: la creación de carritos de invitado tiene cuota por IP. Clase propia: el limitador guarda
 * su estado en el contexto y agotar la cuota dejaría sin ella a las demás pruebas del mismo contexto.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = "mangateca.rate-limit.guest-cart-creations-per-hour=20")
class GuestCartRateLimitIT {

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private JdbcClient jdbc;

	private GuestCartClient guests;

	private CartTestData carts;

	@BeforeEach
	void setUp() {
		this.guests = new GuestCartClient(this.restClient);
		this.carts = new CartTestData(this.jdbc);
		this.carts.clear();
	}

	@Test
	@DisplayName("R12 / FR-027: la 21.ª creación en una hora desde la misma IP ⇒ 429 con Retry-After")
	void theTwentyFirstCreationFromTheSameAddressIsRateLimited() {
		for (int i = 0; i < 20; i++) {
			assertThat(this.guests.create(null, 0).getStatus().value()).isEqualTo(201);
		}

		EntityExchangeResult<String> limited = this.guests.create(null, 0);

		assertThat(limited.getStatus().value()).isEqualTo(429);
		assertThat(limited.getResponseHeaders().getFirst("Retry-After")).isNotNull();
		assertThat(this.carts.countGuestCarts()).isEqualTo(20);
	}

}
