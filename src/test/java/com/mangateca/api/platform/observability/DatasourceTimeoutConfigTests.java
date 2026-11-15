package com.mangateca.api.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import com.zaxxer.hikari.HikariConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

/**
 * Feature 016 T054: el {@code application.yaml} de produccion fija los limites del pool que acotan readiness.
 * Enlaza la configuracion real con el mismo prefijo que usa Spring Boot, asi una errata en el nombre de una
 * propiedad hace fallar el test.
 */
class DatasourceTimeoutConfigTests {

	@Test
	@DisplayName("T054: application.yaml fija connection-timeout 5 s, validation-timeout 2 s y cancelSignalTimeout 2")
	void shouldBindProductionPoolTimeouts() throws IOException {
		var sources = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"));
		Binder binder = new Binder(ConfigurationPropertySources.from(sources));

		HikariConfig hikari = binder.bind("spring.datasource.hikari", HikariConfig.class).get();

		assertThat(hikari.getConnectionTimeout()).isEqualTo(5000);
		assertThat(hikari.getValidationTimeout()).isEqualTo(2000);
		assertThat(hikari.getMaximumPoolSize()).isEqualTo(10);
		assertThat(hikari.getDataSourceProperties()).containsEntry("cancelSignalTimeout", "2")
			.doesNotContainKey("socketTimeout");
		assertThat(binder.bind("spring.threads.virtual.enabled", Boolean.class).get()).isFalse();
	}

}
