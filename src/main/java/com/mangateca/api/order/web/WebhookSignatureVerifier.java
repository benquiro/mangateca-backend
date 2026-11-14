package com.mangateca.api.order.web;

import com.mangateca.api.order.config.PaymentProperties;
import com.mangateca.api.order.payment.WebhookSigner;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Verifica la cabecera {@code x-signature} ({@code ts=<epoch ms>,v1=<hex>}), la ventana simétrica de 5 minutos y
 * la firma HMAC-SHA256 en tiempo constante (FR-021, FR-022, R4).
 */
@Component
public class WebhookSignatureVerifier {

	private static final Duration MAX_AGE = Duration.ofMinutes(5);

	private static final HexFormat HEX = HexFormat.of();

	private final WebhookSigner signer;

	private final Clock clock;

	@Autowired
	public WebhookSignatureVerifier(PaymentProperties properties, Clock clock) {
		this(properties.webhookSecret(), clock);
	}

	public WebhookSignatureVerifier(String webhookSecret, Clock clock) {
		this.signer = new WebhookSigner(webhookSecret);
		this.clock = Objects.requireNonNull(clock, "clock");
	}

	public boolean verify(@Nullable String signatureHeader, @Nullable String requestId, @Nullable String dataId) {
		if (isBlank(signatureHeader) || isBlank(requestId) || isBlank(dataId)) {
			return false;
		}
		@Nullable Long ts = null;
		@Nullable String v1Hex = null;
		for (String rawPart : signatureHeader.split(",", -1)) {
			String part = rawPart.trim();
			if (part.startsWith("ts=")) {
				if (ts != null) {
					return false;
				}
				try {
					ts = Long.parseLong(part.substring(3));
				}
				catch (NumberFormatException ex) {
					return false;
				}
			}
			else if (part.startsWith("v1=")) {
				if (v1Hex != null) {
					return false;
				}
				v1Hex = part.substring(3);
			}
		}
		if (ts == null || v1Hex == null || v1Hex.isEmpty()) {
			return false;
		}
		byte[] provided;
		try {
			provided = HEX.parseHex(v1Hex);
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
		if (provided.length != 32) {
			return false;
		}
		Duration skew = Duration.between(Instant.ofEpochMilli(ts), this.clock.instant()).abs();
		if (skew.compareTo(MAX_AGE) > 0) {
			return false;
		}
		byte[] expected = this.signer.hmac(dataId, requestId, ts);
		return MessageDigest.isEqual(expected, provided);
	}

	private static boolean isBlank(@Nullable String value) {
		return value == null || value.isBlank();
	}

}
