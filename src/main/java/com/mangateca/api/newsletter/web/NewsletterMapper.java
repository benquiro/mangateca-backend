package com.mangateca.api.newsletter.web;

import com.mangateca.api.newsletter.application.NewsletterSummary;
import com.mangateca.api.newsletter.domain.NewsletterStatus;
import com.mangateca.api.newsletter.domain.NewsletterSubscription;
import org.mapstruct.Mapper;

/** Mapeo de suscripciones y resumen del boletín a DTOs administrativos. */
@Mapper(componentModel = "spring")
public interface NewsletterMapper {

	NewsletterSubscriptionResponse toResponse(NewsletterSubscription subscription);

	NewsletterSummaryResponse toResponse(NewsletterSummary summary);

	default NewsletterAdminStatus map(NewsletterStatus status) {
		return NewsletterAdminStatus.fromDomainStatus(status);
	}

}
