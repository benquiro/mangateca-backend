package com.mangateca.api;

import com.mangateca.api.mail.support.RecordingMailSender;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	/** Imagen de PostgreSQL de todos los IT, incluidos los que arrancan un contenedor propio. */
	public static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:18");

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(POSTGRES_IMAGE);
	}

	/** Frontera de I/O del correo (research R16): sustituye al {@code JavaMailSender} real en todos los IT. */
	@Bean
	RecordingMailSender recordingMailSender() {
		return new RecordingMailSender();
	}

}
