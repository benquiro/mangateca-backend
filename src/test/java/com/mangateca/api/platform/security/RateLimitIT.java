package com.mangateca.api.platform.security;

import static com.mangateca.api.ProblemDetailsAssertions.assertProblemDetails;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestSecurityConfiguration.TestTokens;
import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limite de peticiones de extremo a extremo (US1, FR-001, FR-003, FR-005, FR-006, FR-008a). El contexto y los
 * contadores se comparten entre los tests de la clase: cada cliente simulado usa su propia direccion.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "mangateca.rate-limit.auth-requests-per-minute=3",
		"mangateca.rate-limit.general-requests-per-minute=5",
		"mangateca.rate-limit.password-recovery-requests-per-hour=2",
		"mangateca.cors.allowed-origins=http://localhost:5173",
		"mangateca.observability.metrics.password=collector-pass",
		"management.prometheus.metrics.export.enabled=true" })
@ExtendWith(OutputCaptureExtension.class)
class RateLimitIT {

	private static final String PASSWORD = "S3cret-pass-123";

	private static final String WRONG_PASSWORD = "Wrong-pass-999";

	private static final String LOGIN = "/api/v1/auth/login";

	private static final String LOGGER = "com.mangateca.api.ratelimit";

	private static final AtomicInteger ADDRESSES = new AtomicInteger(1);

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private MockMvc mvc;

	@Autowired
	private TestTokens tokens;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MeterRegistry registry;

	/** Direccion unica por cliente simulado (10.a.b.c): los contadores se comparten entre tests. */
	static String newAddress() {
		int n = ADDRESSES.getAndIncrement();
		return "10." + ((n >> 16) & 0xFF) + "." + ((n >> 8) & 0xFF) + "." + (n & 0xFF);
	}

	static RequestPostProcessor from(String address) {
		return request -> {
			request.setRemoteAddr(address);
			return request;
		};
	}

	MockHttpServletResponse send(MockHttpServletRequestBuilder builder, String address) throws Exception {
		return this.mvc.perform(builder.with(from(address))).andReturn().getResponse();
	}

	MockHttpServletResponse login(String address, String email, String password) throws Exception {
		return send(post(LOGIN).contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"), address);
	}

	MockHttpServletResponse register(String address, String email) throws Exception {
		return send(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + email + "\",\"displayName\":\"Limit\",\"password\":\"" + PASSWORD + "\"}"),
				address);
	}

	String newAccount() throws Exception {
		String email = "limit-" + UUID.randomUUID() + "@example.com";
		assertThat(register(newAddress(), email).getStatus()).isEqualTo(201);
		return email;
	}

	/** Cuenta nueva con sesion iniciada: registro e inicio de sesion salen de direcciones de preparacion. */
	String newToken() throws Exception {
		String email = newAccount();
		MockHttpServletResponse response = login(newAddress(), email, PASSWORD);
		assertThat(response.getStatus()).isEqualTo(200);
		return MAPPER.readTree(response.getContentAsString()).path("access_token").asString();
	}

