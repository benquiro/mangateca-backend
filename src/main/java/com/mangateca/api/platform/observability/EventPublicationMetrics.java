package com.mangateca.api.platform.observability;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Metricas de publicaciones de eventos: pendientes, antiguedad de la mas vieja y completadas por tipo. Las
 * <em>gauges</em> leen valores en memoria que {@link #refresh()} actualiza cada 30 s, de modo que un
 * <em>scrape</em> nunca consulta la base de datos.
 * <p>
 * {@code mangateca.events.completed} cuenta, como {@code mangateca.events.published}, solo lo ocurrido desde
 * el arranque: las publicaciones completadas antes no se suman. Cada refresco relee las completadas en los
 * ultimos {@link #OVERLAP} respecto de la mas reciente vista y descarta por {@code id} las ya contadas, asi
 * una completada que se confirma tarde con una fecha anterior a la marca tambien cuenta, y ninguna cuenta
 * dos veces.
 */
@Component
class EventPublicationMetrics {

	private static final Logger log = LoggerFactory.getLogger(EventPublicationMetrics.class);

	/**
	 * Margen de relectura: cubre completadas confirmadas tarde y pequeñas diferencias de reloj. Cada refresco
	 * relee las completadas de este margen (solo id, tipo y fecha), asi que se mantiene corto.
	 */
	static final Duration OVERLAP = Duration.ofMinutes(1);

	private final JdbcClient jdbc;

	private final MeterRegistry registry;

	private final AtomicLong pending = new AtomicLong();

	private final AtomicLong oldestAgeSeconds = new AtomicLong();

	private final Instant startedAt;

	private Instant newestCompletion;

	/** Completadas ya contadas dentro de la ventana de relectura, con su fecha de completado. */
	private final Map<UUID, Instant> counted = new HashMap<>();

	EventPublicationMetrics(JdbcClient jdbc, MeterRegistry registry) {
		this.jdbc = jdbc;
		this.registry = registry;
		this.startedAt = Instant.now();
		this.newestCompletion = this.startedAt;
		Gauge.builder("mangateca.events.pending", this.pending, AtomicLong::get)
			.description("Publicaciones de eventos sin completar")
			.register(registry);
		Gauge.builder("mangateca.events.pending.oldest.age", this.oldestAgeSeconds, AtomicLong::get)
			.description("Antigüedad de la publicación pendiente más vieja")
			.baseUnit("seconds")
			.register(registry);
	}

	/** Relee la tabla de publicaciones y actualiza gauges y contadores. Conserva los valores si falla. */
	@Scheduled(fixedDelay = 30, timeUnit = TimeUnit.SECONDS)
	public synchronized void refresh() {
		try {
			refreshPending();
			refreshCompleted();
		}
		catch (DataAccessException ex) {
			log.atWarn()
				.addKeyValue("exceptionClass", ex.getClass().getName())
				.log("No se pudieron refrescar las métricas de eventos; conservan su último valor ({})",
						ex.getClass().getName());
		}
	}

	private void refreshPending() {
		this.jdbc.sql("SELECT count(*) AS total, min(publication_date) AS oldest FROM event_publication "
				+ "WHERE completion_date IS NULL").query((rs, rowNum) -> {
					this.pending.set(rs.getLong("total"));
					Timestamp oldest = rs.getTimestamp("oldest");
					// Con algo pendiente la antigüedad nunca es 0: una pendiente de menos de 1 s cuenta como 1 s,
					// asi 0 significa siempre «nada pendiente».
					this.oldestAgeSeconds.set((oldest == null) ? 0
							: Math.max(1, Duration.between(oldest.toInstant(), Instant.now()).toSeconds()));
					return null;
				}).list();
	}

	private void refreshCompleted() {
		Instant since = this.newestCompletion.minus(OVERLAP);
		// Se lee todo antes de tocar los contadores: si la consulta falla, nada se cuenta a medias.
		List<Completion> completions = this.jdbc
			.sql("SELECT id, event_type, completion_date FROM event_publication WHERE completion_date > :since")
			.param("since", Timestamp.from(since))
			.query((rs, rowNum) -> new Completion(rs.getObject("id", UUID.class), rs.getString("event_type"),
					rs.getTimestamp("completion_date").toInstant()))
			.list();
		Map<String, Long> byType = new HashMap<>();
		for (Completion completion : completions) {
			if (completion.completedAt().isBefore(this.startedAt)
					|| this.counted.putIfAbsent(completion.id(), completion.completedAt()) != null) {
				continue;
			}
			byType.merge(simpleName(completion.eventType()), 1L, Long::sum);
			if (completion.completedAt().isAfter(this.newestCompletion)) {
				this.newestCompletion = completion.completedAt();
			}
		}
		byType.forEach((type, total) -> Counter.builder("mangateca.events.completed")
			.description("Publicaciones de eventos completadas desde el arranque, por tipo")
			.tag("type", type)
			.register(this.registry)
			.increment(total));
		Instant horizon = this.newestCompletion.minus(OVERLAP);
		this.counted.values().removeIf(completedAt -> !completedAt.isAfter(horizon));
	}

	private static String simpleName(String fqcn) {
		return fqcn.substring(fqcn.lastIndexOf('.') + 1);
	}

	private record Completion(UUID id, String eventType, Instant completedAt) {
	}

}
