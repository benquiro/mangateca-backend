package com.mangateca.api.platform.observability;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Pone el {@code sub} del JWT (un UUID, nunca el correo) en el MDC mientras dura el manejador.
 */
class UserIdMdcInterceptor implements HandlerInterceptor {

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication instanceof JwtAuthenticationToken token) {
			String userId = token.getName();
			MDC.put(CorrelationIdFilter.USER_ID_MDC_KEY, userId);
			request.setAttribute(CorrelationIdFilter.USER_ID_ATTRIBUTE, userId);
		}
		return true;
	}

	@Override
	public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
			@Nullable Exception ex) {
		MDC.remove(CorrelationIdFilter.USER_ID_MDC_KEY);
	}

}
