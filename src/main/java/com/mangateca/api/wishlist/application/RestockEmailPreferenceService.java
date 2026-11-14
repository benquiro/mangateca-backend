package com.mangateca.api.wishlist.application;

import com.mangateca.api.wishlist.domain.RestockEmailPreference;
import com.mangateca.api.wishlist.domain.RestockEmailPreferenceRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Preferencia de correo de reposición del cliente autenticado (feature 012, FR-028): sin fila equivale a activada. */
@Service
@Transactional
@PreAuthorize("hasRole('CUSTOMER')")
public class RestockEmailPreferenceService {

	private final RestockEmailPreferenceRepository preferences;

	private final Clock clock;

	public RestockEmailPreferenceService(RestockEmailPreferenceRepository preferences, Clock clock) {
		this.preferences = preferences;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public boolean isEnabled(UUID customerId) {
		return this.preferences.findById(customerId).map(RestockEmailPreference::isEnabled).orElse(true);
	}

	/** Fija la preferencia (upsert idempotente) y devuelve el estado resultante. */
	public boolean update(UUID customerId, boolean enabled) {
		this.preferences.upsert(customerId, enabled, this.clock.instant());
		return enabled;
	}

}
