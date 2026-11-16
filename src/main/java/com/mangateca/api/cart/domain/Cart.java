package com.mangateca.api.cart.domain;

import com.mangateca.api.cart.domain.CartRuleViolation.CartFull;
import com.mangateca.api.cart.domain.CartRuleViolation.InsufficientStock;
import com.mangateca.api.cart.domain.CartRuleViolation.LineNotFound;
import com.mangateca.api.cart.domain.CartRuleViolation.LineQuantityExceeded;
import com.mangateca.api.cart.domain.CartRuleViolation.OutOfStock;
import com.mangateca.api.cart.domain.MergeResult.AdjustedLine;
import com.mangateca.api.cart.domain.MergeResult.Reason;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * Carrito de un cliente o de un invitado (agregado; feature 034 R12). Las reglas de cantidad, stock y número de líneas viven aquí; el stock vigente y la
 * publicación los aporta la capa de aplicación (data-model §2, research R7).
 */
@Entity
@Table(name = "carts")
@Getter
public class Cart {

	/** Máximo de unidades por línea (FR-007). */
	public static final int MAX_LINE_QUANTITY = 10;

	/** Máximo de productos distintos (FR-007). */
	public static final int MAX_LINES = 50;

	/** Un carrito de invitado sin escrituras durante este plazo se trata como inexistente (FR-019). */
	public static final Duration GUEST_TTL = Duration.ofDays(30);

	@Id
	private UUID id;

	/** Dueño cliente; nulo en un carrito de invitado (exactamente uno de {@code customerId} y el hash). */
	@Column(name = "customer_id", updatable = false)
	private @Nullable UUID customerId;

