package com.mangateca.api.newsletter.web;

import com.mangateca.api.newsletter.domain.NewsletterStatus;

/** Estado visible de una suscripción al boletín en la API administrativa (punto 15). */
public enum NewsletterAdminStatus {
	PENDING,
	ACTIVE,
	UNSUBSCRIBED;

	public NewsletterStatus toDomainStatus() {
		return switch (this) {
			case PENDING -> NewsletterStatus.PENDING;
			case ACTIVE -> NewsletterStatus.CONFIRMED;
			case UNSUBSCRIBED -> NewsletterStatus.UNSUBSCRIBED;
		};
	}

	public static NewsletterAdminStatus fromDomainStatus(NewsletterStatus status) {
		return switch (status) {
			case PENDING -> PENDING;
			case CONFIRMED -> ACTIVE;
			case UNSUBSCRIBED -> UNSUBSCRIBED;
		};
	}
}
