package com.mangateca.api.platform.observability;

import java.lang.reflect.Method;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.util.ClassUtils;

/**
 * Registra una unica linea ERROR cuando un oyente asincrono de eventos falla, sin el contenido del
 * evento, sin el mensaje de la excepcion y sin traza (salvo con DEBUG). El {@code requestId} llega por el
 * MDC que propaga {@link CorrelationTaskDecorator}. No sobrescribe el executor.
 */
class EventListenerFailureLogger implements AsyncConfigurer {

	private static final Logger log = LoggerFactory.getLogger(EventListenerFailureLogger.class);

	private static final String BASE_PACKAGE = "com.mangateca.api.";

	@Override
	public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
		return (ex, method, params) -> {
			String eventType = eventType(method);
			String module = module(method);
			String exceptionClass = ex.getClass().getName();
			var event = log.atError()
				.addKeyValue("eventType", eventType)
				.addKeyValue("module", module)
				.addKeyValue("exceptionClass", exceptionClass);
			if (log.isDebugEnabled()) {
				event = event.setCause(ex);
			}
			event.log("Fallo al procesar evento {} en el módulo {} ({})", eventType, module, exceptionClass);
		};
	}

	private static String eventType(Method method) {
		Class<?>[] parameters = method.getParameterTypes();
		return (parameters.length == 0) ? "unknown" : parameters[0].getSimpleName();
	}

	private static String module(Method method) {
		String name = ClassUtils.getUserClass(method.getDeclaringClass()).getName();
		if (!name.startsWith(BASE_PACKAGE)) {
			return "unknown";
		}
		String rest = name.substring(BASE_PACKAGE.length());
		int dot = rest.indexOf('.');
		return (dot < 0) ? "unknown" : rest.substring(0, dot);
	}

}
