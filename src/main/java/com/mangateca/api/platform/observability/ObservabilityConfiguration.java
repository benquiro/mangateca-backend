package com.mangateca.api.platform.observability;

import jakarta.servlet.DispatcherType;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.util.EnumSet;

/**
 * Registro de los beans de observabilidad: correlacion de peticiones, metricas y eventos.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ObservabilityProperties.class)
public class ObservabilityConfiguration {

	/**
	 * Corre antes que la cadena de seguridad: 401 y 403 de CORS tambien llevan el identificador.
	 */
	@Bean
	FilterRegistrationBean<CorrelationIdFilter> correlationIdFilterRegistration() {
		FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>(
				new CorrelationIdFilter());
		registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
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

	/** Unico {@link TaskDecorator}: Boot lo aplica al executor que usa el {@code @EnableAsync} de Modulith. */
	@Bean
	TaskDecorator correlationTaskDecorator() {
		return new CorrelationTaskDecorator();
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
