package com.mangateca.api.order.application.returns;

import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.domain.CommittedUnits;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.OrderRepository;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.ReturnReason;
import com.mangateca.api.order.domain.ReturnRequest;
import com.mangateca.api.order.domain.ReturnRequestRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El cliente solicita la devolución de líneas de una orden propia entregada (feature 034, US11, FR-025). La orden se
 * bloquea ({@code FOR UPDATE}) antes de comprobarla, así que dos solicitudes concurrentes sobre las mismas unidades se
 * serializan. Orden de comprobación: orden propia (404) → entregada (409 {@code order-not-delivered}) → plazo de 10
 * días desde la entrega (409 {@code return-window-closed}) → líneas y cantidades (400) → unidades libres (409
 * {@code return-units-unavailable}). El comentario de más de 1.000 caracteres lo rechaza antes la validación del cuerpo.
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class ReturnRequestService {

	/** Plazo para solicitar la devolución, contado desde la entrega (spec, supuestos). */
	public static final Duration RETURN_WINDOW = Duration.ofDays(10);

	private final OrderRepository orderRepository;

	private final ReturnRequestRepository returnRequestRepository;

	private final ReturnRequestViews views;

	private final Clock clock;

	public ReturnRequestService(OrderRepository orderRepository, ReturnRequestRepository returnRequestRepository,
			ReturnRequestViews views, Clock clock) {
		this.orderRepository = orderRepository;
		this.returnRequestRepository = returnRequestRepository;
		this.views = views;
		this.clock = clock;
	}

	/**
	 * Registra la solicitud en {@code PENDING}.
	 * @throws OrderNotFoundException si la orden no existe o es de otro cliente
	 * @throws OrderNotDeliveredException si la orden no está entregada
	 * @throws ReturnWindowClosedException si pasaron más de 10 días desde la entrega
	 * @throws InvalidReturnRequestException si una línea no es de la orden, se repite o pide más unidades que las compradas
	 * @throws ReturnUnitsUnavailableException si las unidades ya están en una solicitud no rechazada
	 */
	@Transactional
	public ReturnRequestView create(UUID customerId, UUID orderId, ReturnReason reason, @Nullable String comment,
			List<ReturnLineCommand> lines) {
		Order order = orderRepository.findCustomerOrderForUpdate(orderId, customerId)
			.orElseThrow(OrderNotFoundException::new);
		Instant now = clock.instant();
		if (order.getStatus() != OrderStatus.DELIVERED) {
			throw new OrderNotDeliveredException();
		}
		Instant deliveredAt = order.deliveredAt().orElseThrow(OrderNotDeliveredException::new);
		if (now.isAfter(deliveredAt.plus(RETURN_WINDOW))) {
			throw new ReturnWindowClosedException();
		}
		Map<UUID, OrderLine> orderLines = new HashMap<>();
		order.getLines().forEach(line -> orderLines.put(line.getId(), line));
		Map<UUID, Integer> requested = validatedQuantities(lines, orderLines);
		Map<UUID, Long> committed = new HashMap<>();
		for (CommittedUnits units : returnRequestRepository.findCommittedUnits(orderId)) {
			committed.put(units.orderLineId(), units.quantity());
		}
		requested.forEach((lineId, quantity) -> {
			long available = orderLines.get(lineId).getQuantity() - committed.getOrDefault(lineId, 0L);
			if (quantity > available) {
				throw new ReturnUnitsUnavailableException();
			}
		});
		ReturnRequest request = ReturnRequest.request(order, reason, comment, requested, now);
		returnRequestRepository.save(request);
		return ReturnRequestView.of(request, orderLines);
	}

	private static Map<UUID, Integer> validatedQuantities(List<ReturnLineCommand> lines,
			Map<UUID, OrderLine> orderLines) {
		Map<UUID, Integer> quantities = new LinkedHashMap<>();
		List<InvalidReturnRequestException.FieldError> errors = new ArrayList<>();
		for (int i = 0; i < lines.size(); i++) {
			ReturnLineCommand line = lines.get(i);
			OrderLine orderLine = orderLines.get(line.orderLineId());
			if (orderLine == null) {
				errors.add(new InvalidReturnRequestException.FieldError("lines[" + i + "].orderLineId",
						"La línea no pertenece a la orden."));
			}
			else if (quantities.containsKey(line.orderLineId())) {
				errors.add(new InvalidReturnRequestException.FieldError("lines[" + i + "].orderLineId",
						"La línea está repetida."));
			}
			else if (line.quantity() < 1 || line.quantity() > orderLine.getQuantity()) {
				errors.add(new InvalidReturnRequestException.FieldError("lines[" + i + "].quantity",
						"La cantidad debe estar entre 1 y la comprada."));
			}
			else {
				quantities.put(line.orderLineId(), line.quantity());
			}
		}
		if (!errors.isEmpty()) {
			throw new InvalidReturnRequestException(errors);
		}
		return quantities;
	}

}
