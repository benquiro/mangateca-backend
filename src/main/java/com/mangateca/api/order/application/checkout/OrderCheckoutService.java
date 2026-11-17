package com.mangateca.api.order.application.checkout;

import com.mangateca.api.cart.CartCheckout;
import com.mangateca.api.cart.CartCheckoutItem;
import com.mangateca.api.cart.ShippingPolicy;
import com.mangateca.api.cart.ShippingQuote;
import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.ProductSaleInfo;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.inventory.InventoryReservations;
import com.mangateca.api.inventory.ReservationResult;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderLineCovers;
import com.mangateca.api.order.application.OrderMetrics;
import com.mangateca.api.order.application.checkout.UnpurchasableLine.LineStatus;
import com.mangateca.api.order.domain.Order;
import com.mangateca.api.order.domain.OrderLine;
import com.mangateca.api.order.domain.OrderRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Crea la orden desde el carrito del cliente (US1). Vaciar el carrito, apartar el stock y guardar la orden ocurren en una
 * sola transacción: cualquier rechazo la revierte completa y deja carrito y stock intactos (research R5). Nunca registra
 * el correo ni la dirección.
 */
@Service
@PreAuthorize("hasRole('CUSTOMER')")
public class OrderCheckoutService {

	private final CartCheckout cartCheckout;

	private final CatalogProducts catalogProducts;

	private final InventoryReservations inventoryReservations;

	private final OrderRepository orderRepository;

	private final Clock clock;

	private final OrderMetrics metrics;

	private final ShippingPolicy shippingPolicy;

	private final OrderLineCovers lineCovers;

	public OrderCheckoutService(CartCheckout cartCheckout, CatalogProducts catalogProducts,
			InventoryReservations inventoryReservations, OrderRepository orderRepository, Clock clock,
			OrderMetrics metrics, ShippingPolicy shippingPolicy, OrderLineCovers lineCovers) {
		this.lineCovers = lineCovers;
		this.cartCheckout = cartCheckout;
		this.catalogProducts = catalogProducts;
		this.inventoryReservations = inventoryReservations;
		this.orderRepository = orderRepository;
		this.clock = clock;
		this.metrics = metrics;
		this.shippingPolicy = shippingPolicy;
	}

	/**
	 * Convierte el carrito en una orden {@code PENDING_PAYMENT} con los precios y títulos vigentes, en el orden del
	 * carrito.
	 * @throws CartEmptyException si el carrito no tiene líneas
	 * @throws CartNotPurchasableException si alguna línea no está publicada o no alcanza el stock
	 * @throws OrderTotalChangedException si el total vigente difiere de {@code expectedTotal}
	 */
	@Transactional
	public OrderDetail place(PlaceOrderCommand command) {
		UUID orderId = UUID.randomUUID();
		List<CartCheckoutItem> items = cartCheckout.drain(command.customerId());
		if (items.isEmpty()) {
			throw new CartEmptyException();
		}

		Map<UUID, ProductSaleInfo> products = catalogProducts
			.findSaleInfoById(items.stream().map(CartCheckoutItem::productId).toList())
			.stream()
			.collect(Collectors.toMap(ProductSaleInfo::id, Function.identity()));

		Map<UUID, LineStatus> problems = new HashMap<>();
		Map<UUID, Integer> reservable = new LinkedHashMap<>();
		for (CartCheckoutItem item : items) {
			ProductSaleInfo product = products.get(item.productId());
			if (product == null || product.status() != ProductStatus.PUBLISHED) {
				problems.put(item.productId(), LineStatus.UNAVAILABLE);
			}
			else {
				reservable.put(item.productId(), item.quantity());
			}
		}
		if (inventoryReservations.reserve(orderId, reservable) instanceof ReservationResult.Shortage shortage) {
			shortage.outOfStock().forEach(id -> problems.put(id, LineStatus.OUT_OF_STOCK));
			shortage.insufficient().forEach(id -> problems.put(id, LineStatus.INSUFFICIENT_STOCK));
		}
		if (!problems.isEmpty()) {
			throw new CartNotPurchasableException(items.stream()
				.filter(item -> problems.containsKey(item.productId()))
				.map(item -> new UnpurchasableLine(item.productId(),
						Objects.requireNonNull(problems.get(item.productId()))))
				.toList());
		}

		List<OrderLine> lines = new ArrayList<>(items.size());
		Money productsSubtotal = Money.zero();
		for (CartCheckoutItem item : items) {
			ProductSaleInfo product = Objects.requireNonNull(products.get(item.productId()));
			OrderLine line = OrderLine.of(item.productId(), product.title(), new Money(product.price()),
					item.quantity());
			lines.add(line);
			productsSubtotal = productsSubtotal.plus(line.getSubtotal());
		}
		ShippingQuote quote = shippingPolicy.quote(productsSubtotal.amount());
		if (Money.nonNegative(quote.payableTotal()).compareTo(command.expectedTotal()) != 0) {
			throw new OrderTotalChangedException();
		}

		Order order = Order.place(orderId, command.customerId(), command.customerEmail(), command.address(), lines,
				Money.nonNegative(quote.shippingCost()), clock.instant());
		orderRepository.save(order);
		metrics.orderPlaced();
		return lineCovers.apply(OrderDetail.of(order));
	}

}
