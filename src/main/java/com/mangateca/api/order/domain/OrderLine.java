package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;

/** Línea de una orden: copia congelada del producto, su precio y la cantidad al crearla (FR-003). */
@Entity
@Table(name = "order_lines")
@Getter
public class OrderLine {

	/** Mismo máximo que {@code products.title}. */
	public static final int MAX_TITLE_LENGTH = 300;

	/** Límite de unidades por línea del carrito (feature 006). */
	public static final int MAX_QUANTITY = 10;

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	@Getter(AccessLevel.NONE)
	private Order order;

	@Column(nullable = false)
	private int position;

	@Column(name = "product_id", nullable = false)
	private UUID productId;

	@Column(nullable = false, length = MAX_TITLE_LENGTH)
	private String title;

	@Column(name = "unit_price", nullable = false, precision = 12, scale = 0)
	private BigDecimal unitPrice;

	@Column(nullable = false)
	private int quantity;

	@Column(nullable = false, precision = 12, scale = 0)
	private BigDecimal subtotal;

	protected OrderLine() {
		// JPA
	}

	private OrderLine(UUID productId, String title, BigDecimal unitPrice, int quantity) {
		this.id = UUID.randomUUID();
		this.productId = productId;
		this.title = title;
		this.unitPrice = unitPrice;
		this.quantity = quantity;
		this.subtotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
	}

	/**
	 * Línea sin orden asignada; calcula {@code subtotal = unitPrice × quantity}. Cantidad fuera de 1..
	 * {@value #MAX_QUANTITY}, precio no positivo o con decimales, o título en blanco o de más de
	 * {@value #MAX_TITLE_LENGTH} caracteres → {@link IllegalArgumentException}.
	 */
	public static OrderLine of(UUID productId, String title, BigDecimal unitPrice, int quantity) {
		if (quantity < 1 || quantity > MAX_QUANTITY) {
			throw new IllegalArgumentException("la cantidad de la línea debe estar entre 1 y 10");
		}
		if (unitPrice.signum() <= 0 || unitPrice.stripTrailingZeros().scale() > 0) {
			throw new IllegalArgumentException("el precio unitario debe ser un entero positivo");
		}
		if (title.isBlank() || title.length() > MAX_TITLE_LENGTH) {
			throw new IllegalArgumentException("el título es obligatorio y tiene un máximo de 300 caracteres");
		}
		return new OrderLine(productId, title, unitPrice.setScale(0), quantity);
	}

	void attach(Order order, int position) {
		this.order = order;
		this.position = position;
	}

}
