package com.mangateca.api.newsletter.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NewsletterSubscriptionRepository extends JpaRepository<NewsletterSubscription, UUID> {

	/** Fila del correo (ya en minúsculas), bloqueada: serializa las suscripciones simultáneas del mismo correo. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from NewsletterSubscription s where s.email = :email")
	Optional<NewsletterSubscription> findByEmailForUpdate(@Param("email") String email);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from NewsletterSubscription s where s.confirmationTokenHash = :hash")
	Optional<NewsletterSubscription> findByConfirmationTokenHashForUpdate(@Param("hash") String hash);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from NewsletterSubscription s where s.unsubscribeTokenHash = :hash")
	Optional<NewsletterSubscription> findByUnsubscribeTokenHashForUpdate(@Param("hash") String hash);

	/**
	 * Inserta una suscripción pendiente salvo que otra transacción acabe de crear la del mismo correo; así la carrera
	 * entre dos suscripciones simultáneas no aborta la transacción.
	 * @return 1 si insertó, 0 si el correo ya tenía fila
	 */
	@Modifying(flushAutomatically = true)
	@Query(nativeQuery = true, value = """
			INSERT INTO newsletter_subscriptions (id, email, status, confirmation_token_hash, confirmation_expires_at,
			                                      unsubscribe_token_hash, created_at)
			VALUES (:id, :email, 'PENDING', :confirmationHash, :expiresAt, :unsubscribeHash, :createdAt)
			ON CONFLICT (email) DO NOTHING""")
	int insertPendingIfAbsent(@Param("id") UUID id, @Param("email") String email,
			@Param("confirmationHash") String confirmationHash, @Param("expiresAt") Instant expiresAt,
			@Param("unsubscribeHash") String unsubscribeHash, @Param("createdAt") Instant createdAt);

	/** Suscripciones confirmadas, la confirmación más reciente primero (FR-023). */
	Page<NewsletterSubscription> findByStatusOrderByConfirmedAtDescIdAsc(NewsletterStatus status, Pageable pageable);

	/** Todas las suscripciones confirmadas para exportación CSV, de la más reciente a la más antigua. */
	List<NewsletterSubscription> findAllByStatusOrderByConfirmedAtDescIdAsc(NewsletterStatus status);

	/** Listado administrativo filtrable por estado y subcadena del correo. */
	@Query("""
			select s from NewsletterSubscription s
			where (:status is null or s.status = :status)
			and (:pattern is null or (s.email is not null and lower(s.email) like :pattern escape '\\'))
			order by coalesce(s.confirmedAt, s.unsubscribedAt, s.createdAt) desc, s.id asc""")
	Page<NewsletterSubscription> search(@Param("status") @Nullable NewsletterStatus status,
			@Param("pattern") @Nullable String pattern, Pageable pageable);

	long countByStatus(NewsletterStatus status);

	@Query("select count(s) from NewsletterSubscription s where s.confirmedAt is not null and s.confirmedAt >= :since")
	long countConfirmedSince(@Param("since") Instant since);

	@Query("""
			select count(s) from NewsletterSubscription s
			where s.status = com.mangateca.api.newsletter.domain.NewsletterStatus.UNSUBSCRIBED
			and s.unsubscribedAt is not null and s.unsubscribedAt >= :since""")
	long countUnsubscribedSince(@Param("since") Instant since);

	/** Borra las pendientes cuya credencial ya venció (FR-028a). */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from NewsletterSubscription s where s.status = :status and s.confirmationExpiresAt < :now")
	int deleteExpired(@Param("status") NewsletterStatus status, @Param("now") Instant now);

}
