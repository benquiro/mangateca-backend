package com.mangateca.api.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * FR-001 / FR-007 / data-model Quota y ClientKey: clasificación de rutas en cuota y exenciones.
 */
class QuotaTests {

	private static MockHttpServletRequest request(String method, String path) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, path);
		request.setServletPath(path);
		return request;
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh",
			"/api/v1/auth/logout", "/api/v1/auth/password-recovery-requests", "/api/v1/auth/password-resets" })
	@DisplayName("FR-001: POST a las seis rutas anónimas de autenticación comparte la cuota AUTH")
	void shouldClassifyAuthRoutesAsAuth(String path) {
		assertThat(Quota.classify(request("POST", path))).isEqualTo(Quota.AUTH);
	}

	@Test
	@DisplayName("FR-001: cualquier otra petición cae en GENERAL")
	void shouldClassifyEverythingElseAsGeneral() {
		assertThat(Quota.classify(request("GET", "/api/v1/auth/me"))).isEqualTo(Quota.GENERAL);
		assertThat(Quota.classify(request("GET", "/api/v1/auth/login"))).isEqualTo(Quota.GENERAL);
		assertThat(Quota.classify(request("GET", "/api/v1/products"))).isEqualTo(Quota.GENERAL);
		assertThat(Quota.classify(request("POST", "/api/v1/carts/me/items"))).isEqualTo(Quota.GENERAL);
		assertThat(Quota.classify(request("GET", "/no-existe"))).isEqualTo(Quota.GENERAL);
	}

	@Test
	@DisplayName("FR-007: actuator queda exento de toda cuota")
	void shouldExemptActuator() {
		assertThat(Quota.classify(request("GET", "/actuator/health"))).isNull();
		assertThat(Quota.classify(request("GET", "/actuator/health/readiness"))).isNull();
		assertThat(Quota.classify(request("GET", "/actuator/info"))).isNull();
	}

	@Test
	@DisplayName("FR-007: el preflight CORS queda exento; un OPTIONS sin esas cabeceras cuenta")
	void shouldExemptOnlyRealPreflight() {
		MockHttpServletRequest preflight = request("OPTIONS", "/api/v1/products");
		preflight.addHeader(HttpHeaders.ORIGIN, "http://localhost:5173");
		preflight.addHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET");

		assertThat(Quota.classify(preflight)).isNull();
		assertThat(Quota.classify(request("OPTIONS", "/api/v1/products"))).isEqualTo(Quota.GENERAL);
	}

	@Test
	@DisplayName("Quota: la etiqueta de la métrica es auth, general o password_recovery")
	void shouldExposeMetricTags() {
		assertThat(Quota.AUTH.tag()).isEqualTo("auth");
		assertThat(Quota.GENERAL.tag()).isEqualTo("general");
		assertThat(Quota.PASSWORD_RECOVERY.tag()).isEqualTo("password_recovery");
	}

	@Test
	@DisplayName("012 R11: AUTH y GENERAL usan 60 s; PASSWORD_RECOVERY, 1 h")
	void shouldDefineAWindowPerQuota() {
		assertThat(Quota.AUTH.windowMs()).isEqualTo(60_000);
		assertThat(Quota.GENERAL.windowMs()).isEqualTo(60_000);
		assertThat(Quota.PASSWORD_RECOVERY.windowMs()).isEqualTo(3_600_000);
	}

	@Test
	@DisplayName("FR-021: solo POST a la solicitud de recuperación cuenta además contra PASSWORD_RECOVERY")
	void shouldAddRecoveryQuotaOnlyToTheRequestRoute() {
		assertThat(Quota.additional(request("POST", "/api/v1/auth/password-recovery-requests")))
			.isEqualTo(Quota.PASSWORD_RECOVERY);
		assertThat(Quota.additional(request("POST", "/api/v1/auth/password-resets"))).isNull();
		assertThat(Quota.additional(request("POST", "/api/v1/auth/login"))).isNull();
		assertThat(Quota.additional(request("GET", "/api/v1/auth/password-recovery-requests"))).isNull();
	}

	@Test
	@DisplayName("ClientKey: rechaza cuota o cliente nulos y cliente en blanco")
	void shouldValidateClientKey() {
		assertThatNullPointerException().isThrownBy(() -> new ClientKey(null, "ip:a"));
		assertThatNullPointerException().isThrownBy(() -> new ClientKey(Quota.AUTH, null));
		assertThatIllegalArgumentException().isThrownBy(() -> new ClientKey(Quota.AUTH, " "));
	}

	@Test
	@DisplayName("FR-008a: ClientKey.toString no incluye el cliente")
	void shouldNotLeakClientInToString() {
		assertThat(ClientKey.address(Quota.AUTH, "203.0.113.7").toString()).doesNotContain("203.0.113.7");
		assertThat(ClientKey.account("subject-1").toString()).doesNotContain("subject-1");
	}

}
