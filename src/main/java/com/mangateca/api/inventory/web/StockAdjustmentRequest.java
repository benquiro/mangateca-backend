package com.mangateca.api.inventory.web;

import com.mangateca.api.inventory.application.StockAdjustmentCommand;
import com.mangateca.api.inventory.domain.AdjustmentReason;
import com.mangateca.api.inventory.domain.AdminRef;
import com.mangateca.api.inventory.domain.StockMovement;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Cuerpo de un ajuste de stock. {@code reason} es {@code String} para que un motivo desconocido dé 400 con detalle
 * en {@code errors} (research R16).
 */
@ValidStockAdjustment
public record StockAdjustmentRequest(
		@Schema(description = "Distinto de 0; signo compatible con reason.", minimum = "-100000", maximum = "100000",
				requiredMode = Schema.RequiredMode.REQUIRED)
		@NotNull(message = "delta es obligatorio") Integer delta,
		@Schema(description = "Un valor desconocido => 400 con errors en reason.",
				allowableValues = { "RESTOCK", "CORRECTION", "LOSS" }, requiredMode = Schema.RequiredMode.REQUIRED)
		@NotNull(message = "reason es obligatorio")
		@Pattern(regexp = "RESTOCK|CORRECTION|LOSS", message = "reason debe ser RESTOCK, CORRECTION o LOSS")
		String reason,
		@Schema(description = "Opcional; se recortan los espacios externos y una nota vacía se guarda como nula.",
				maxLength = 500, nullable = true)
		@Nullable String note,
		@Schema(description = "Versión vigente del stock (0 si nunca se ajustó).", minimum = "0",
				requiredMode = Schema.RequiredMode.REQUIRED)
		@NotNull(message = "version es obligatorio")
		@PositiveOrZero(message = "version debe ser mayor o igual que 0") Long version) {

	/** Comando ya validado; la nota llega recortada. */
	public StockAdjustmentCommand toCommand(UUID productId, AdminRef by) {
		return new StockAdjustmentCommand(productId, delta, AdjustmentReason.valueOf(reason),
				StockMovement.normalizeNote(note), version, by);
	}

}
