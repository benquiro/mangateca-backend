package com.mangateca.api.order.application;

import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.OrderStatus;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Cambio de estado administrativo (data-model §5): el autor sale siempre del token (FR-015). */
public sealed interface AdminStatusChangeCommand
		permits AdminStatusChangeCommand.Advance, AdminStatusChangeCommand.Cancel {

	UUID orderId();

	AdminActor by();

	/** Avance del despacho a {@code SHIPPED} o {@code DELIVERED}, con nota opcional (sin recortar aún). */
	record Advance(UUID orderId, OrderStatus target, @Nullable String note, AdminActor by)
			implements AdminStatusChangeCommand {
	}

	/**
	 * Cancelación con nota obligatoria. {@code expectedStatus} ({@code PENDING_PAYMENT} o {@code PAID}) es el estado
	 * que el administrador vio al decidir (research R3).
	 */
	record Cancel(UUID orderId, OrderStatus expectedStatus, String note, AdminActor by)
			implements AdminStatusChangeCommand {

		public Cancel {
			if (expectedStatus != OrderStatus.PENDING_PAYMENT && expectedStatus != OrderStatus.PAID) {
				throw new IllegalArgumentException("expectedStatus debe ser PENDING_PAYMENT o PAID");
			}
		}

	}

}
