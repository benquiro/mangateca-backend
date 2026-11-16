package com.mangateca.api.cart.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Cadena anónima del carrito de invitado (feature 034, US7, research R18). La credencial {@code Guest-Cart-Token} es un
 * dato de la petición, nunca una {@code Authentication}: {@code /carts/**} sigue exigiendo el rol {@code CUSTOMER} (la
 * fusión incluida) y {@code /orders/**} no tiene ruta de invitado.
 */
@Configuration(proxyBeanMethods = false)
public class CartSecurityConfiguration {

	private static final String GUEST_CARTS_PATH = "/api/v1/guest-carts";

	private static final String GUEST_CART_CURRENT_PATHS = "/api/v1/guest-carts/current/**";

	private static final HttpMethod[] METHODS = {HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE,
			HttpMethod.OPTIONS};

	@Bean
	@Order(5)
	SecurityFilterChain guestCartSecurityFilterChain(HttpSecurity http) {
		List<RequestMatcher> matchers = new ArrayList<>();
		for (HttpMethod method : METHODS) {
			matchers.add(PathPatternRequestMatcher.withDefaults().matcher(method, GUEST_CARTS_PATH));
			matchers.add(PathPatternRequestMatcher.withDefaults().matcher(method, GUEST_CART_CURRENT_PATHS));
		}
		http.securityMatcher(new OrRequestMatcher(matchers))
			.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.cors(Customizer.withDefaults());
		return http.build();
	}

}
