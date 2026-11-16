package com.mangateca.api.platform.security;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.util.UrlPathHelper;

/**
 * Cuota de peticiones (FR-001): {@link #AUTH} cubre los endpoints anonimos de autenticacion (por minuto),
 * {@link #GENERAL} el resto de la API (por minuto) y {@link #PASSWORD_RECOVERY} las solicitudes de recuperacion de
 * contrasena por origen (por hora, feature 012 FR-021) y {@link #GUEST_CART_CREATION} la creacion de carritos de
 * invitado por origen (por hora, feature 034 R17), {@link #NEWSLETTER} las tres rutas anonimas del boletin por
 * origen (por hora, feature 034 R14) y {@link #CONTACT} el envio del formulario de contacto por origen (por hora,
 * feature 034 R15). Cada cuota fija su propia ventana.
 */
enum Quota {

	AUTH("auth", 60_000), GENERAL("general", 60_000), PASSWORD_RECOVERY("password_recovery", 3_600_000),
	GUEST_CART_CREATION("guest_cart_creation", 3_600_000), NEWSLETTER("newsletter", 3_600_000),
	CONTACT("contact", 3_600_000);

	private static final String PASSWORD_RECOVERY_PATH = "/api/v1/auth/password-recovery-requests";

	private static final String GUEST_CART_PATH = "/api/v1/guest-carts";

	private static final java.util.Set<String> NEWSLETTER_PATHS = java.util.Set.of("/api/v1/newsletter-subscriptions",
			"/api/v1/newsletter-subscription-confirmations", "/api/v1/newsletter-unsubscriptions");

	private static final String CONTACT_PATH = "/api/v1/contact-messages";

	private static final String ACTUATOR = "/actuator";

	private static final java.util.Set<String> AUTH_PATHS = java.util.Set.of("/api/v1/auth/register",
			"/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout", PASSWORD_RECOVERY_PATH,
			"/api/v1/auth/password-resets");

	private final String tag;

	private final long windowMs;

	Quota(String tag, long windowMs) {
		this.tag = tag;
		this.windowMs = windowMs;
	}

	/** Duracion de la ventana deslizante de la cuota, en milisegundos. */
	long windowMs() {
		return this.windowMs;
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

	/**
	 * Cuota adicional de una peticion ya clasificada (FR-021): la solicitud de recuperacion de contrasena cuenta
	 * ademas contra {@link #PASSWORD_RECOVERY}, y la creacion de un carrito de invitado contra
	 * {@link #GUEST_CART_CREATION} (feature 034 R17), las tres rutas del boletin contra {@link #NEWSLETTER} (feature 034
	 * R14) y el envio del formulario de contacto contra {@link #CONTACT} (feature 034 R15); las demas no tienen cuota
	 * adicional.
	 */
	static @Nullable Quota additional(HttpServletRequest request) {
		if (!"POST".equals(request.getMethod())) {
			return null;
		}
		String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
		if (PASSWORD_RECOVERY_PATH.equals(path)) {
			return PASSWORD_RECOVERY;
		}
		if (GUEST_CART_PATH.equals(path)) {
			return GUEST_CART_CREATION;
		}
		if (CONTACT_PATH.equals(path)) {
			return CONTACT;
		}
		return NEWSLETTER_PATHS.contains(path) ? NEWSLETTER : null;
	}

}
