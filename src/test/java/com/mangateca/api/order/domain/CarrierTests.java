package com.mangateca.api.order.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** FR-010, research R6: enlaces de seguimiento para cada transportista admitido. */
class CarrierTests {

	@ParameterizedTest
	@EnumSource(Carrier.class)
	@DisplayName("trackingUrl genera una URI https válida con la guía sin codificar según research R6")
	void buildsHttpsTrackingUrlWithTrackingNumber(Carrier carrier) {
		TrackingNumber tracking = new TrackingNumber("AB-991234");
		String url = carrier.trackingUrl(tracking);
		String expected = switch (carrier) {
			case CHILEXPRESS -> "https://centrodeayuda.chilexpress.cl/seguimiento/AB-991234";
			case STARKEN -> "https://www.starken.cl/seguimiento?codigo=AB-991234";
			case CORREOS_CHILE -> "https://www.correos.cl/web/guest/seguimiento-en-linea?codigos=AB-991234";
			case BLUE_EXPRESS -> "https://www.blue.cl/seguimiento/?n_seguimiento=AB-991234";
		};

		assertThat(url).isEqualTo(expected);
		URI uri = URI.create(url);
		assertThat(uri.getScheme()).isEqualTo("https");
		assertThat(uri.getHost()).isNotBlank();
	}

}
