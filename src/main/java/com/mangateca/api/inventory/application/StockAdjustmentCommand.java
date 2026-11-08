package com.mangateca.api.inventory.application;

import com.mangateca.api.inventory.domain.AdjustmentReason;
import com.mangateca.api.inventory.domain.AdminRef;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Ajuste pedido por un administrador sobre la versión {@code version} del stock. */
public record StockAdjustmentCommand(UUID productId, int delta, AdjustmentReason reason, @Nullable String note,
		long version, AdminRef by) {
}
