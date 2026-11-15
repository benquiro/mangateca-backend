package com.mangateca.api.order.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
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

	@Convert(converter = AbstractMoneyConverter.Positive.class)
	@Column(name = "unit_price", nullable = false, precision = 12, scale = 0)
	private Money unitPrice;

	@Column(nullable = false)
	private int quantity;

	@Convert(converter = AbstractMoneyConverter.Positive.class)
	@Column(nullable = false, precision = 12, scale = 0)
	private Money subtotal;

	protected OrderLine() {
		// JPA
	}

	private OrderLine(UUID productId, String title, Money unitPrice, int quantity) {
		this.id = UUID.randomUUID();
		this.productId = productId;
		this.title = title;
		this.unitPrice = unitPrice;
		this.quantity = quantity;
		this.subtotal = unitPrice.times(quantity);
	}

	/**
	 * Línea sin orden asignada; calcula {@code subtotal = unitPrice × quantity}. Cantidad fuera de 1..
	 * {@value #MAX_QUANTITY}, precio no positivo o con decimales, o título en blanco o de más de
	 * {@value #MAX_TITLE_LENGTH} caracteres → {@link IllegalArgumentException}.
	 */
	public static OrderLine of(UUID productId, String title, Money unitPrice, int quantity) {
		if (quantity < 1 || quantity > MAX_QUANTITY) {
			throw new IllegalArgumentException("la cantidad de la línea debe estar entre 1 y 10");
		}
		if (unitPrice == null || !unitPrice.isPositive()) {
			throw new IllegalArgumentException("el precio unitario debe ser un entero positivo");
		}
		if (title.isBlank() || title.length() > MAX_TITLE_LENGTH) {
			throw new IllegalArgumentException("el título es obligatorio y tiene un máximo de 300 caracteres");
		}
		return new OrderLine(productId, title, unitPrice, quantity);
	}

	void attach(Order order, int position) {
		this.order = order;
		this.position = position;
	}

}
