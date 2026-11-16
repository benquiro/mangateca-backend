package com.mangateca.api.cart.application;

import com.mangateca.api.cart.domain.MergeResult;

/**
 * Resultado de fusionar un carrito de invitado en el del cliente.
 *
 * @param cart carrito del cliente tras la fusión
 * @param result líneas recortadas u omitidas
 */
public record MergeOutcome(CartSummary cart, MergeResult result) {
}
