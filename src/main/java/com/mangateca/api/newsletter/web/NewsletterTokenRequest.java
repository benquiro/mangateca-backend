package com.mangateca.api.newsletter.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Cuerpo de la confirmación y de la baja: la credencial del enlace del correo. */
public record NewsletterTokenRequest(@NotBlank @Size(max = 64, message = "la credencial no puede superar 64 caracteres") String token) {
}
