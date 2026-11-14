package com.mangateca.api.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.order.config.PaymentConfiguration;
import com.mangateca.api.order.config.PaymentProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** FR-029 / Edge Case «Secreto de firma no configurado»: sin secreto válido la aplicación no arranca. */
class PaymentStartupTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(PaymentConfiguration.class);

	@Test
	@DisplayName("Sin mangateca.payments.webhook-secret el contexto falla al arrancar")
	void failsWithoutWebhookSecret() {
		this.runner.run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).hasStackTraceContaining("webhookSecret");
		});
	}

	@Test
	@DisplayName("Con mangateca.payments.webhook-secret menor a 32 caracteres el contexto falla")
	void failsWithShortWebhookSecret() {
		this.runner.withPropertyValues("mangateca.payments.webhook-secret=short-secret-31-chars-only-1234")
			.run(context -> assertThat(context).hasFailed());
	}

	@Test
	@DisplayName("Con secreto de al menos 32 caracteres el contexto arranca con los valores por defecto")
	void startsWithValidWebhookSecret() {
		this.runner.withPropertyValues("mangateca.payments.webhook-secret=0123456789abcdef0123456789abcdef")
			.run(context -> {
				assertThat(context).hasNotFailed();
				PaymentProperties props = context.getBean(PaymentProperties.class);
				assertThat(props.simulator().autoDeliver()).isTrue();
				assertThat(props.simulator().maxRedeliveries()).isEqualTo(3);
				assertThat(props.idempotency().retention().toHours()).isEqualTo(24);
			});
	}

}
