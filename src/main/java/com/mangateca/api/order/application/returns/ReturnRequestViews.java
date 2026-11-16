package com.mangateca.api.order.application.returns;

import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.ReturnRequest;
import com.mangateca.api.order.domain.ReturnRequestLine;
import com.mangateca.api.order.domain.ReturnRequestRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Resuelve las líneas de varias solicitudes con una sola consulta de líneas de orden (sin N+1). */
@Component
public class ReturnRequestViews {

	private final ReturnRequestRepository repository;

	public ReturnRequestViews(ReturnRequestRepository repository) {
		this.repository = repository;
	}

	public List<ReturnRequestView> of(List<ReturnRequest> requests) {
		Set<UUID> lineIds = requests.stream()
			.flatMap(request -> request.getLines().stream())
			.map(ReturnRequestLine::getOrderLineId)
			.collect(Collectors.toSet());
		Map<UUID, OrderLine> orderLines = new HashMap<>();
		if (!lineIds.isEmpty()) {
			repository.findOrderLines(lineIds).forEach(line -> orderLines.put(line.getId(), line));
		}
		return requests.stream().map(request -> ReturnRequestView.of(request, orderLines)).toList();
	}

	public ReturnRequestView of(ReturnRequest request) {
		return of(List.of(request)).get(0);
	}

}
