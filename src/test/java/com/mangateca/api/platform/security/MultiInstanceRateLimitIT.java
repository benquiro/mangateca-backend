package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.support.TwoInstances;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cuota conjunta de rate limit entre dos instancias usando Redis (T020, US2-2, FR-012, SC-004).
 */
class MultiInstanceRateLimitIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("US2-2 / SC-004: AUTH, GENERAL y PASSWORD_RECOVERY comparten cuota A/B con 429 + Retry-After y claves hasheadas")
	void shouldEnforceSharedQuotaAcrossInstancesForAllQuotasWithHashedKeys() throws Exception {
		Map<String, Object> props = Map.of(
				"mangateca.rate-limit.auth-requests-per-minute", "4",
				"mangateca.rate-limit.general-requests-per-minute", "4",
				"mangateca.rate-limit.password-recovery-requests-per-hour", "3",
				"server.forward-headers-strategy", "native",
				"server.tomcat.remoteip.internal-proxies", "127\\.0\\.0\\.1|::1|0:0:0:0:0:0:0:1");

		try (TwoInstances two = TwoInstances.launch(this.tempDir, props)) {
			HttpClient http = HttpClient.newHttpClient();

			// 1. AUTH (cuota por IP, limite 4): 4 alternadas A/B pasan, 5ta en B recibe 429
			String authIp = "198.51.100.10";
			for (int i = 0; i < 4; i++) {
				String base = (i % 2 == 0) ? two.baseUrlA() : two.baseUrlB();
				HttpResponse<String> ok = postJson(http, base + "/api/v1/auth/login",
						"{\"email\":\"nadie@example.com\",\"password\":\"mala-1234\"}", authIp, null);
				assertThat(ok.statusCode()).isNotEqualTo(429);
			}
			HttpResponse<String> authRejected = postJson(http, two.baseUrlB() + "/api/v1/auth/login",
					"{\"email\":\"nadie@example.com\",\"password\":\"mala-1234\"}", authIp, null);
			assertTooManyRequests(authRejected);

			// 2. GENERAL (cuota por cuenta JWT, limite 4): 4 alternadas A/B pasan, 5ta en B recibe 429
			String userId = UUID.randomUUID().toString();
			String userToken = two.token(userId, List.of("CUSTOMER"), "quota-user@example.com");
			String generalIp = "198.51.100.20";
			for (int i = 0; i < 4; i++) {
				String base = (i % 2 == 0) ? two.baseUrlA() : two.baseUrlB();
				HttpResponse<String> ok = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
						URI.create(base + "/api/v1/orders"))
					.header("X-Forwarded-For", generalIp)
					.header("Authorization", "Bearer " + userToken)
					.GET()
					.build(), HttpResponse.BodyHandlers.ofString());
				assertThat(ok.statusCode()).isNotEqualTo(429);
			}
			HttpResponse<String> generalRejected = http.send(HttpRequest.newBuilder(
					URI.create(two.baseUrlB() + "/api/v1/orders"))
				.header("X-Forwarded-For", "198.51.100.21") // distinta IP, misma cuenta JWT
				.header("Authorization", "Bearer " + userToken)
				.GET()
				.build(), HttpResponse.BodyHandlers.ofString());
			assertTooManyRequests(generalRejected);

			// 3. PASSWORD_RECOVERY (cuota por IP, limite 3 < AUTH 4): 3 alternadas A/B pasan, 4ta en B recibe 429
			String recoveryIp = "198.51.100.30";
			for (int i = 0; i < 3; i++) {
				String base = (i % 2 == 0) ? two.baseUrlA() : two.baseUrlB();
				HttpResponse<String> ok = postJson(http, base + "/api/v1/auth/password-recovery-requests",
						"{\"email\":\"recupera@example.com\"}", recoveryIp, null);
				assertThat(ok.statusCode()).isNotEqualTo(429);
			}
			HttpResponse<String> recoveryRejected = postJson(http,
					two.baseUrlB() + "/api/v1/auth/password-recovery-requests",
					"{\"email\":\"recupera@example.com\"}", recoveryIp, null);
			assertTooManyRequests(recoveryRejected);

			// Ninguna clave en Redis contiene las IPs o el identificador de cuenta en claro
			StringRedisTemplate redis = two.a().getBean(StringRedisTemplate.class);
			Set<String> keys = redis.keys("mangateca:ratelimit:*");
			assertThat(keys).isNotEmpty();
			for (String key : keys) {
				assertThat(key)
					.doesNotContain(authIp)
					.doesNotContain(generalIp)
					.doesNotContain(recoveryIp)
					.doesNotContain(userId);
			}
		}
	}

	private static HttpResponse<String> postJson(HttpClient http, String url, String body, String forwardedFor,
			String bearer) throws Exception {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
			.header("Content-Type", "application/json")
			.header("X-Forwarded-For", forwardedFor)
			.POST(HttpRequest.BodyPublishers.ofString(body));
		if (bearer != null) {
			builder.header("Authorization", "Bearer " + bearer);
		}
		return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
	}

	private static void assertTooManyRequests(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(429);
		String retryAfter = response.headers().firstValue("Retry-After").orElse(null);
		assertThat(retryAfter).isNotBlank();
		assertThat(Long.parseLong(retryAfter)).isGreaterThanOrEqualTo(1L);
		JsonNode problem = MAPPER.readTree(response.body());
		assertThat(problem.path("status").asInt()).isEqualTo(429);
		assertThat(problem.path("detail").asString()).isEqualTo(RateLimitFilter.MESSAGE);
	}

}
