package com.mangateca.api.platform.seed;

import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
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
			var fluent = Flyway.configure()
				.dataSource(dataSource)
				.locations(location)
				.table(table)
				.baselineOnMigrate(true)
				.baselineVersion("0")
				.group(true)
				.validateOnMigrate(true)
				.cleanDisabled(true);
			if ("classpath:db/seed".equals(location)) {
				fluent.callbacks(legacySeedCompatibilityCallback());
			}
			return fluent.load().migrate().migrationsExecuted;
		}
		catch (FlywayException e) {
			throw new IllegalStateException(e.getMessage() + System.lineSeparator() + RECREATE_HINT, e);
		}
	}

	/**
	 * V4 y V7 son inmutables y preceden a V18 (que exige resolved_at y refunds.reason sin default). Durante su ejecucion
	 * en bases nuevas, este callback temporal rellena esos dos valores con la misma regla de retrocompatibilidad de V18
	 * y se elimina de inmediato al terminar cada script.
	 */
	private static Callback legacySeedCompatibilityCallback() {
		return new Callback() {
			@Override
			public boolean supports(Event event, Context context) {
				if (event != Event.BEFORE_EACH_MIGRATE && event != Event.AFTER_EACH_MIGRATE) {
					return false;
				}
				MigrationInfo info = context.getMigrationInfo();
				if (info == null || info.getVersion() == null) {
					return false;
				}
				String version = info.getVersion().getVersion();
				return "4".equals(version) || "7".equals(version);
			}

			@Override
			public boolean canHandleInTransaction(Event event, Context context) {
				return true;
			}

			@Override
			public void handle(Event event, Context context) {
				try (Statement st = context.getConnection().createStatement()) {
					if (event == Event.BEFORE_EACH_MIGRATE) {
						st.execute("""
								CREATE FUNCTION pg_temp._seed_compat_payment_attempt() RETURNS trigger LANGUAGE plpgsql AS $$
								BEGIN
									IF NEW.result <> 'PENDING' AND NEW.resolved_at IS NULL THEN
										NEW.resolved_at := NEW.attempted_at;
									END IF;
									RETURN NEW;
								END $$;
								CREATE FUNCTION pg_temp._seed_compat_refund() RETURNS trigger LANGUAGE plpgsql AS $$
								BEGIN
									IF NEW.reason IS NULL THEN
										NEW.reason := 'ADMIN_CANCELLATION';
									END IF;
									RETURN NEW;
								END $$;
								CREATE TRIGGER _seed_compat_payment_attempt_bi
									BEFORE INSERT ON payment_attempts
									FOR EACH ROW EXECUTE FUNCTION pg_temp._seed_compat_payment_attempt();
								CREATE TRIGGER _seed_compat_refund_bi
									BEFORE INSERT ON refunds
									FOR EACH ROW EXECUTE FUNCTION pg_temp._seed_compat_refund();
								""");
					}
					else if (event == Event.AFTER_EACH_MIGRATE) {
						st.execute("""
								DROP TRIGGER IF EXISTS _seed_compat_payment_attempt_bi ON payment_attempts;
								DROP TRIGGER IF EXISTS _seed_compat_refund_bi ON refunds;
								DROP FUNCTION IF EXISTS pg_temp._seed_compat_payment_attempt();
								DROP FUNCTION IF EXISTS pg_temp._seed_compat_refund();
								""");
					}
				}
				catch (SQLException ex) {
					throw new FlywayException("Failed to apply seed compatibility callback", ex);
				}
			}

			@Override
			public String getCallbackName() {
				return "LegacySeedCompatibilityCallback";
			}
		};
	}

}
