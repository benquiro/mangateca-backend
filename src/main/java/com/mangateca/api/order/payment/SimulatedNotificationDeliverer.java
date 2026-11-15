package com.mangateca.api.order.payment;

import com.mangateca.api.order.config.PaymentProperties;
import java.time.Clock;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.AllNestedConditions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Entrega automática en local de las notificaciones encoladas por la pasarela simulada (FR-032, FR-033, FR-035, R3).
 * Activo únicamente con {@code mangateca.payments.gateway=simulated} y salvo que
 * {@code mangateca.payments.simulator.auto-deliver=false} (H01).
 */
@Component
@Conditional(SimulatedNotificationDeliverer.EnabledCondition.class)
public class SimulatedNotificationDeliverer implements SmartInitializingSingleton {

	static final class EnabledCondition extends AllNestedConditions {

		EnabledCondition() {
			super(ConfigurationPhase.REGISTER_BEAN);
		}

		@ConditionalOnProperty(name = "mangateca.payments.gateway", havingValue = "simulated")
		static final class SimulatedGatewayEnabled {
		}

		@ConditionalOnProperty(name = "mangateca.payments.simulator.auto-deliver", havingValue = "true", matchIfMissing = true)
		static final class AutoDeliverEnabled {
		}

	}

	private static final Logger log = LoggerFactory.getLogger(SimulatedNotificationDeliverer.class);

	private static final long BASE_BACKOFF_SECONDS = 2L;

	private final SimulatedNotificationQueue queue;

	private final WebhookSigner signer;

	private final PaymentProperties properties;

	private final TaskScheduler scheduler;

	private final RestClient restClient;

	private final Environment environment;

	private final Clock clock;

	private final @Nullable ObjectProvider<SimulatedNotificationDeliverer> selfProvider;

	private static org.springframework.http.client.SimpleClientHttpRequestFactory timeoutRequestFactory(
			PaymentProperties properties) {
		org.springframework.http.client.SimpleClientHttpRequestFactory factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(properties.timeouts().connectTimeout());
		factory.setReadTimeout(properties.timeouts().readTimeout());
		return factory;
	}

	@Autowired
	public SimulatedNotificationDeliverer(SimulatedNotificationQueue queue, WebhookSigner signer,
			PaymentProperties properties, TaskScheduler scheduler, ObjectProvider<RestClient.Builder> restClientBuilder,
			Environment environment, Clock clock, ObjectProvider<SimulatedNotificationDeliverer> selfProvider) {
		this.queue = queue;
		this.signer = signer;
		this.properties = properties;
		this.scheduler = scheduler;
		this.restClient = restClientBuilder.getIfAvailable(RestClient::builder)
			.clone()
			.requestFactory(timeoutRequestFactory(properties))
			.build();
		this.environment = environment;
		this.clock = clock;
		this.selfProvider = selfProvider;
	}

	SimulatedNotificationDeliverer(SimulatedNotificationQueue queue, WebhookSigner signer,
			PaymentProperties properties, TaskScheduler scheduler, RestClient.Builder restClientBuilder,
			Environment environment, Clock clock) {
		this.queue = queue;
		this.signer = signer;
		this.properties = properties;
		this.scheduler = scheduler;
		this.restClient = restClientBuilder.build();
		this.environment = environment;
		this.clock = clock;
		this.selfProvider = null;
		this.queue.registerDeliverer(this::scheduleInitial);
	}

	@Override
	public void afterSingletonsInstantiated() {
		this.queue.registerDeliverer(notification -> self().scheduleInitial(notification));
	}

	void scheduleInitial(SimulatedNotification notification) {
		Duration delay = this.properties.simulator().deliveryDelay();
		this.scheduler.schedule(() -> self().attemptDelivery(notification, 0), this.clock.instant().plus(delay));
	}

	void attemptDelivery(SimulatedNotification notification, int redeliveryCount) {
		SimulatedNotification toSend = redeliveryCount == 0 ? notification : reSign(notification);
		try {
			self().deliver(toSend);
		}
		catch (HttpClientErrorException ex) {
			log.warn("Notificación rechazada sin reintento paymentId={} requestId={} status={}",
					notification.paymentId(), notification.requestId(), ex.getStatusCode().value());
		}
		catch (RestClientException ex) {
			handleTransientFailure(notification, redeliveryCount);
		}
	}

	/** Envía una notificación por HTTP POST y retorna solo tras recibir respuesta 2xx. */
	public void deliver(SimulatedNotification notification) {
		String base = webhookBaseUri();
		String separator = base.contains("?") ? "&" : "?";
		this.restClient.post()
			.uri(base + separator + "data.id={paymentId}&type={type}", notification.paymentId(), "payment")
			.header("x-signature", notification.signature())
			.header("x-request-id", notification.requestId())
			.contentType(MediaType.APPLICATION_JSON)
			.body(notification.body())
			.retrieve()
			.toBodilessEntity();
	}

	private void handleTransientFailure(SimulatedNotification notification, int redeliveryCount) {
		int maxRedeliveries = this.properties.simulator().maxRedeliveries();
		if (redeliveryCount >= maxRedeliveries) {
			log.warn("Entrega de notificación agotada tras {} reintentos paymentId={} requestId={}", redeliveryCount,
					notification.paymentId(), notification.requestId());
			return;
		}
		Duration backoff = Duration.ofSeconds(BASE_BACKOFF_SECONDS << redeliveryCount);
		this.scheduler.schedule(() -> self().attemptDelivery(notification, redeliveryCount + 1),
				this.clock.instant().plus(backoff));
	}

	private SimulatedNotification reSign(SimulatedNotification original) {
		long freshTs = this.clock.instant().toEpochMilli();
		String freshSignature = this.signer.sign(original.paymentId(), original.requestId(), freshTs);
		return new SimulatedNotification(original.paymentId(), original.requestId(), freshTs, freshSignature,
				original.body());
	}

	private String webhookBaseUri() {
		String configured = this.properties.simulator().webhookUrl();
		return configured != null ? configured
				: "http://localhost:" + requireLocalPort() + "/api/v1/webhooks/payments";
	}

	private String requireLocalPort() {
		String port = this.environment.getProperty("local.server.port");
		if (port == null || port.isBlank()) {
			throw new IllegalStateException("local.server.port no está disponible para entregar webhooks locales");
		}
		return port;
	}

	private SimulatedNotificationDeliverer self() {
		if (this.selfProvider == null) {
			return this;
		}
		SimulatedNotificationDeliverer bean = this.selfProvider.getIfAvailable();
		return bean != null ? bean : this;
	}

}
