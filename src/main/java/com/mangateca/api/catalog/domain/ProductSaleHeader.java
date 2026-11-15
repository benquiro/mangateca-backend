package com.mangateca.api.catalog.domain;

import com.mangateca.api.catalog.Money;
import java.util.UUID;

/** Proyección de solo lectura con los datos de venta de un producto, sin relaciones; interna de {@code catalog}. */
public record ProductSaleHeader(UUID id, String title, String coverUrl, Money price, PublicationStatus status) {

}
