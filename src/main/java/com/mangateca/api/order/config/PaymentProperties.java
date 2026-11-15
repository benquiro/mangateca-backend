package com.mangateca.api.order.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Propiedades {@code mangateca.payments.*}: secreto de firma HMAC obligatorio, simulador local e idempotencia
 * (FR-029, research R11).
 */
@Validated
@ConfigurationProperties("mangateca.payments")
public record PaymentProperties(
		@NotBlank @Size(min = 32) String webhookSecret,
		@NotBlank @Size(min = 32) String fingerprintSecret,
		@Valid @DefaultValue Simulator simulator,
		@Valid @DefaultValue Idempotency idempotency,
		@Valid @DefaultValue Timeouts timeouts,
		@Valid @DefaultValue Notifications notifications) {

	@ConstructorBinding
	public PaymentProperties {
	}

	public PaymentProperties(String webhookSecret, Simulator simulator, Idempotency idempotency) {
		this(webhookSecret, simulator, idempotency,
				new Timeouts(Duration.ofSeconds(2), Duration.ofSeconds(5)));
	}

	public PaymentProperties(String webhookSecret, Simulator simulator, Idempotency idempotency, Timeouts timeouts) {
		this(webhookSecret, webhookSecret, simulator, idempotency, timeouts,
				new Notifications(Duration.ofDays(30), true, "0 45 3 * * *"));
	}

	@Override
	public String toString() {
		return "PaymentProperties[webhookSecret=****, simulator=" + simulator + ", idempotency=" + idempotency + "]";
	}

	/** Parámetros de entrega del simulador local (FR-033, FR-034, FR-035, research R3). */
	public record Simulator(
			@DefaultValue("true") boolean autoDeliver,
			@NotNull @DefaultValue("PT2S") Duration deliveryDelay,
			@Nullable String webhookUrl,
			@Min(0) @DefaultValue("3") int maxRedeliveries) {

		public Simulator {
			if (deliveryDelay != null && deliveryDelay.isNegative()) {
				throw new IllegalArgumentException("mangateca.payments.simulator.delivery-delay no puede ser negativo");
			}
			webhookUrl = webhookUrl == null || webhookUrl.isBlank() ? null : webhookUrl;
		}
	}

	/** Parámetros de retención, bloqueo y limpieza de claves de idempotencia (FR-016, research R7). */
	public record Idempotency(
			@NotNull @DefaultValue("P1D") Duration retention,
			@NotNull @DefaultValue("PT30S") Duration inProgressTimeout,
			@DefaultValue("true") boolean cleanupEnabled,
			@NotBlank @DefaultValue("0 30 3 * * *") String cleanupCron) {

		public Idempotency {
			requirePositiveDuration(retention, "mangateca.payments.idempotency.retention");
			requirePositiveDuration(inProgressTimeout, "mangateca.payments.idempotency.in-progress-timeout");
		}
	}

	/** Parámetros de retención y purga programada de notificaciones de webhook recibidas (H28). */
	public record Notifications(
			@NotNull @DefaultValue("P30D") Duration retention,
			@DefaultValue("true") boolean cleanupEnabled,
			@NotBlank @DefaultValue("0 45 3 * * *") String cleanupCron) {

		public Notifications {
			requirePositiveDuration(retention, "mangateca.payments.notifications.retention");
		}
	}

	/** Timeouts HTTP hacia pasarela/webhook para evitar bloqueo de hilos de aplicación (H09). */
	public record Timeouts(
			@NotNull @DefaultValue("PT2S") Duration connectTimeout,
			@NotNull @DefaultValue("PT5S") Duration readTimeout) {

		public Timeouts {
			requirePositiveDuration(connectTimeout, "mangateca.payments.timeouts.connect-timeout");
			requirePositiveDuration(readTimeout, "mangateca.payments.timeouts.read-timeout");
		}
	}

	private static void requirePositiveDuration(@Nullable Duration value, String property) {
		if (value != null && (value.isZero() || value.isNegative())) {
			throw new IllegalArgumentException(property + " debe ser positivo");
		}
	}
}
