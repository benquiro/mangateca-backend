package com.mangateca.api.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChileanRegionTests {

  @Test
  @DisplayName("FR-007 / data-model §3: 16 regiones y CODES es la union de sus codigos en orden")
  void shouldExposeAllCodesInOrder() {
    assertThat(ChileanRegion.values()).hasSize(16);
    assertThat(ChileanRegion.CODES)
        .isEqualTo(
            Arrays.stream(ChileanRegion.values())
                .map(ChileanRegion::name)
                .collect(Collectors.joining("|")));
  }

  @Test
  @DisplayName("data-model §3: cada region tiene un nombre visible no vacio")
  void shouldHaveDisplayNames() {
    assertThat(ChileanRegion.values())
        .allSatisfy(region -> assertThat(region.displayName()).isNotBlank());
  }
}
