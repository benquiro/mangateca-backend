package com.mangateca.api.order.application.idempotency;

import com.mangateca.api.order.config.PaymentProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Huella irreversible del contenido del pago y clave de cobro determinista para la pasarela (FR-017, FR-018, R8).
 */
@Component
public class PaymentFingerprints {

	private static final String HMAC_ALGORITHM = "HmacSHA256";

	private static final byte[] DOMAIN_LABEL = "mangateca:payments:fingerprint".getBytes(StandardCharsets.UTF_8);

	private final SecretKeySpec fingerprintKey;

	@Autowired
	public PaymentFingerprints(PaymentProperties properties) {
		this(properties.fingerprintSecret());
	}

	public PaymentFingerprints(String fingerprintSecret) {
		Objects.requireNonNull(fingerprintSecret, "fingerprintSecret");
		SecretKeySpec masterKey = new SecretKeySpec(fingerprintSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
		byte[] derivedKey = hmac(masterKey, DOMAIN_LABEL);
		this.fingerprintKey = new SecretKeySpec(derivedKey, HMAC_ALGORITHM);
	}

	/** Huella HMAC-SHA256 de 32 bytes sobre {@code orderId || 0x00 || paymentToken} (FR-017). */
	public byte[] fingerprint(UUID orderId, String paymentToken) {
		Objects.requireNonNull(orderId, "orderId");
		Objects.requireNonNull(paymentToken, "paymentToken");
		byte[] orderBytes = orderId.toString().getBytes(StandardCharsets.UTF_8);
		byte[] tokenBytes = paymentToken.getBytes(StandardCharsets.UTF_8);
		byte[] payload = new byte[orderBytes.length + 1 + tokenBytes.length];
		System.arraycopy(orderBytes, 0, payload, 0, orderBytes.length);
		payload[orderBytes.length] = 0;
		System.arraycopy(tokenBytes, 0, payload, orderBytes.length + 1, tokenBytes.length);
		return hmac(this.fingerprintKey, payload);
	}

	/** Clave de cobro estable por cliente y clave de idempotencia del cliente (FR-018). */
	public String chargeKey(UUID customerId, String idempotencyKey) {
		Objects.requireNonNull(customerId, "customerId");
		Objects.requireNonNull(idempotencyKey, "idempotencyKey");
		byte[] input = (customerId + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8);
		return UUID.nameUUIDFromBytes(input).toString();
	}

	private static byte[] hmac(SecretKeySpec key, byte[] payload) {
		try {
			Mac mac = Mac.getInstance(HMAC_ALGORITHM);
			mac.init(key);
			return mac.doFinal(payload);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("No se pudo calcular HMAC-SHA256", ex);
		}
	}

}
