package com.mangateca.api.platform.observability;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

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
 */
@Component
class EventPublicationMetrics {

	private static final Logger log = LoggerFactory.getLogger(EventPublicationMetrics.class);

	private final JdbcClient jdbc;

	private final MeterRegistry registry;

	private final AtomicLong pending = new AtomicLong();

	private final AtomicLong oldestAgeSeconds = new AtomicLong();

	private final AtomicReference<Instant> completedMark = new AtomicReference<>(Instant.EPOCH);

	EventPublicationMetrics(JdbcClient jdbc, MeterRegistry registry) {
		this.jdbc = jdbc;
		this.registry = registry;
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
	public void refresh() {
		try {
			refreshPending();
			refreshCompleted();
		}
		catch (DataAccessException ex) {
			log.warn("No se pudieron refrescar las métricas de eventos");
		}
	}

	private void refreshPending() {
		this.jdbc.sql("SELECT count(*) AS total, min(publication_date) AS oldest FROM event_publication "
				+ "WHERE completion_date IS NULL").query((rs, rowNum) -> {
					this.pending.set(rs.getLong("total"));
					Timestamp oldest = rs.getTimestamp("oldest");
					this.oldestAgeSeconds.set((oldest == null) ? 0
							: Math.max(1, Duration.between(oldest.toInstant(), Instant.now()).toSeconds()));
					return null;
				}).list();
	}

	private void refreshCompleted() {
		Instant mark = this.completedMark.get();
		Instant[] newest = { mark };
		this.jdbc.sql("SELECT event_type, count(*) AS total, max(completion_date) AS newest FROM event_publication "
				+ "WHERE completion_date > :mark GROUP BY event_type")
			.param("mark", Timestamp.from(mark))
			.query((rs, rowNum) -> {
				Counter.builder("mangateca.events.completed")
					.description("Publicaciones de eventos completadas, por tipo")
					.tag("type", simpleName(rs.getString("event_type")))
					.register(this.registry)
					.increment(rs.getLong("total"));
				Instant completedAt = rs.getTimestamp("newest").toInstant();
				if (completedAt.isAfter(newest[0])) {
					newest[0] = completedAt;
				}
				return null;
			})
			.list();
		this.completedMark.set(newest[0]);
	}

	private static String simpleName(String fqcn) {
		return fqcn.substring(fqcn.lastIndexOf('.') + 1);
	}

}
