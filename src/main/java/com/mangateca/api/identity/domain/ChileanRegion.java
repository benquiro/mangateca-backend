package com.mangateca.api.identity.domain;

/** Regiones de Chile con su codigo ISO 3166-2:CL sin el prefijo {@code CL-}. */
public enum ChileanRegion {
  AP("Arica y Parinacota"),
  TA("Tarapacá"),
  AN("Antofagasta"),
  AT("Atacama"),
  CO("Coquimbo"),
  VS("Valparaíso"),
  RM("Metropolitana de Santiago"),
  LI("Libertador General Bernardo O'Higgins"),
  ML("Maule"),
  NB("Ñuble"),
  BI("Biobío"),
  AR("La Araucanía"),
  LR("Los Ríos"),
  LL("Los Lagos"),
  AI("Aysén del General Carlos Ibáñez del Campo"),
  MA("Magallanes y de la Antártica Chilena");

  /** Codigos validos unidos con {@code |}; constante de compilacion para {@code @Pattern}. */
  public static final String CODES = "AP|TA|AN|AT|CO|VS|RM|LI|ML|NB|BI|AR|LR|LL|AI|MA";

  private final String displayName;

  ChileanRegion(String displayName) {
    this.displayName = displayName;
  }

  public String displayName() {
    return displayName;
  }
}
