package com.mangateca.api.cart.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Política de envío plana en CLP sin decimales: tarifa entre 0 y 100.000 inclusive y umbral positivo (FR-001, R2).
 */
@Validated
@ConfigurationProperties("mangateca.shipping")
public record ShippingProperties(
		@NotNull @DecimalMin("0") @DecimalMax("100000") @Digits(integer = 6, fraction = 0)
		@DefaultValue("3990") BigDecimal flatRate,
		@NotNull @Positive @Digits(integer = 12, fraction = 0)
		@DefaultValue("50000") BigDecimal freeThreshold) {
}
