package com.mangateca.api.platform.security;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.DispatcherType;

import com.mangateca.api.platform.observability.CorrelationId;
import com.mangateca.api.platform.sharedstore.SharedStoreAvailability;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.http.HttpMethod;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * Seguridad denegada por defecto: resource server JWT stateless, CORS por lista de origenes y
 * errores en Problem Details.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties({ CorsProperties.class, RateLimitProperties.class })
public class SecurityConfiguration {

	@Bean
	DevProfileIsolationValidator devProfileIsolationValidator(Environment environment) {
		DevProfileIsolationValidator.validate(environment);
		return new DevProfileIsolationValidator();
	}

	@Bean
	CorsFilter corsFilter(CorsProperties properties, ProblemDetailsResponseWriter writer, Environment environment) {
		DevProfileIsolationValidator.validate(environment);
		// FR-012a / research R8: sin dev ni test (misma convencion que JwtKeyConfiguration) CORS debe estar
		// configurado y ser solo https; si no, la aplicacion no arranca.
		if (!environment.matchesProfiles("dev | test")) {
			properties.requireProductionOrigins();
		}
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(properties.allowedOrigins());
		configuration.setAllowCredentials(true);
		configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
		configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", CorrelationId.HEADER, "Idempotency-Key",
				"Guest-Cart-Token"));
		configuration.setExposedHeaders(List.of("Location", "Retry-After", CorrelationId.HEADER, "Idempotent-Replayed"));
		configuration.setMaxAge(Duration.ofHours(1));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		CorsFilter filter = new CorsFilter(source);
		filter.setCorsProcessor(new ProblemDetailsCorsProcessor(writer));
		return filter;
	}

	/** Evita que el contenedor de servlets registre el CorsFilter ademas de la cadena de seguridad. */
	@Bean
	FilterRegistrationBean<CorsFilter> corsFilterRegistration(CorsFilter corsFilter) {
		FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(corsFilter);
		registration.setEnabled(false);
		return registration;
	}

	/**
	 * Limite de peticiones por instancia (FR-002a). No es un componente de servlet: lo usan el filtro y el
	 * punto de entrada de tokens invalidos. {@code Clock} y {@code MeterRegistry} son opcionales para que los
	 * slices {@code @WebMvcTest} que importan esta configuracion sigan arrancando.
	 */
	@Bean
	RateLimiter rateLimiter(RateLimitProperties properties, ObjectProvider<Clock> clock,
			ObjectProvider<MeterRegistry> registry) {
		return new RateLimiter(properties, clock.getIfAvailable(Clock::systemUTC), registry.getIfAvailable());
	}

	@Bean
	SharedRateLimiter sharedRateLimiter(RateLimiter fallback, RateLimitProperties properties,
			ObjectProvider<StringRedisTemplate> redisTemplate, ObjectProvider<SharedStoreAvailability> availability,
			ObjectProvider<MeterRegistry> registry) {
		return new SharedRateLimiter(fallback, properties, redisTemplate.getIfAvailable(),
				availability.getIfAvailable(), registry.getIfAvailable());
	}

	/**
	 * Spring Security aplica todo bean {@code Customizer<HttpSecurity>} a cada cadena (principal, metricas,
	 * identity, catalog, inventory y review) sin que ningun modulo importe {@code platform.security} (research R3, R6):
	 * el filtro del limite y las cabeceras de seguridad llegan asi a las seis. El tipo de retorno debe ser
	 * exactamente {@code Customizer<HttpSecurity>}.
	 */
	@Bean
	Customizer<HttpSecurity> httpSecurityHardening(SharedRateLimiter limiter, ProblemDetailsResponseWriter writer) {
		return http -> {
			http.addFilterAfter(new RateLimitFilter(limiter, writer), BearerTokenAuthenticationFilter.class);
			http.headers(new SecurityHeaders());
		};
	}

	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
		authorities.setAuthoritiesClaimName("roles");
		authorities.setAuthorityPrefix("ROLE_");
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(authorities);
		return converter;
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtAuthenticationConverter,
			ProblemDetailsAuthenticationEntryPoint entryPoint, ProblemDetailsAccessDeniedHandler accessDeniedHandler,
			SharedRateLimiter limiter, ProblemDetailsResponseWriter writer) {
		http.cors(Customizer.withDefaults())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth.dispatcherTypeMatchers(DispatcherType.ERROR)
				.permitAll()
				.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/v3/api-docs",
						"/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
				.permitAll()
				.requestMatchers(HttpMethod.POST, "/api/v1/webhooks/payments")
				.permitAll()
				.requestMatchers("/api/v1/admin/**")
				.hasRole("ADMIN")
				.requestMatchers("/api/v1/carts/**")
				.hasRole("CUSTOMER")
				.requestMatchers("/api/v1/orders/**")
				.hasRole("CUSTOMER")
				// Solo clientes: se deniega por URL, antes de enlazar y validar el cuerpo (un ADMIN con un cuerpo inválido
				// recibe 403, no 400). Perfil, direcciones y contraseña (abajo) sirven a ambos roles.
				.requestMatchers("/api/v1/users/me/wishlist-items/**", "/api/v1/users/me/wishlist-product-ids",
						"/api/v1/users/me/reviews/**", "/api/v1/users/me/reviewable-products",
						"/api/v1/users/me/restock-alerts/**", "/api/v1/users/me/restock-email-preference")
				.hasRole("CUSTOMER")
				.requestMatchers("/api/v1/users/**")
				.hasAnyRole("CUSTOMER", "ADMIN")
				.anyRequest()
				.authenticated())
			.oauth2ResourceServer(oauth2 -> oauth2
				.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
				.authenticationEntryPoint(new RateLimitedAuthenticationEntryPoint(entryPoint, limiter, writer))
				.accessDeniedHandler(accessDeniedHandler))
			.exceptionHandling(handling -> handling.authenticationEntryPoint(entryPoint)
				.accessDeniedHandler(accessDeniedHandler));
		return http.build();
	}

}
