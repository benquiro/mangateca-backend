package com.mangateca.api.platform.observability;

import io.micrometer.common.KeyValues;
import io.micrometer.observation.ObservationPredicate;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.client.observation.ClientRequestObservationConvention;
import org.springframework.http.client.observation.DefaultClientRequestObservationConvention;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationConvention;

/**
 * Convenciones y filtrado de rutas operativas para las trazas OpenTelemetry (FR-022, FR-023,
 * FR-026, FR-030).
 */
@Configuration(proxyBeanMethods = false)
public class TracingConfiguration {

	private static final List<String> EXCLUDED_PREFIXES = List.of("/actuator", "/v3/api-docs", "/swagger-ui");

	@Bean
	ServerRequestObservationConvention serverRequestObservationConvention() {
		return new DefaultServerRequestObservationConvention() {
			@Override
			public KeyValues getHighCardinalityKeyValues(ServerRequestObservationContext context) {
				// Elimina http.url (FR-026): metodo, plantilla uri, estado y resultado siguen en baja cardinalidad.
				return KeyValues.empty();
			}
		};
	}

	@Bean
	ClientRequestObservationConvention clientRequestObservationConvention() {
		return new DefaultClientRequestObservationConvention() {
			@Override
			public KeyValues getHighCardinalityKeyValues(ClientRequestObservationContext context) {
				// Elimina http.url concreto (incl. query params) en llamadas RestClient salientes (FR-026).
				return KeyValues.empty();
			}
		};
	}

	@Bean
	ObservationPredicate operationalEndpointsObservationPredicate() {
		return (name, context) -> {
			if (context instanceof ServerRequestObservationContext serverContext) {
				String uri = serverContext.getCarrier().getRequestURI();
				for (String prefix : EXCLUDED_PREFIXES) {
					if (uri.equals(prefix) || uri.startsWith(prefix + "/") || uri.equals("/swagger-ui.html")) {
						return false;
					}
				}
			}
			return true;
		};
	}

}
