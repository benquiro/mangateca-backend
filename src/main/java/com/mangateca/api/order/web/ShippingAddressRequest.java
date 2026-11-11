package com.mangateca.api.order.web;

import com.mangateca.api.order.domain.ShippingAddress;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Dirección de envío del cuerpo de {@code POST /api/v1/orders}; los espacios externos se recortan al convertirla.
 * Comparte el esquema {@code ShippingAddress} con {@link ShippingAddressResponse} (mismas restricciones).
 */
@Schema(name = "ShippingAddress", description = ShippingAddressResponse.DESCRIPTION)
public record ShippingAddressRequest(
		@NotBlank @Size(max = ShippingAddress.MAX_RECIPIENT) @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				minLength = 1, maxLength = ShippingAddress.MAX_RECIPIENT) @Nullable String recipient,
		@NotBlank @Size(max = ShippingAddress.MAX_STREET) @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				minLength = 1, maxLength = ShippingAddress.MAX_STREET,
				description = "Calle y número.") @Nullable String street,
		@Size(max = ShippingAddress.MAX_ADDITIONAL_INFO) @Schema(nullable = true,
				maxLength = ShippingAddress.MAX_ADDITIONAL_INFO,
				description = "Departamento, referencias.") @Nullable String additionalInfo,
		@NotBlank @Size(max = ShippingAddress.MAX_COMMUNE) @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				minLength = 1, maxLength = ShippingAddress.MAX_COMMUNE) @Nullable String commune,
		@NotBlank @Size(max = ShippingAddress.MAX_REGION) @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				minLength = 1, maxLength = ShippingAddress.MAX_REGION) @Nullable String region,
		@NotBlank @Size(max = ShippingAddress.MAX_PHONE) @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				minLength = 1, maxLength = ShippingAddress.MAX_PHONE) @Nullable String phone) {

	/** Solo tras {@code @Valid}: los obligatorios están presentes. */
	ShippingAddress toAddress() {
		return new ShippingAddress(Objects.requireNonNull(recipient), Objects.requireNonNull(street), additionalInfo,
				Objects.requireNonNull(commune), Objects.requireNonNull(region), Objects.requireNonNull(phone));
	}

}
