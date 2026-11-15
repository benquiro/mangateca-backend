package com.mangateca.api.platform.observability;

import org.springframework.boot.data.redis.autoconfigure.DataRedisConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.mangateca.api.TestcontainersConfiguration;

/**
 * Contenedor propio para poder pausarlo sin afectar al compartido por el resto de los IT. Es una
 * clase de primer nivel para que ningun contexto la detecte sin importarla.
 */
@TestConfiguration(proxyBeanMethods = false)
class PausableDatabase {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE);
	}

	@Bean
	DataRedisConnectionDetails redisConnectionDetails() {
		return TestcontainersConfiguration.redisConnectionDetails(TestcontainersConfiguration.nextRedisDatabase());
	}

}
