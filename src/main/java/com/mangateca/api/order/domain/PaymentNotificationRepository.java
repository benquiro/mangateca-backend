package com.mangateca.api.order.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Registro de notificaciones recibidas (FR-028). */
public interface PaymentNotificationRepository extends JpaRepository<PaymentNotification, UUID> {

	List<PaymentNotification> findByGatewayPaymentIdOrderByReceivedAtAsc(String gatewayPaymentId);

	@Modifying
	@Query(value = """
			WITH doomed AS (
			    SELECT id
			    FROM payment_notifications
			    WHERE received_at < :cutoff
			    ORDER BY received_at, id
			    LIMIT :batchSize
			)
			DELETE FROM payment_notifications pn
			USING doomed
			WHERE pn.id = doomed.id
			""", nativeQuery = true)
	int deleteReceivedBeforeBatch(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);

}
