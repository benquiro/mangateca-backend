package com.mangateca.api.catalog.domain;

import java.util.Collection;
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

	/** Productos de cada colección, de cualquier estado, en una sola consulta. */
	@Query("select cp.collectionId as collectionId, count(cp) as total from CollectionProduct cp "
			+ "where cp.collectionId in :ids group by cp.collectionId")
	List<ProductTotal> countByCollectionIds(@Param("ids") Collection<UUID> ids);

	/** Las primeras {@code limit} portadas de cada colección, en el orden fijado y en una sola consulta. */
	@Query(nativeQuery = true, value = """
			SELECT t.collection_id AS collectionId, t.cover_url AS coverUrl
			FROM (SELECT cp.collection_id, p.cover_url, cp.position,
			             row_number() OVER (PARTITION BY cp.collection_id ORDER BY cp.position) AS rn
			      FROM collection_products cp JOIN products p ON p.id = cp.product_id
			      WHERE cp.collection_id IN (:ids)) t
			WHERE t.rn <= :limit
			ORDER BY t.collection_id, t.position""")
	List<LeadCover> findLeadCovers(@Param("ids") Collection<UUID> ids, @Param("limit") int limit);

	interface ProductTotal {

		UUID getCollectionId();

		long getTotal();

	}

	interface LeadCover {

		UUID getCollectionId();

		String getCoverUrl();

	}

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from CollectionProduct cp where cp.collectionId = :collectionId")
	void deleteAllByCollectionId(@Param("collectionId") UUID collectionId);

}
