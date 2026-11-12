package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Invariantes del evento {@link ProductPriceChanged}. */
class ProductPriceChangedTests {

	private static final UUID PRODUCT = UUID.randomUUID();

	private static final UUID ADMIN = UUID.randomUUID();

	private static final Instant AT = Instant.parse("2026-11-12T10:00:00Z");

	private static final BigDecimal OLD = new BigDecimal("12990");

	private static final BigDecimal NEW = new BigDecimal("14990");

	@Test
	@DisplayName("Un evento válido conserva sus datos; el precio anterior puede ser nulo")
	void acceptsValidEventWithOrWithoutPreviousPrice() {
		ProductPriceChanged change = new ProductPriceChanged(PRODUCT, OLD, NEW, "CLP", ADMIN, "a@b.c", AT);
		ProductPriceChanged creation = new ProductPriceChanged(PRODUCT, null, NEW, "CLP", ADMIN, "a@b.c", AT);

		assertThat(change.previousPrice()).isEqualTo(OLD);
		assertThat(change.newPrice()).isEqualTo(NEW);
		assertThat(creation.previousPrice()).isNull();
	}

	@Test
	@DisplayName("Producto, precio nuevo, moneda, autor, correo o instante nulos → NullPointerException")
	void rejectsNullRequiredComponents() {
		assertThatNullPointerException()
			.isThrownBy(() -> new ProductPriceChanged(null, OLD, NEW, "CLP", ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new ProductPriceChanged(PRODUCT, OLD, null, "CLP", ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new ProductPriceChanged(PRODUCT, OLD, NEW, null, ADMIN, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new ProductPriceChanged(PRODUCT, OLD, NEW, "CLP", null, "a@b.c", AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new ProductPriceChanged(PRODUCT, OLD, NEW, "CLP", ADMIN, null, AT));
		assertThatNullPointerException()
			.isThrownBy(() -> new ProductPriceChanged(PRODUCT, OLD, NEW, "CLP", ADMIN, "a@b.c", null));
	}

	@Test
	@DisplayName("Precio anterior igual al nuevo por compareTo (12990 y 12990.0) → IllegalArgumentException")
	void rejectsEqualPricesByCompareTo() {
		assertThatThrownBy(() -> new ProductPriceChanged(PRODUCT, OLD, new BigDecimal("12990.0"), "CLP", ADMIN,
				"a@b.c", AT))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("Correo del autor en blanco → IllegalArgumentException")
	void rejectsBlankEmail() {
		assertThatThrownBy(() -> new ProductPriceChanged(PRODUCT, OLD, NEW, "CLP", ADMIN, " ", AT))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
