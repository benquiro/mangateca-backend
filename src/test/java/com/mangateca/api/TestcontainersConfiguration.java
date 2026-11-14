package com.mangateca.api;

import com.mangateca.api.mail.support.RecordingMailSender;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	/** Imagen de PostgreSQL de todos los IT, incluidos los que arrancan un contenedor propio. */
	public static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:18");

	private static final AtomicInteger DB_SEQUENCE = new AtomicInteger();

	private static final Object MASTER_LOCK = new Object();

	private static volatile PostgreSQLContainer sharedMaster;

	private static PostgreSQLContainer ensureMasterStarted() {
		PostgreSQLContainer master = sharedMaster;
		if (master == null) {
			synchronized (MASTER_LOCK) {
				master = sharedMaster;
				if (master == null) {
					master = new PostgreSQLContainer(POSTGRES_IMAGE).withCommand("postgres", "-c",
							"max_connections=500");
					master.start();
					sharedMaster = master;
				}
			}
		}
		return master;
	}

	/**
	 * Vista logica por contexto sobre un unico contenedor PostgreSQL compartido en la JVM: evita arrancar un
	 * contenedor Docker por cada ApplicationContext manteniendo bases de datos totalmente aisladas.
	 */
	private static final class LogicalDatabaseContainer extends PostgreSQLContainer {

		private final AtomicBoolean initialized = new AtomicBoolean();

		LogicalDatabaseContainer(String databaseName) {
			super(POSTGRES_IMAGE);
			PostgreSQLContainer master = ensureMasterStarted();
			withDatabaseName(databaseName);
			withUsername(master.getUsername());
			withPassword(master.getPassword());
			ensureDatabaseExists();
		}

		@Override
		public void start() {
			ensureDatabaseExists();
		}

		private void ensureDatabaseExists() {
			if (!this.initialized.compareAndSet(false, true)) {
				return;
			}
			PostgreSQLContainer master = ensureMasterStarted();
			synchronized (MASTER_LOCK) {
				try (Connection conn = DriverManager.getConnection(master.getJdbcUrl(), master.getUsername(),
						master.getPassword()); Statement stmt = conn.createStatement()) {
					stmt.execute("CREATE DATABASE " + getDatabaseName());
				}
				catch (SQLException ex) {
					throw new IllegalStateException("No se pudo crear la BD logica " + getDatabaseName(), ex);
				}
			}
		}

		@Override
		public void stop() {
			// El contenedor maestro permanece vivo toda la JVM y lo limpia Ryuk al finalizar.
		}

		@Override
		public void close() {
			// Misma razon que stop(): no destruir el maestro cuando un ApplicationContext se evicta/cierra.
		}

		@Override
		public boolean isRunning() {
			return ensureMasterStarted().isRunning();
		}

		@Override
		public String getHost() {
			return ensureMasterStarted().getHost();
		}

		@Override
		public Integer getMappedPort(int originalPort) {
			return ensureMasterStarted().getMappedPort(originalPort);
		}

		@Override
		public String getContainerId() {
			return ensureMasterStarted().getContainerId();
		}

	}

	@Bean(destroyMethod = "")
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new LogicalDatabaseContainer("test_" + DB_SEQUENCE.incrementAndGet());
	}

	/** Frontera de I/O del correo (research R16): sustituye al {@code JavaMailSender} real en todos los IT. */
	@Bean
	RecordingMailSender recordingMailSender() {
		return new RecordingMailSender();
	}

}
