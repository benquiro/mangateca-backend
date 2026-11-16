package com.mangateca.api.newsletter.application;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.newsletter.domain.NewsletterStatus;
import com.mangateca.api.newsletter.domain.NewsletterSubscription;
import com.mangateca.api.newsletter.domain.NewsletterSubscriptionRepository;

/** Listado de administración del boletín (FR-023): solo las suscripciones confirmadas. */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class NewsletterAdminService {

	private final NewsletterSubscriptionRepository repository;

	NewsletterAdminService(NewsletterSubscriptionRepository repository) {
		this.repository = repository;
	}

	/** Confirmadas, la confirmación más reciente primero. */
	@Transactional(readOnly = true)
	public Page<NewsletterSubscription> listConfirmed(Pageable pageable) {
		return this.repository.findByStatusOrderByConfirmedAtDescIdAsc(NewsletterStatus.CONFIRMED, pageable);
	}

}
