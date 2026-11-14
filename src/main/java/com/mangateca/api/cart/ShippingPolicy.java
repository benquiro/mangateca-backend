package com.mangateca.api.cart;

import com.mangateca.api.cart.config.ShippingProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Política de envío plana con umbral de envío gratis (FR-001, FR-002, research R1/R2). Única fuente de verdad usada
 * por el carrito y el checkout para evitar divergencias en el dinero.
 */
@Component
public class ShippingPolicy {

	private final BigDecimal flatRate;

	private final BigDecimal freeThreshold;

	public ShippingPolicy(ShippingProperties properties) {
		Objects.requireNonNull(properties, "properties");
		this.flatRate = properties.flatRate().setScale(0, RoundingMode.UNNECESSARY);
		this.freeThreshold = properties.freeThreshold().setScale(0, RoundingMode.UNNECESSARY);
	}

	/** Calcula costo de envío, total a pagar y faltante para envío gratis según el subtotal de productos en CLP. */
	public ShippingQuote quote(BigDecimal productsSubtotal) {
		if (productsSubtotal == null || productsSubtotal.signum() < 0
				|| productsSubtotal.stripTrailingZeros().scale() > 0) {
			throw new IllegalArgumentException("el subtotal de productos debe ser un entero CLP mayor o igual a 0");
		}
		BigDecimal subtotal = productsSubtotal.setScale(0, RoundingMode.UNNECESSARY);
		if (subtotal.signum() == 0) {
			return new ShippingQuote(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, freeThreshold);
		}
		if (subtotal.compareTo(freeThreshold) >= 0) {
			return new ShippingQuote(subtotal, BigDecimal.ZERO, subtotal, BigDecimal.ZERO);
		}
		return new ShippingQuote(subtotal, flatRate, subtotal.add(flatRate), freeThreshold.subtract(subtotal));
	}

}
