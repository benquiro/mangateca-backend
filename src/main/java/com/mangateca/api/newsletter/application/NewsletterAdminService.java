package com.mangateca.api.newsletter.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.newsletter.domain.NewsletterStatus;
import com.mangateca.api.newsletter.domain.NewsletterSubscription;
import com.mangateca.api.newsletter.domain.NewsletterSubscriptionRepository;

/** Listado, resumen y exportación de suscripciones del boletín en administración (puntos 15–18). */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class NewsletterAdminService {

	private final NewsletterSubscriptionRepository repository;

	private final Clock clock;

	NewsletterAdminService(NewsletterSubscriptionRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/** Confirmadas, la confirmación más reciente primero. */
	@Transactional(readOnly = true)
	public Page<NewsletterSubscription> listConfirmed(Pageable pageable) {
		return this.repository.findByStatusOrderByConfirmedAtDescIdAsc(NewsletterStatus.CONFIRMED, pageable);
	}

	/** Listado filtrable por estado y subcadena de correo. */
	@Transactional(readOnly = true)
	public Page<NewsletterSubscription> list(@Nullable NewsletterStatus status, @Nullable String q, Pageable pageable) {
		@Nullable String pattern = normalizeSearchPattern(q);
		return this.repository.search(status, pattern, pageable);
	}

	/** Resumen: activos actuales, altas confirmadas y bajas de los últimos 30 días. */
	@Transactional(readOnly = true)
	public NewsletterSummary summary() {
		Instant since = this.clock.instant().minus(30, ChronoUnit.DAYS);
		return new NewsletterSummary(this.repository.countByStatus(NewsletterStatus.CONFIRMED),
				this.repository.countConfirmedSince(since), this.repository.countUnsubscribedSince(since));
	}

	/** Suscripciones activas para exportación CSV. */
	@Transactional(readOnly = true)
	public List<NewsletterSubscription> exportActive() {
		return this.repository.findAllByStatusOrderByConfirmedAtDescIdAsc(NewsletterStatus.CONFIRMED);
	}

	private static @Nullable String normalizeSearchPattern(@Nullable String q) {
		if (q == null) {
			return null;
		}
		String stripped = q.strip().toLowerCase(Locale.ROOT);
		if (stripped.isEmpty()) {
			return null;
		}
		String escaped = stripped.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		return "%" + escaped + "%";
	}

}
