package com.mangateca.api.cart.web;

import com.mangateca.api.cart.application.CartLine;
import com.mangateca.api.cart.application.CartSummary;
import com.mangateca.api.cart.application.GuestCartCreated;
import com.mangateca.api.cart.application.MergeOutcome;
import com.mangateca.api.cart.domain.MergeResult.AdjustedLine;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

/** Mapeo del carrito calculado a su DTO; el dinero (CLP, escala 0) se publica como entero. */
@Mapper(componentModel = "spring")
public interface CartMapper {

	@Mapping(target = "items", source = "lines")
	@Mapping(target = "productsSubtotal", source = "productsSubtotal", qualifiedByName = "amount")
	@Mapping(target = "shippingCost", source = "shippingCost", qualifiedByName = "amount")
	@Mapping(target = "total", source = "payableTotal", qualifiedByName = "amount")
	@Mapping(target = "missingForFreeShipping", source = "missingForFreeShipping", qualifiedByName = "amount")
	CartResponse toResponse(CartSummary summary);

	@Mapping(target = "unitPrice", source = "unitPrice", qualifiedByName = "optionalAmount")
	@Mapping(target = "subtotal", source = "subtotal", qualifiedByName = "optionalAmount")
	CartItemResponse toResponse(CartLine line);

	@Mapping(target = "guestCartToken", source = "guestCartToken")
	GuestCartCreatedResponse toResponse(GuestCartCreated created);

	@Mapping(target = "cart", source = "cart")
	@Mapping(target = "adjustedLines", source = "result.adjustedLines")
	MergeGuestCartResponse toResponse(MergeOutcome outcome);

	AdjustedLineResponse toResponse(AdjustedLine line);

	@Named("amount")
	default long amount(BigDecimal amount) {
		return amount.longValueExact();
	}

	@Named("optionalAmount")
	default @Nullable Long optionalAmount(@Nullable BigDecimal amount) {
		return amount == null ? null : amount.longValueExact();
	}

}
