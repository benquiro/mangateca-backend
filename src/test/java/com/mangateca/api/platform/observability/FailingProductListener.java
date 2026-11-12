package com.mangateca.api.platform.observability;

import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.modulith.events.ApplicationModuleListener;

import com.mangateca.api.catalog.ProductCreated;

/**
 * Oyente de prueba de {@code ProductCreated} que falla mientras {@link #ACTIVE} sea {@code true} (por defecto
 * inactivo). Clase de primer nivel: solo la detecta el contexto que la importa.
 */
@TestConfiguration(proxyBeanMethods = false)
class FailingProductListener {

	static final AtomicBoolean ACTIVE = new AtomicBoolean(false);

	@ApplicationModuleListener
	void on(ProductCreated event) {
		if (ACTIVE.get()) {
			throw new IllegalStateException("SENTINEL-" + event.productId());
		}
	}

}
