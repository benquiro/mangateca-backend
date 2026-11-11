package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.ShippingAddress;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * Dirección de envío copiada en la orden. Comparte el esquema {@code ShippingAddress} del contrato con
 * {@link ShippingAddressRequest}: ambos declaran las mismas restricciones para que el esquema publicado no dependa de
 * cuál resuelva springdoc primero.
 */
@Schema(name = "ShippingAddress", description = ShippingAddressResponse.DESCRIPTION)
public record ShippingAddressResponse(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1,
				maxLength = ShippingAddress.MAX_RECIPIENT) String recipient,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = ShippingAddress.MAX_STREET,
				description = "Calle y número.") String street,
		@Schema(nullable = true, maxLength = ShippingAddress.MAX_ADDITIONAL_INFO,
				description = "Departamento, referencias.") @Nullable String additionalInfo,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1,
				maxLength = ShippingAddress.MAX_COMMUNE) String commune,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1,
				maxLength = ShippingAddress.MAX_REGION) String region,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1,
				maxLength = ShippingAddress.MAX_PHONE) String phone) {

	static final String DESCRIPTION = "Espacios externos recortados; un campo obligatorio vacío o en blanco => 400.";

}
