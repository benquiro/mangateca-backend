package com.mangateca.api.order.domain;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Operaciones atómicas sobre {@code payment_idempotency_keys} (FR-011…FR-016, research R7).
 */
public interface PaymentIdempotencyKeyRepository extends JpaRepository<PaymentIdempotencyKey, PaymentIdempotencyKeyId> {

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			INSERT INTO payment_idempotency_keys
			  (customer_id, idempotency_key, fingerprint, status, created_at, locked_at)
			VALUES (:customerId, :idempotencyKey, :fingerprint, 'IN_PROGRESS', :now, :now)
			ON CONFLICT DO NOTHING
			""")
	int insertInProgress(@Param("customerId") UUID customerId, @Param("idempotencyKey") String idempotencyKey,
			@Param("fingerprint") byte[] fingerprint, @Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			UPDATE payment_idempotency_keys
			SET locked_at = :now
			WHERE customer_id = :customerId
			  AND idempotency_key = :idempotencyKey
			  AND status = 'IN_PROGRESS'
			  AND locked_at = :seenLockedAt
			""")
	int takeOverExpired(@Param("customerId") UUID customerId, @Param("idempotencyKey") String idempotencyKey,
			@Param("seenLockedAt") Instant seenLockedAt, @Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			UPDATE payment_idempotency_keys
			SET status = 'COMPLETED', response_status = :responseStatus, response_body = :responseBody
			WHERE customer_id = :customerId AND idempotency_key = :idempotencyKey
			""")
	void complete(@Param("customerId") UUID customerId, @Param("idempotencyKey") String idempotencyKey,
			@Param("responseStatus") int responseStatus, @Param("responseBody") String responseBody);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			DELETE FROM payment_idempotency_keys
			WHERE customer_id = :customerId AND idempotency_key = :idempotencyKey
			""")
	void deleteByKey(@Param("customerId") UUID customerId, @Param("idempotencyKey") String idempotencyKey);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			DELETE FROM payment_idempotency_keys
			WHERE (customer_id, idempotency_key) IN (
			    SELECT customer_id, idempotency_key
			    FROM payment_idempotency_keys
			    WHERE created_at < :cutoff
			    LIMIT :batchSize
			)""")
	int deleteCreatedBeforeBatch(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);

}
