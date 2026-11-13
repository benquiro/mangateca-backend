package com.mangateca.api.wishlist.web;

import java.util.List;
import java.util.UUID;

/** Productos del conjunto consultado que están en la lista del cliente. */
public record WishlistProductIdsResponse(List<UUID> productIds) {

}
