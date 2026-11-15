package com.mangateca.api.platform.observability;

import jakarta.servlet.DispatcherType;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.task.TaskDecorator;
import org.springframework.core.task.support.CompositeTaskDecorator;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.util.EnumSet;
import java.util.List;

/**
 * Registro de los beans de observabilidad: correlacion de peticiones, metricas y eventos.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ObservabilityProperties.class)
public class ObservabilityConfiguration {

	/**
	 * Corre despues de {@code ServerHttpObservationFilter} ({@code HIGHEST_PRECEDENCE + 1}) para que la linea
	 * de acceso conserve {@code traceId}/{@code spanId}, y antes que la cadena de seguridad ({@code -100}) para que
	 * los 401 y 403 tambien lleven {@code X-Request-Id}.
	 */
	@Bean
	FilterRegistrationBean<CorrelationIdFilter> correlationIdFilterRegistration() {
		FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>(
				new CorrelationIdFilter());
		registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
		registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC,
				DispatcherType.ERROR));
		return registration;
	}

	@Bean
	WebMvcConfigurer userIdMdcConfigurer() {
		return new WebMvcConfigurer() {
			@Override
			public void addInterceptors(InterceptorRegistry registry) {
				registry.addInterceptor(new UserIdMdcInterceptor());
			}
		};
	}

	/** Compone correlacion MDC y propagacion de trazas OTel en los hilos asincronos. */
	@Bean
	TaskDecorator correlationTaskDecorator() {
		return new CompositeTaskDecorator(
				List.of(new ContextPropagatingTaskDecorator(), new CorrelationTaskDecorator()));
	}

	@Bean
	ScheduledTaskCorrelationHandler scheduledTaskCorrelationHandler() {
		return new ScheduledTaskCorrelationHandler();
	}

	@Bean
	EventListenerFailureLogger eventListenerFailureLogger() {
		return new EventListenerFailureLogger();
	}

	/**
	 * Habilita {@code @Scheduled} para las tareas de observabilidad. Coexiste con el
	 * {@code @EnableScheduling} de las ordenes.
	 */
	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	@ConditionalOnBooleanProperty(name = "mangateca.observability.events.scheduling.enabled", matchIfMissing = true)
	static class SchedulingConfiguration {

	}

}
