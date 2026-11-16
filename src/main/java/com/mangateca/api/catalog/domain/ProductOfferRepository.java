package com.mangateca.api.catalog.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductOfferRepository extends JpaRepository<ProductOffer, UUID> {

	/** Todas las ofertas del producto (pasadas, vigentes y futuras), por inicio. */
	List<ProductOffer> findByProductIdOrderByStartsAtAscIdAsc(UUID productId);

	/** Ofertas que aún no terminaron en {@code now} (vigentes y futuras) de los productos dados. */
	@Query("select o from ProductOffer o where o.productId in :productIds and o.endsAt > :now order by o.productId, o.startsAt")
	List<ProductOffer> findNotEndedByProductIdIn(@Param("productIds") Collection<UUID> productIds,
			@Param("now") Instant now);

	/** Ofertas vigentes en {@code now} de los productos dados. */
	@Query("select o from ProductOffer o where o.productId in :productIds and o.startsAt <= :now and o.endsAt > :now")
	List<ProductOffer> findActiveByProductIdIn(@Param("productIds") Collection<UUID> productIds,
			@Param("now") Instant now);

	/** Hay otra oferta del producto cuyo periodo se solapa con {@code [startsAt, endsAt)}. */
	@Query("select count(o) > 0 from ProductOffer o where o.productId = :productId and o.id <> :excludedId and o.startsAt < :endsAt and o.endsAt > :startsAt")
	boolean existsOverlapping(@Param("productId") UUID productId, @Param("excludedId") UUID excludedId,
			@Param("startsAt") Instant startsAt, @Param("endsAt") Instant endsAt);

}
