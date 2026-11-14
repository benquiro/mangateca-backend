package com.mangateca.api.order.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Consultas sobre intentos de pago para resolver notificaciones entrantes (R6). */
public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, UUID> {

	Optional<PaymentAttempt> findByGatewayReference(String gatewayReference);

	@Query("select a.order.id from PaymentAttempt a where a.gatewayReference = :gatewayReference")
	Optional<UUID> findOrderIdByGatewayReference(@Param("gatewayReference") String gatewayReference);

}
