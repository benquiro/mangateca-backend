package com.mangateca.api.contact.config;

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

/**
 * Cadena anónima del {@code POST} del formulario de contacto (feature 034, US10, research R18). La bandeja de
 * administración sigue en la cadena principal, que exige el rol ADMIN en {@code /api/v1/admin/**}.
 */
@Configuration(proxyBeanMethods = false)
public class ContactSecurityConfiguration {

	private static final String PATH = "/api/v1/contact-messages";

	@Bean
	@Order(7)
	SecurityFilterChain contactSecurityFilterChain(HttpSecurity http) {
		http.securityMatcher(new OrRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, PATH),
				PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.OPTIONS, PATH)))
			.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
			.oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.cors(Customizer.withDefaults());
		return http.build();
	}

}
