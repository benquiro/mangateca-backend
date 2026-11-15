package com.mangateca.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.flyway.autoconfigure.FlywayProperties;
import org.springframework.core.io.ClassPathResource;

/** H32 / H14: configuración Flyway no transaccional en PostgreSQL y sin credenciales vacías por defecto. */
class FlywayConfigTests {

	@Test
	@DisplayName("H32 / H14: application.yaml desactiva transactional-lock y deja user/password nulos para heredar DataSource")
	void shouldConfigureNonTransactionalLockAndNullableFlywayCredentials() throws IOException {
		var sources = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"));
		Binder binder = new Binder(ConfigurationPropertySources.from(sources));

		FlywayProperties flyway = binder.bindOrCreate("spring.flyway", FlywayProperties.class);

		assertThat(flyway.getPostgresql().getTransactionalLock()).isFalse();
		assertThat(flyway.getUser()).isNull();
		assertThat(flyway.getPassword()).isNull();
	}

}
