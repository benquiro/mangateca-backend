package com.mangateca.api.order.payment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Cola en memoria de notificaciones pendientes de entrega (FR-034, R3). Con {@code auto-deliver=false} (perfil
 * {@code test}) las pruebas drenan con {@link #drain()}; en local, el entregador automático se registra para enviarlas
 * por HTTP tras el retraso configurado. Activa únicamente con {@code mangateca.payments.gateway=simulated} (H01).
 */
@Component
@ConditionalOnProperty(name = "mangateca.payments.gateway", havingValue = "simulated")
public class SimulatedNotificationQueue {

	private final ConcurrentLinkedQueue<SimulatedNotification> pending = new ConcurrentLinkedQueue<>();

	private volatile @Nullable Consumer<SimulatedNotification> deliverer;

	public void enqueue(SimulatedNotification notification) {
		Objects.requireNonNull(notification, "notification");
		Consumer<SimulatedNotification> activeDeliverer = this.deliverer;
		if (activeDeliverer != null) {
			activeDeliverer.accept(notification);
			return;
		}
		this.pending.add(notification);
	}

	public List<SimulatedNotification> drain() {
		List<SimulatedNotification> drained = new ArrayList<>();
		SimulatedNotification item;
		while ((item = this.pending.poll()) != null) {
			drained.add(item);
		}
		return List.copyOf(drained);
	}

	void registerDeliverer(Consumer<SimulatedNotification> deliverer) {
		this.deliverer = Objects.requireNonNull(deliverer, "deliverer");
	}

}
