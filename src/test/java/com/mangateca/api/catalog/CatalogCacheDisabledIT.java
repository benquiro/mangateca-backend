package com.mangateca.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.catalog.support.QueryCounter;

/** FR-010 / FR-010b: con {@code spring.cache.type=none} ninguna lectura sale de la caché y las respuestas son iguales. */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@TestPropertySource(properties = { "spring.cache.type=none", "spring.jpa.properties.hibernate.generate_statistics=true" })
class CatalogCacheDisabledIT {

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private CatalogTestData data;

	private UUID product;

	@BeforeEach
	void setUp() {
		this.data = new CatalogTestData(this.jdbc);
		this.data.clear();
		UUID publisher = this.data.publisher("Editorial");
		this.product = this.data.product("Producto", publisher)
			.authors(this.data.author("Autor"))
			.genres(this.data.genre("Genero"))
			.insert();
	}

	@AfterEach
	void tearDown() {
		this.data.clear();
	}

	@Test
	@DisplayName("FR-010b: el gestor es NoOp y la segunda lectura de listado y detalle consulta la base con el mismo cuerpo")
	void shouldReadFromDatabaseEveryTime() {
		assertThat(this.cacheManager).isInstanceOf(NoOpCacheManager.class);
		QueryCounter queries = new QueryCounter(this.entityManagerFactory);

		for (String uri : new String[] { "/api/v1/products", "/api/v1/products/" + this.product }) {
			EntityExchangeResult<String> first = this.client.get().uri(uri).exchange().returnResult(String.class);
			queries.reset();
			EntityExchangeResult<String> second = this.client.get().uri(uri).exchange().returnResult(String.class);

			assertThat(second.getStatus().value()).as(uri).isEqualTo(200);
			assertThat(second.getResponseBody()).as(uri).isEqualTo(first.getResponseBody());
			assertThat(queries.count()).as("sentencias de la segunda lectura de %s", uri).isPositive();
		}
	}

}
