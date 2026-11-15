package com.mangateca.api.identity.application.auth;

import com.mangateca.api.identity.Role;
import com.mangateca.api.identity.UserRegistered;
import com.mangateca.api.identity.application.password.PasswordPolicy;
import com.mangateca.api.identity.config.IdentityProperties;
import com.mangateca.api.identity.domain.Email;
import com.mangateca.api.identity.domain.User;
import com.mangateca.api.identity.domain.UserRepository;
import com.mangateca.api.platform.security.RateLimitDecision;
import com.mangateca.api.platform.security.SharedRateLimiter;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.ErrorResponseException;

@Service
public class AuthenticationService {

  static final String EMAIL_UNIQUE_CONSTRAINT = "users_email_lower_uk";
  static final String LOGIN_PAIR_SCOPE = "login-pair";

  private static final String DUMMY_PASSWORD = "dummy-password-for-timing-equalization";

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;
  private final AccessTokenIssuer accessTokenIssuer;
  private final RefreshTokenService refreshTokenService;
  private final Counter loginFailures;
  private final Counter lockouts;
  private final TransactionOperations txOps;
  private final IdentityProperties identityProperties;
  private final SharedRateLimiter rateLimiter;
  private final @Nullable JdbcClient jdbcClient;
  /** Hash del mismo codificador (algoritmo y coste reales), calculado una vez al construir. */
  private final String dummyHash;

  public AuthenticationService(
      UserRepository userRepository,
      PasswordEncoder passwordEncoder,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      AccessTokenIssuer accessTokenIssuer,
      RefreshTokenService refreshTokenService,
      MeterRegistry meterRegistry) {
    this(
        userRepository,
        passwordEncoder,
        eventPublisher,
        clock,
        accessTokenIssuer,
        refreshTokenService,
        meterRegistry,
        TransactionOperations.withoutTransaction(),
        defaultProperties(),
        SharedRateLimiter.inMemory(clock),
        null);
  }

  @Autowired
  public AuthenticationService(
      UserRepository userRepository,
      PasswordEncoder passwordEncoder,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      AccessTokenIssuer accessTokenIssuer,
      RefreshTokenService refreshTokenService,
      MeterRegistry meterRegistry,
      TransactionOperations txOps,
      IdentityProperties identityProperties,
      SharedRateLimiter rateLimiter,
      @Nullable JdbcClient jdbcClient) {
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
    this.accessTokenIssuer = accessTokenIssuer;
    this.refreshTokenService = refreshTokenService;
    this.loginFailures =
        Counter.builder("mangateca.auth.login.failures")
            .description("Inicios de sesion fallidos")
            .register(meterRegistry);
    this.lockouts =
        Counter.builder("mangateca.auth.lockouts")
            .description("Cuentas bloqueadas por intentos fallidos")
            .register(meterRegistry);
    this.txOps = txOps;
    this.identityProperties = identityProperties;
    this.rateLimiter = rateLimiter;
    this.jdbcClient = jdbcClient;
    this.dummyHash = Objects.requireNonNull(passwordEncoder.encode(DUMMY_PASSWORD));
  }

  private static IdentityProperties defaultProperties() {
    return new IdentityProperties(
        new IdentityProperties.Jwt("mangateca-api", null, null),
        Duration.ofMinutes(15),
        Duration.ofDays(7),
        new IdentityProperties.RefreshCookie("Strict"),
        new IdentityProperties.BootstrapAdmin(null, null));
  }

  /** Usuario actual; vacio si no existe o esta deshabilitado (FR-016). */
  @Transactional(readOnly = true)
  public Optional<User> me(UUID userId) {
    return userRepository.findById(userId).filter(User::isEnabled);
  }

  /**
   * Authenticates using email, password and caller IP without holding {@code FOR UPDATE} across
   * bcrypt verification (H10) and applying per-{@code (emailHash, clientIp)} throttling before the
   * database and password hash work (H11).
   */
  public IssuedTokens login(String email, String password, String clientIp) {
    Optional<Email> parsedEmail = parseEmail(email);
    String pairKey = normalizePairKey(parsedEmail, email, clientIp);
    IdentityProperties.Login loginProps = identityProperties.login();
    if (rateLimiter.checkWindow(
            LOGIN_PAIR_SCOPE,
            pairKey,
            loginProps.pairWindow(),
            loginProps.pairMaxFailedAttempts())
        instanceof RateLimitDecision.Rejected rejected) {
      throw new LoginRateLimitedException(rejected.retryAfterSeconds());
    }

    Optional<User> found = parsedEmail.flatMap(value -> userRepository.findByEmail(value.value()));
    Instant now = clock.instant();
    if (found.isEmpty() || !found.get().isEnabled() || found.get().isLocked(now)) {
      passwordEncoder.matches(password, dummyHash);
      loginFailures.increment();
      rateLimiter.consumeWindow(
          LOGIN_PAIR_SCOPE, pairKey, loginProps.pairWindow(), loginProps.pairMaxFailedAttempts());
      throw new InvalidCredentialsException();
    }

    User user = found.get();
    if (!passwordEncoder.matches(password, user.getPasswordHash())) {
      recordFailedLogin(user, now, loginProps.globalMaxFailedAttempts());
      loginFailures.increment();
      rateLimiter.consumeWindow(
          LOGIN_PAIR_SCOPE, pairKey, loginProps.pairWindow(), loginProps.pairMaxFailedAttempts());
      throw new InvalidCredentialsException();
    }

    String upgradedHash =
        passwordEncoder.upgradeEncoding(user.getPasswordHash())
            ? Objects.requireNonNull(passwordEncoder.encode(password))
            : null;

    IssuedTokens issued =
        Objects.requireNonNull(
            txOps.execute(
                status -> {
                  User target;
                  if (jdbcClient != null) {
                    target =
                        userRepository
                            .findByIdForUpdate(user.getId())
                            .filter(User::isEnabled)
                            .orElseThrow(InvalidCredentialsException::new);
                  } else {
                    target = userRepository.findByIdForUpdate(user.getId()).orElse(user);
                    if (!target.isEnabled()) {
                      throw new InvalidCredentialsException();
                    }
                  }
                  if (target.isLocked(now)) {
                    throw new InvalidCredentialsException();
                  }
                  if (upgradedHash != null) {
                    target.upgradePasswordHash(upgradedHash, now);
                  }
                  target.registerSuccessfulLogin(now);
                  AccessTokenIssuer.IssuedAccessToken access =
                      accessTokenIssuer.issue(
                          target.getId(), target.getRole(), target.getTokenVersion());
                  String refresh = refreshTokenService.issue(target.getId(), now);
                  return new IssuedTokens(access.value(), access.expiresIn(), refresh);
                }));
    rateLimiter.clearWindow(LOGIN_PAIR_SCOPE, pairKey);
    return issued;
  }