	MockHttpServletResponse getAs(String path, String address, String token) throws Exception {
		MockHttpServletRequestBuilder builder = get(path);
		if (token != null) {
			builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return send(builder, address);
	}

	String missingEmail() {
		return "nadie-" + UUID.randomUUID() + "@example.com";
	}

	/** Agota la cuota AUTH de la direccion con inicios de sesion fallidos de un correo inexistente. */
	void exhaustAuth(String address) throws Exception {
		String email = missingEmail();
		for (int i = 0; i < 3; i++) {
			assertThat(login(address, email, WRONG_PASSWORD).getStatus()).isEqualTo(401);
		}
	}

	@Nested
	@DisplayName("Cuota PASSWORD_RECOVERY (por dirección y hora, 012 FR-021)")
	class PasswordRecoveryQuota {

		private static final String RECOVERY = "/api/v1/auth/password-recovery-requests";

		MockHttpServletResponse recover(String address, String email) throws Exception {
			return send(post(RECOVERY).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\"}"), address);
		}

		@Test
		@DisplayName("US1-9 / SC-008: superado el límite por hora el origen recibe 429 con Retry-After, sin token emitido")
		void shouldRejectBeyondTheHourlyLimit() throws Exception {
			String email = newAccount();
			String a = newAddress();
			assertThat(recover(a, email).getStatus()).isEqualTo(202);
			assertThat(recover(a, email).getStatus()).isEqualTo(202);
			Integer before = jdbc.queryForObject("select count(*) from password_recovery_tokens t"
					+ " join users u on u.id = t.user_id where u.email = ?", Integer.class, email);

			MockHttpServletResponse response = recover(a, email);

			assertThat(response.getStatus()).isEqualTo(429);
			assertThat(response.getContentType()).startsWith("application/problem+json");
			assertThat(Long.parseLong(response.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 3600L);
			assertProblemDetails(429, MediaType.parseMediaType(response.getContentType()), response.getContentAsString(),
					RECOVERY);
			Integer after = jdbc.queryForObject("select count(*) from password_recovery_tokens t"
					+ " join users u on u.id = t.user_id where u.email = ?", Integer.class, email);
			assertThat(after).isEqualTo(before);
		}

		@Test
		@DisplayName("FR-021: la respuesta de rechazo es la misma exista o no la cuenta")
		void shouldRejectIdenticallyForUnknownAccounts() throws Exception {
			String a = newAddress();
			String b = newAddress();
			String known = newAccount();
			recover(a, known);
			recover(a, known);
			recover(b, missingEmail());
			recover(b, missingEmail());

			MockHttpServletResponse forKnown = recover(a, known);
			MockHttpServletResponse forUnknown = recover(b, missingEmail());

			assertThat(forKnown.getStatus()).isEqualTo(429);
			assertThat(forUnknown.getStatus()).isEqualTo(429);
			assertThat(MAPPER.readTree(forKnown.getContentAsString()).path("detail").asString())
				.isEqualTo(MAPPER.readTree(forUnknown.getContentAsString()).path("detail").asString());
		}

		@Test
		@DisplayName("Otro origen no se ve afectado por el límite de A")
		void shouldNotAffectOtherAddresses() throws Exception {
			String email = newAccount();
			String a = newAddress();
			recover(a, email);
			recover(a, email);
			assertThat(recover(a, email).getStatus()).isEqualTo(429);

			assertThat(recover(newAddress(), email).getStatus()).isEqualTo(202);
		}

	}

	@Nested
	@DisplayName("Cuota AUTH (por dirección)")
	class AuthQuota {

		@Test
		@DisplayName("US1-1 / FR-005: tras 3 inicios de sesión fallidos el 4.º recibe 429 Problem Details con Retry-After")
		void shouldRejectTheFourthLoginWithProblemDetails() throws Exception {
			String a = newAddress();
			String email = missingEmail();
			for (int i = 0; i < 3; i++) {
				assertThat(login(a, email, WRONG_PASSWORD).getStatus()).isEqualTo(401);
			}

			MockHttpServletResponse response = login(a, email, WRONG_PASSWORD);

			assertThat(response.getStatus()).isEqualTo(429);
			assertThat(response.getContentType()).startsWith("application/problem+json");
			assertThat(Long.parseLong(response.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 60L);
			String body = response.getContentAsString();
			assertProblemDetails(429, MediaType.parseMediaType(response.getContentType()), body, LOGIN);
			assertThat(MAPPER.readTree(body).path("detail").asString())
				.isEqualTo("Demasiadas peticiones. Vuelva a intentarlo más tarde.");
			assertThat(MAPPER.readTree(body).path("requestId").asString())
				.isNotBlank()
				.isEqualTo(response.getHeader("X-Request-Id"));
		}

		@Test
		@DisplayName("FR-006 / SC-001: los intentos rechazados no se evalúan y la cuenta no queda bloqueada")
		void shouldNotEvaluateRejectedAttempts() throws Exception {
			String email = newAccount();
			String a = newAddress();
			for (int i = 0; i < 3; i++) {
				assertThat(login(a, email, WRONG_PASSWORD).getStatus()).isEqualTo(401);
			}
			for (int i = 0; i < 10; i++) {
				assertThat(login(a, email, WRONG_PASSWORD).getStatus()).isEqualTo(429);
			}

			assertThat(login(newAddress(), email, PASSWORD).getStatus()).isEqualTo(200);
		}

		@Test
		@DisplayName("US1-3: con A agotada, otra dirección inicia sesión")
		void shouldNotAffectOtherAddresses() throws Exception {
			String email = newAccount();
			String a = newAddress();
			exhaustAuth(a);
			assertThat(login(a, email, WRONG_PASSWORD).getStatus()).isEqualTo(429);

			assertThat(login(newAddress(), email, PASSWORD).getStatus()).isEqualTo(200);
		}

		@Test
		@DisplayName("US1-4: con A agotada en AUTH, el catálogo sigue respondiendo a A")
		void shouldNotAffectGeneralQuota() throws Exception {
			String a = newAddress();
			exhaustAuth(a);
			assertThat(login(a, missingEmail(), WRONG_PASSWORD).getStatus()).isEqualTo(429);

			assertThat(send(get("/api/v1/products"), a).getStatus()).isEqualTo(200);
		}

		@Test
		@DisplayName("FR-001: register, login, refresh y logout comparten una misma cuota")
		void shouldShareTheQuotaAcrossAuthEndpoints() throws Exception {
			String c = newAddress();
			assertThat(register(c, "limit-" + UUID.randomUUID() + "@example.com").getStatus()).isEqualTo(201);
			assertThat(login(c, missingEmail(), WRONG_PASSWORD).getStatus()).isNotEqualTo(429);
			assertThat(send(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{}"), c)
				.getStatus()).isNotEqualTo(429);

			assertThat(send(post("/api/v1/auth/logout"), c).getStatus()).isEqualTo(429);
		}

		@Test
		@DisplayName("FR-003: la cuota AUTH es por dirección aunque la petición lleve token de varias cuentas")
		void shouldCountAuthByAddressEvenWithTokens() throws Exception {
			String d = newAddress();
			for (int i = 0; i < 3; i++) {
				String token = AuthQuota.this.token(UUID.randomUUID().toString());
				assertThat(send(post("/api/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + token), d)
					.getStatus()).isEqualTo(204);
			}

			String third = AuthQuota.this.token(UUID.randomUUID().toString());
			assertThat(send(post("/api/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + third), d)
				.getStatus()).isEqualTo(429);
		}

		private String token(String subject) {
			return RateLimitIT.this.tokens.token(subject, List.of("CUSTOMER"));
		}

		@Test
		@DisplayName("FR-005: una petición rechazada no se ejecuta (la cuenta no se crea)")
		void shouldNotExecuteRejectedRequests() throws Exception {
			String e = newAddress();
			exhaustAuth(e);
			String email = "limit-" + UUID.randomUUID() + "@example.com";

			assertThat(register(e, email).getStatus()).isEqualTo(429);

			assertThat(login(newAddress(), email, PASSWORD).getStatus()).isEqualTo(401);
		}

		@Test
		@DisplayName("FR-008a: un solo log por transición a rechazo, sin dirección ni correo")
		void shouldLogOnlyTheFirstRejectionWithoutPii(CapturedOutput output) throws Exception {
			String a = newAddress();
			String email = "pii-" + UUID.randomUUID() + "@example.com";
			for (int i = 0; i < 3; i++) {
				login(a, email, WRONG_PASSWORD);
			}
			for (int i = 0; i < 3; i++) {
				assertThat(login(a, email, WRONG_PASSWORD).getStatus()).isEqualTo(429);
			}

			List<String> lines = output.getAll().lines().filter(line -> line.contains(LOGGER)).toList();

			assertThat(lines).hasSize(1);
			assertThat(lines.get(0)).contains("auth").contains(LOGIN);
			assertThat(lines.get(0)).doesNotContain(a).doesNotContain(email);
		}

		@Test
		@DisplayName("Caso borde: con cuenta bloqueada y cuota agotada, el 429 no toca el contador de fallos")
		void shouldNotTouchLockoutCountersWhenRejected() throws Exception {
			String email = newAccount();
			String first = newAddress();
			String second = newAddress();
			for (int i = 0; i < 3; i++) {
				login(first, email, WRONG_PASSWORD);
			}
			for (int i = 0; i < 2; i++) {
				login(second, email, WRONG_PASSWORD);
			}
			Map<String, Object> before = lockState(email);
			assertThat(before.get("failed_login_attempts"))
					.as("los 5 fallos previos se registran sin bloqueo global prematuro")
					.isEqualTo(5);

			String third = newAddress();
			exhaustAuth(third);
			for (int i = 0; i < 5; i++) {
				assertThat(login(third, email, WRONG_PASSWORD).getStatus()).isEqualTo(429);
			}

			assertThat(lockState(email)).isEqualTo(before);
		}

		private Map<String, Object> lockState(String email) {
			return RateLimitIT.this.jdbc.queryForMap(
					"SELECT failed_login_attempts, locked_until FROM users WHERE lower(email) = lower(?)", email);
		}

	}

	@Nested
	@DisplayName("Cuota GENERAL (por cuenta o dirección)")
	class GeneralQuota {

		@Test
		@DisplayName("US2-1: tras 5 peticiones al catálogo la 6.ª recibe 429 con Retry-After")
		void shouldRejectBeyondTheGeneralQuota() throws Exception {
			String g = newAddress();
			for (int i = 0; i < 5; i++) {
				assertThat(getAs("/api/v1/products", g, null).getStatus()).isEqualTo(200);
			}

			MockHttpServletResponse response = getAs("/api/v1/products", g, null);

			assertThat(response.getStatus()).isEqualTo(429);
			assertThat(Long.parseLong(response.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 60L);
		}

		@Test
		@DisplayName("US2-2 / FR-003: con token la cuota es por cuenta; sin token, por dirección")
		void shouldCountByAccountWhenTheTokenIsValid() throws Exception {
			String tokenX = newToken();
			String tokenY = newToken();
			String h = newAddress();
			for (int i = 0; i < 5; i++) {
				assertThat(getAs("/api/v1/users/me", h, tokenX).getStatus()).isEqualTo(200);
			}

			assertThat(getAs("/api/v1/users/me", h, tokenX).getStatus()).isEqualTo(429);
			assertThat(getAs("/api/v1/users/me", h, tokenY).getStatus()).isEqualTo(200);
			assertThat(getAs("/api/v1/products", h, null).getStatus()).isEqualTo(200);
		}

		@Test
		@DisplayName("US2-3 / FR-007: sondas y métricas siguen respondiendo con la cuota agotada")
		void shouldExemptActuator() throws Exception {
			String g = newAddress();
			for (int i = 0; i < 6; i++) {
				getAs("/api/v1/products", g, null);
			}
			assertThat(getAs("/api/v1/products", g, null).getStatus()).isEqualTo(429);

			assertThat(getAs("/actuator/health/readiness", g, null).getStatus()).isEqualTo(200);
			assertThat(getAs("/actuator/health/liveness", g, null).getStatus()).isEqualTo(200);
			assertThat(getAs("/actuator/info", g, null).getStatus()).isEqualTo(200);
			for (int i = 0; i < 10; i++) {
				assertThat(send(get("/actuator/prometheus").with(httpBasic("metrics", "collector-pass")), g)
					.getStatus()).isEqualTo(200);
			}
		}

		@Test
		@DisplayName("US2-4 / FR-007: el preflight CORS no consume cuota")
		void shouldExemptPreflight() throws Exception {
			String i = newAddress();
			for (int n = 0; n < 10; n++) {
				assertThat(send(options("/api/v1/products").header(HttpHeaders.ORIGIN, "http://localhost:5173")
					.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"), i).getStatus()).isEqualTo(200);
			}

			for (int n = 0; n < 5; n++) {
				assertThat(getAs("/api/v1/products", i, null).getStatus()).isEqualTo(200);
			}
		}

		@Test
		@DisplayName("Caso borde token inválido: se cuenta contra la dirección y comparte la cuota anónima")
		void shouldCountInvalidTokensAgainstTheAddress() throws Exception {
			String j = newAddress();
			for (int n = 0; n < 5; n++) {
				assertThat(getAs("/api/v1/users/me", j, "invalido").getStatus()).isEqualTo(401);
			}

			assertThat(getAs("/api/v1/users/me", j, "invalido").getStatus()).isEqualTo(429);
			assertThat(getAs("/api/v1/products", j, null).getStatus()).isEqualTo(429);
		}

		@Test
		@DisplayName("Una sola cuenta por petición: un 401 anónimo no cuenta dos veces")
		void shouldCountAnAnonymousRejectionOnlyOnce() throws Exception {
			String k = newAddress();
			for (int n = 0; n < 5; n++) {
				assertThat(getAs("/api/v1/users/me", k, null).getStatus()).isEqualTo(401);
			}

			assertThat(getAs("/api/v1/users/me", k, null).getStatus()).isEqualTo(429);
		}

		@Test
		@DisplayName("FR-008: la métrica cuenta los rechazos por cuota con la única etiqueta quota")
		void shouldPublishRejectionMetric() throws Exception {
			double authBefore = rejections("auth");
			double generalBefore = rejections("general");
			String a = newAddress();
			exhaustAuth(a);
			assertThat(login(a, missingEmail(), WRONG_PASSWORD).getStatus()).isEqualTo(429);
			String g = newAddress();
			for (int n = 0; n < 6; n++) {
				getAs("/api/v1/products", g, null);
			}

			assertThat(rejections("auth")).isGreaterThan(authBefore);
			assertThat(rejections("general")).isGreaterThan(generalBefore);
			Set<String> keys = new HashSet<>();
			RateLimitIT.this.registry.find("mangateca.rate_limit.rejections")
				.counters()
				.forEach(counter -> counter.getId().getTags().forEach(tag -> keys.add(tag.getKey())));
			assertThat(keys).containsExactly("quota");
		}

		private double rejections(String quota) {
			Counter counter = RateLimitIT.this.registry.find("mangateca.rate_limit.rejections")
				.tag("quota", quota)
				.counter();
			return (counter == null) ? 0 : counter.count();
		}

		@Test
		@DisplayName("FR-003 rutas anónimas: catálogo, inventario y reseñas cuentan por dirección aunque lleven token")
		void shouldCountAnonymousRoutesByAddressEvenWithTokens() throws Exception {
			String tokenX = newToken();
			String tokenY = newToken();
			String l = newAddress();
			for (int n = 0; n < 5; n++) {
				assertThat(getAs("/api/v1/products", l, tokenX).getStatus()).isEqualTo(200);
			}

			assertThat(getAs("/api/v1/products", l, tokenY).getStatus()).isEqualTo(429);
			assertThat(getAs("/api/v1/stock-availabilities", l, null).getStatus()).isEqualTo(429);
			assertThat(getAs("/api/v1/products/" + UUID.randomUUID() + "/reviews", l, tokenX).getStatus())
				.isEqualTo(429);
		}

	}

}
