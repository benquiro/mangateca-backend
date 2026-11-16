package com.mangateca.api.catalog.domain;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductImageRepository extends JpaRepository<ProductImage, ProductImage.Key> {

	/** Galería del producto en el orden fijado: una sola consulta por id. */
	List<ProductImage> findByProductIdOrderByPosition(UUID productId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from ProductImage i where i.productId = :productId")
	void deleteAllByProductId(@Param("productId") UUID productId);

}
