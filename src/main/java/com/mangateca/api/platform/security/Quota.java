package com.mangateca.api.platform.security;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.util.UrlPathHelper;

/**
 * Cuota de peticiones por minuto (FR-001): {@link #AUTH} cubre los cuatro endpoints anonimos de
 * autenticacion y {@link #GENERAL} el resto de la API.
 */
enum Quota {

	AUTH("auth"), GENERAL("general");

	private static final String ACTUATOR = "/actuator";

	private static final java.util.Set<String> AUTH_PATHS = java.util.Set.of("/api/v1/auth/register",
			"/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout");

	private final String tag;

	Quota(String tag) {
		this.tag = tag;
	}

	/** Etiqueta de la metrica {@code mangateca.rate_limit.rejections}. */
	String tag() {
		return this.tag;
	}

	/**
	 * Cuota de una peticion, o {@code null} si esta exenta (FR-007): {@code /actuator/**} y comprobaciones
	 * previas CORS. La ruta es la de la aplicacion (sin contexto ni parametros de ruta): {@code getServletPath()}
	 * no sirve porque con MockMvc va vacio y la ruta llega en {@code pathInfo}.
	 */
	static @Nullable Quota classify(HttpServletRequest request) {
		if (CorsUtils.isPreFlightRequest(request)) {
			return null;
		}
		String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
		if (path.equals(ACTUATOR) || path.startsWith(ACTUATOR + "/")) {
			return null;
		}
		if ("POST".equals(request.getMethod()) && AUTH_PATHS.contains(path)) {
			return AUTH;
		}
		return GENERAL;
	}

}
