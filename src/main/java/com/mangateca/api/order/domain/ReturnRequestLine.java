package com.mangateca.api.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Unidades devueltas de una línea de la orden (FR-025); el precio sale de la línea congelada de la orden. */
@Embeddable
@Getter
public class ReturnRequestLine {

	@Column(name = "order_line_id", nullable = false)
	private UUID orderLineId;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(nullable = false)
	private int quantity;

	protected ReturnRequestLine() {
		// JPA
	}

	ReturnRequestLine(UUID orderLineId, int quantity) {
		this.orderLineId = orderLineId;
		this.quantity = quantity;
	}

}
