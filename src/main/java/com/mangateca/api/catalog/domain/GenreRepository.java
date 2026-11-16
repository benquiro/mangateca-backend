package com.mangateca.api.catalog.domain;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GenreRepository extends JpaRepository<Genre, UUID>, JpaSpecificationExecutor<Genre> {

	@Query(value = "select x from Genre x where exists (select 1 from Product p where x member of p.genres and p.status = com.mangateca.api.catalog.domain.PublicationStatus.PUBLISHED)",
			countQuery = "select count(x) from Genre x where exists (select 1 from Product p where x member of p.genres and p.status = com.mangateca.api.catalog.domain.PublicationStatus.PUBLISHED)")
	Page<Genre> findVisible(Pageable pageable);

	@Query("select count(x) > 0 from Genre x where function('catalog_normalize', x.name) = function('catalog_normalize', :name) and x.id <> :excludedId")
	boolean existsByNormalizedName(@Param("name") String name, @Param("excludedId") UUID excludedId);

}
