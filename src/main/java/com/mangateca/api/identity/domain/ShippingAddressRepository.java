package com.mangateca.api.identity.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShippingAddressRepository extends JpaRepository<ShippingAddress, UUID> {

  /** Libreta completa del usuario (como maximo 10) para construir {@link AddressBook}. */
  List<ShippingAddress> findAllByUserId(UUID userId);

  /** Direccion propia; la de otro usuario se comporta como inexistente (FR-013). */
  Optional<ShippingAddress> findByIdAndUserId(UUID id, UUID userId);

  /**
   * Predeterminada primero y el resto de la mas reciente a la mas antigua (R7). El orden es fijo:
   * el {@code Sort} del {@code Pageable} se ignora.
   */
  @Query(
      value =
          "select a from ShippingAddress a where a.userId = :userId"
              + " order by a.isDefault desc, a.createdAt desc, a.id desc",
      countQuery = "select count(a) from ShippingAddress a where a.userId = :userId")
  Page<ShippingAddress> findPageByUserId(@Param("userId") UUID userId, Pageable pageable);
}
