package com.mangateca.api.catalog.domain;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CollectionProductRepository extends JpaRepository<CollectionProduct, CollectionProduct.Key> {

	/** Ids de todos los productos de la colección (cualquier estado), en el orden fijado. */
	@Query("select cp.productId from CollectionProduct cp where cp.collectionId = :collectionId order by cp.position")
	List<UUID> findProductIdsInOrder(@Param("collectionId") UUID collectionId);

	/** Ids de los productos publicados de la colección, en el orden fijado: los retirados se filtran al leer. */
	@Query("select cp.productId from CollectionProduct cp join Product p on p.id = cp.productId "
			+ "where cp.collectionId = :collectionId and p.status = com.mangateca.api.catalog.domain.PublicationStatus.PUBLISHED "
			+ "order by cp.position")
	List<UUID> findPublishedProductIdsInOrder(@Param("collectionId") UUID collectionId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from CollectionProduct cp where cp.collectionId = :collectionId")
	void deleteAllByCollectionId(@Param("collectionId") UUID collectionId);

}