	/** SHA-256 de la credencial de invitado; nulo en un carrito de cliente. */
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "guest_token_hash", updatable = false, length = 64)
	private @Nullable String guestTokenHash;

	/** Creación y cada escritura; solo la usa la caducidad de un carrito de invitado. */
	@Column(name = "last_activity_at", nullable = false)
	private Instant lastActivityAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Getter(AccessLevel.NONE)
	@OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("position")
	private List<CartItem> items = new ArrayList<>();

	protected Cart() {
		// JPA
	}

	private Cart(@Nullable UUID customerId, @Nullable String guestTokenHash, Instant now) {
		this.id = UUID.randomUUID();
		this.customerId = customerId;
		this.guestTokenHash = guestTokenHash;
		this.createdAt = now;
		touch(now);
	}

	/**
	 * Carrito vacío en memoria de un cliente. En producción la fila nace con {@code CartRepository.insertIfAbsent}
	 * (research R5).
	 */
	public static Cart forCustomer(UUID customerId, Instant now) {
		return new Cart(customerId, null, now);
	}

	/** Carrito vacío en memoria de un invitado, identificado por el SHA-256 de su credencial. */
	public static Cart forGuest(String guestTokenHash, Instant now) {
		return new Cart(null, guestTokenHash, now);
	}

	/** {@code true} si el carrito pertenece a un invitado y su última escritura es de hace 30 días o más. */
	public boolean isExpiredAt(Instant now) {
		return guestTokenHash != null && !lastActivityAt.plus(GUEST_TTL).isAfter(now);
	}

	/** Líneas en el orden del primer agregado; la lista no es modificable. */
	public List<CartItem> getItems() {
		return Collections.unmodifiableList(items);
	}

	/**
	 * Agrega unidades de un producto: suma sobre su línea o crea una al final. Comprueba, en orden, la cantidad
	 * resultante (1..{@value #MAX_LINE_QUANTITY}), el stock (agotado y luego insuficiente) y el máximo de líneas. Un
	 * rechazo no modifica nada.
	 */
	public void add(UUID productId, int quantity, int stock, Instant now) {
		@Nullable CartItem existing = find(productId);
		long resulting = (long) (existing == null ? 0 : existing.getQuantity()) + quantity;
		if (quantity < 1 || resulting > MAX_LINE_QUANTITY) {
			throw new LineQuantityExceeded();
		}
		if (stock <= 0) {
			throw new OutOfStock();
		}
		if (resulting > stock) {
			throw new InsufficientStock();
		}
		if (existing == null) {
			if (items.size() >= MAX_LINES) {
				throw new CartFull();
			}
			items.add(CartItem.create(this, productId, quantity, nextPosition(), now));
		}
		else {
			existing.increase(quantity);
		}
		touch(now);
	}

	/**
	 * Fija la cantidad de una línea existente. Reducirla siempre se acepta; si no se reduce y supera el stock se
	 * rechaza como agotado (stock 0) o stock insuficiente (FR-012).
	 */
	public void changeQuantity(UUID productId, int quantity, int stock, Instant now) {
		CartItem item = require(productId);
		if (quantity < 1 || quantity > MAX_LINE_QUANTITY) {
			throw new LineQuantityExceeded();
		}
		if (quantity >= item.getQuantity() && quantity > stock) {
			throw stock <= 0 ? new OutOfStock() : new InsufficientStock();
		}
		item.changeTo(quantity);
		touch(now);
	}

	/** Quita la línea del producto en cualquier estado; las posiciones de las demás no cambian. */
	public void remove(UUID productId, Instant now) {
		items.remove(require(productId));
		touch(now);
	}

	/** Quita todas las líneas; el carrito sigue existiendo. */
	public void clear(Instant now) {
		if (items.isEmpty()) {
			return;
		}
		items.clear();
		touch(now);
	}

	/**
	 * Absorbe las líneas de un carrito de invitado (research R12): suma por producto, recorta a
	 * {@code min(10, stock)} sin bajar nunca la cantidad que el cliente ya tenía, omite los productos sin stock o no
	 * vendibles (ausentes del mapa) y las líneas nuevas que superarían las {@value #MAX_LINES}. No modifica al invitado.
	 *
	 * @param guest carrito de invitado, ya bloqueado por quien llama
	 * @param stock unidades vigentes por producto; un producto no publicado no figura
	 */
	public MergeResult absorb(Cart guest, Map<UUID, Integer> stock, Instant now) {
		List<AdjustedLine> adjusted = new ArrayList<>();
		for (CartItem line : guest.items) {
			UUID productId = line.getProductId();
			int available = stock.getOrDefault(productId, 0);
			@Nullable CartItem existing = find(productId);
			int current = existing == null ? 0 : existing.getQuantity();
			int requested = current + line.getQuantity();
			if (available <= 0) {
				adjusted.add(new AdjustedLine(productId, requested, current, Reason.UNAVAILABLE));
				continue;
			}
			if (existing == null && items.size() >= MAX_LINES) {
				adjusted.add(new AdjustedLine(productId, requested, 0, Reason.CART_FULL));
				continue;
			}
			int resulting = Math.max(current, Math.min(requested, Math.min(MAX_LINE_QUANTITY, available)));
			if (existing == null) {
				items.add(CartItem.create(this, productId, resulting, nextPosition(), now));
			}
			else if (resulting != current) {
				existing.changeTo(resulting);
			}
			if (resulting < requested) {
				adjusted.add(new AdjustedLine(productId, requested, resulting,
						available < MAX_LINE_QUANTITY ? Reason.STOCK : Reason.LINE_MAXIMUM));
			}
		}
		touch(now);
		return new MergeResult(adjusted);
	}

	private void touch(Instant now) {
		this.updatedAt = now;
		this.lastActivityAt = now;
	}

	private @Nullable CartItem find(UUID productId) {
		for (CartItem item : items) {
			if (item.getProductId().equals(productId)) {
				return item;
			}
		}
		return null;
	}

	private CartItem require(UUID productId) {
		CartItem item = find(productId);
		if (item == null) {
			throw new LineNotFound();
		}
		return item;
	}

	/**
	 * Máximo + 1 sobre las líneas presentes: no rellena huecos intermedios, pero si se quitó la última línea su número
	 * puede repetirse. El orden visible no cambia (V6 no guarda una marca máxima por carrito).
	 */
	private int nextPosition() {
		return items.stream().mapToInt(CartItem::getPosition).max().orElse(0) + 1;
	}

}
