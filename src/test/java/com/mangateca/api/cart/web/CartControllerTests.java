package com.mangateca.api.cart.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.ErrorResponseException;

import com.mangateca.api.cart.application.AddCartItemCommand;
import com.mangateca.api.cart.application.CartFullException;
import com.mangateca.api.cart.application.CartInsufficientStockException;
import com.mangateca.api.cart.application.CartLine;
import com.mangateca.api.cart.application.CartLineQuantityException;
import com.mangateca.api.cart.application.CartNotFoundException;
import com.mangateca.api.cart.application.CartQueryService;
import com.mangateca.api.cart.application.CartService;
import com.mangateca.api.cart.ShippingPolicy;
import com.mangateca.api.cart.application.CartSummary;
import com.mangateca.api.cart.config.ShippingProperties;
import com.mangateca.api.cart.application.ProductOutOfStockException;
import com.mangateca.api.cart.domain.CartLineStatus;
import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(CartController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, CartMapperImpl.class })
class CartControllerTests {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final UUID CUSTOMER_ID = UUID.randomUUID();

	private static final UUID PRODUCT_ID = UUID.randomUUID();

	private static final String CART_URI = "/api/v1/carts/me";

	private static final String ITEMS_URI = CART_URI + "/items";

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private CartQueryService queryService;

	@MockitoBean
	private CartService cartService;

	// --- US1: POST /items ---

	@ParameterizedTest(name = "quantity {0}")
	@ValueSource(ints = { 0, -1, 11 })
	@DisplayName("US1 «Cantidad inválida»: quantity fuera de 1..10 responde 400 con errors[quantity] sin invocar el servicio")
	void shouldRejectInvalidQuantityOnAdd(int quantity) {
		MvcTestResult result = send(post(ITEMS_URI), "{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":" + quantity + "}");

		assertValidationError(result, "quantity");
		Mockito.verifyNoInteractions(this.cartService);
	}

	@Test
	@DisplayName("FR-017: sin productId responde 400 con errors[productId] sin invocar el servicio")
	void shouldRejectMissingProductId() {
		MvcTestResult result = send(post(ITEMS_URI), "{\"quantity\":1}");

		assertValidationError(result, "productId");
		Mockito.verifyNoInteractions(this.cartService);
	}

