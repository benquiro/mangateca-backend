package com.mangateca.api.wishlist.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;

/**
 * Aviso de vuelta de stock de un cliente (data-model). Entidad de lectura: solo la crea la sentencia por lotes de
 * {@link RestockAlertRepository#insertForWishers} y solo cambia su estado de lectura por las sentencias de
 * actualización del repositorio.
 */
@Entity
@Table(name = "restock_alerts")
@Getter
public class RestockAlert {

	@Id
	private UUID id;

	@Column(name = "customer_id", nullable = false)
	private UUID customerId;

	@Column(name = "product_id", nullable = false)
	private UUID productId;

	@Column(name = "stock_version", nullable = false)
	private long stockVersion;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "read", nullable = false)
	private boolean read;

	protected RestockAlert() {
		// JPA
	}

}
