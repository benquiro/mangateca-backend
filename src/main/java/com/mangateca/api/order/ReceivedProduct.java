package com.mangateca.api.order;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * API pública del módulo {@code order}, consumida por {@code review}: un producto que el cliente recibió y el instante
 * de su entrega más reciente.
 */
public record ReceivedProduct(UUID productId, Instant lastDeliveredAt) {

	public ReceivedProduct {
		Objects.requireNonNull(productId, "productId");
		Objects.requireNonNull(lastDeliveredAt, "lastDeliveredAt");
	}

}
