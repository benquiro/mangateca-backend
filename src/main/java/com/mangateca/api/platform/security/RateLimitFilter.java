package com.mangateca.api.platform.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import com.mangateca.api.platform.security.RateLimitDecision.Rejected;

/**
 * Aplica el limite de peticiones (FR-001) despues de {@code BearerTokenAuthenticationFilter} y antes de la
 * autorizacion y del controlador: una peticion rechazada nunca se ejecuta (FR-005, FR-006). No autentica:
 * solo lee la autenticacion que el resource server ya resolvio (Constitucion V). La clave es la direccion de
 * red, salvo en {@link Quota#GENERAL} con un JWT valido, donde es la cuenta (FR-003).
 */
final class RateLimitFilter extends OncePerRequestFilter {

	static final String MESSAGE = "Demasiadas peticiones. Vuelva a intentarlo más tarde.";

	private static final Logger REJECTIONS = LoggerFactory.getLogger("com.mangateca.api.ratelimit");

	private final SharedRateLimiter limiter;

	private final ProblemDetailsResponseWriter writer;

	RateLimitFilter(SharedRateLimiter limiter, ProblemDetailsResponseWriter writer) {
		this.limiter = limiter;
		this.writer = writer;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return Quota.classify(request) == null;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Quota quota = Quota.classify(request);
		if (quota == null) {
			chain.doFilter(request, response);
			return;
		}
		RateLimitDecision decision = this.limiter.tryAcquire(keyFor(quota, request));
		if (decision instanceof Rejected rejected) {
			reject(request, response, this.writer, quota, rejected);
			return;
		}
		// FR-021: la solicitud de recuperacion cuenta ademas contra su cuota por hora, antes de llegar al controlador.
		Quota additional = Quota.additional(request);
		if (additional != null && this.limiter
			.tryAcquire(ClientKey.address(additional, request.getRemoteAddr())) instanceof Rejected rejected) {
			reject(request, response, this.writer, additional, rejected);
			return;
		}
		chain.doFilter(request, response);
	}

	private static ClientKey keyFor(Quota quota, HttpServletRequest request) {
		if (quota == Quota.GENERAL) {
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			if (authentication instanceof JwtAuthenticationToken jwt) {
				return ClientKey.account(jwt.getName());
			}
		}
		return ClientKey.address(quota, request.getRemoteAddr());
	}

	/**
	 * Escribe el 429 con {@code Retry-After} y, solo en el primer rechazo tras una peticion atendida, deja una
	 * linea de log sin direccion, cuenta ni query string (FR-008a). La reutiliza
	 * {@link RateLimitedAuthenticationEntryPoint}.
	 */
	static void reject(HttpServletRequest request, HttpServletResponse response, ProblemDetailsResponseWriter writer,
			Quota quota, Rejected rejected) throws IOException {
		response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(rejected.retryAfterSeconds()));
		writer.write(request, response, HttpStatus.TOO_MANY_REQUESTS, MESSAGE);
		if (rejected.firstRejection()) {
			REJECTIONS.atInfo()
				.addKeyValue("rate_limit.quota", quota.tag())
				.addKeyValue("url.path", request.getRequestURI())
				.log("Cuota de peticiones agotada");
		}
	}

}
