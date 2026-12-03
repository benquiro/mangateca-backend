package com.mangateca.api.mail.support;

import jakarta.mail.internet.MimeMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.awaitility.Awaitility;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * {@code JavaMailSender} de prueba (frontera de I/O, research R16): registra cada {@link MimeMessage} en lugar de
 * abrir una conexión SMTP y puede forzar un fallo. Es un bean compartido por el contexto en caché: cada IT que
 * afirma correos llama a {@link #clear()} en su {@code @BeforeEach}.
 */
public class RecordingMailSender extends JavaMailSenderImpl {

  /** Mensaje que simula el de una excepción real de Jakarta Mail: incluye una dirección (PII). */
  public static final String FAILURE_MESSAGE = "550 rejected recipient secret-person@example.org";

  private final List<MimeMessage> sent = new CopyOnWriteArrayList<>();
  private final AtomicReference<RuntimeException> nextFailure = new AtomicReference<>();
  private final AtomicBoolean failAlways = new AtomicBoolean();

  @Override
  protected void doSend(MimeMessage[] mimeMessages, Object[] originalMessages) {
    RuntimeException failure = nextFailure.getAndSet(null);
    if (failure != null) {
      throw failure;
    }
    if (failAlways.get()) {
      throw new MailSendException(FAILURE_MESSAGE);
    }
    for (MimeMessage message : mimeMessages) {
      try {
        message.saveChanges(); // como el transporte real: fija Content-Type y cabeceras antes de entregar
      } catch (jakarta.mail.MessagingException e) {
        throw new MailSendException("saveChanges falló", e);
      }
    }
    sent.addAll(List.of(mimeMessages));
  }

  /** El siguiente envío lanza esta excepción (una sola vez). */
  public void failNext(RuntimeException failure) {
    nextFailure.set(failure);
  }

  /** Mientras esté activo, todo envío falla con {@link #FAILURE_MESSAGE}. */
  public void failAlways(boolean value) {
    failAlways.set(value);
  }

  public List<MimeMessage> messages() {
    return new ArrayList<>(sent);
  }

  public void clear() {
    sent.clear();
    nextFailure.set(null);
    failAlways.set(false);
  }

  /** Espera (Awaitility, sin {@code Thread.sleep}) a que haya al menos {@code count} mensajes y los devuelve. */
  public List<MimeMessage> awaitMessages(int count) {
    Awaitility.await()
        .pollDelay(java.time.Duration.ZERO)
        .atMost(java.time.Duration.ofSeconds(10))
        .until(() -> sent.size() >= count);
    return messages();
  }

  /** Mensajes recibidos por {@code recipient} (comparación sin distinguir mayúsculas). */
  public List<MimeMessage> messagesTo(String recipient) {
    return messages().stream().filter(sentTo(recipient)).toList();
  }

  private static Predicate<MimeMessage> sentTo(String recipient) {
    return message -> {
      try {
        return java.util.Arrays.stream(message.getAllRecipients())
            .anyMatch(a -> a.toString().equalsIgnoreCase(recipient));
      } catch (jakarta.mail.MessagingException e) {
        throw new IllegalStateException(e);
      }
    };
  }

  /** Parte {@code text/plain} del mensaje. */
  public static String text(MimeMessage message) {
    return part(message, "text/plain");
  }

  /** Parte {@code text/html} del mensaje. */
  public static String html(MimeMessage message) {
    return part(message, "text/html");
  }

  private static String part(MimeMessage message, String mimeType) {
    try {
      return find(message, mimeType);
    } catch (java.io.IOException | jakarta.mail.MessagingException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String find(jakarta.mail.Part part, String mimeType)
      throws java.io.IOException, jakarta.mail.MessagingException {
    if (part.isMimeType("multipart/*")) {
      jakarta.mail.Multipart multipart = (jakarta.mail.Multipart) part.getContent();
      for (int i = 0; i < multipart.getCount(); i++) {
        String found = find(multipart.getBodyPart(i), mimeType);
        if (!found.isEmpty()) {
          return found;
        }
      }
      return "";
    }
    return part.isMimeType(mimeType) ? (String) part.getContent() : "";
  }
}
