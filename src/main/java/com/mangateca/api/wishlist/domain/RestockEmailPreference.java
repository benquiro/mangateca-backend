package com.mangateca.api.wishlist.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Preferencia de correo de reposición de un cliente (feature 012, FR-028). Sin fila equivale a «activada». Solo se
 * lee como entidad; la escritura es el upsert de {@link RestockEmailPreferenceRepository#upsert}.
 */
@Entity
@Table(name = "restock_email_preferences")
public class RestockEmailPreference {

	@Id
	@Column(name = "customer_id")
	private UUID customerId;

	@Column(name = "enabled", nullable = false)
	private boolean enabled;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected RestockEmailPreference() {
		// requerido por JPA; los campos los asigna el proveedor
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