	@Test
	@DisplayName("Edge Cases: productId mal formado en el cuerpo responde 400 Problem Details sin invocar el servicio")
	void shouldRejectMalformedProductIdInBody() {
		MvcTestResult result = send(post(ITEMS_URI), "{\"productId\":\"abc\",\"quantity\":1}");

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("detail").asString()).doesNotContain("abc");
		Mockito.verifyNoInteractions(this.cartService);
	}

	@Test
	@DisplayName("VI.4 / FR-004: agregar responde 200 con el carrito y el servicio recibe customerId = sub y el comando")
	void shouldAddItemForTokenSubject() {
		given(this.cartService.add(eq(CUSTOMER_ID), any())).willReturn(summary());

		MvcTestResult result = send(post(ITEMS_URI), "{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":2}");

		assertThat(result).hasStatus(200);
		assertCart(json(result));
		Mockito.verify(this.cartService).add(CUSTOMER_ID, new AddCartItemCommand(PRODUCT_ID, 2));
	}

	@Test
	@DisplayName("FR-010: una línea UNAVAILABLE se serializa sin unitPrice ni subtotal")
	void shouldOmitPriceForUnavailableLine() {
		CartLine unavailable = new CartLine(PRODUCT_ID, "Berserk Vol. 3", "https://cdn.example.com/b.jpg", null, 1,
				null, CartLineStatus.UNAVAILABLE);
		given(this.cartService.add(eq(CUSTOMER_ID), any())).willReturn(CartSummary.of(List.of(unavailable), POLICY));

		MvcTestResult result = send(post(ITEMS_URI), "{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":1}");

		assertThat(result).hasStatus(200);
		JsonNode item = json(result).path("items").get(0);
		assertThat(item.has("unitPrice")).isFalse();
		assertThat(item.has("subtotal")).isFalse();
		assertThat(item.path("status").asString()).isEqualTo("UNAVAILABLE");
	}

	@Test
	@DisplayName("FR-016 / R4: un sub que no es UUID responde 401 sin invocar el servicio")
	void shouldReturn401WhenSubjectIsNotUuid() {
		JwtRequestPostProcessor token = jwt().jwt(j -> j.subject("not-a-uuid"))
			.authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));

		MvcTestResult result = this.mvc.post()
			.uri(ITEMS_URI)
			.with(token)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":1}")
			.exchange();

		assertThat(result).hasStatus(401);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		Mockito.verifyNoInteractions(this.cartService);
	}

	static Stream<Arguments> serviceErrors() {
		return Stream.of(
				Arguments.of("cart-full", (Supplier<ErrorResponseException>) CartFullException::new, 409,
						"urn:mangateca:problem:cart-full"),
				Arguments.of("product-out-of-stock", (Supplier<ErrorResponseException>) ProductOutOfStockException::new,
						409, "urn:mangateca:problem:product-out-of-stock"),
				Arguments.of("cart-insufficient-stock",
						(Supplier<ErrorResponseException>) CartInsufficientStockException::new, 409,
						"urn:mangateca:problem:cart-insufficient-stock"),
				Arguments.of("not-found", (Supplier<ErrorResponseException>) CartNotFoundException::new, 404,
						"about:blank"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("serviceErrors")
	@DisplayName("FR-017: los errores del servicio se publican como Problem Details con su status y type")
	void shouldMapServiceErrors(String name, Supplier<ErrorResponseException> error, int status, String type) {
		given(this.cartService.add(eq(CUSTOMER_ID), any())).willThrow(error.get());

		MvcTestResult result = send(post(ITEMS_URI), "{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":1}");

		assertThat(result).hasStatus(status);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo(type);
	}

	@Test
	@DisplayName("Edge Cases 8 + 3: CartLineQuantityException responde 400 con errors[quantity]")
	void shouldMapLineQuantityExceptionToValidationError() {
		given(this.cartService.add(eq(CUSTOMER_ID), any())).willThrow(new CartLineQuantityException());

		MvcTestResult result = send(post(ITEMS_URI), "{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":3}");

		assertValidationError(result, "quantity");
	}

	// --- US2: GET ---

	@Test
	@DisplayName("VI.4 / FR-008: consultar responde 200 con items, total y totalQuantity para customerId = sub")
	void shouldGetCartForTokenSubject() {
		given(this.queryService.get(CUSTOMER_ID)).willReturn(summary());

		MvcTestResult result = this.mvc.get().uri(CART_URI).with(customer()).exchange();

		assertThat(result).hasStatus(200);
		assertCart(json(result));
		Mockito.verify(this.queryService).get(CUSTOMER_ID);
	}

	// --- US3: PUT / DELETE ---

	@ParameterizedTest(name = "quantity {0}")
	@ValueSource(ints = { 0, 11 })
	@DisplayName("FR-012: fijar quantity fuera de 1..10 responde 400 con errors[quantity] sin invocar el servicio")
	void shouldRejectInvalidQuantityOnSet(int quantity) {
		MvcTestResult result = send(this.mvc.put().uri(ITEMS_URI + "/" + PRODUCT_ID), "{\"quantity\":" + quantity + "}");

		assertValidationError(result, "quantity");
		Mockito.verifyNoInteractions(this.cartService);
	}

	@Test
	@DisplayName("Edge Cases: productId mal formado en la ruta de PUT responde 400 con errors")
	void shouldRejectMalformedProductIdOnSet() {
		MvcTestResult result = send(this.mvc.put().uri(ITEMS_URI + "/abc"), "{\"quantity\":1}");

		assertValidationError(result, "productId");
		Mockito.verifyNoInteractions(this.cartService);
	}

	@Test
	@DisplayName("Edge Cases: productId mal formado en la ruta de DELETE responde 400 con errors")
	void shouldRejectMalformedProductIdOnRemove() {
		MvcTestResult result = this.mvc.delete().uri(ITEMS_URI + "/abc").with(customer()).exchange();

		assertValidationError(result, "productId");
		Mockito.verifyNoInteractions(this.cartService);
	}

	@Test
	@DisplayName("VI.4 / FR-012: fijar la cantidad responde 200 con el carrito")
	void shouldSetQuantity() {
		given(this.cartService.changeQuantity(CUSTOMER_ID, PRODUCT_ID, 2)).willReturn(summary());

		MvcTestResult result = send(this.mvc.put().uri(ITEMS_URI + "/" + PRODUCT_ID), "{\"quantity\":2}");

		assertThat(result).hasStatus(200);
		assertCart(json(result));
	}

	@Test
	@DisplayName("VI.4 / FR-013: quitar una línea responde 200 con el carrito")
	void shouldRemoveLine() {
		given(this.cartService.remove(CUSTOMER_ID, PRODUCT_ID)).willReturn(summary());

		MvcTestResult result = this.mvc.delete().uri(ITEMS_URI + "/" + PRODUCT_ID).with(customer()).exchange();

		assertThat(result).hasStatus(200);
		assertCart(json(result));
	}

	@Test
	@DisplayName("VI.4 / FR-014: vaciar responde 200 con el carrito vacío")
	void shouldClearCart() {
		given(this.cartService.clear(CUSTOMER_ID)).willReturn(CartSummary.of(List.of(), POLICY));

		MvcTestResult result = this.mvc.delete().uri(ITEMS_URI).with(customer()).exchange();

		assertThat(result).hasStatus(200);
		JsonNode cart = json(result);
		assertThat(cart.path("items")).isEmpty();
		assertThat(cart.path("productsSubtotal").asLong()).isZero();
		assertThat(cart.path("shippingCost").asLong()).isZero();
		assertThat(cart.path("total").asLong()).isZero();
		assertThat(cart.path("missingForFreeShipping").asLong()).isEqualTo(50_000L);
		assertThat(cart.path("totalQuantity").asInt()).isZero();
	}

	// --- helpers ---

	private static final ShippingPolicy POLICY = new ShippingPolicy(
			new ShippingProperties(new BigDecimal("3990"), new BigDecimal("50000")));

	private MockMvcTester.MockMvcRequestBuilder post(String uri) {
		return this.mvc.post().uri(uri);
	}

	private MvcTestResult send(MockMvcTester.MockMvcRequestBuilder request, String body) {
		return request.with(customer()).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
	}

	private static JwtRequestPostProcessor customer() {
		return jwt().jwt(j -> j.subject(CUSTOMER_ID.toString()))
			.authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
	}

	/** P1 1050 × 2 disponible: subtotal 2100, envío 3990, total 6090, 2 unidades. */
	private static CartSummary summary() {
		CartLine line = new CartLine(PRODUCT_ID, "One Piece Vol. 1", "https://cdn.example.com/op-1.jpg",
				new BigDecimal("1050"), 2, new BigDecimal("2100"), CartLineStatus.AVAILABLE);
		return CartSummary.of(List.of(line), POLICY);
	}

	private static void assertCart(JsonNode json) {
		JsonNode item = json.path("items").get(0);
		assertThat(item.path("productId").asString()).isEqualTo(PRODUCT_ID.toString());
		assertThat(item.path("title").asString()).isEqualTo("One Piece Vol. 1");
		assertThat(item.path("coverUrl").asString()).isEqualTo("https://cdn.example.com/op-1.jpg");
		assertThat(item.path("unitPrice").asLong()).isEqualTo(1050);
		assertThat(item.path("quantity").asInt()).isEqualTo(2);
		assertThat(item.path("subtotal").asLong()).isEqualTo(2100);
		assertThat(item.path("status").asString()).isEqualTo("AVAILABLE");
		assertThat(json.path("productsSubtotal").asLong()).isEqualTo(2100);
		assertThat(json.path("shippingCost").asLong()).isEqualTo(3990);
		assertThat(json.path("total").asLong()).isEqualTo(6090);
		assertThat(json.path("missingForFreeShipping").asLong()).isEqualTo(47900);
		assertThat(json.path("totalQuantity").asInt()).isEqualTo(2);
	}

	private static void assertValidationError(MvcTestResult result, String field) {
		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json(result).path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).as("errors[].field").contains(field);
	}

	private static JsonNode json(MvcTestResult result) {
		return MAPPER.readTree(result.getResponse().getContentAsByteArray());
	}

}
