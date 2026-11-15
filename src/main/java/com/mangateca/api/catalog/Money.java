package com.mangateca.api.catalog;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Monto monetario en pesos chilenos (CLP, sin decimales, scale 0). El constructor directo {@link #Money(BigDecimal)} y
 * {@link #clp(long)} exigen montos estrictamente positivos; {@link #zero()}, {@link #nonNegative(BigDecimal)} y
 * {@link #nonNegativeClp(long)} admiten 0 para subtotales, envíos o totales no negativos.
 */
public final class Money implements Comparable<Money> {

	public static final String CURRENCY = "CLP";

	private static final Money ZERO = new Money(BigDecimal.ZERO, false);

	private final BigDecimal amount;

	public Money(BigDecimal amount) {
		this(amount, true);
	}

	private Money(BigDecimal amount, boolean requirePositive) {
		if (amount == null) {
			throw new IllegalArgumentException("El monto es obligatorio");
		}
		if (requirePositive ? amount.signum() <= 0 : amount.signum() < 0) {
			throw new IllegalArgumentException(
					requirePositive ? "El monto debe ser positivo" : "El monto no puede ser negativo");
		}
		try {
			this.amount = amount.setScale(0, RoundingMode.UNNECESSARY);
		}
		catch (ArithmeticException ex) {
			throw new IllegalArgumentException("El monto en CLP no admite decimales", ex);
		}
	}

	public static Money clp(long amount) {
		return new Money(BigDecimal.valueOf(amount));
	}

	public static Money zero() {
		return ZERO;
	}

	public static Money nonNegative(BigDecimal amount) {
		if (amount != null && amount.signum() == 0) {
			try {
				amount.setScale(0, RoundingMode.UNNECESSARY);
				return ZERO;
			}
			catch (ArithmeticException ex) {
				throw new IllegalArgumentException("El monto en CLP no admite decimales", ex);
			}
		}
		return new Money(amount, false);
	}

	public static Money nonNegativeClp(long amount) {
		return amount == 0 ? ZERO : new Money(BigDecimal.valueOf(amount), false);
	}

	public BigDecimal amount() {
		return this.amount;
	}

	public long clpValue() {
		return this.amount.longValueExact();
	}

	public boolean isZero() {
		return this.amount.signum() == 0;
	}

	public boolean isPositive() {
		return this.amount.signum() > 0;
	}

	public Money plus(Money other) {
		Objects.requireNonNull(other, "other");
		if (other.isZero()) {
			return this;
		}
		if (this.isZero()) {
			return other;
		}
		return new Money(this.amount.add(other.amount), false);
	}

	public Money times(int multiplier) {
		if (multiplier < 0) {
			throw new IllegalArgumentException("El multiplicador no puede ser negativo");
		}
		if (multiplier == 0 || this.isZero()) {
			return ZERO;
		}
		return new Money(this.amount.multiply(BigDecimal.valueOf(multiplier)), false);
	}

	@Override
	public int compareTo(Money other) {
		return this.amount.compareTo(other.amount);
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof Money money && this.amount.equals(money.amount);
	}

	@Override
	public int hashCode() {
		return this.amount.hashCode();
	}

	@Override
	public String toString() {
		return "Money[amount=" + this.amount + "]";
	}

}
