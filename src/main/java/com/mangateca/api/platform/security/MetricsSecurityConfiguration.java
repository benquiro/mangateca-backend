package com.mangateca.api.platform.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Cadena de seguridad exclusiva de {@code /actuator/prometheus} (Constitucion V, v6.0.0): HTTP Basic con
 * la credencial del recolector. Sin contrasena configurada el endpoint se niega a todos. Un JWT nunca
 * autentica aqui y la credencial del recolector nunca autentica en la API de negocio, porque el
 * {@link AuthenticationManager} es local a esta cadena y no se publica como bean.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MetricsCollectorProperties.class)
class MetricsSecurityConfiguration {

	private static final String ROLE = "METRICS_COLLECTOR";

	@Bean
	@Order(0)
	SecurityFilterChain metricsSecurityFilterChain(HttpSecurity http, MetricsCollectorProperties properties,
			PasswordEncoder passwordEncoder, ProblemDetailsAuthenticationEntryPoint entryPoint,
			ProblemDetailsAccessDeniedHandler accessDeniedHandler) {
		http.securityMatcher(PathPatternRequestMatcher.withDefaults().matcher("/actuator/prometheus"))
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.exceptionHandling(handling -> handling.authenticationEntryPoint(entryPoint)
				.accessDeniedHandler(accessDeniedHandler));
		if (properties.hasPassword()) {
			InMemoryUserDetailsManager users = new InMemoryUserDetailsManager(User.withUsername(properties.username())
				.password(passwordEncoder.encode(properties.password()))
				.roles(ROLE)
				.build());
			DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
			provider.setPasswordEncoder(passwordEncoder);
			http.authenticationManager(new ProviderManager(provider))
				.httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
				.authorizeHttpRequests(auth -> auth.anyRequest().hasRole(ROLE));
		}
		else {
			http.authorizeHttpRequests(auth -> auth.anyRequest().denyAll());
		}
		return http.build();
	}

}
