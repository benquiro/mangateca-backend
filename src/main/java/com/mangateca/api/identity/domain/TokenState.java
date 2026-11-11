package com.mangateca.api.identity.domain;

/** Proyeccion del estado de una cuenta que condiciona la validez de sus tokens de acceso. */
public record TokenState(boolean enabled, int tokenVersion) {}
