package com.mangateca.api.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

/**
 * Direccion de la libreta de un usuario. La marca de predeterminada solo la cambia {@link
 * AddressBook}, que mantiene la invariante sobre el conjunto (R6).
 */
@Entity
@Table(name = "shipping_addresses")
@Getter
public class ShippingAddress implements Persistable<UUID> {

  @Id
  private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "recipient", nullable = false, length = AddressDetails.MAX_RECIPIENT)
  private String recipient;

  @Column(name = "phone", nullable = false, length = 16)
  private String phone;

  @Column(name = "street", nullable = false, length = AddressDetails.MAX_STREET)
  private String street;

  @Column(name = "complement", length = AddressDetails.MAX_COMPLEMENT)
  private @Nullable String complement;

  @Column(name = "commune", nullable = false, length = AddressDetails.MAX_COMMUNE)
  private String commune;

  @Enumerated(EnumType.STRING)
  @Column(name = "region", nullable = false, length = 2)
  private ChileanRegion region;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "postal_code", length = 7)
  private @Nullable String postalCode;

  @Column(name = "is_default", nullable = false)
  private boolean isDefault;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** Verdadero hasta que se inserta o se carga: evita el {@code SELECT} previo de {@code merge}. */
  @Transient
  @Getter(AccessLevel.NONE)
  private boolean newAddress = true;

  protected ShippingAddress() {
    // requerido por JPA; los campos los asigna el proveedor
  }

  private ShippingAddress(UUID userId, AddressDetails details, Instant now) {
    this.id = UUID.randomUUID();
    this.userId = userId;
    this.isDefault = false;
    this.createdAt = now;
    apply(details, now);
  }

  /** Direccion nueva, no predeterminada; {@link AddressBook} decide la marca. */
  public static ShippingAddress create(UUID userId, AddressDetails details, Instant now) {
    if (userId == null || details == null || now == null) {
      throw new IllegalArgumentException("Address data must not be null");
    }
    return new ShippingAddress(userId, details, now);
  }

  /** Reemplazo completo de los datos; no toca la marca de predeterminada. */
  public void replaceDetails(AddressDetails details, Instant now) {
    if (details == null || now == null) {
      throw new IllegalArgumentException("Address data must not be null");
    }
    apply(details, now);
  }

  public AddressDetails details() {
    return new AddressDetails(
        recipient, new PhoneNumber(phone), street, complement, commune, region, postalCode);
  }

  void markDefault(Instant now) {
    this.isDefault = true;
    this.updatedAt = now;
  }

  void unmarkDefault(Instant now) {
    this.isDefault = false;
    this.updatedAt = now;
  }

  @Override
  public boolean isNew() {
    return newAddress;
  }

  @PostPersist
  @PostLoad
  void markNotNew() {
    this.newAddress = false;
  }

  private void apply(AddressDetails details, Instant now) {
    this.recipient = details.recipient();
    this.phone = details.phone().value();
    this.street = details.street();
    this.complement = details.complement();
    this.commune = details.commune();
    this.region = details.region();
    this.postalCode = details.postalCode();
    this.updatedAt = now;
  }

  /** No expone los datos: son personales y no deben llegar a los logs. */
  @Override
  public String toString() {
    return "ShippingAddress[id=" + id + "]";
  }
}
