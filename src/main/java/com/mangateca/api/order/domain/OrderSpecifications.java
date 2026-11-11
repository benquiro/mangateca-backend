package com.mangateca.api.order.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Predicados del listado administrativo (research R8): solo se combinan con {@code and} los filtros presentes. El
 * fragmento del correo se compara sin distinguir mayúsculas y con {@code %}, {@code _} y {@code \} escapados, así se
 * busca literal.
 */
public final class OrderSpecifications {

	private static final char ESCAPE = '\\';

	private OrderSpecifications() {
	}

	public static Specification<Order> of(Set<OrderStatus> statuses, @Nullable String customer,
			@Nullable Instant createdFrom, @Nullable Instant createdToExclusive) {
		List<Specification<Order>> filters = new ArrayList<>();
		if (!statuses.isEmpty()) {
			filters.add(statusIn(statuses));
		}
		if (customer != null) {
			filters.add(customerEmailContains(customer));
		}
		if (createdFrom != null) {
			filters.add(createdAtFrom(createdFrom));
		}
		if (createdToExclusive != null) {
			filters.add(createdAtBefore(createdToExclusive));
		}
		return Specification.allOf(filters);
	}

	static Specification<Order> statusIn(Set<OrderStatus> statuses) {
		return (root, query, cb) -> root.get("status").in(statuses);
	}

	static Specification<Order> customerEmailContains(String fragment) {
		String pattern = "%" + escape(fragment.toLowerCase(Locale.ROOT)) + "%";
		return (root, query, cb) -> cb.like(cb.lower(root.get("customerEmail")), pattern, ESCAPE);
	}

	static Specification<Order> createdAtFrom(Instant from) {
		return (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), from);
	}

	static Specification<Order> createdAtBefore(Instant toExclusive) {
		return (root, query, cb) -> cb.lessThan(root.get("createdAt"), toExclusive);
	}

	private static String escape(String text) {
		return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

}
