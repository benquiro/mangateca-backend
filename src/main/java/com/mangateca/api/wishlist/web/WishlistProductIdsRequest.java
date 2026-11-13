package com.mangateca.api.wishlist.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;

/** Productos cuya pertenencia a la lista se consulta: de 1 a 100 IDs (R11). */
@ParameterObject
public record WishlistProductIdsRequest(
		@NotNull @Size(min = 1, max = 100, message = "debe tener entre 1 y 100 elementos") List<UUID> productId) {

}
