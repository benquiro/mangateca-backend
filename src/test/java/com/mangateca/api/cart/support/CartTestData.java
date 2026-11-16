package com.mangateca.api.cart.support;

import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.support.InventoryTestData;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Carritos y líneas de prueba insertados con JDBC, sin pasar por el servicio. */
@Component
public class CartTestData {

	private final JdbcClient jdbc;

	public CartTestData(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Borra todos los carritos; sus líneas caen por la cascada de V6. */
	public void clear() {
		jdbc.sql("DELETE FROM carts").update();
	}

	/** Crea un carrito vacío del cliente y devuelve su ID. */
	public UUID cart(UUID customerId) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO carts (id, customer_id, created_at, updated_at) VALUES (:id, :customerId, now(), now())")
			.param("id", id)
			.param("customerId", customerId)
			.update();
		return id;
	}

	public void line(UUID cartId, UUID productId, int quantity, int position) {
		jdbc.sql("""
				INSERT INTO cart_items (id, cart_id, product_id, quantity, position, added_at)
				VALUES (:id, :cartId, :productId, :quantity, :position, now())
				""")
			.param("id", UUID.randomUUID())
			.param("cartId", cartId)
			.param("productId", productId)
			.param("quantity", quantity)
			.param("position", position)
			.update();
	}

	/** Líneas del carrito del cliente ordenadas por {@code position}. */
	public List<Map<String, Object>> lines(UUID customerId) {
		return jdbc.sql("""
				SELECT i.* FROM cart_items i JOIN carts c ON c.id = i.cart_id
				WHERE c.customer_id = :customerId ORDER BY i.position
				""").param("customerId", customerId).query().listOfRows();
	}

	/** Crea un carrito de invitado vacío con la última actividad indicada; devuelve su ID. */
	public UUID guestCart(String tokenHash, java.time.Instant lastActivityAt) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO carts (id, guest_token_hash, created_at, updated_at, last_activity_at)
				VALUES (:id, :hash, :at, :at, :at)
				""").param("id", id).param("hash", tokenHash).param("at", java.sql.Timestamp.from(lastActivityAt)).update();
		return id;
	}

	public boolean hasGuestCart(String tokenHash) {
		return jdbc.sql("SELECT count(*) FROM carts WHERE guest_token_hash = :hash")
			.param("hash", tokenHash)
			.query(Long.class)
			.single() > 0;
	}

	public long countGuestCarts() {
		return jdbc.sql("SELECT count(*) FROM carts WHERE guest_token_hash IS NOT NULL").query(Long.class).single();
	}

	public boolean hasCart(UUID customerId) {
		return jdbc.sql("SELECT count(*) FROM carts WHERE customer_id = :customerId")
			.param("customerId", customerId)
			.query(Long.class)
			.single() > 0;
	}

	/** Crea un producto {@code PUBLISHED} con su editorial y su fila de stock; devuelve su ID. */
	public static UUID publishedProduct(CatalogTestData catalog, InventoryTestData inventory, String title, long price,
			int stock) {
		UUID publisherId = catalog.publisher("Editorial " + UUID.randomUUID());
		UUID productId = catalog.product(title, publisherId).status(PublicationStatus.PUBLISHED).price(price).insert();
		inventory.stock(productId, stock, 0);
		return productId;
	}

}
