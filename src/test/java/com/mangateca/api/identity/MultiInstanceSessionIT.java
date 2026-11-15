package com.mangateca.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.support.TwoInstances;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sesion compartida entre instancias cuando comparten par RSA y base de datos (T021, US2-7, FR-019).
 */
class MultiInstanceSessionIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("US2-7 / FR-019: login en A → acceso y renovacion en B → acceso con token nuevo en A → logout en B revoca en A")
	void shouldShareAccessRefreshAndRevocationAcrossInstances() throws Exception {
		try (TwoInstances two = TwoInstances.launch(this.tempDir, Map.of())) {
			HttpClient http = HttpClient.newHttpClient();
			String email = "session.multi@example.com";
			String password = "StrongPassword123!";

			// Registro y login en instancia A
			HttpResponse<String> register = postJson(http, two.baseUrlA() + "/api/v1/auth/register",
					"{\"email\":\"" + email + "\",\"password\":\"" + password
							+ "\",\"displayName\":\"Usuaria Multi\"}",
					null, null);
			assertThat(register.statusCode()).isEqualTo(201);

			HttpResponse<String> login = postJson(http, two.baseUrlA() + "/api/v1/auth/login",
					"{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", null, null);
			assertThat(login.statusCode()).isEqualTo(200);
			String accessA = MAPPER.readTree(login.body()).path("access_token").asString();
			String refreshCookieA = extractRefreshCookie(login);
			assertThat(accessA).isNotBlank();
			assertThat(refreshCookieA).isNotBlank();

			// Token de acceso emitido por A es valido en B
			HttpResponse<String> meOnB = http.send(HttpRequest.newBuilder(URI.create(two.baseUrlB() + "/api/v1/auth/me"))
				.header("Authorization", "Bearer " + accessA)
				.GET()
				.build(), HttpResponse.BodyHandlers.ofString());
			assertThat(meOnB.statusCode()).isEqualTo(200);

			// Renovacion en B con la cookie emitida por A devuelve tokens validos en A
			HttpResponse<String> refreshedOnB = postJson(http, two.baseUrlB() + "/api/v1/auth/refresh", "{}",
					refreshCookieA, null);
			assertThat(refreshedOnB.statusCode()).isEqualTo(200);
			JsonNode refreshedBody = MAPPER.readTree(refreshedOnB.body());
			String accessB = refreshedBody.path("access_token").asString();
			String refreshCookieB = extractRefreshCookie(refreshedOnB);
			assertThat(accessB).isNotBlank();
			assertThat(refreshCookieB).isNotBlank();

			HttpResponse<String> meOnA = http.send(HttpRequest.newBuilder(URI.create(two.baseUrlA() + "/api/v1/auth/me"))
				.header("Authorization", "Bearer " + accessB)
				.GET()
				.build(), HttpResponse.BodyHandlers.ofString());
			assertThat(meOnA.statusCode()).isEqualTo(200);

			// Cierre de sesion en B revoca la renovacion tambien en A
			HttpResponse<String> logoutOnB = postJson(http, two.baseUrlB() + "/api/v1/auth/logout", "{}",
					refreshCookieB, accessB);
			assertThat(logoutOnB.statusCode()).isIn(200, 204);

			HttpResponse<String> refreshAfterLogoutOnA = postJson(http, two.baseUrlA() + "/api/v1/auth/refresh", "{}",
					refreshCookieB, null);
			assertThat(refreshAfterLogoutOnA.statusCode()).isEqualTo(401);
		}
	}

	private static HttpResponse<String> postJson(HttpClient http, String url, String body, String cookie,
			String bearer) throws Exception {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body));
		if (cookie != null) {
			builder.header("Cookie", cookie);
		}
		if (bearer != null) {
			builder.header("Authorization", "Bearer " + bearer);
		}
		return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
	}

	private static String extractRefreshCookie(HttpResponse<?> response) {
		return response.headers()
			.allValues("Set-Cookie")
			.stream()
			.map(header -> header.split(";", 2)[0])
			.filter(pair -> pair.contains("="))
			.findFirst()
			.orElseThrow();
	}

}
