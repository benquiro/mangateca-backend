package com.mangateca.api.cart;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static com.mangateca.api.cart.support.CartClient.json;
import static com.mangateca.api.cart.support.CartClient.productIds;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.cart.support.CartClient;
import com.mangateca.api.cart.support.CartTestData;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;

/**
 * US4 / FR-016 / SC-003 / SC-004: el carrito exige rol CUSTOMER (autorización antes que validación) y cada cliente
 * solo ve y modifica el suyo.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CartSecurityIT {

	private static final String ITEM_URI = CartClient.itemUri(UUID.fromString("00000000-0000-0000-0000-000000000001"));

	private static final String VALID_ADD = "{\"productId\":\"00000000-0000-0000-0000-000000000001\",\"quantity\":1}";

	@Autowired
	private RestTestClient restClient;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcClient jdbc;

	private CartClient client;

	private CatalogTestData catalog;

	private InventoryTestData inventory;

	private CartTestData carts;

	@BeforeEach
	void setUp() {
		this.client = new CartClient(this.restClient);
		this.catalog = new CatalogTestData(this.jdbc);
		this.inventory = new InventoryTestData(this.jdbc);
		this.carts = new CartTestData(this.jdbc);
		this.carts.clear();
		this.catalog.clear();
	}

	static Stream<Arguments> allOperations() {
		return Stream.of(Arguments.of(HttpMethod.GET, CartClient.CART_URI, null),
				Arguments.of(HttpMethod.POST, CartClient.ITEMS_URI, VALID_ADD),
				Arguments.of(HttpMethod.PUT, ITEM_URI, "{\"quantity\":1}"), Arguments.of(HttpMethod.DELETE, ITEM_URI, null),
				Arguments.of(HttpMethod.DELETE, CartClient.ITEMS_URI, null));
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("allOperations")
	@DisplayName("US4 outline «Invitado»: sin token las 5 operaciones responden 401 Problem Details")
	void shouldReturn401WithoutToken(HttpMethod method, String uri, @Nullable String body) {
		EntityExchangeResult<String> result = this.client.exchange(method, uri, body, null);

		assertProblemDetails(result, 401, uri);
	}

	static Stream<Arguments> adminOperations() {
		return Stream.of(Arguments.of("GET sin cuerpo", HttpMethod.GET, CartClient.CART_URI, null),
				Arguments.of("POST cuerpo válido", HttpMethod.POST, CartClient.ITEMS_URI, VALID_ADD),
				Arguments.of("POST cuerpo {}", HttpMethod.POST, CartClient.ITEMS_URI, "{}"),
				Arguments.of("PUT quantity 0", HttpMethod.PUT, ITEM_URI, "{\"quantity\":0}"),
				Arguments.of("DELETE línea", HttpMethod.DELETE, ITEM_URI, null),
				Arguments.of("DELETE items", HttpMethod.DELETE, CartClient.ITEMS_URI, null));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("adminOperations")
	@DisplayName("US4 outline «Administrador» + SC-004: ADMIN recibe 403 en todas las operaciones, nunca 400")
	void shouldReturn403ForAdmin(String label, HttpMethod method, String uri, @Nullable String body) {
		String admin = this.tokens.token(UUID.randomUUID().toString(), List.of("ADMIN"));

		EntityExchangeResult<String> result = this.client.exchange(method, uri, body, admin);

		assertProblemDetails(result, 403, uri);
	}

	@Test
	@DisplayName("US4 escenario: Cada cliente ve solo su carrito")
	void shouldShowEachCustomerOnlyTheirCart() {
		UUID p = published("P");
		UUID q = published("Q");
		String a = customerToken();
		String b = customerToken();
		this.client.add(p, 1, a);
		this.client.add(q, 1, b);

		EntityExchangeResult<String> result = this.client.get(b);

		assertThat(result.getStatus().value()).isEqualTo(200);
		assertThat(productIds(json(result))).containsExactly(q.toString());
	}

	@Test
	@DisplayName("US4 escenario: Un cliente no puede modificar el carrito de otro")
	void shouldNotLetCustomerModifyAnotherCart() {
		UUID p = published("P");
		UUID customerA = UUID.randomUUID();
		String a = this.tokens.token(customerA.toString(), List.of("CUSTOMER"));
		String b = customerToken();
		UUID q = published("Q");
		this.client.add(p, 1, a);
		this.client.add(q, 1, b);

		EntityExchangeResult<String> result = this.client.remove(p, b);

		assertThat(result.getStatus().value()).isEqualTo(404);
		assertThat(this.carts.lines(customerA)).singleElement()
			.satisfies(line -> assertThat(line.get("product_id")).isEqualTo(p));
	}

	private String customerToken() {
		return this.tokens.token(UUID.randomUUID().toString(), List.of("CUSTOMER"));
	}

	private UUID published(String title) {
		return CartTestData.publishedProduct(this.catalog, this.inventory, title, 1000, 5);
	}

}
