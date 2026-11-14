package com.mangateca.api.order.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Registro de notificaciones recibidas (FR-028). */
public interface PaymentNotificationRepository extends JpaRepository<PaymentNotification, UUID> {

	List<PaymentNotification> findByGatewayPaymentIdOrderByReceivedAtAsc(String gatewayPaymentId);

}
