package com.mangateca.api.platform.observability;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Resuelve el identificador de correlacion, lo pone en la respuesta y en el MDC, y escribe una
 * linea de acceso por peticion (sin query string, cuerpo ni cabeceras).
 */
class CorrelationIdFilter extends OncePerRequestFilter {

	static final String USER_ID_ATTRIBUTE = "com.mangateca.api.userId";

	static final String USER_ID_MDC_KEY = "userId";

	private static final Logger ACCESS_LOG = LoggerFactory.getLogger("com.mangateca.api.access");

	private static final String UNKNOWN_ROUTE = "UNKNOWN";

	private static final String RESOURCE_HANDLER_PATTERN = "/**";

	@Override
	protected boolean shouldNotFilterErrorDispatch() {
		return false;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		boolean errorDispatch = request.getAttribute(CorrelationId.REQUEST_ATTRIBUTE) != null;
		String id;
		if (errorDispatch) {
			id = (String) request.getAttribute(CorrelationId.REQUEST_ATTRIBUTE);
		}
		else {
			id = CorrelationId.resolve(request.getHeader(CorrelationId.HEADER));
			request.setAttribute(CorrelationId.REQUEST_ATTRIBUTE, id);
		}
		response.setHeader(CorrelationId.HEADER, id);
		MDC.put(CorrelationId.MDC_KEY, id);
		long start = System.nanoTime();
		boolean failed = false;
		try {
			chain.doFilter(request, response);
		}
		catch (ServletException | IOException | RuntimeException ex) {
			failed = true;
			throw ex;
		}
		finally {
			try {
				if (!errorDispatch && !request.getRequestURI().startsWith("/actuator/")) {
					logAccess(request, response, failed, start);
				}
			}
			finally {
				MDC.remove(CorrelationId.MDC_KEY);
				MDC.remove(USER_ID_MDC_KEY);
			}
		}
	}

	private static void logAccess(HttpServletRequest request, HttpServletResponse response, boolean failed,
			long start) {
		String route = route(request);
		int status = failed ? 500 : response.getStatus();
		long durationMs = (System.nanoTime() - start) / 1_000_000;
		var event = ACCESS_LOG.atInfo()
			.addKeyValue("http.method", request.getMethod())
			.addKeyValue("http.route", route)
			.addKeyValue("http.status", status)
			.addKeyValue("duration_ms", durationMs);
		Object userId = request.getAttribute(USER_ID_ATTRIBUTE);
		if (userId != null) {
			event = event.addKeyValue(USER_ID_MDC_KEY, userId);
		}
		event.log("{} {} {}", request.getMethod(), route, status);
	}

	private static String route(HttpServletRequest request) {
		Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
		@Nullable String value = (pattern instanceof String text) ? text : null;
		return (value == null || value.equals(RESOURCE_HANDLER_PATTERN)) ? UNKNOWN_ROUTE : value;
	}

}
