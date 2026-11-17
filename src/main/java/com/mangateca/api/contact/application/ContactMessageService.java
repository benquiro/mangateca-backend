package com.mangateca.api.contact.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.contact.domain.ContactMessage;
import com.mangateca.api.contact.domain.ContactMessageRepository;
import com.mangateca.api.contact.domain.ContactMessageStatus;
import com.mangateca.api.contact.domain.ContactSubject;
import com.mangateca.api.order.CustomerPurchases;

/** Envío del formulario de contacto y retención de los mensajes (feature 034, US10, research R15; puntos 5 y 6). */
@Service
public class ContactMessageService {

	/** Meses que se conserva un mensaje desde su creación (FR-028a). */
	static final int RETENTION_MONTHS = 24;

	private final ContactMessageRepository repository;

	private final CustomerPurchases customerPurchases;

	private final CatalogProducts catalogProducts;

	private final Clock clock;

	ContactMessageService(ContactMessageRepository repository, CustomerPurchases customerPurchases,
			CatalogProducts catalogProducts, Clock clock) {
		this.repository = repository;
		this.customerPurchases = customerPurchases;
		this.catalogProducts = catalogProducts;
		this.clock = clock;
	}

	/** Recibo de envío (real o descartado por campo trampa). */
	public record Receipt(UUID id, ContactMessageStatus status, Instant createdAt) {
	}

	/**
	 * Registra el mensaje como {@code PENDING}; si {@code website} viene relleno lo descarta sin persistir pero
	 * devolviendo un recibo {@code PENDING}. Si hay usuario autenticado y {@code orderId} presente, verifica que el
	 * pedido le pertenezca; sin sesión descarta {@code orderId}. Un {@code productId} que no existe se rechaza.
	 */
	@Transactional
	public Receipt send(String name, String email, ContactSubject subject, String message, @Nullable UUID orderId,
			@Nullable UUID productId, @Nullable UUID customerId, @Nullable String website) {
		Instant now = this.clock.instant();
		if (website != null && !website.isBlank()) {
			return new Receipt(UUID.randomUUID(), ContactMessageStatus.PENDING, now);
		}
		if (customerId != null && orderId != null && !this.customerPurchases.ownsOrder(customerId, orderId)) {
			throw new InvalidContactOrderException();
		}
		if (productId != null && this.catalogProducts.findAllById(List.of(productId)).isEmpty()) {
			throw new InvalidContactProductException();
		}
		// Sin sesión no hay pedidos que verificar: se descarta la referencia en vez de guardar una que nadie comprobó.
		UUID verifiedOrderId = customerId != null ? orderId : null;
		ContactMessage saved = this.repository
			.save(ContactMessage.receive(name, email, subject, message, verifiedOrderId, productId, customerId, now));
		return new Receipt(saved.getId(), saved.getStatus(), saved.getCreatedAt());
	}

	/** Borra los mensajes de más de 24 meses, atendidos o no (limpieza diaria, FR-028a). */
	@Transactional
	public int purgeExpired() {
		Instant cutoff = this.clock.instant().atZone(ZoneOffset.UTC).minusMonths(RETENTION_MONTHS).toInstant();
		return this.repository.deleteCreatedBefore(cutoff);
	}

}
