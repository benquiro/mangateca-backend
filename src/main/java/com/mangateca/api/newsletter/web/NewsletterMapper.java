package com.mangateca.api.newsletter.web;

import org.mapstruct.Mapper;

import com.mangateca.api.newsletter.domain.NewsletterSubscription;

/** Mapeo de la suscripción confirmada a su DTO. */
@Mapper(componentModel = "spring")
public interface NewsletterMapper {

	NewsletterSubscriptionResponse toResponse(NewsletterSubscription subscription);

}
