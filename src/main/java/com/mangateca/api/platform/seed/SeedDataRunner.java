package com.mangateca.api.platform.seed;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Aplica las versiones semilla pendientes de {@code classpath:db/seed} con una instancia de Flyway
 * propia (historial {@code flyway_seed_history}). Solo existe con {@code mangateca.seed.enabled=true}
 * (perfil {@code dev}). No se registra como bean {@code Flyway}: desactivaria la migracion del esquema.
 */
@Component
@ConditionalOnBooleanProperty("mangateca.seed.enabled")
@Order(Ordered.LOWEST_PRECEDENCE)
public class SeedDataRunner implements ApplicationRunner {

	private static final Logger LOG = LoggerFactory.getLogger(SeedDataRunner.class);

	private static final String RECREATE_HINT = "Recreate the local database with: docker compose down -v";

	private final DataSource dataSource;

	public SeedDataRunner(DataSource dataSource) {
		this.dataSource = dataSource;
	}

	@Override
	public void run(ApplicationArguments args) {
		long start = System.nanoTime();
		int executed = migrate(this.dataSource, "classpath:db/seed", "flyway_seed_history");
		LOG.info("Seed data loaded: {} version(s) applied in {} ms", executed,
				(System.nanoTime() - start) / 1_000_000);
	}

	/** Aplica todas las versiones pendientes en una transaccion y devuelve cuantas se aplicaron. */
	static int migrate(DataSource dataSource, String location, String table) {
		try {
			return Flyway.configure()
				.dataSource(dataSource)
				.locations(location)
				.table(table)
				.baselineOnMigrate(true)
				.baselineVersion("0")
				.group(true)
				.validateOnMigrate(true)
				.cleanDisabled(true)
				.load()
				.migrate()
				.migrationsExecuted;
		}
		catch (FlywayException e) {
			throw new IllegalStateException(e.getMessage() + System.lineSeparator() + RECREATE_HINT, e);
		}
	}

}
