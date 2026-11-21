package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.platform.web.ProblemDetailsErrorController;

/**
 * H20: Global authorization matrix covering every {@link RequestMappingHandlerMapping} endpoint
 * against ANONYMOUS, CUSTOMER and ADMIN so no route ships without an explicit access policy.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(
		webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = {
			"mangateca.rate-limit.auth-requests-per-minute=1000",
			"mangateca.rate-limit.general-requests-per-minute=5000",
			"mangateca.rate-limit.password-recovery-requests-per-hour=1000"
		})
@AutoConfigureRestTestClient
@TestInstance(Lifecycle.PER_CLASS)
class AuthorizationMatrixIT {

	private static final String DUMMY_UUID = "00000000-0000-0000-0000-000000000001";

	private static final Map<RouteKey, EndpointSpec> MATRIX = buildMatrix();

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping handlerMapping;

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private TestTokens tokens;

	@Value("${mangateca.payments.webhook-secret}")
	private String webhookSecret;

	private String customerToken = "";

	private String adminToken = "";

	enum AccessPolicy {
		/** {@code permitAll()} on the filter chain and no controller-level 401 on the probe request. */
		PUBLIC,
		/** {@code permitAll()} on the filter chain; controller throws 401 invalid-refresh-token without cookie. */
		PUBLIC_COOKIE_REQUIRED,
		/** {@code anyRequest().authenticated()} or {@code CUSTOMER, ADMIN}. */
		AUTHENTICATED,
		/** Restricted to {@code CUSTOMER}; {@code ADMIN} receives 403, anonymous 401. */
		CUSTOMER_ONLY,
		/** Restricted to {@code ADMIN}; {@code CUSTOMER} receives 403, anonymous 401. */
		ADMIN_ONLY
	}

	record RouteKey(HttpMethod method, String pattern) implements Comparable<RouteKey> {

		@Override
		public int compareTo(RouteKey other) {
			int byPath = this.pattern.compareTo(other.pattern);
			return byPath != 0 ? byPath : this.method.name().compareTo(other.method.name());
		}

		@Override
		public String toString() {
			return this.method.name() + " " + this.pattern;
		}
	}

	record EndpointSpec(RouteKey route, AccessPolicy policy, @Nullable String jsonBody) {

		@Override
		public String toString() {
			return this.route + " [" + this.policy + "]";
		}
	}

	@BeforeAll
	void setUpUsers() {
		UUID customerId = insertSyntheticUser("CUSTOMER");
		UUID adminId = insertSyntheticUser("ADMIN");
		this.customerToken = this.tokens.token(customerId.toString(), List.of("CUSTOMER"));
		this.adminToken = this.tokens.token(adminId.toString(), List.of("ADMIN"));
	}

	private UUID insertSyntheticUser(String role) {
		UUID id = UUID.randomUUID();
		Instant now = Instant.now();
		this.jdbc.sql("""
				INSERT INTO users (id, email, display_name, password_hash, role, enabled, failed_login_attempts,
					token_version, created_at, updated_at)
				VALUES (:id, :email, :name, :hash, :role, TRUE, 0, 0, :now, :now)
				""")
			.param("id", id)
			.param("email", "matrix-" + role.toLowerCase() + "-" + id + "@mangateca.example")
			.param("name", "Matrix " + role)
			.param("hash", "$2a$10$7EqJtq98hPqEX7fNZaFWoO5vM3V3m6N4Z1v6h2J1f0n5f0n5f0n5e")
			.param("role", role)
			.param("now", java.sql.Timestamp.from(now))
			.update();
		return id;
	}

	@Test
	@DisplayName("H20: todas las rutas mapeadas en MVC coinciden exactamente con la matriz de autorización")
	void allMappedRoutesAreRegisteredInAuthorizationMatrix() {
		Set<RouteKey> discovered = new TreeSet<>();
		for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : this.handlerMapping.getHandlerMethods().entrySet()) {
			HandlerMethod handler = entry.getValue();
			Class<?> beanType = handler.getBeanType();
			if (ProblemDetailsErrorController.class.equals(beanType)
					|| "com.mangateca.api.platform.web.ProbeController".equals(beanType.getName())) {
				continue;
			}
			boolean isAppController = beanType.getPackageName().startsWith("com.mangateca.api");
			Set<String> patterns = entry.getKey().getPatternValues();
			if (!isAppController) {
				assertThat(patterns).noneMatch(pattern -> pattern.startsWith("/api/"));
				continue;
			}
			Set<RequestMethod> methods = entry.getKey().getMethodsCondition().getMethods();
			assertThat(methods)
				.as("Explicit HTTP method required on controller %s for patterns %s", beanType.getSimpleName(), patterns)
				.isNotEmpty();
			for (RequestMethod requestMethod : methods) {
				HttpMethod httpMethod = HttpMethod.valueOf(requestMethod.name());
				for (String pattern : patterns) {
					discovered.add(new RouteKey(httpMethod, pattern));
				}
			}
		}

		Set<RouteKey> expected = new TreeSet<>(MATRIX.keySet());
		assertThat(discovered)
			.withFailMessage(() -> formatRouteMismatch(discovered, expected))
			.isEqualTo(expected);
	}

	@Test
	@DisplayName("H20: actuator público, documentación y /actuator/prometheus cumplen su política")
	void actuatorAndDocsPoliciesHold() {
		for (String publicPath : List.of("/actuator/health", "/actuator/info", "/v3/api-docs", "/swagger-ui.html")) {
			for (String token : new @Nullable String[] { null, this.customerToken, this.adminToken }) {
				EntityExchangeResult<String> result = exchange(HttpMethod.GET, publicPath, null, token, false);
				assertThat(result.getStatus().value()).as("%s", publicPath).isNotIn(401, 403);
			}
		}
		for (String token : new @Nullable String[] { null, this.customerToken, this.adminToken }) {
			EntityExchangeResult<String> prometheus = exchange(HttpMethod.GET, "/actuator/prometheus", null, token, false);
			assertThat(prometheus.getStatus().value()).isIn(401, 403);
		}
	}

	static Stream<EndpointSpec> expectedEndpoints() {
		return MATRIX.values().stream();
	}

	@Test
	@DisplayName("Un ADMIN con cuerpo inválido en un endpoint solo de clientes recibe 403, no 400")
	void adminIsForbiddenBeforeBodyValidationOnCustomerOnlyEndpoints() {
		for (String[] route : new String[][] { { "POST", "/api/v1/users/me/reviews" },
				{ "PUT", "/api/v1/users/me/restock-email-preference" },
				{ "PUT", "/api/v1/users/me/restock-alerts/read-status" },
				{ "PUT", "/api/v1/users/me/reviews/" + DUMMY_UUID },
				{ "PUT", "/api/v1/users/me/restock-alerts/" + DUMMY_UUID + "/read-status" } }) {
			EntityExchangeResult<String> result = exchange(HttpMethod.valueOf(route[0]), route[1], "{}", this.adminToken,
					false);

			assertThat(result.getStatus().value()).as(route[0] + " " + route[1]).isEqualTo(403);
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("expectedEndpoints")
	@DisplayName("H20: cada endpoint cumple la matriz ANONYMOUS × CUSTOMER × ADMIN")
	void endpointRespectsAuthorizationMatrix(EndpointSpec spec) {
		String resolvedUri = resolveUri(spec.route().pattern());
		boolean webhook = "/api/v1/webhooks/payments".equals(spec.route().pattern());

		EntityExchangeResult<String> anonymous = exchange(spec.route().method(), resolvedUri, spec.jsonBody(), null, webhook);
		EntityExchangeResult<String> customer = exchange(
				spec.route().method(), resolvedUri, spec.jsonBody(), this.customerToken, webhook);
		EntityExchangeResult<String> admin = exchange(
				spec.route().method(), resolvedUri, spec.jsonBody(), this.adminToken, webhook);

		switch (spec.policy()) {
			case PUBLIC -> {
				assertAllowed(anonymous, spec, "ANONYMOUS");
				assertAllowed(customer, spec, "CUSTOMER");
				assertAllowed(admin, spec, "ADMIN");
			}
			case PUBLIC_COOKIE_REQUIRED -> {
				assertControllerUnauthorizedWithoutWwwAuthenticate(anonymous, spec, "ANONYMOUS");
				assertControllerUnauthorizedWithoutWwwAuthenticate(customer, spec, "CUSTOMER");
				assertControllerUnauthorizedWithoutWwwAuthenticate(admin, spec, "ADMIN");
			}
			case AUTHENTICATED -> {
				assertSecurityRejected(anonymous, 401, spec, "ANONYMOUS");
				assertAllowed(customer, spec, "CUSTOMER");
				assertAllowed(admin, spec, "ADMIN");
			}
			case CUSTOMER_ONLY -> {
				assertSecurityRejected(anonymous, 401, spec, "ANONYMOUS");
				assertAllowed(customer, spec, "CUSTOMER");
				assertSecurityRejected(admin, 403, spec, "ADMIN");
			}
			case ADMIN_ONLY -> {
				assertSecurityRejected(anonymous, 401, spec, "ANONYMOUS");
				assertSecurityRejected(customer, 403, spec, "CUSTOMER");
				assertAllowed(admin, spec, "ADMIN");
			}
		}
	}

	private EntityExchangeResult<String> exchange(HttpMethod method, String path, @Nullable String jsonBody,
			@Nullable String bearerToken, boolean signWebhook) {
		String targetPath = signWebhook ? path + "?data.id=probe"
				: "/api/v1/users/me/wishlist-product-ids".equals(path) ? path + "?productId=" + DUMMY_UUID : path;
		RestTestClient.RequestBodySpec request = this.client.method(method).uri(targetPath);
		if (bearerToken != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
		}
		if (signWebhook) {
			long ts = Instant.now().toEpochMilli();
			String requestId = "matrix-probe";
			request = request.header("x-request-id", requestId)
				.header("x-signature", "ts=" + ts + ",v1=" + signWebhook("probe", requestId, ts));
		}
		if (jsonBody != null) {
			return request.contentType(MediaType.APPLICATION_JSON).body(jsonBody).exchange().returnResult(String.class);
		}
		return request.exchange().returnResult(String.class);
	}

	private String signWebhook(String dataId, String requestId, long ts) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(this.webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			String manifest = "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
			return HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Failed to sign webhook probe", ex);
		}
	}

	private static String resolveUri(String pattern) {
		return pattern.replaceAll("\\{[^/]+}", DUMMY_UUID);
	}

	private static void assertAllowed(EntityExchangeResult<String> result, EndpointSpec spec, String actor) {
		assertThat(result.getStatus().value())
			.as("%s as %s -> status (body=%s)", spec.route(), actor, result.getResponseBody())
			.isNotIn(401, 403)
			.isLessThan(500);
	}

	private static void assertSecurityRejected(EntityExchangeResult<String> result, int expectedStatus, EndpointSpec spec,
			String actor) {
		assertThat(result.getStatus().value())
			.as("%s as %s -> expected %d", spec.route(), actor, expectedStatus)
			.isEqualTo(expectedStatus);
	}

	private static void assertControllerUnauthorizedWithoutWwwAuthenticate(EntityExchangeResult<String> result,
			EndpointSpec spec, String actor) {
		assertThat(result.getStatus().value())
			.as("%s as %s -> controller 401 without Bearer challenge", spec.route(), actor)
			.isEqualTo(401);
		assertThat(result.getResponseHeaders().containsHeader(HttpHeaders.WWW_AUTHENTICATE)).isFalse();
		assertThat(result.getResponseBody()).contains("invalid-refresh-token");
	}

	private static String formatRouteMismatch(Set<RouteKey> discovered, Set<RouteKey> expected) {
		Set<RouteKey> missing = new TreeSet<>(discovered);
		missing.removeAll(expected);
		Set<RouteKey> stale = new TreeSet<>(expected);
		stale.removeAll(discovered);
		return "Authorization matrix out of sync. Unlisted routes: " + missing + "; Stale matrix entries: " + stale;
	}

	private static Map<RouteKey, EndpointSpec> buildMatrix() {
		Map<RouteKey, EndpointSpec> map = new TreeMap<>();
		// Public endpoints
		put(map, HttpMethod.POST, "/api/v1/auth/register", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.POST, "/api/v1/auth/login", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.POST, "/api/v1/auth/refresh", AccessPolicy.PUBLIC_COOKIE_REQUIRED, null);
		put(map, HttpMethod.POST, "/api/v1/auth/logout", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.POST, "/api/v1/auth/password-recovery-requests", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.POST, "/api/v1/auth/password-resets", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.POST, "/api/v1/webhooks/payments", AccessPolicy.PUBLIC, "{}");

		put(map, HttpMethod.GET, "/api/v1/products", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/products/{id}", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/products/{productId}/reviews", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/series", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/series/{id}", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/series/{id}/volumes", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/genres", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/authors", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/publishers", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/product-facets", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/authors/{id}", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/publishers/{id}", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/search-suggestions", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/products/{id}/related", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/collections", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.GET, "/api/v1/collections/{slug}", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.POST, "/api/v1/guest-carts", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.GET, "/api/v1/guest-carts/current", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.POST, "/api/v1/guest-carts/current/items", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/guest-carts/current/items", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.PUT, "/api/v1/guest-carts/current/items/{productId}", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/guest-carts/current/items/{productId}", AccessPolicy.PUBLIC, null);
		put(map, HttpMethod.POST, "/api/v1/newsletter-subscriptions", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.POST, "/api/v1/newsletter-subscription-confirmations", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.POST, "/api/v1/newsletter-unsubscriptions", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.POST, "/api/v1/contact-messages", AccessPolicy.PUBLIC, "{}");
		put(map, HttpMethod.GET, "/api/v1/stock-availabilities", AccessPolicy.PUBLIC, null);

		// Authenticated (CUSTOMER or ADMIN)
		put(map, HttpMethod.GET, "/api/v1/auth/me", AccessPolicy.AUTHENTICATED, null);
		put(map, HttpMethod.GET, "/api/v1/users/me", AccessPolicy.AUTHENTICATED, null);
		put(map, HttpMethod.PATCH, "/api/v1/users/me", AccessPolicy.AUTHENTICATED, "{}");
		put(map, HttpMethod.PUT, "/api/v1/users/me/password", AccessPolicy.AUTHENTICATED, "{}");
		put(map, HttpMethod.GET, "/api/v1/users/me/addresses", AccessPolicy.AUTHENTICATED, null);
		put(map, HttpMethod.POST, "/api/v1/users/me/addresses", AccessPolicy.AUTHENTICATED, "{}");
		put(map, HttpMethod.GET, "/api/v1/users/me/addresses/{addressId}", AccessPolicy.AUTHENTICATED, null);
		put(map, HttpMethod.PUT, "/api/v1/users/me/addresses/{addressId}", AccessPolicy.AUTHENTICATED, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/users/me/addresses/{addressId}", AccessPolicy.AUTHENTICATED, null);
		put(map, HttpMethod.PUT, "/api/v1/users/me/default-address", AccessPolicy.AUTHENTICATED, "{}");

		// CUSTOMER only (carts, orders, wishlist, restock alerts/preferences, customer reviews)
		put(map, HttpMethod.GET, "/api/v1/carts/me", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/carts/me/items", AccessPolicy.CUSTOMER_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/carts/me/items/{productId}", AccessPolicy.CUSTOMER_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/carts/me/items/{productId}", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.DELETE, "/api/v1/carts/me/items", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/carts/me/merges", AccessPolicy.CUSTOMER_ONLY, "{}");

		put(map, HttpMethod.GET, "/api/v1/orders", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/orders", AccessPolicy.CUSTOMER_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/orders/{orderId}", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/orders/{orderId}/payments", AccessPolicy.CUSTOMER_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/orders/{orderId}/status", AccessPolicy.CUSTOMER_ONLY, "{}");
		put(map, HttpMethod.POST, "/api/v1/orders/{orderId}/return-requests", AccessPolicy.CUSTOMER_ONLY, "{}");

		put(map, HttpMethod.PUT, "/api/v1/users/me/wishlist-items/{productId}", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.DELETE, "/api/v1/users/me/wishlist-items/{productId}", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/users/me/wishlist-items", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/users/me/wishlist-product-ids", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/users/me/restock-alerts", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/users/me/restock-alerts/unread-count", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/users/me/restock-alerts/read-status", AccessPolicy.CUSTOMER_ONLY,
				"{\"read\":true}");
		put(map, HttpMethod.PUT, "/api/v1/users/me/restock-alerts/{alertId}/read-status",
				AccessPolicy.CUSTOMER_ONLY, "{\"read\":true}");
		put(map, HttpMethod.GET, "/api/v1/users/me/restock-email-preference", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/users/me/restock-email-preference",
				AccessPolicy.CUSTOMER_ONLY, "{\"enabled\":true}");

		put(map, HttpMethod.POST, "/api/v1/users/me/reviews", AccessPolicy.CUSTOMER_ONLY,
				"{\"productId\":\"" + DUMMY_UUID + "\",\"rating\":5}");
		put(map, HttpMethod.GET, "/api/v1/users/me/reviews", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/users/me/reviews/{reviewId}", AccessPolicy.CUSTOMER_ONLY, "{\"rating\":5}");
		put(map, HttpMethod.DELETE, "/api/v1/users/me/reviews/{reviewId}", AccessPolicy.CUSTOMER_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/users/me/reviewable-products", AccessPolicy.CUSTOMER_ONLY, null);

		// ADMIN only
		put(map, HttpMethod.GET, "/api/v1/admin/users", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/newsletter-subscriptions", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/newsletter-subscriptions/summary", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/newsletter-subscriptions/export", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/contact-messages", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/contact-messages/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/contact-messages/{id}/status", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/users/summary", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/users/{userId}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/users/{userId}/status", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/users/{userId}/role", AccessPolicy.ADMIN_ONLY, "{}");

		put(map, HttpMethod.GET, "/api/v1/admin/products", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/products/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/products", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/products/{id}", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/products/{id}/status", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/admin/products/{id}", AccessPolicy.ADMIN_ONLY, null);

		put(map, HttpMethod.GET, "/api/v1/admin/series", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/series", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/series/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/series/{id}", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/admin/series/{id}", AccessPolicy.ADMIN_ONLY, null);

		put(map, HttpMethod.GET, "/api/v1/admin/authors", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/authors", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/authors/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/authors/{id}", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/admin/authors/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/products/{id}/offers", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/products/{id}/offers", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/products/{id}/offers/{offerId}", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/admin/products/{id}/offers/{offerId}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/products/{id}/images", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/authors/{id}/profile", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/collections", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/collections", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/collections/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/collections/{id}", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/admin/collections/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/collections/{id}/status", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/collections/{id}/position", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/collections/{id}/products", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/publishers/{id}/profile", AccessPolicy.ADMIN_ONLY, "{}");

		put(map, HttpMethod.GET, "/api/v1/admin/publishers", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/publishers", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/publishers/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/publishers/{id}", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/admin/publishers/{id}", AccessPolicy.ADMIN_ONLY, null);

		put(map, HttpMethod.GET, "/api/v1/admin/genres", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/genres", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/genres/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/genres/{id}", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.DELETE, "/api/v1/admin/genres/{id}", AccessPolicy.ADMIN_ONLY, null);

		put(map, HttpMethod.GET, "/api/v1/admin/products/{id}/stock", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.POST, "/api/v1/admin/products/{id}/stock-movements", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/products/{id}/stock-movements", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/stock-levels", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/reports/low-stock-products", AccessPolicy.ADMIN_ONLY, null);

		put(map, HttpMethod.GET, "/api/v1/admin/orders", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/orders/{orderId}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/orders/{orderId}/status", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/return-requests", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/return-requests/{id}", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/return-requests/{id}/status", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.PUT, "/api/v1/admin/return-requests/{id}/receipt", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/orders/{orderId}/shipment", AccessPolicy.ADMIN_ONLY, "{}");
		put(map, HttpMethod.GET, "/api/v1/admin/reports/sales", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/reports/best-sellers", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.GET, "/api/v1/admin/reports/pending-orders", AccessPolicy.ADMIN_ONLY, null);

		put(map, HttpMethod.GET, "/api/v1/admin/reviews", AccessPolicy.ADMIN_ONLY, null);
		put(map, HttpMethod.PUT, "/api/v1/admin/reviews/{reviewId}/status", AccessPolicy.ADMIN_ONLY, "{}");

		put(map, HttpMethod.GET, "/api/v1/admin/audit-entries", AccessPolicy.ADMIN_ONLY, null);
		return new LinkedHashMap<>(map);
	}

	private static void put(Map<RouteKey, EndpointSpec> map, HttpMethod method, String pattern, AccessPolicy policy,
			@Nullable String jsonBody) {
		RouteKey key = new RouteKey(method, pattern);
		if (map.put(key, new EndpointSpec(key, policy, jsonBody)) != null) {
			throw new IllegalStateException("Duplicate matrix entry: " + key);
		}
	}

}
