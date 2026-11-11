package com.mangateca.api.order.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Sustituye el {@code Clock} de la aplicación por un {@link MutableClock} en los IT de órdenes. */
@TestConfiguration(proxyBeanMethods = false)
public class OrderTestClockConfiguration {

	@Bean
	@Primary
	MutableClock mutableClock() {
		return new MutableClock();
	}

}
