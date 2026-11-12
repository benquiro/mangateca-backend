package com.mangateca.api.platform.observability;

import java.lang.reflect.Method;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;

import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.util.ClassUtils;

/**
 * Manejador global de excepciones de los metodos {@code void} con {@code @Async}. Registra una unica
 * linea ERROR sin el mensaje de la excepcion ni traza (salvo con DEBUG), y distingue dos casos: un oyente
 * de eventos (anotado con {@code @EventListener} o una de sus derivadas, como
 * {@code @ApplicationModuleListener}) se registra con el tipo de evento y nunca con su contenido; cualquier
 * otra tarea asincrona se registra con su clase y metodo. El {@code requestId} llega por el MDC que
 * propaga {@link CorrelationTaskDecorator}. No sobrescribe el executor.
 */
class EventListenerFailureLogger implements AsyncConfigurer {

	private static final Logger log = LoggerFactory.getLogger(EventListenerFailureLogger.class);

	@Override
	public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
		return (ex, method, params) -> {
			String module = module(method);
			String exceptionClass = ex.getClass().getName();
			LoggingEventBuilder event = log.atError().addKeyValue("module", module)
				.addKeyValue("exceptionClass", exceptionClass);
			if (log.isDebugEnabled()) {
				event = event.setCause(ex);
			}
			if (isEventListener(method)) {
				String eventType = eventType(method);
				event.addKeyValue("eventType", eventType)
					.log("Fallo al procesar evento {} en el módulo {} ({})", eventType, module, exceptionClass);
			}
			else {
				String task = ClassUtils.getUserClass(method.getDeclaringClass()).getSimpleName() + "."
						+ method.getName();
				event.addKeyValue("task", task)
					.log("Fallo en la tarea asíncrona {} en el módulo {} ({})", task, module, exceptionClass);
			}
		};
	}

	private static boolean isEventListener(Method method) {
		return AnnotatedElementUtils.hasAnnotation(method, EventListener.class);
	}

	private static String eventType(Method method) {
		Class<?>[] parameters = method.getParameterTypes();
		return (parameters.length == 0) ? "unknown" : parameters[0].getSimpleName();
	}

	private static String module(Method method) {
		String name = ClassUtils.getUserClass(method.getDeclaringClass()).getName();
		if (!name.startsWith(ApplicationPackages.BASE)) {
			return "unknown";
		}
		String rest = name.substring(ApplicationPackages.BASE.length());
		int dot = rest.indexOf('.');
		return (dot < 0) ? "unknown" : rest.substring(0, dot);
	}

}
