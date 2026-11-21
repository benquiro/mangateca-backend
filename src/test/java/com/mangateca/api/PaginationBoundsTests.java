package com.mangateca.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.stream.Stream;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class PaginationBoundsTests {

	private static ValidatorFactory validatorFactory;

	private static Validator validator;

	@BeforeAll
	static void setUpValidator() {
		validatorFactory = Validation.buildDefaultValidatorFactory();
		validator = validatorFactory.getValidator();
	}

	@AfterAll
	static void closeValidator() {
		validatorFactory.close();
	}

	record PaginationCase(String module, Object maxAllowed, Object exceeded) {
		@Override
		public String toString() {
			return this.module;
		}
	}

	static Stream<PaginationCase> paginationDtos() {
		return Stream.of(
				new PaginationCase("audit.PageParams",
						new com.mangateca.api.audit.web.PageParams(500, 20),
						new com.mangateca.api.audit.web.PageParams(501, 20)),
				new PaginationCase("catalog.PageParams",
						new com.mangateca.api.catalog.web.PageParams(500, 20),
						new com.mangateca.api.catalog.web.PageParams(501, 20)),
				new PaginationCase("catalog.ProductSearchRequest",
						new com.mangateca.api.catalog.web.ProductSearchRequest(500, 20, null, null, null, null,
								null, null, null, null, null, null, null, null, null),
						new com.mangateca.api.catalog.web.ProductSearchRequest(501, 20, null, null, null, null,
								null, null, null, null, null, null, null, null, null)),
				new PaginationCase("identity.PageParams",
						new com.mangateca.api.identity.web.PageParams(500, 20),
						new com.mangateca.api.identity.web.PageParams(501, 20)),
				new PaginationCase("identity.AdminUserPageParams",
						new com.mangateca.api.identity.web.AdminUserPageParams(500, 20),
						new com.mangateca.api.identity.web.AdminUserPageParams(501, 20)),
				new PaginationCase("inventory.PageParams",
						new com.mangateca.api.inventory.web.PageParams(500, 20),
						new com.mangateca.api.inventory.web.PageParams(501, 20)),
				new PaginationCase("order.PageParams",
						new com.mangateca.api.order.web.PageParams(500, 20),
						new com.mangateca.api.order.web.PageParams(501, 20)),
				new PaginationCase("review.PageParams",
						new com.mangateca.api.review.web.PageParams(500, 20),
						new com.mangateca.api.review.web.PageParams(501, 20)),
				new PaginationCase("review.AdminReviewSearchRequest",
						new com.mangateca.api.review.web.AdminReviewSearchRequest(null, null, null, null, 500, 20),
						new com.mangateca.api.review.web.AdminReviewSearchRequest(null, null, null, null, 501, 20)),
				new PaginationCase("review.ProductReviewSearchRequest",
						new com.mangateca.api.review.web.ProductReviewSearchRequest(500, 20, null, null),
						new com.mangateca.api.review.web.ProductReviewSearchRequest(501, 20, null, null)),
				new PaginationCase("wishlist.PageParams",
						new com.mangateca.api.wishlist.web.PageParams(500, 20),
						new com.mangateca.api.wishlist.web.PageParams(501, 20)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("paginationDtos")
	@DisplayName("H26: page acepta hasta 500 y rechaza 501 en todos los DTOs de paginación")
	void shouldEnforceMaxPageOf500AcrossAllModules(PaginationCase paginationCase) {
		assertThat(validator.validate(paginationCase.maxAllowed())).isEmpty();

		Set<ConstraintViolation<Object>> violations = validator.validate(paginationCase.exceeded());
		assertThat(violations).singleElement().satisfies(violation -> {
			assertThat(violation.getPropertyPath().toString()).isEqualTo("page");
			assertThat(violation.getMessage()).isEqualTo("page debe ser menor o igual que 500");
		});
	}

}
