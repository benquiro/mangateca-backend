package com.mangateca.api.catalog.web;

import java.util.UUID;

import com.mangateca.api.catalog.domain.PublicationStatus;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Producto de una colección con su estado de publicación (los no publicados no se muestran al público)")
public record AdminCollectionProductResponse(UUID id, String title, PublicationStatus status, String coverUrl) {

}
