package com.mangateca.api.platform.security;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Cabeceras de seguridad comunes a toda respuesta (FR-009, FR-010; contracts/http-hardening.md seccion 2). El
 * {@code HeaderWriterFilter} va antes que CORS, el limite y los puntos de entrada, asi que cubre tambien los
 * errores 401, 403, 404, 405 y 429. HSTS solo lo escribe Spring Security en peticiones seguras (FR-012). Se aplica
 * a las cinco cadenas con el bean {@code httpSecurityHardening}.
 */
final class SecurityHeaders implements Customizer<HeadersConfigurer<HttpSecurity>> {

	/** CSP de la API, el actuator y los errores: nada se carga ni se incrusta (FR-010). */
	static final String API_CSP = "default-src 'none'; frame-ancestors 'none'";

	/** CSP de la documentacion interactiva, todo del mismo origen (FR-011, research R7). */
	static final String DOCS_CSP = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
			+ "img-src 'self' data:; connect-src 'self'; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

	private static final String CSP = "Content-Security-Policy";

	@Override
	public void customize(HeadersConfigurer<HttpSecurity> headers) {
		PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
		RequestMatcher docs = new OrRequestMatcher(paths.matcher("/swagger-ui.html"), paths.matcher("/swagger-ui/**"),
				paths.matcher("/v3/api-docs"), paths.matcher("/v3/api-docs/**"));
		headers.contentTypeOptions(Customizer.withDefaults())
			.cacheControl(Customizer.withDefaults())
			.frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
			.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
			.httpStrictTransportSecurity(hsts -> hsts.maxAgeInSeconds(31_536_000).includeSubDomains(true))
			// permissionsPolicy(...) esta deprecado en Spring Security 7.1 (research R6).
			.permissionsPolicyHeader(policy -> policy.policy("camera=(), microphone=(), geolocation=()"))
			.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(docs, new StaticHeadersWriter(CSP, DOCS_CSP)))
			.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(new NegatedRequestMatcher(docs),
					new StaticHeadersWriter(CSP, API_CSP)));
	}

}
