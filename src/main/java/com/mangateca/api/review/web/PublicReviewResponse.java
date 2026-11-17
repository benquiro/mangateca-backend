package com.mangateca.api.review.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Reseña pública. {@code title}, {@code comment} y {@code editedAt} se omiten si no existen; nunca expone al autor más que su nombre. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PublicReviewResponse(UUID id, int rating, @Nullable String title, @Nullable String comment,
		String authorDisplayName, Instant createdAt, @Nullable Instant editedAt, boolean verifiedPurchase) {

}
