package com.mangateca.api.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangateca.api.order.application.payment.PaymentGateway;
import com.mangateca.api.order.config.PaymentConfiguration;
import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.payment.SimulatedNotificationDeliverer;
import com.mangateca.api.order.payment.SimulatedNotificationQueue;
import com.mangateca.api.order.payment.SimulatedPaymentGateway;
import com.mangateca.api.order.payment.WebhookSigner;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;

/** FR-029 / Edge Case «Secreto de firma no configurado» y H01: sin secreto válido o sin pasarela explícita no arranca. */
class PaymentStartupTests {

	private static final String VALID_WEBHOOK_SECRET = "0123456789abcdef0123456789abcdef";

	private static final String VALID_FINGERPRINT_SECRET = "fedcba9876543210fedcba9876543210";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(PaymentConfiguration.class);

	private final ApplicationContextRunner simulatorRunner = new ApplicationContextRunner()
		.withUserConfiguration(PaymentConfiguration.class, SimulatorSupportConfiguration.class,
				WebhookSigner.class, SimulatedNotificationQueue.class, SimulatedPaymentGateway.class,
				SimulatedNotificationDeliverer.class);

	@Test
	@DisplayName("Sin mangateca.payments.webhook-secret el contexto falla al arrancar")
	void failsWithoutWebhookSecret() {
		this.runner.withPropertyValues("mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).hasStackTraceContaining("webhookSecret");
			});
	}

	@Test
	@DisplayName("Sin mangateca.payments.fingerprint-secret el contexto falla al arrancar (H28)")
	void failsWithoutFingerprintSecret() {
		this.runner.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).hasStackTraceContaining("fingerprintSecret");
			});
	}

	@Test
	@DisplayName("Con mangateca.payments.webhook-secret menor a 32 caracteres el contexto falla")
	void failsWithShortWebhookSecret() {
		this.runner
			.withPropertyValues("mangateca.payments.webhook-secret=short-secret-31-chars-only-1234",
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET)
			.run(context -> assertThat(context).hasFailed());
	}

	@Test
	@DisplayName("Con mangateca.payments.fingerprint-secret menor a 32 caracteres el contexto falla (H28)")
	void failsWithShortFingerprintSecret() {
		this.runner
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=short-secret-31-chars-only-1234")
			.run(context -> assertThat(context).hasFailed());
	}

	@Test
	@DisplayName("Con secretos de al menos 32 caracteres el contexto arranca con los valores por defecto")
	void startsWithValidWebhookSecret() {
		this.runner
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET)
			.run(context -> {
				assertThat(context).hasNotFailed();
				PaymentProperties props = context.getBean(PaymentProperties.class);
				assertThat(props.webhookSecret()).isEqualTo(VALID_WEBHOOK_SECRET);
				assertThat(props.fingerprintSecret()).isEqualTo(VALID_FINGERPRINT_SECRET);
				assertThat(props.simulator().autoDeliver()).isTrue();
				assertThat(props.simulator().maxRedeliveries()).isEqualTo(3);
				assertThat(props.idempotency().retention().toHours()).isEqualTo(24);
				assertThat(props.notifications().retention()).isEqualTo(java.time.Duration.ofDays(30));
				assertThat(props.notifications().cleanupEnabled()).isTrue();
				assertThat(props.notifications().cleanupCron()).isEqualTo("0 45 3 * * *");
			});
	}

	@Test
	@DisplayName("H01: sin mangateca.payments.gateway=simulated no se registra ningún bean del simulador y el consumidor falla al arrancar")
	void failsWhenGatewayPropertyMissingOrNotSimulated() {
		for (String[] props : new String[][] {
				{ "mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
						"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET },
				{ "mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
						"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET,
						"mangateca.payments.gateway=other" } }) {
			this.simulatorRunner.withPropertyValues(props).run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context).doesNotHaveBean(PaymentGateway.class);
				assertThat(context).doesNotHaveBean(SimulatedPaymentGateway.class);
				assertThat(context).doesNotHaveBean(SimulatedNotificationQueue.class);
				assertThat(context).doesNotHaveBean(SimulatedNotificationDeliverer.class);
			});

			this.simulatorRunner.withUserConfiguration(GatewayConsumerConfiguration.class)
				.withPropertyValues(props)
				.run(context -> {
					assertThat(context).hasFailed();
					assertThat(context.getStartupFailure()).hasMessageContaining("PaymentGateway");
				});
		}
	}

	@Test
	@DisplayName("H01: con mangateca.payments.gateway=simulated el simulador arranca y respeta auto-deliver")
	void registersSimulatorOnlyWhenExplicitlyConfigured() {
		this.simulatorRunner.withUserConfiguration(GatewayConsumerConfiguration.class)
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET,
					"mangateca.payments.gateway=simulated")
			.run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context).hasSingleBean(PaymentGateway.class);
				assertThat(context).hasSingleBean(SimulatedPaymentGateway.class);
				assertThat(context).hasSingleBean(SimulatedNotificationQueue.class);
				assertThat(context).hasSingleBean(SimulatedNotificationDeliverer.class);
			});

		this.simulatorRunner.withUserConfiguration(GatewayConsumerConfiguration.class)
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET,
					"mangateca.payments.gateway=simulated", "mangateca.payments.simulator.auto-deliver=false")
			.run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context).hasSingleBean(SimulatedPaymentGateway.class);
				assertThat(context).hasSingleBean(SimulatedNotificationQueue.class);
				assertThat(context).doesNotHaveBean(SimulatedNotificationDeliverer.class);
			});
	}

	@Test
	@DisplayName("H09 / H28: timeouts HTTP y retención de notificaciones rechazan duraciones no positivas")
	void shouldConfigureDefaultHttpTimeoutsAndRejectNonPositiveValues() {
		this.simulatorRunner.withUserConfiguration(GatewayConsumerConfiguration.class)
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET,
					"mangateca.payments.gateway=simulated")
			.run(context -> {
				assertThat(context).hasNotFailed();
				com.mangateca.api.order.config.PaymentProperties properties = context
					.getBean(com.mangateca.api.order.config.PaymentProperties.class);
				assertThat(properties.timeouts().connectTimeout()).isEqualTo(java.time.Duration.ofSeconds(2));
				assertThat(properties.timeouts().readTimeout()).isEqualTo(java.time.Duration.ofSeconds(5));
			});

		this.simulatorRunner.withUserConfiguration(GatewayConsumerConfiguration.class)
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET,
					"mangateca.payments.gateway=simulated", "mangateca.payments.timeouts.connect-timeout=0s")
			.run(context -> assertThat(context).hasFailed());

		this.simulatorRunner.withUserConfiguration(GatewayConsumerConfiguration.class)
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET,
					"mangateca.payments.gateway=simulated", "mangateca.payments.timeouts.read-timeout=-1s")
			.run(context -> assertThat(context).hasFailed());

		this.runner
			.withPropertyValues("mangateca.payments.webhook-secret=" + VALID_WEBHOOK_SECRET,
					"mangateca.payments.fingerprint-secret=" + VALID_FINGERPRINT_SECRET,
					"mangateca.payments.notifications.retention=0s")
			.run(context -> assertThat(context).hasFailed());
	}

	@Configuration(proxyBeanMethods = false)
	static class SimulatorSupportConfiguration {

		@Bean
		Clock testClock() {
			return Clock.systemUTC();
		}

		@Bean
		TaskScheduler testTaskScheduler() {
			return new SimpleAsyncTaskScheduler();
		}

		@Bean
		ObservationRegistry testObservationRegistry() {
			return ObservationRegistry.NOOP;
		}

	}

	@Configuration(proxyBeanMethods = false)
	static class GatewayConsumerConfiguration {

		@Bean
		PaymentGatewayConsumer gatewayConsumer(PaymentGateway gateway) {
			return new PaymentGatewayConsumer(gateway);
		}

	}

	record PaymentGatewayConsumer(PaymentGateway gateway) {
	}

}
