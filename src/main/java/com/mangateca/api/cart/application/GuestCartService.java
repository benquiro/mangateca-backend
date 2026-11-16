package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.Cart;
import com.mangateca.api.cart.domain.CartRepository;
import com.mangateca.api.cart.domain.GuestCartToken;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Carrito de un invitado identificado por su credencial opaca (feature 034, US7, research R12). Reutiliza las reglas de
 * {@link CartLines} (cantidad, stock, líneas); una credencial inventada, caducada o ya fusionada responde siempre el
 * mismo 404 (FR-028). Las lecturas no escriben, así que no renuevan el plazo de caducidad.
 */
@Service
public class GuestCartService {

	private final CartRepository cartRepository;

	private final CartLines lines;

	private final CartSummarizer summarizer;

	private final Clock clock;

	public GuestCartService(CartRepository cartRepository, CartLines lines, CartSummarizer summarizer,
			Clock clock) {
		this.cartRepository = cartRepository;
		this.lines = lines;
		this.summarizer = summarizer;
		this.clock = clock;
	}

	/**
	 * Crea el carrito con una primera línea opcional. Producto inexistente o no publicado → 404 y un rechazo de la
	 * línea (cantidad, stock) revierte también la creación.
	 */
	@Transactional
	public GuestCartCreated create(@Nullable AddCartItemCommand firstLine) {
		if (firstLine != null) {
			this.lines.requirePublished(firstLine.productId());
		}
		Instant now = this.clock.instant();
		GuestCartToken token = GuestCartToken.generate();
		this.cartRepository.insertGuest(UUID.randomUUID(), token.hash(), now);
		Cart cart = locked(token.value());
		CartSummary summary = firstLine == null ? this.summarizer.summarize(cart)
				: this.lines.add(cart, firstLine, now);
		return new GuestCartCreated(token.value(), summary);
	}

	/** Carrito de la credencial; sin escritura, no renueva la caducidad. */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public CartSummary get(String token) {
		Cart cart = this.cartRepository.findWithItemsByGuestTokenHash(GuestCartToken.hash(token))
			.filter(found -> !found.isExpiredAt(this.clock.instant()))
			.orElseThrow(CartNotFoundException::new);
		return this.summarizer.summarize(cart);
	}

	@Transactional
	public CartSummary add(String token, AddCartItemCommand command) {
		this.lines.requirePublished(command.productId());
		return this.lines.add(locked(token), command, this.clock.instant());
	}

	@Transactional
	public CartSummary changeQuantity(String token, UUID productId, int quantity) {
		return this.lines.changeQuantity(locked(token), productId, quantity);
	}

	@Transactional
	public CartSummary remove(String token, UUID productId) {
		return this.lines.remove(locked(token), productId);
	}

	@Transactional
	public CartSummary clear(String token) {
		Cart cart = locked(token);
		cart.clear(this.clock.instant());
		return this.summarizer.summarize(cart);
	}

	/** Carrito bloqueado de la credencial; inexistente o caducado (aunque la limpieza no haya pasado) → 404. */
	private Cart locked(String token) {
		return this.cartRepository.findByGuestTokenHashForUpdate(GuestCartToken.hash(token))
			.filter(found -> !found.isExpiredAt(this.clock.instant()))
			.orElseThrow(CartNotFoundException::new);
	}

}
