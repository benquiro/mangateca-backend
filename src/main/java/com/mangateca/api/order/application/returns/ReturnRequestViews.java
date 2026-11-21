package com.mangateca.api.order.application.returns;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.identity.UserDisplayNames;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.ReturnRequest;
import com.mangateca.api.order.domain.ReturnRequestLine;
import com.mangateca.api.order.domain.ReturnRequestRepository;
import com.mangateca.api.order.domain.ReturnRequestRepository.ReturnOrderMetadata;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** Resuelve las líneas y metadatos de orden/cliente de varias solicitudes por lote (sin N+1). */
@Component
public class ReturnRequestViews {

	private final ReturnRequestRepository repository;

	private final UserDisplayNames userDisplayNames;

	private final CatalogProducts catalogProducts;

	public ReturnRequestViews(ReturnRequestRepository repository, UserDisplayNames userDisplayNames,
			CatalogProducts catalogProducts) {
		this.repository = repository;
		this.userDisplayNames = userDisplayNames;
		this.catalogProducts = catalogProducts;
	}

	public List<ReturnRequestView> of(List<ReturnRequest> requests) {
		return buildViews(requests, true);
	}

	public ReturnRequestView of(ReturnRequest request) {
		return of(List.of(request)).get(0);
	}

	/** Vistas para el cliente propietario: omiten datos del actor administrador y del bloque {@code customer}. */
	public List<ReturnRequestView> ofForCustomer(List<ReturnRequest> requests) {
		return buildViews(requests, false);
	}

	public ReturnRequestView ofForCustomer(ReturnRequest request) {
		return ofForCustomer(List.of(request)).get(0);
	}

	private List<ReturnRequestView> buildViews(List<ReturnRequest> requests, boolean includeAdminDetails) {
		if (requests.isEmpty()) {
			return List.of();
		}
		Set<UUID> lineIds = requests.stream()
			.flatMap(request -> request.getLines().stream())
			.map(ReturnRequestLine::getOrderLineId)
			.collect(Collectors.toSet());
		Map<UUID, OrderLine> orderLines = new HashMap<>();
		if (!lineIds.isEmpty()) {
			repository.findOrderLines(lineIds).forEach(line -> orderLines.put(line.getId(), line));
		}
		Set<UUID> orderIds = requests.stream().map(ReturnRequest::getOrderId).collect(Collectors.toSet());
		Map<UUID, ReturnOrderMetadata> metadataByOrder = new HashMap<>();
		repository.findOrderMetadata(orderIds).forEach(meta -> metadataByOrder.put(meta.getOrderId(), meta));
		Map<UUID, String> displayNames = Map.of();
		if (includeAdminDetails) {
			Set<UUID> customerIds = requests.stream().map(ReturnRequest::getCustomerId).collect(Collectors.toSet());
			if (!customerIds.isEmpty()) {
				displayNames = userDisplayNames.findByIds(customerIds);
			}
		}
		Map<UUID, String> resolvedNames = displayNames;
		Map<UUID, String> covers = catalogProducts.findCoverUrlsById(
				orderLines.values().stream().map(OrderLine::getProductId).collect(Collectors.toSet()));
		return requests.stream().map(request -> {
			@Nullable ReturnOrderMetadata meta = metadataByOrder.get(request.getOrderId());
			ReturnRequestView.@Nullable Customer customer = null;
			@Nullable Instant deliveredAt = null;
			if (meta != null) {
				deliveredAt = meta.getDeliveredAt();
				if (includeAdminDetails) {
					String displayName = resolvedNames.get(meta.getCustomerId());
					String resolvedName = (displayName != null && !displayName.isBlank()
							&& !"__test_token_user__".equals(displayName)) ? displayName : meta.getRecipientName();
					customer = new ReturnRequestView.Customer(meta.getCustomerId(), resolvedName,
							meta.getCustomerEmail());
				}
			}
			return ReturnRequestView.of(request, orderLines, customer, deliveredAt, includeAdminDetails)
				.withCoverUrls(covers);
		}).toList();
	}

}
