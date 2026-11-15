package com.mangateca.api;

import com.mangateca.api.mail.support.RecordingMailSender;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.data.redis.autoconfigure.DataRedisConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	/** Imagen de PostgreSQL de todos los IT, incluidos los que arrancan un contenedor propio. */
	public static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:18");

	/** Imagen de Redis de todos los IT, incluidos los que arrancan un contenedor propio. */
	public static final DockerImageName REDIS_IMAGE = DockerImageName.parse("redis:8");

	private static final int REDIS_PORT = 6379;

	private static final int REDIS_DATABASES = 128;

	private static final String REDIS_PASSWORD = UUID.randomUUID().toString();

	private static final AtomicInteger DB_SEQUENCE = new AtomicInteger();

	private static final Object MASTER_LOCK = new Object();

	private static final Object REDIS_MASTER_LOCK = new Object();

	private static volatile PostgreSQLContainer sharedMaster;

	private static volatile GenericContainer<?> sharedRedisMaster;

	private final int contextSequence = DB_SEQUENCE.incrementAndGet();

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

	@SuppressWarnings("resource")
	private static GenericContainer<?> ensureRedisMasterStarted() {
		GenericContainer<?> master = sharedRedisMaster;
		if (master == null) {
			synchronized (REDIS_MASTER_LOCK) {
				master = sharedRedisMaster;
				if (master == null) {
					master = new GenericContainer<>(REDIS_IMAGE).withExposedPorts(REDIS_PORT)
						.withCommand("redis-server", "--requirepass", REDIS_PASSWORD, "--databases",
								String.valueOf(REDIS_DATABASES));
					master.start();
					sharedRedisMaster = master;
				}
			}
		}
		return master;
	}

	/**
	 * Crea detalles de conexion al Redis maestro de pruebas con un indice de base de datos logica concreto.
	 * Usado por contextos aislados del {@link TestcontainersConfiguration} principal o por pares de
	 * instancias que deben compartir el mismo almacen.
	 */
	public static DataRedisConnectionDetails redisConnectionDetails(int database) {
		GenericContainer<?> master = ensureRedisMasterStarted();
		String host = master.getHost();
		int port = master.getMappedPort(REDIS_PORT);
		int boundedDatabase = Math.floorMod(database, REDIS_DATABASES);
		return new DataRedisConnectionDetails() {
			@Override
			public String getPassword() {
				return REDIS_PASSWORD;
			}

			@Override
			public Standalone getStandalone() {
				return Standalone.of(host, port, boundedDatabase);
			}
		};
	}

	public static int nextRedisDatabase() {
		return Math.floorMod(DB_SEQUENCE.incrementAndGet() - 1, REDIS_DATABASES);
	}

	/** Coordenadas JDBC de una BD logica recien creada en el maestro PostgreSQL de pruebas. */
	public record DatabaseCoordinates(String jdbcUrl, String username, String password) {
	}

	/** Coordenadas del maestro Redis de pruebas (sin registrar beans de conexion). */
	public record RedisCoordinates(String host, int port, String password) {
	}

	public static DatabaseCoordinates createIsolatedDatabase() {
		String dbName = "test_" + DB_SEQUENCE.incrementAndGet();
		LogicalDatabaseContainer db = new LogicalDatabaseContainer(dbName);
		String jdbcUrl = "jdbc:postgresql://" + db.getHost() + ":" + db.getMappedPort(5432) + "/" + dbName;
		return new DatabaseCoordinates(jdbcUrl, db.getUsername(), db.getPassword());
	}

	public static RedisCoordinates redisCoordinates() {
		GenericContainer<?> master = ensureRedisMasterStarted();
		return new RedisCoordinates(master.getHost(), master.getMappedPort(REDIS_PORT), REDIS_PASSWORD);
	}

	@Bean(destroyMethod = "")
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new LogicalDatabaseContainer("test_" + this.contextSequence);
	}

	@Bean
	DataRedisConnectionDetails redisConnectionDetails() {
		return redisConnectionDetails(this.contextSequence - 1);
	}

	/** Frontera de I/O del correo (research R16): sustituye al {@code JavaMailSender} real en todos los IT. */
	@Bean
	RecordingMailSender recordingMailSender() {
		return new RecordingMailSender();
	}

}
