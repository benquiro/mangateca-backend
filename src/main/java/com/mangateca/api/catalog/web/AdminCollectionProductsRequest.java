package com.mangateca.api.catalog.web;

import java.util.List;
import java.util.UUID;

import org.hibernate.validator.constraints.UniqueElements;
import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.Collection;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Lista completa y ordenada de productos de una colección: hasta 50, sin repetidos. */
public record AdminCollectionProductsRequest(
		@Schema(description = "Ids de producto en el orden de la colección (hasta 50, sin repetidos); `[]` la vacía")
		@NotNull(message = "productIds es obligatorio")
		@Size(max = Collection.MAX_PRODUCTS, message = "Una colección admite hasta 50 productos")
		@UniqueElements(message = "No puede haber productos repetidos") @Nullable List<@NotNull UUID> productIds) {

}
