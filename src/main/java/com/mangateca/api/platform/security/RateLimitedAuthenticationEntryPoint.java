package com.mangateca.api.platform.security;

import java.io.IOException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import com.mangateca.api.platform.security.RateLimitDecision.Rejected;

/**
 * Punto de entrada del resource server que cuenta contra la direccion las peticiones con token invalido o
 * caducado (caso borde de la spec): esas peticiones nunca llegan a {@link RateLimitFilter} porque
 * {@code BearerTokenAuthenticationFilter} las rechaza antes. Si la direccion agoto la cuota responde 429; si no,
 * delega en el punto de entrada de siempre (401). Decorador, no bean.
 */
final class RateLimitedAuthenticationEntryPoint implements AuthenticationEntryPoint {

	private final AuthenticationEntryPoint delegate;

	private final SharedRateLimiter limiter;

	private final ProblemDetailsResponseWriter writer;

	RateLimitedAuthenticationEntryPoint(AuthenticationEntryPoint delegate, SharedRateLimiter limiter,
			ProblemDetailsResponseWriter writer) {
		this.delegate = delegate;
		this.limiter = limiter;
		this.writer = writer;
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException authException) throws IOException, ServletException {
		Quota quota = Quota.classify(request);
		if (quota != null
				&& this.limiter.tryAcquire(ClientKey.address(quota, request.getRemoteAddr())) instanceof Rejected rejected) {
			RateLimitFilter.reject(request, response, this.writer, quota, rejected);
			return;
		}
		this.delegate.commence(request, response, authException);
	}

}
