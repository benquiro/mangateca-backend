package com.mangateca.api.identity.application.password;

import com.mangateca.api.identity.domain.Email;
import com.mangateca.api.identity.domain.PasswordRecoveryToken;
import com.mangateca.api.identity.domain.PasswordRecoveryTokenRepository;
import com.mangateca.api.identity.domain.RefreshTokenRepository;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.mail.EmailSender;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.ErrorResponseException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recuperación de contraseña sin sesión (feature 012). La solicitud es neutra: nunca revela si la cuenta existe y
 * nunca registra el correo solicitado ni el token (FR-002, FR-018).
 */
@Service
public class PasswordRecoveryService {

  private static final int TOKEN_BYTES = 32;
  /** 32 bytes en Base64 URL sin relleno = 43 caracteres. */
  private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
  private static final Duration LIMIT_WINDOW = Duration.ofHours(1);

  private final UserRepository userRepository;
  private final PasswordRecoveryTokenRepository tokenRepository;
  private final RefreshTokenRepository refreshTokenRepository;
  private final PasswordEncoder passwordEncoder;
  private final RecoveryEmails emails;
  private final EmailSender emailSender;
  private final Clock clock;
  private final SecureRandom secureRandom = new SecureRandom();

  public PasswordRecoveryService(
      UserRepository userRepository,
      PasswordRecoveryTokenRepository tokenRepository,
      RefreshTokenRepository refreshTokenRepository,
      PasswordEncoder passwordEncoder,
      RecoveryEmails emails,
      EmailSender emailSender,
      Clock clock) {
    this.userRepository = userRepository;
    this.tokenRepository = tokenRepository;
    this.refreshTokenRepository = refreshTokenRepository;
    this.passwordEncoder = passwordEncoder;
    this.emails = emails;
    this.emailSender = emailSender;
    this.clock = clock;
  }

  /**
   * Emite un token y envía el enlace si la cuenta existe y está habilitada (la bloqueada temporalmente cuenta); en
   * cualquier otro caso termina sin efectos (FR-003, FR-007). La fila de la cuenta queda bloqueada: serializa
   * solicitudes simultáneas (research R10).
   */
  @Transactional
  public void request(String rawEmail) {
    Email email;
    try {
      email = new Email(rawEmail);
    } catch (IllegalArgumentException ex) {
      return;
    }
    User user = userRepository.findByEmailForUpdate(email.value()).orElse(null);
    if (user == null || !user.isEnabled()) {
      return;
    }
    Instant now = clock.instant();
    if (tokenRepository.countIssuedSince(user.getId(), now.minus(LIMIT_WINDOW))
        >= PasswordRecoveryToken.MAX_ISSUED_PER_HOUR) {
      return;
    }
    tokenRepository.invalidateLiveByUser(user.getId(), now);
    String plain = newPlainToken();
    tokenRepository.save(PasswordRecoveryToken.issue(user.getId(), sha256(plain), now));
    emailSender.send(emails.passwordRecovery(user.getEmail(), plain));
  }

  /**
   * Fija la contraseña nueva con un token vigente y lo consume. Todo fallo del token (formato, desconocido,
   * expirado, usado, invalidado o cuenta bloqueada por un administrador) produce el mismo error (FR-010). Orden de
   * bloqueo usuario → token, como la rotación del refresh token (research R12): el segundo uso concurrente espera
   * y ve el token consumido (FR-013).
   */
  @Transactional
  public void reset(String token, String newPassword) {
    if (!TOKEN_FORMAT.matcher(token).matches()) {
      throw new InvalidRecoveryTokenException();
    }
    byte[] tokenHash = sha256(token);
    UUID userId =
        tokenRepository
            .findUserIdByTokenHash(tokenHash)
            .orElseThrow(InvalidRecoveryTokenException::new);
    User user =
        userRepository.findByIdForUpdate(userId).orElseThrow(InvalidRecoveryTokenException::new);
    Instant now = clock.instant();
    PasswordRecoveryToken stored =
        tokenRepository
            .findByTokenHashForUpdate(tokenHash)
            .orElseThrow(InvalidRecoveryTokenException::new);
    if (!stored.isLive(now) || !user.isEnabled()) {
      throw new InvalidRecoveryTokenException();
    }
    if (!PasswordPolicy.isValid(newPassword)) {
      // defensa en profundidad: la validación del DTO ya lo rechaza antes de consumir el token
      throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
    }
    user.resetPassword(java.util.Objects.requireNonNull(passwordEncoder.encode(newPassword)), now);
    stored.consume(now);
    tokenRepository.invalidateLiveByUser(userId, now);
    refreshTokenRepository.revokeAllByUser(userId, now);
    emailSender.send(emails.passwordChanged(user.getEmail(), now));
  }

  private String newPlainToken() {
    byte[] random = new byte[TOKEN_BYTES];
    secureRandom.nextBytes(random);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
  }

  private static byte[] sha256(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 no disponible", e);
    }
  }
}
