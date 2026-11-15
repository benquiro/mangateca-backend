package com.mangateca.api.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.EnableScenarios;
import org.springframework.modulith.test.Scenario;
import org.springframework.security.test.context.support.WithMockUser;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.catalog.ProductCreated;
import com.mangateca.api.catalog.application.admin.ProductAdmin;
import com.mangateca.api.catalog.application.admin.ProductAdminService;
import com.mangateca.api.catalog.application.admin.ProductCommand;
import com.mangateca.api.catalog.domain.Money;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.support.CatalogTestData;
import com.mangateca.api.inventory.domain.StockLevel;
import com.mangateca.api.inventory.domain.StockLevelRepository;

/** FR-001 / FR-002 / research R3: la fila de stock se crea de forma asíncrona e idempotente al crear un producto. */
@SpringBootTest
@EnableScenarios
@Import(TestcontainersConfiguration.class)
class StockLevelInitializerIT {

	private static final ProductAdmin ADMIN = new ProductAdmin(UUID.randomUUID(), "admin@example.com");

	@Autowired
	private ProductAdminService productAdminService;

	@Autowired
	private StockLevelRepository stockLevels;

	@Autowired
	private JdbcClient jdbc;

	private CatalogTestData data;

	@BeforeEach
	void cleanCatalog() {
		this.data = new CatalogTestData(this.jdbc);
		this.data.clear();
	}

	@AfterEach
	void cleanCatalogAfter() {
		this.data.clear();
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	@DisplayName("FR-001 / FR-002: crear un producto crea su stock con 0, versión 0 y updated_at = created_at")
	void shouldCreateStockLevelWhenProductIsCreated(Scenario scenario) {
		ProductCommand command = command("Producto nuevo");
		AtomicReference<UUID> createdId = new AtomicReference<>();

		scenario.stimulate(() -> {
			UUID id = productAdminService.create(command, ADMIN).getId();
			createdId.set(id);
			return id;
		}).andWaitForStateChange(() -> stockLevels.findById(createdId.get())).andVerify(stock -> {
			StockLevel level = stock.orElseThrow();
			assertThat(level.getQuantity()).isZero();
			assertThat(level.getVersion()).isZero();
			assertThat(level.getUpdatedAt()).isEqualTo(productCreatedAt(createdId.get()));
		});
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	// Republicacion (FR-026b): el MISMO evento otra vez; R3, mas abajo, cubre una re-entrega con otra fecha.
	@DisplayName("FR-026b: procesar dos veces el mismo ProductCreated deja una fila con cantidad 0 y ningún movimiento")
	void shouldBeIdempotentWhenTheSameEventIsProcessedTwice(Scenario scenario) {
		UUID id = createProductAndAwaitStock(scenario, "Producto reprocesado");
		ProductCreated event = new ProductCreated(id, productCreatedAt(id));

		scenario.publish(event)
			.andWaitForStateChange(() -> completedPublications(id), count -> count >= 2)
			.andVerify(count -> {
				assertThat(jdbc.sql("SELECT count(*) FROM stock_levels WHERE product_id = :id")
					.param("id", id)
					.query(Long.class)
					.single()).isEqualTo(1L);
				assertThat(stockLevels.findById(id).orElseThrow().getQuantity()).isZero();
				assertThat(jdbc.sql("SELECT count(*) FROM stock_movements WHERE product_id = :id")
					.param("id", id)
					.query(Long.class)
					.single()).isZero();
			});
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	@DisplayName("R3: una re-entrega de ProductCreated no duplica ni modifica la fila")
	void shouldIgnoreRedeliveredEvent(Scenario scenario) {
		UUID id = createProductAndAwaitStock(scenario, "Producto repetido");
		Instant original = productCreatedAt(id);

		scenario.publish(new ProductCreated(id, original.plusSeconds(3600)))
			.andWaitForStateChange(() -> completedPublications(id), count -> count >= 2)
			.andVerify(count -> {
				assertThat(jdbc.sql("SELECT count(*) FROM stock_levels WHERE product_id = :id")
					.param("id", id)
					.query(Long.class)
					.single()).isEqualTo(1L);
				assertThat(stockLevels.findById(id).orElseThrow().getUpdatedAt()).isEqualTo(original);
			});
	}

	@Test
	@DisplayName("R3: el evento de un producto ya eliminado se completa sin crear fila ni fallar")
	void shouldCompleteEventOfDeletedProduct(Scenario scenario) {
		UUID missing = UUID.randomUUID();

		scenario.publish(new ProductCreated(missing, Instant.now()))
			.andWaitForStateChange(() -> completedPublications(missing), count -> count >= 1)
			.andVerify(count -> assertThat(stockLevels.findById(missing)).isEmpty());
	}

	private ProductCommand command(String title) {
		UUID publisherId = data.publisher("Editorial " + title);
		UUID authorId = data.author("Autor " + title);
		UUID genreId = data.genre("Género " + title);
		return new ProductCommand(ProductType.MANGA, title, "Sinopsis", Set.of(authorId), publisherId,
				Set.of(genreId), null, "es", 192, LocalDate.of(2024, 1, 15), Money.clp(9990),
				"https://covers.example/cover.jpg", null, null);
	}

	private Instant productCreatedAt(UUID id) {
		return jdbc.sql("SELECT created_at FROM products WHERE id = :id")
			.param("id", id)
			.query(Timestamp.class)
			.single()
			.toInstant();
	}

	/** Publicaciones completadas de {@code ProductCreated} para el producto dado. */
	private long completedPublications(UUID productId) {
		return jdbc.sql("""
				SELECT count(*) FROM event_publication
				WHERE event_type = :type AND serialized_event LIKE :id AND completion_date IS NOT NULL
				""")
			.param("type", ProductCreated.class.getName())
			.param("id", "%" + productId + "%")
			.query(Long.class)
			.single();
	}

	/** Crea un producto y espera a que el oyente de inventario cree su stock. */
	private UUID createProductAndAwaitStock(Scenario scenario, String name) {
		AtomicReference<UUID> createdId = new AtomicReference<>();
		scenario.stimulate(() -> {
			UUID id = productAdminService.create(command(name), ADMIN).getId();
			createdId.set(id);
			return id;
		}).andWaitForStateChange(() -> stockLevels.findById(createdId.get()))
			.andVerify(stock -> assertThat(stock).isPresent());
		return createdId.get();
	}

}
