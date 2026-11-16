package com.mangateca.api.catalog.domain;

import java.io.Serializable;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Producto de una colección en una posición explícita (0..49); no repetido dentro de la colección. */
@Entity
@Table(name = "collection_products")
@IdClass(CollectionProduct.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CollectionProduct {

	@Id
	@Column(name = "collection_id", nullable = false, updatable = false)
	private UUID collectionId;

	@Id
	@Column(name = "product_id", nullable = false, updatable = false)
	private UUID productId;

	@Column(name = "position", nullable = false)
	private short position;

	public CollectionProduct(UUID collectionId, UUID productId, int position) {
		this.collectionId = collectionId;
		this.productId = productId;
		this.position = (short) Math.toIntExact(position);
	}

	/** Clave compuesta {@code (collection_id, product_id)}. */
	public record Key(UUID collectionId, UUID productId) implements Serializable {

	}

}
