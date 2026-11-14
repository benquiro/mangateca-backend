package com.mangateca.api.catalog.support;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Cuenta las sentencias que Hibernate prepara (feature 025): {@code reset()} antes de una petición y
 * {@code count()} después. Cero significa que la petición no consultó la base de datos. Exige
 * {@code spring.jpa.properties.hibernate.generate_statistics=true} en el contexto de prueba; no es un bean, cada
 * test lo crea con su {@link EntityManagerFactory}.
 */
public final class QueryCounter {

	private final Statistics statistics;

	public QueryCounter(EntityManagerFactory entityManagerFactory) {
		this.statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		if (!this.statistics.isStatisticsEnabled()) {
			throw new IllegalStateException(
					"Activa spring.jpa.properties.hibernate.generate_statistics=true en el test para contar consultas");
		}
	}

	public void reset() {
		this.statistics.clear();
	}

	public long count() {
		return this.statistics.getPrepareStatementCount();
	}

}
