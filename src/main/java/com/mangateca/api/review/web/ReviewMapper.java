package com.mangateca.api.review.web;

import com.mangateca.api.review.application.ModeratedReview;
import com.mangateca.api.review.application.MyReview;
import com.mangateca.api.review.application.PublicReview;
import com.mangateca.api.review.application.ReviewableProduct;
import org.mapstruct.Mapper;

/** Mapeo de las vistas de reseñas a sus DTO. */
@Mapper(componentModel = "spring")
public interface ReviewMapper {

	MyReviewResponse toResponse(MyReview review);

	PublicReviewResponse toResponse(PublicReview review);

	AdminReviewResponse toResponse(ModeratedReview review);

	ReviewableProductResponse toResponse(ReviewableProduct product);

}
