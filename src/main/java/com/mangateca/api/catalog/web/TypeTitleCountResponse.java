package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.domain.ProductType;

/** Títulos publicados de un tipo. */
public record TypeTitleCountResponse(ProductType type, long titleCount) {
}
