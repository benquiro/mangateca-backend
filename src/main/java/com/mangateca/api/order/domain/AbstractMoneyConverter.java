package com.mangateca.api.order.domain;

import com.mangateca.api.catalog.Money;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

abstract class AbstractMoneyConverter implements AttributeConverter<Money, BigDecimal> {

	private final boolean allowZero;

	protected AbstractMoneyConverter(boolean allowZero) {
		this.allowZero = allowZero;
	}

	@Override
	public @Nullable BigDecimal convertToDatabaseColumn(@Nullable Money attribute) {
		return attribute == null ? null : attribute.amount();
	}

	@Override
	public @Nullable Money convertToEntityAttribute(@Nullable BigDecimal dbData) {
		if (dbData == null) {
			return null;
		}
		return this.allowZero ? Money.nonNegative(dbData) : new Money(dbData);
	}

	@Converter
	public static final class Positive extends AbstractMoneyConverter {

		public Positive() {
			super(false);
		}

	}

	@Converter
	public static final class NonNegative extends AbstractMoneyConverter {

		public NonNegative() {
			super(true);
		}

	}

}
