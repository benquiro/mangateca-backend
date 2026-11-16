package com.mangateca.api.newsletter.config;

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
 * Cadena anónima de las tres rutas {@code POST} del boletín (feature 034, US9, research R18). Las credenciales viajan
 * en el cuerpo y nunca son una {@code Authentication}. El listado de administración sigue en la cadena principal.
 */
@Configuration(proxyBeanMethods = false)
public class NewsletterSecurityConfiguration {

	private static final List<String> PATHS = List.of("/api/v1/newsletter-subscriptions",
			"/api/v1/newsletter-subscription-confirmations", "/api/v1/newsletter-unsubscriptions");

	@Bean
	@Order(6)
	SecurityFilterChain newsletterSecurityFilterChain(HttpSecurity http) {
		List<RequestMatcher> matchers = PATHS.stream()
			.flatMap(path -> java.util.stream.Stream.of(HttpMethod.POST, HttpMethod.OPTIONS)
				.map(method -> (RequestMatcher) PathPatternRequestMatcher.withDefaults().matcher(method, path)))
			.toList();
		http.securityMatcher(new OrRequestMatcher(matchers))
			.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.cors(Customizer.withDefaults());
		return http.build();
	}

}
