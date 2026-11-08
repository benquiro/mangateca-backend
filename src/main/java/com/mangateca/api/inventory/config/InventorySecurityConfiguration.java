package com.mangateca.api.inventory.config;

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

/** Cadena anónima de solo lectura para la disponibilidad pública del stock (R9, FR-015). */
@Configuration(proxyBeanMethods = false)
public class InventorySecurityConfiguration {

	private static final String AVAILABILITY_PATH = "/api/v1/stock-availabilities";

	private static final HttpMethod[] PUBLIC_METHODS = {HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS};

	@Bean
	@Order(3)
	SecurityFilterChain inventorySecurityFilterChain(HttpSecurity http) {
		List<RequestMatcher> matchers = new ArrayList<>();
		for (HttpMethod method : PUBLIC_METHODS) {
			matchers.add(PathPatternRequestMatcher.withDefaults().matcher(method, AVAILABILITY_PATH));
		}
		http.securityMatcher(new OrRequestMatcher(matchers))
			.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.cors(Customizer.withDefaults());
		return http.build();
	}

}
