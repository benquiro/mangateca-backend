package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.mangateca.api.catalog.ProductCreated;

/** Feature 016 US4: el manejador asincrono distingue un oyente de eventos de cualquier otra tarea. */
@ExtendWith(OutputCaptureExtension.class)
class EventListenerFailureLoggerTests {

	private final AsyncUncaughtExceptionHandler handler = new EventListenerFailureLogger()
		.getAsyncUncaughtExceptionHandler();

	private final LoggingSystem loggingSystem = LoggingSystem.get(getClass().getClassLoader());

	/** Con DEBUG el manejador adjunta la traza (y con ella el mensaje): el test fija INFO para no depender del entorno. */
	@BeforeEach
	void fixLogLevel() {
		this.loggingSystem.setLogLevel(EventListenerFailureLogger.class.getName(), LogLevel.INFO);
	}

	@AfterEach
	void resetLogLevel() {
		this.loggingSystem.setLogLevel(EventListenerFailureLogger.class.getName(), null);
	}

	/** Una tarea {@code @Async} cualquiera, que no es un oyente de eventos. */
	static class ReportJob {

		void send(String recipient) {
		}

	}

	@Test
	@DisplayName("FR-025: un oyente de eventos que falla se registra con el tipo de evento y sin contenido")
	void shouldLogListenerFailureWithEventType(CapturedOutput output) throws NoSuchMethodException {
		Method listener = FailingProductListener.class.getDeclaredMethod("on", ProductCreated.class);
		ProductCreated event = new ProductCreated(UUID.randomUUID(), Instant.now());

		this.handler.handleUncaughtException(new IllegalStateException("SENTINEL-1"), listener, event);

		assertThat(output.getOut()).contains("Fallo al procesar evento ProductCreated en el módulo platform")
			.contains("java.lang.IllegalStateException")
			.doesNotContain("SENTINEL-1")
			.doesNotContain(event.productId().toString());
	}

	@Test
	@DisplayName("Una tarea asincrona que no es oyente se registra con su clase y metodo, no como evento")
	void shouldLogOtherAsyncFailureAsTask(CapturedOutput output) throws NoSuchMethodException {
		Method task = ReportJob.class.getDeclaredMethod("send", String.class);

		this.handler.handleUncaughtException(new IllegalArgumentException("SENTINEL-2"), task, "a@b.c");

		assertThat(output.getOut()).contains("Fallo en la tarea asíncrona ReportJob.send en el módulo platform")
			.contains("java.lang.IllegalArgumentException")
			.doesNotContain("Fallo al procesar evento")
			.doesNotContain("SENTINEL-2")
			.doesNotContain("a@b.c");
	}

}
