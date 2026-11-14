package com.mangateca.api.order.payment;

import com.mangateca.api.order.config.PaymentProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Firma de notificaciones de la pasarela con HMAC-SHA256 sobre el manifiesto de Mercado Pago (FR-021, R4).
 */
@Component
public class WebhookSigner {

	private static final String HMAC_ALGORITHM = "HmacSHA256";

	private static final HexFormat HEX = HexFormat.of();

	private final SecretKeySpec keySpec;

	@Autowired
	public WebhookSigner(PaymentProperties properties) {
		this(properties.webhookSecret());
	}

	public WebhookSigner(String webhookSecret) {
		Objects.requireNonNull(webhookSecret, "webhookSecret");
		this.keySpec = new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
	}

	public static String manifest(String dataId, String requestId, long ts) {
		return "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";";
	}

	public byte[] hmac(String dataId, String requestId, long ts) {
		try {
			Mac mac = Mac.getInstance(HMAC_ALGORITHM);
			mac.init(this.keySpec);
			return mac.doFinal(manifest(dataId, requestId, ts).getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("No se pudo firmar la notificación", ex);
		}
	}

	public String sign(String dataId, String requestId, long ts) {
		return "ts=" + ts + ",v1=" + HEX.formatHex(hmac(dataId, requestId, ts));
	}

}