  private void recordFailedLogin(User user, Instant now, int globalMaxFailedAttempts) {
    Boolean lockedNow =
        txOps.execute(
            status -> {
              if (jdbcClient != null) {
                return jdbcClient
                    .sql(
                        """
                        UPDATE users
                        SET failed_login_attempts = CASE
                                WHEN locked_until IS NOT NULL AND locked_until <= CAST(:now AS timestamptz) THEN 1
                                ELSE failed_login_attempts + 1
                            END,
                            locked_until = CASE
                                WHEN (CASE
                                        WHEN locked_until IS NOT NULL AND locked_until <= CAST(:now AS timestamptz) THEN 1
                                        ELSE failed_login_attempts + 1
                                    END) >= :maxAttempts THEN CAST(:lockedUntil AS timestamptz)
                                ELSE CAST(NULL AS timestamptz)
                            END,
                            updated_at = CAST(:now AS timestamptz)
                        WHERE id = :id
                          AND enabled = TRUE
                          AND (locked_until IS NULL OR locked_until <= CAST(:now AS timestamptz))
                        RETURNING (locked_until IS NOT NULL)
                        """)
                    .param("now", Timestamp.from(now))
                    .param("lockedUntil", Timestamp.from(now.plus(User.LOCK_DURATION)))
                    .param("maxAttempts", globalMaxFailedAttempts)
                    .param("id", user.getId())
                    .query(Boolean.class)
                    .optional()
                    .orElse(Boolean.FALSE);
              }
              boolean wasLocked = user.isLocked(now);
              user.registerFailedLogin(now, globalMaxFailedAttempts);
              return Boolean.valueOf(!wasLocked && user.isLocked(now));
            });
    if (Boolean.TRUE.equals(lockedNow)) {
      lockouts.increment();
    }
  }

  private static Optional<Email> parseEmail(@Nullable String email) {
    if (email == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(new Email(email));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static String normalizePairKey(
      Optional<Email> parsedEmail, @Nullable String rawEmail, @Nullable String clientIp) {
    String emailKey =
        parsedEmail
            .map(Email::value)
            .orElseGet(() -> rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT));
    String ipKey = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
    return emailKey + "|" + ipKey;
  }

  /** Registra una cuenta nueva siempre con rol CUSTOMER. */
  @Transactional
  public User register(String email, String displayName, String password) {
    if (!PasswordPolicy.isValid(password)) {
      // defensa en profundidad: sin mensaje ni causa para no filtrar datos del cliente
      throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
    }
    User user;
    try {
      Email normalized = new Email(email);
      if (userRepository.existsByEmail(normalized.value())) {
        throw new EmailAlreadyInUseException();
      }
      user =
          User.register(
              normalized, displayName, passwordEncoder.encode(password), Role.CUSTOMER, clock);
    } catch (IllegalArgumentException e) {
      // sin causa ni mensaje: podrian contener datos del cliente
      throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
    }
    try {
      userRepository.saveAndFlush(user);
    } catch (DataIntegrityViolationException e) {
      if (violatesEmailUniqueIndex(e)) {
        throw new EmailAlreadyInUseException();
      }
      throw e;
    }
    eventPublisher.publishEvent(new UserRegistered(user.getId(), user.getRole(), clock.instant()));
    return user;
  }

  /** Inspecciona la cadena de causas sin leer mensajes (contienen el correo). */
  private static boolean violatesEmailUniqueIndex(DataIntegrityViolationException e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof ConstraintViolationException cve
          && EMAIL_UNIQUE_CONSTRAINT.equalsIgnoreCase(cve.getConstraintName())) {
        return true;
      }
      if (t.getCause() == t) {
        break;
      }
    }
    return false;
  }
}
