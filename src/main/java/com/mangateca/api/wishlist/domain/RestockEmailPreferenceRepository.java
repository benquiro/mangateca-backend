package com.mangateca.api.wishlist.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RestockEmailPreferenceRepository extends JpaRepository<RestockEmailPreference, UUID> {

	/** IDs, entre {@code customerIds}, de los clientes que desactivaron el correo; por lote (sin N+1). */
	@Query("select p.customerId from RestockEmailPreference p where p.customerId in :customerIds and p.enabled = false")
	List<UUID> findDisabledAmong(@Param("customerIds") Collection<UUID> customerIds);

	/**
	 * Fija la preferencia de forma idempotente: si el valor no cambia no se toca la fila ({@code updated_at} incluido).
	 */
	@Modifying
	@Query(value = "INSERT INTO restock_email_preferences (customer_id, enabled, updated_at) "
			+ "VALUES (:customerId, :enabled, :now) "
			+ "ON CONFLICT (customer_id) DO UPDATE SET enabled = EXCLUDED.enabled, updated_at = EXCLUDED.updated_at "
			+ "WHERE restock_email_preferences.enabled <> EXCLUDED.enabled", nativeQuery = true)
	int upsert(@Param("customerId") UUID customerId, @Param("enabled") boolean enabled, @Param("now") Instant now);

}
