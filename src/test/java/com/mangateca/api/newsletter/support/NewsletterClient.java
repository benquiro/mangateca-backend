package com.mangateca.api.newsletter.support;

import jakarta.mail.internet.MimeMessage;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.mail.support.RecordingMailSender;

/** Llamadas HTTP a las operaciones del boletín y lectura de los enlaces de los correos, para los IT de la US9. */
public final class NewsletterClient {

	public static final String SUBSCRIBE_URI = "/api/v1/newsletter-subscriptions";

	public static final String CONFIRM_URI = "/api/v1/newsletter-subscription-confirmations";

	public static final String UNSUBSCRIBE_URI = "/api/v1/newsletter-unsubscriptions";

	public static final String ADMIN_URI = "/api/v1/admin/newsletter-subscriptions";

	private static final Pattern CONFIRM_LINK = Pattern.compile("(\\S*/newsletter/confirm#token=([A-Za-z0-9_-]+))");

	private static final Pattern UNSUBSCRIBE_LINK = Pattern
		.compile("(\\S*/newsletter/unsubscribe#token=([A-Za-z0-9_-]+))");

	private final RestTestClient client;

	public NewsletterClient(RestTestClient client) {
		this.client = client;
	}

	public EntityExchangeResult<String> subscribe(String email) {
		return post(SUBSCRIBE_URI, "{\"email\":\"" + email + "\"}");
	}

	public EntityExchangeResult<String> confirm(String token) {
		return post(CONFIRM_URI, "{\"token\":\"" + token + "\"}");
	}

	public EntityExchangeResult<String> unsubscribe(String token) {
		return post(UNSUBSCRIBE_URI, "{\"token\":\"" + token + "\"}");
	}

	public EntityExchangeResult<String> post(String uri, String body) {
		return this.client.method(HttpMethod.POST)
			.uri(uri)
			.contentType(MediaType.APPLICATION_JSON)
			.body(body)
			.exchange()
			.returnResult(String.class);
	}

	public EntityExchangeResult<String> list(@Nullable String bearer, String query) {
		return get(bearer, ADMIN_URI + query);
	}

	public EntityExchangeResult<String> summary(@Nullable String bearer) {
		return get(bearer, ADMIN_URI + "/summary");
	}

	public EntityExchangeResult<String> export(@Nullable String bearer) {
		return get(bearer, ADMIN_URI + "/export");
	}

	private EntityExchangeResult<String> get(@Nullable String bearer, String uri) {
		RestTestClient.RequestHeadersSpec<?> request = this.client.get().uri(uri);
		if (bearer != null) {
			request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
		}
		return request.exchange().returnResult(String.class);
	}

	/** Credencial de confirmación del correo (parte de texto). */
	public static String confirmationToken(MimeMessage message) {
		return group(CONFIRM_LINK, RecordingMailSender.text(message));
	}

	/** Credencial de baja del correo (parte de texto). */
	public static String unsubscribeToken(MimeMessage message) {
		return group(UNSUBSCRIBE_LINK, RecordingMailSender.text(message));
	}

	private static String group(Pattern pattern, String text) {
		Matcher matcher = pattern.matcher(text);
		if (!matcher.find()) {
			throw new AssertionError("El correo no contiene el enlace esperado: " + pattern);
		}
		return matcher.group(2);
	}

}
