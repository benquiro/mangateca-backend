package com.mangateca.api.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.sql.DataSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.identity.domain.Email;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.NestedTestConfiguration.EnclosingConfiguration;

import com.mangateca.api.TestcontainersConfiguration;
import com.mangateca.api.platform.seed.SeedDataRunner;
import com.mangateca.api.platform.seed.SeedMigrations;

/** Feature 011: carga de la semilla completa (FR-030), invariantes, cobertura y ausencia fuera de dev. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "mangateca.seed.enabled=true")
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SeedDataIT {

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@Test
	@Order(100)
	@DisplayName("FR-001 / FR-003: flyway_seed_history existe con linea base 0 y todas las versiones aplicadas")
	void shouldRecordEverySeedVersionAsApplied() {
		Integer baseline = this.jdbc.queryForObject(
				"SELECT count(*) FROM flyway_seed_history WHERE type = 'BASELINE' AND version = '0'", Integer.class);
		Integer failed = this.jdbc.queryForObject("SELECT count(*) FROM flyway_seed_history WHERE success = false",
				Integer.class);
		Integer versions = this.jdbc.queryForObject(
				"SELECT count(*) FROM flyway_seed_history WHERE type = 'SQL' AND success = true", Integer.class);

		assertThat(baseline).isEqualTo(1);
		assertThat(failed).isZero();
		assertThat(versions).isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM flyway_seed_history WHERE version = '7' AND success = true"))
			.as("versión semilla V7 (reseñas, feature 023)")
			.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM flyway_seed_history WHERE version = '8' AND success = true"))
			.as("versión semilla V8 (lista de deseos, feature 024)")
			.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM flyway_seed_history WHERE version = '9' AND success = true"))
			.as("versión semilla V9 (recuperación de cuenta, feature 012)")
			.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM flyway_seed_history WHERE version = '10' AND success = true"))
			.as("versión semilla V10 (pagos asíncronos, feature 028)")
			.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM flyway_seed_history WHERE version = '11' AND success = true"))
			.as("versión semilla V11 (envío y seguimiento, feature 029)")
			.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM flyway_seed_history WHERE version = '12' AND success = true"))
			.as("versión semilla V12 (búsqueda de catálogo, feature 031)")
			.isEqualTo(1);
	}

	@Test
	@Order(101)
	@DisplayName("SC-005 / US1-5: volver a ejecutar el runner no aplica versiones ni cambia los recuentos")
	void shouldBeIdempotentWhenRunAgain() {
		var before = counts();

		assertThat(SeedMigrations.migrate(this.dataSource, "classpath:db/seed", "flyway_seed_history")).isZero();
		assertThat(SeedMigrations.migrate(this.dataSource, "classpath:db/seed", "flyway_seed_history")).isZero();

		assertThat(counts()).isEqualTo(before);
	}

	@Test
	@Order(102)
	@DisplayName("FR-003a: una invariante violada falla con la regla y el comando de recreacion, sin versiones aplicadas")
	void shouldFailWithRecreateHintWhenAnInvariantIsViolated() {
		assertThatThrownBy(() -> SeedMigrations.migrate(this.dataSource, "classpath:db/seed-faulty",
				"flyway_seed_faulty_history"))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("seed invariant test-rule violated by test_table 1")
			.hasMessageContaining("Recreate the local database with: docker compose down -v");

		Integer applied = this.jdbc.queryForObject(
				"SELECT count(*) FROM flyway_seed_faulty_history WHERE success = true AND type = 'SQL'",
				Integer.class);
		assertThat(applied).isZero();
	}

	@Test
	@Order(101)
	@DisplayName("FR-026 (016): tras cargar la semilla completa no queda ninguna publicación de evento pendiente")
	void shouldLeaveNoPendingEventPublications() {
		org.awaitility.Awaitility.await()
			.atMost(java.time.Duration.ofSeconds(10))
			.untilAsserted(() -> assertThat(this.jdbc.queryForObject(
					"SELECT count(*) FROM event_publication WHERE completion_date IS NULL", Integer.class)).isZero());
	}

	private static final String PASSWORD = "Mangateca2026!";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final List<String> ACTIVE_TITLES = List.of(
		"Cien años de soledad",
		"1984",
		"Berserk, Vol. 1",
		"One Piece, Vol. 1",
		"Watchmen",
		"Tokyo Ghoul, Vol. 1",
		"Don Quijote de la Mancha",
		"El Principito",
		"Orgullo y Prejuicio",
		"Harry Potter y la piedra filosofal",
		"El Señor de los Anillos: La Comunidad del Anillo",
		"Matar a un ruiseñor",
		"El diario de Ana Frank",
		"Frankenstein",
		"Drácula",
		"Alicia en el país de las maravillas",
		"Un mundo feliz",
		"El gran Gatsby",
		"JoJo no Kimyou na Bouken Part 7: Steel Ball Run, Vol. 1",
		"Vagabond, Vol. 1",
		"Fullmetal Alchemist, Vol. 1",
		"Hunter x Hunter, Vol. 1",
		"Death Note, Vol. 1",
		"Akira, Vol. 1",
		"Batman: El regreso del Caballero Oscuro",
		"Batman: La broma asesina",
		"V de Vendetta",
		"The Sandman: Preludios y Nocturnos",
		"Saga, Vol. 1",
		"The Walking Dead, Vol. 1",
		"Civil War (Marvel)",
		"Persépolis",
		"Sin City: El duro adiós",
		"Hellboy: Semilla de destrucción",
		"Astérix el Galo",
		"Berserk, Vol. 2",
		"Berserk, Vol. 3",
		"One Piece, Vol. 2",
		"One Piece, Vol. 3",
		"Tokyo Ghoul, Vol. 2",
		"Death Note, Vol. 2",
		"Saga, Vol. 2",
		"Harry Potter y la cámara secreta",
		"El Señor de los Anillos: Las dos torres",
		"Monster",
		"Monster Hunter Stories",
		"El pequeño Monster",
		"Little Monsters",
		"La casa del lago",
		"Granja de leyendas",
		"Noches de feria",
		"Mar abierto",
		"La saga de Freezer",
		"Alba sobre la cordillera",
		"Próximo lanzamiento",
		"Novedad del mes",
		"Agotado de la semana",
		"Crónicas del Ámbar, Vol. 1",
		"Crónicas del Ámbar, Vol. 2",
		"Crónicas del Ámbar, Vol. 3",
		"Crónicas del Ámbar, Vol. 4",
		"Crónicas del Ámbar, Vol. 5",
		"Relatos del Ámbar",
		"Ñandú: un viaje solitario");

	private static final String BERSERK_1 = "5eed0000-0005-4000-8000-000000000003";

	private static final String BERSERK_SERIES = "5eed0000-0004-4000-8000-000000000001";

	private static final String ADMIN_ID = "5eed0000-0006-4000-8000-000000000001";

	private static final String OPERACIONES_ID = "5eed0000-0006-4000-8000-000000001001";

	@Autowired
	private RestTestClient client;

	private final Map<String, String> tokens = new HashMap<>();

	private String login(String email) {
		return this.tokens.computeIfAbsent(email, e -> {
			EntityExchangeResult<String> result = this.client.post()
				.uri("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"email\":\"" + e + "\",\"password\":\"" + PASSWORD + "\"}")
				.exchange()
				.returnResult(String.class);
			assertThat(result.getStatus().value()).as("login " + e).isEqualTo(200);
			return json(result).get("access_token").asString();
		});
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		String body = result.getResponseBody();
		return MAPPER.readTree(body == null ? "{}" : body);
	}

	private EntityExchangeResult<String> call(HttpMethod method, String uri, @Nullable String email,
			@Nullable String body) {
		return call(method, uri, email, body, Map.of());
	}

	private EntityExchangeResult<String> call(HttpMethod method, String uri, @Nullable String email,
			@Nullable String body, Map<String, String> headers) {
		RestTestClient.RequestBodySpec spec = this.client.method(method).uri(uri);
		if (email != null) {
			spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + login(email));
		}
		headers.forEach(spec::header);
		if (body != null) {
			spec.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		return spec.exchange().returnResult(String.class);
	}

	private JsonNode get(String uri, @Nullable String email) {
		EntityExchangeResult<String> result = call(HttpMethod.GET, uri, email, null);
		assertThat(result.getStatus().value()).as("GET " + uri).isEqualTo(200);
		return json(result);
	}

	private int count(String sql) {
		Integer value = this.jdbc.queryForObject(sql, Integer.class);
		return value == null ? 0 : value;
	}

	// ------------------------------------------------------------------ US1 (T008)

	@Test
	@Order(10)
	@DisplayName("US1-1 / SC-002: el catalogo publico muestra exactamente los 64 titulos activos")
	void shouldExposeEveryActiveTitle() {
		JsonNode page = get("/api/v1/products?size=100", null);

		assertThat(page.at("/page/totalElements").asInt()).isEqualTo(64);
		List<String> titles = new ArrayList<>();
		page.get("content").forEach(item -> titles.add(item.get("title").asString()));
		assertThat(titles).containsExactlyInAnyOrderElementsOf(ACTIVE_TITLES);
	}

	@Test
	@Order(11)
	@DisplayName("US1-2: la ficha de Berserk, Vol. 1 muestra editorial, autor, generos, serie, volumen y precio")
	void shouldShowBerserkDetail() {
		JsonNode product = get("/api/v1/products/" + BERSERK_1, null);

		assertThat(product.get("title").asString()).isEqualTo("Berserk, Vol. 1");
		assertThat(product.at("/publisher/name").asString()).isNotBlank();
		assertThat(product.get("authors")).isNotEmpty();
		assertThat(product.get("genres")).isNotEmpty();
		assertThat(product.at("/series/name").asString()).isEqualTo("Berserk");
		assertThat(product.get("volumeNumber").asInt()).isEqualTo(1);
		assertThat(product.get("price").asLong()).isEqualTo(10990L);
	}

	@Test
	@Order(12)
	@DisplayName("US1-3 / FR-008: hay mangas, libros y comics, y Berserk tiene 3 volumenes consecutivos")
	void shouldExposeEveryTypeAndAMultiVolumeSeries() {
		for (String type : List.of("MANGA", "LIBRO", "COMIC")) {
			assertThat(get("/api/v1/products?type=" + type, null).get("content")).as(type).isNotEmpty();
		}
		JsonNode volumes = get("/api/v1/series/" + BERSERK_SERIES + "/volumes", null).get("content");
		List<Integer> numbers = new ArrayList<>();
		volumes.forEach(volume -> numbers.add(volume.get("volumeNumber").asInt()));
		assertThat(numbers).containsExactly(1, 2, 3);
	}

	@Test
	@Order(13)
	@DisplayName("FR-007 / FR-008: 68 productos (64 PUBLISHED, 1 UNPUBLISHED, 3 DRAFT; 24/22/22 por tipo; 33 con serie)")
	void shouldHaveTheCatalogCounts() {
		assertThat(count("SELECT count(*) FROM products WHERE id::text LIKE '5eed0000-%'")).isEqualTo(68);
		assertThat(count("SELECT count(*) FROM products WHERE status = 'PUBLISHED'")).isEqualTo(64);
		assertThat(count("SELECT count(*) FROM products WHERE status = 'UNPUBLISHED'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM products WHERE status = 'DRAFT'")).isEqualTo(3);
		assertThat(count("SELECT count(*) FROM products WHERE type = 'LIBRO'")).isEqualTo(24);
		assertThat(count("SELECT count(*) FROM products WHERE type = 'MANGA'")).isEqualTo(22);
		assertThat(count("SELECT count(*) FROM products WHERE type = 'COMIC'")).isEqualTo(22);
		assertThat(count("SELECT count(*) FROM products WHERE series_id IS NOT NULL")).isEqualTo(34);
		assertThat(count("SELECT count(*) FROM products WHERE series_id IS NULL")).isEqualTo(34);
	}

	@Test
	@Order(17)
	@DisplayName("034 US1 / FR-030: la semilla tiene ventas de 30 días, valoración mínima, próximo lanzamiento y agotado")
	void shouldCoverStoreDiscoveryRankingScenarios() {
		assertThat(count("SELECT count(*) FROM products p LEFT JOIN product_metrics m ON m.product_id = p.id "
				+ "WHERE m.product_id IS NULL")).as("todo producto tiene su fila de métricas").isZero();
		assertThat(count("SELECT count(*) FROM product_metrics WHERE units_sold_30d > 0"))
			.as("productos con ventas recientes")
			.isGreaterThanOrEqualTo(3);
		assertThat(count("SELECT count(*) FROM product_metrics WHERE rating_count >= 3"))
			.as("productos que superan el mínimo de reseñas")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM product_metrics WHERE rating_count BETWEEN 1 AND 2"))
			.as("productos por debajo del mínimo de reseñas")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM products WHERE status = 'PUBLISHED' AND publication_date > current_date"))
			.as("próximos lanzamientos")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM products p JOIN product_metrics m ON m.product_id = p.id "
				+ "WHERE p.status = 'PUBLISHED' AND NOT m.in_stock")).as("publicados agotados").isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(18)
	@DisplayName("034 US2 / FR-030: la semilla tiene un género con publicados con y sin stock y un borrador que no cuenta")
	void shouldCoverAvailabilityAndFacetScenarios() {
		assertThat(count("SELECT count(*) FROM (SELECT g.genre_id FROM product_genres g "
				+ "JOIN products p ON p.id = g.product_id JOIN product_metrics m ON m.product_id = p.id "
				+ "WHERE p.status = 'PUBLISHED' GROUP BY g.genre_id "
				+ "HAVING bool_or(m.in_stock) AND bool_or(NOT m.in_stock)) with_both"))
			.as("géneros con publicados con y sin stock")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM (SELECT g.genre_id FROM product_genres g "
				+ "JOIN products p ON p.id = g.product_id GROUP BY g.genre_id "
				+ "HAVING bool_or(p.status = 'PUBLISHED') AND bool_or(p.status <> 'PUBLISHED')) mixed"))
			.as("géneros con publicados y no publicados para el recuento")
			.isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(19)
	@DisplayName("034 US6 / FR-030: la semilla tiene colecciones publicada y en borrador, y una con un producto no publicado")
	void shouldCoverCollectionScenarios() {
		assertThat(count("SELECT count(*) FROM collections WHERE status = 'PUBLISHED'")).isGreaterThanOrEqualTo(2);
		assertThat(count("SELECT count(*) FROM collections WHERE status = 'DRAFT'")).isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM collections c JOIN collection_products cp ON cp.collection_id = c.id "
				+ "JOIN products p ON p.id = cp.product_id WHERE c.status = 'PUBLISHED' AND p.status <> 'PUBLISHED'"))
			.as("colección publicada con un producto retirado")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM (SELECT collection_id FROM collection_products "
				+ "GROUP BY collection_id HAVING count(*) >= 3) ordered")).as("colecciones con 3 productos ordenados")
			.isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(20)
	@DisplayName("034 US8 / FR-030: la semilla tiene un producto con 3 imágenes ordenadas y ninguno con más de 10")
	void shouldCoverProductGalleryScenario() {
		assertThat(count("SELECT count(*) FROM (SELECT product_id FROM product_images GROUP BY product_id "
				+ "HAVING count(*) = 3) gallery")).as("productos con 3 imágenes").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM product_images WHERE btrim(alt_text) = ''")).isZero();
		assertThat(count("SELECT count(*) FROM (SELECT product_id FROM product_images GROUP BY product_id "
				+ "HAVING count(*) > 10) oversized")).isZero();
	}

	@Test
	@Order(21)
	@DisplayName("034 US7 / FR-030: la semilla tiene un carrito de invitado vigente con líneas y uno caducado (≥ 30 días)")
	void shouldCoverGuestCartScenario() {
		assertThat(count("SELECT count(*) FROM carts WHERE guest_token_hash IS NOT NULL AND customer_id IS NULL "
				+ "AND last_activity_at > now() - interval '30 days' "
				+ "AND EXISTS (SELECT 1 FROM cart_items i WHERE i.cart_id = carts.id)")).as("invitados vigentes")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM carts WHERE guest_token_hash IS NOT NULL "
				+ "AND last_activity_at <= now() - interval '30 days'")).as("invitados caducados")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM carts WHERE num_nonnulls(customer_id, guest_token_hash) <> 1")).isZero();
	}

	@Test
	@Order(22)
	@DisplayName("034 US9 / FR-030: la semilla tiene una suscripción al boletín en cada estado, con la baja sin correo")
	void shouldCoverNewsletterScenario() {
		assertThat(count("SELECT count(*) FROM newsletter_subscriptions WHERE status = 'PENDING' "
				+ "AND confirmation_expires_at > now()")).as("pendientes vigentes").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM newsletter_subscriptions WHERE status = 'PENDING' "
				+ "AND confirmation_expires_at <= now()")).as("pendientes vencidas").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM newsletter_subscriptions WHERE status = 'CONFIRMED'"))
			.as("confirmadas").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM newsletter_subscriptions WHERE status = 'UNSUBSCRIBED' "
				+ "AND email IS NULL AND confirmation_token_hash IS NULL AND unsubscribe_token_hash IS NULL"))
			.as("bajas sin correo ni credenciales").isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(23)
	@DisplayName("034 US10 / FR-030: la semilla tiene un mensaje de contacto pendiente y uno atendido con fecha de atención")
	void shouldCoverContactScenario() {
		assertThat(count("SELECT count(*) FROM contact_messages WHERE status = 'PENDING' AND handled_at IS NULL"))
			.as("pendientes").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM contact_messages WHERE status = 'HANDLED' AND handled_at IS NOT NULL"))
			.as("atendidos").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM contact_messages WHERE user_id IS NOT NULL")).as("con cuenta")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM contact_messages WHERE user_id IS NULL")).as("sin cuenta")
			.isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(25)
	@DisplayName("036: la lista de deseos de lectora@ incluye un producto con oferta vigente")
	void shouldCoverWishlistOfferScenario() {
		assertThat(count("SELECT count(*) FROM wishlist_items w JOIN product_offers o ON o.product_id = w.product_id "
				+ "WHERE o.starts_at <= now() AND o.ends_at > now()")).as("elementos de la lista con oferta vigente")
			.isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(24)
	@DisplayName("034 US11 / FR-030: la semilla tiene solicitudes de devolución pendiente, rechazada, aceptada, reembolsada (con su movimiento RETURN) y con reembolso fallido")
	void shouldCoverReturnRequestScenarios() {
		for (String status : List.of("PENDING", "REJECTED", "ACCEPTED", "REFUNDED", "REFUND_FAILED")) {
			assertThat(count("SELECT count(*) FROM return_requests WHERE status = '" + status + "'")).as(status)
				.isGreaterThanOrEqualTo(1);
		}
		assertThat(count("SELECT count(*) FROM return_requests r WHERE r.status = 'REJECTED' "
				+ "AND r.admin_comment IS NOT NULL")).as("rechazada con comentario").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM return_requests r WHERE r.status = 'REFUNDED' "
				+ "AND r.refund_gateway_reference IS NOT NULL AND EXISTS (SELECT 1 FROM stock_movements m "
				+ "WHERE m.reason = 'RETURN' AND m.order_id = r.order_id AND m.created_at = r.refunded_at)"))
			.as("reembolsada con su movimiento RETURN").isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM return_requests WHERE status = 'REFUND_FAILED' "
				+ "AND refund_failure_count >= 1 AND refund_gateway_reference IS NULL")).as("reembolso fallido")
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM stock_movements WHERE reason = 'RETURN' "
				+ "AND (admin_id IS NOT NULL OR order_id IS NULL)")).as("RETURN sin administrador y con orden").isZero();
		assertThat(count("SELECT count(*) FROM orders o WHERE o.status = 'DELIVERED' AND NOT EXISTS ("
				+ "SELECT 1 FROM return_requests r WHERE r.order_id = o.id) AND o.id = "
				+ "'5eed0000-0008-4000-8000-000000003007'")).as("entregada sin solicitudes para el recorrido").isEqualTo(1);
	}

	@Test
	@Order(16)
	@DisplayName("031 FR-013 / SC-001: V12 demuestra niveles 2..8, ISBN 1, sinopsis, serie, palabra completa, tolerancia FR-009 y 23 consultas de referencia")
	void shouldSupportCatalogSearchScenariosAndReferenceQueries() {
		List<String> monsterTitles = new ArrayList<>();
		searchCatalog("monster").get("content").forEach(item -> monsterTitles.add(item.get("title").asString()));
		assertThat(monsterTitles).containsExactly("Monster", "Monster Hunter Stories", "El pequeño Monster",
				"Little Monsters", "La casa del lago", "Granja de leyendas", "Noches de feria");

		assertThat(topTitles("piratas")).contains("Mar abierto", "One Piece, Vol. 1");
		assertThat(topTitles("dragon ball")).containsExactly("La saga de Freezer");

		List<String> anaTitles = topTitles("ana");
		assertThat(anaTitles).contains("El diario de Ana Frank").doesNotContain("Alba sobre la cordillera");

		List<String> bersercTitles = topTitles("berserc");
		assertThat(bersercTitles.subList(0, Math.min(3, bersercTitles.size()))).contains("Berserk, Vol. 1");

		List<Map.Entry<String, String>> exactFirstQueries = List.of(
				Map.entry("Monster", "Monster"),
				Map.entry("1984", "1984"),
				Map.entry("Watchmen", "Watchmen"),
				Map.entry("Frankenstein", "Frankenstein"),
				Map.entry("Drácula", "Drácula"),
				Map.entry("Persépolis", "Persépolis"),
				Map.entry("Cien años de soledad", "Cien años de soledad"),
				Map.entry("Don Quijote de la Mancha", "Don Quijote de la Mancha"),
				Map.entry("V de Vendetta", "V de Vendetta"),
				Map.entry("El Principito", "El Principito"),
				Map.entry("9781593070205", "Berserk, Vol. 1"),
				Map.entry("978-1593070205", "Berserk, Vol. 1"),
				Map.entry("9780060883287", "Cien años de soledad"),
				Map.entry("9780451524935", "1984"));
		for (var entry : exactFirstQueries) {
			assertThat(topTitles(entry.getKey())).as("exact query: %s", entry.getKey())
				.isNotEmpty()
				.first()
				.isEqualTo(entry.getValue());
		}

		List<Map.Entry<String, String>> topThreeQueries = List.of(
				Map.entry("Berserk", "Berserk, Vol. 1"),
				Map.entry("One Piece", "One Piece, Vol. 1"),
				Map.entry("Tokyo Ghoul", "Tokyo Ghoul, Vol. 1"),
				Map.entry("Harry Potter", "Harry Potter y la piedra filosofal"),
				Map.entry("Monster Hunter", "Monster Hunter Stories"),
				Map.entry("Gabriel García Márquez", "Cien años de soledad"),
				Map.entry("George Orwell", "1984"),
				Map.entry("Alan Moore", "Watchmen"),
				Map.entry("Monsterini", "La casa del lago"));
		for (var entry : topThreeQueries) {
			List<String> titles = topTitles(entry.getKey());
			assertThat(titles.subList(0, Math.min(3, titles.size()))).as("top-3 query: %s", entry.getKey())
				.contains(entry.getValue());
		}
	}

	private JsonNode searchCatalog(String query) {
		EntityExchangeResult<String> result = this.client.get()
			.uri(builder -> builder.path("/api/v1/products").queryParam("q", query).build())
			.exchange()
			.returnResult(String.class);
		assertThat(result.getStatus().value()).as("GET /api/v1/products?q=" + query).isEqualTo(200);
		return json(result);
	}

	private List<String> topTitles(String query) {
		List<String> titles = new ArrayList<>();
		searchCatalog(query).get("content").forEach(item -> titles.add(item.get("title").asString()));
		return titles;
	}

	@Test
	@Order(14)
	@DisplayName("FR-006a / SC-003a: el catalogo publico pagina con el tamano por defecto")
	void shouldPaginateTheCatalog() {
		assertThat(get("/api/v1/products", null).at("/page/totalPages").asInt()).isGreaterThanOrEqualTo(2);
	}

	@Test
	@Order(15)
	@DisplayName("R6 capa 3: cada ISBN semilla se construye con el VO Isbn")
	void shouldBuildEveryIsbnWithTheDomainValueObject() {
		List<String> isbns = this.jdbc.queryForList("SELECT isbn FROM products WHERE isbn IS NOT NULL", String.class);

		assertThat(isbns).isNotEmpty().allSatisfy(isbn -> assertThat(Isbn.parse(isbn)).isPresent());
	}

	// ------------------------------------------------------------------ US2 (T010)

	private static final List<String> ACCOUNTS = List.of("admin@mangateca.example", "operaciones@mangateca.example",
			"cliente@mangateca.example", "lectora@example.com", "otaku@example.com", "comiquero@example.com",
			"cliente01@example.com", "cliente02@example.com", "cliente03@example.com", "cliente04@example.com",
			"cliente05@example.com", "cliente06@example.com", "cliente07@example.com", "cliente08@example.com",
			"cliente09@example.com", "cliente10@example.com", "cliente11@example.com", "cliente12@example.com",
			"cliente13@example.com", "cliente14@example.com", "cliente15@example.com");

	@Test
	@Order(20)
	@DisplayName("SC-006 / US2-1..3: las 21 cuentas habilitadas inician sesion con su rol; la bloqueada se rechaza")
	void shouldLogInEveryAccountWithTheExpectedRole() {
		for (String email : ACCOUNTS) {
			String role = email.startsWith("admin@") || email.startsWith("operaciones@") ? "ADMIN" : "CUSTOMER";
			assertThat(get("/api/v1/users/me", email).get("role").asString()).as(email).isEqualTo(role);
		}
		EntityExchangeResult<String> blocked = call(HttpMethod.POST, "/api/v1/auth/login", null,
				"{\"email\":\"bloqueado@example.com\",\"password\":\"" + PASSWORD + "\"}");
		EntityExchangeResult<String> invalid = call(HttpMethod.POST, "/api/v1/auth/login", null,
				"{\"email\":\"bloqueado@example.com\",\"password\":\"incorrecta-123\"}");
		assertThat(blocked.getStatus().value()).isEqualTo(invalid.getStatus().value()).isEqualTo(401);
		assertThat(json(blocked).get("type")).isEqualTo(json(invalid).get("type"));
		assertThat(count("SELECT count(*) FROM users WHERE id::text LIKE '5eed0000-%'")).isEqualTo(22);
	}

	@Test
	@Order(21)
	@DisplayName("FR-006a: el listado de usuarios y el de productos de administracion paginan; hay DRAFT, PUBLISHED y UNPUBLISHED")
	void shouldPaginateAdminListsAndCoverPublicationStates() {
		assertThat(get("/api/v1/admin/users", "admin@mangateca.example").at("/page/totalPages").asInt())
			.isGreaterThanOrEqualTo(2);
		assertThat(get("/api/v1/admin/products", "admin@mangateca.example").at("/page/totalPages").asInt())
			.isGreaterThanOrEqualTo(2);
		for (String status : List.of("DRAFT", "PUBLISHED", "UNPUBLISHED")) {
			assertThat(get("/api/v1/admin/products?status=" + status, "admin@mangateca.example")
				.at("/page/totalElements")
				.asInt()).as(status).isGreaterThanOrEqualTo(1);
		}
	}

	@Test
	@Order(22)
	@DisplayName("FR-011: perfiles con y sin telefono y con distinto numero de direcciones")
	void shouldHaveProfilesWithDifferentCompleteness() {
		assertThat(get("/api/v1/users/me", "cliente@mangateca.example").get("phone").isNull()).isFalse();
		JsonNode addresses = get("/api/v1/users/me/addresses", "cliente@mangateca.example");
		assertThat(addresses.at("/page/totalElements").asInt()).isEqualTo(3);
		int defaults = 0;
		for (JsonNode address : addresses.get("content")) {
			defaults += address.get("isDefault").asBoolean() ? 1 : 0;
		}
		assertThat(defaults).isEqualTo(1);
		assertThat(get("/api/v1/users/me/addresses", "comiquero@example.com").at("/page/totalElements").asInt())
			.isZero();
		assertThat(get("/api/v1/users/me", "otaku@example.com").get("phone").isNull()).isTrue();
	}

	@Test
	@Order(23)
	@DisplayName("R6 capa 3: cada correo semilla se construye con el VO Email")
	void shouldBuildEveryEmailWithTheDomainValueObject() {
		List<String> emails = this.jdbc.queryForList("SELECT email FROM users WHERE id::text LIKE '5eed0000-%'",
				String.class);

		assertThat(emails).hasSize(22).allSatisfy(email -> assertThat(new Email(email).value()).isEqualTo(email));
	}

	// ------------------------------------------------------------------ US3 (T012)

	@Test
	@Order(30)
	@DisplayName("US3-1 / FR-015: el cliente principal tiene 2+ paginas de ordenes con lineas, direccion e historial cronologico")
	void shouldShowTheMainCustomerOrderHistory() {
		JsonNode page = get("/api/v1/orders", "cliente@mangateca.example");
		assertThat(page.at("/page/totalPages").asInt()).isGreaterThanOrEqualTo(2);

		JsonNode all = get("/api/v1/orders?size=100", "cliente@mangateca.example");
		Set<String> statuses = new HashSet<>();
		for (JsonNode summary : all.get("content")) {
			statuses.add(summary.get("status").asString());
			JsonNode detail = get("/api/v1/orders/" + summary.get("id").asString(), "cliente@mangateca.example");
			assertThat(detail.get("lines")).isNotEmpty();
			assertThat(detail.get("shippingAddress").isNull()).isFalse();
			Instant previous = Instant.MIN;
			for (JsonNode change : detail.get("statusHistory")) {
				Instant at = Instant.parse(change.get("changedAt").asString());
				assertThat(at).isAfterOrEqualTo(previous);
				previous = at;
			}
		}
		assertThat(all.at("/page/totalElements").asInt()).isEqualTo(22);
		assertThat(statuses).contains("DELIVERED", "PAID", "SHIPPED", "CANCELLED");
	}

	@Test
	@Order(31)
	@DisplayName("US3-2 / FR-013: el administrador ve 30+ ordenes y al menos una por estado")
	void shouldShowOrdersInEveryStatusToTheAdministrator() {
		for (String status : List.of("PENDING_PAYMENT", "PAID", "SHIPPED", "DELIVERED", "CANCELLED")) {
			assertThat(get("/api/v1/admin/orders?status=" + status, "admin@mangateca.example")
				.at("/page/totalElements")
				.asInt()).as(status).isGreaterThanOrEqualTo(1);
		}
		JsonNode all = get("/api/v1/admin/orders", "admin@mangateca.example");
		assertThat(all.at("/page/totalElements").asInt()).isGreaterThanOrEqualTo(30);
		assertThat(all.at("/page/totalPages").asInt()).isGreaterThanOrEqualTo(2);
	}

	@Test
	@Order(32)
	@DisplayName("US3-5 / FR-014: hay canceladas por CUSTOMER, EXPIRED y ADMIN, y la de ADMIN tiene reembolso por el total")
	void shouldCoverEveryCancellationReason() {
		Set<String> reasons = new HashSet<>();
		JsonNode cancelled = get("/api/v1/admin/orders?status=CANCELLED&size=100", "admin@mangateca.example");
		for (JsonNode summary : cancelled.get("content")) {
			JsonNode detail = get("/api/v1/admin/orders/" + summary.get("id").asString(), "admin@mangateca.example");
			String reason = detail.get("cancellationReason").asString();
			reasons.add(reason);
			if ("ADMIN".equals(reason) && !detail.get("refund").isNull()) {
				assertThat(detail.at("/refund/amount").asLong()).isEqualTo(detail.get("total").asLong());
			}
		}
		assertThat(reasons).containsExactlyInAnyOrder("CUSTOMER", "EXPIRED", "ADMIN");
		assertThat(count("SELECT count(*) FROM refunds r JOIN orders o ON o.id = r.order_id "
				+ "WHERE o.cancellation_reason = 'ADMIN' AND r.amount = o.total")).isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(33)
	@DisplayName("FR-015: hay una orden con un pago DECLINED seguido de APPROVED y una PENDING_PAYMENT con DECLINED")
	void shouldHavePaymentAttemptScenarios() {
		assertThat(count("SELECT count(*) FROM orders o WHERE EXISTS (SELECT 1 FROM payment_attempts d "
				+ "JOIN payment_attempts a ON a.order_id = d.order_id AND a.result = 'APPROVED' "
				+ "AND a.attempted_at > d.attempted_at WHERE d.order_id = o.id AND d.result = 'DECLINED')"))
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM orders o WHERE o.status = 'PENDING_PAYMENT' AND EXISTS "
				+ "(SELECT 1 FROM payment_attempts d WHERE d.order_id = o.id AND d.result = 'DECLINED')"))
			.isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(34)
	@DisplayName("FR-006 / R5: toda orden pendiente vence 30 minutos despues de su creacion, en el futuro")
	void shouldKeepPendingOrdersPayable() {
		assertThat(count("SELECT count(*) FROM orders WHERE status = 'PENDING_PAYMENT'")).isGreaterThanOrEqualTo(2);
		assertThat(count("SELECT count(*) FROM orders WHERE status = 'PENDING_PAYMENT' "
				+ "AND (payment_deadline <= now() OR payment_deadline <> created_at + interval '30 minutes')"))
			.isZero();
	}

	@Test
	@Order(35)
	@DisplayName("SC-004: el stock de cada producto y el total de cada orden cuadran")
	void shouldBalanceStockAndOrderTotals() {
		assertThat(count("SELECT count(*) FROM stock_levels s WHERE s.quantity <> COALESCE((SELECT sum(delta) "
				+ "FROM stock_movements m WHERE m.product_id = s.product_id), 0)")).isZero();
		assertThat(count("SELECT count(*) FROM orders o WHERE o.total <> (SELECT sum(subtotal) FROM order_lines l "
				+ "WHERE l.order_id = o.id) + o.shipping_cost")).isZero();
	}

	@Test
	@Order(36)
	@DisplayName("US3-6 / FR-009 / FR-016: Berserk, Vol. 1 tiene 2+ paginas de movimientos de todos los motivos")
	void shouldShowEveryStockMovementReason() {
		JsonNode movements = get("/api/v1/admin/products/" + BERSERK_1 + "/stock-movements", "admin@mangateca.example");
		assertThat(movements.at("/page/totalPages").asInt()).isGreaterThanOrEqualTo(2);

		Set<String> reasons = new HashSet<>(this.jdbc.queryForList("SELECT DISTINCT reason FROM stock_movements",
				String.class));
		assertThat(reasons).contains("RESTOCK", "CORRECTION", "LOSS", "ORDER", "RELEASE", "RETURN");
		assertThat(count("SELECT count(*) FROM stock_movements WHERE reason IN ('RESTOCK', 'CORRECTION', 'LOSS') "
				+ "AND admin_email <> 'operaciones@mangateca.example'")).isZero();
	}

	@Test
	@Order(37)
	@DisplayName("US1-4 / FR-008: entre los publicados hay agotados, con stock bajo y con stock holgado")
	void shouldCoverStockLevels() {
		String base = "SELECT count(*) FROM stock_levels s JOIN products p ON p.id = s.product_id "
				+ "WHERE p.status = 'PUBLISHED' AND ";
		assertThat(count(base + "s.quantity = 0")).isGreaterThanOrEqualTo(1);
		assertThat(count(base + "s.quantity BETWEEN 1 AND 5")).isGreaterThanOrEqualTo(1);
		assertThat(count(base + "s.quantity > 5")).isGreaterThanOrEqualTo(1);
	}

	@Test
	@Order(38)
	@DisplayName("FR-012: carritos para checkout feliz y rechazado, vacio y ausente")
	void shouldHaveCartScenarios() {
		assertThat(get("/api/v1/carts/me", "cliente@mangateca.example").get("items")).hasSize(3);
		JsonNode lectora = get("/api/v1/carts/me", "lectora@example.com").get("items");
		assertThat(lectora).hasSize(1);
		Integer stock = this.jdbc.queryForObject("SELECT quantity FROM stock_levels WHERE product_id = ?::uuid",
				Integer.class, lectora.get(0).get("productId").asString());
		assertThat(lectora.get(0).get("quantity").asInt()).isGreaterThan(stock);
		assertThat(get("/api/v1/carts/me", "otaku@example.com").get("items")).isEmpty();
		assertThat(count("SELECT count(*) FROM carts c JOIN users u ON u.id = c.customer_id "
				+ "WHERE u.email = 'comiquero@example.com'")).isZero();
		assertThat(count("SELECT count(*) FROM carts c JOIN users u ON u.id = c.customer_id "
				+ "WHERE u.email = 'otaku@example.com'")).isEqualTo(1);
	}

	@Test
	@Order(39)
	@DisplayName("R6 capa 3: los importes semilla se construyen con el VO Money")
	void shouldBuildEveryAmountWithTheDomainValueObject() {
		List<Long> amounts = this.jdbc.queryForList("SELECT price::bigint FROM products UNION ALL "
				+ "SELECT unit_price::bigint FROM order_lines UNION ALL SELECT subtotal::bigint FROM order_lines "
				+ "UNION ALL SELECT total::bigint FROM orders UNION ALL SELECT amount::bigint FROM payment_attempts "
				+ "UNION ALL SELECT amount::bigint FROM refunds", Long.class);

		assertThat(amounts).isNotEmpty().allSatisfy(amount -> assertThat(Money.clp(amount).amount().signum()).isOne());
	}

	// ------------------------------------------------------------------ flujos que mutan datos (T010 (5), T013)

	@Test
	@Order(90)
	@DisplayName("SC-007 / US3-3: el cliente inicia el pago (202 PENDING) y la notificación de la pasarela lo deja PAID")
	void shouldPayTheCurrentPendingOrder() throws Exception {
		String orderId = "5eed0000-0008-4000-8000-000000000006";

		EntityExchangeResult<String> accepted = call(HttpMethod.POST, "/api/v1/orders/" + orderId + "/payments",
				"otaku@example.com", "{\"paymentToken\":\"tok_visa\"}", Map.of("Idempotency-Key", "seed-pay-order-6"));

		assertThat(accepted.getStatus().value()).as(accepted.getResponseBody()).isEqualTo(202);
		JsonNode pendingOrder = get("/api/v1/orders/" + orderId, "otaku@example.com");
		assertThat(pendingOrder.get("status").asString()).isEqualTo("PENDING_PAYMENT");
		String gatewayPaymentId = this.jdbc.queryForObject(
				"SELECT gateway_reference FROM payment_attempts WHERE order_id = ?::uuid AND result = 'PENDING'",
				String.class, orderId);
		assertThat(gatewayPaymentId).isNotBlank();

		String webhookBody = "{\"action\":\"payment.updated\",\"type\":\"payment\",\"data\":{\"id\":\"" + gatewayPaymentId
				+ "\"}}";
		String ts = String.valueOf(Instant.now().toEpochMilli());
		String requestId = "seed-webhook-order-6";
		String signature = signWebhook("test-webhook-secret-not-for-production-32b", ts, requestId, gatewayPaymentId);
		EntityExchangeResult<String> webhook = call(HttpMethod.POST,
				"/api/v1/webhooks/payments?data.id=" + gatewayPaymentId + "&type=payment", null, webhookBody,
				Map.of("x-signature", "ts=" + ts + ",v1=" + signature, "x-request-id", requestId));
		assertThat(webhook.getStatus().value()).as(webhook.getResponseBody()).isEqualTo(200);

		JsonNode order = get("/api/v1/orders/" + orderId, "otaku@example.com");
		assertThat(order.get("status").asString()).isEqualTo("PAID");
	}

	private static String signWebhook(String secret, String ts, String requestId, String dataId) throws Exception {
		javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
		mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8),
				"HmacSHA256"));
		byte[] digest = mac.doFinal(
				("id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";")
					.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		return java.util.HexFormat.of().formatHex(digest);
	}

	@Test
	@Order(91)
	@DisplayName("SC-007 / US3-4: un administrador avanza una orden pagada a SHIPPED y a DELIVERED")
	void shouldAdvanceAPaidOrder() {
		String uri = "/api/v1/admin/orders/5eed0000-0008-4000-8000-000000000004/status";

		assertThat(call(HttpMethod.PUT, uri, "admin@mangateca.example",
				"{\"status\":\"SHIPPED\",\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"CHX-SEED-0004\"}")
			.getStatus()
			.value())
			.isEqualTo(200);
		assertThat(call(HttpMethod.PUT, uri, "admin@mangateca.example", "{\"status\":\"DELIVERED\"}").getStatus().value())
			.isEqualTo(200);
	}

	@Test
	@Order(92)
	@DisplayName("US3-7: el checkout del carrito de cliente@mangateca.example responde 201 con Location")
	void shouldCheckOutTheMainCustomerCart() {
		long total = get("/api/v1/carts/me", "cliente@mangateca.example").get("total").asLong();

		EntityExchangeResult<String> placed = call(HttpMethod.POST, "/api/v1/orders", "cliente@mangateca.example",
				checkoutBody(total));

		assertThat(placed.getStatus().value()).as(placed.getResponseBody()).isEqualTo(201);
		assertThat(placed.getResponseHeaders().getFirst(HttpHeaders.LOCATION)).isNotBlank();
	}

	@Test
	@Order(93)
	@DisplayName("US3-7: el checkout del carrito de lectora@example.com se rechaza por stock insuficiente (409)")
	void shouldRejectTheCheckoutWithoutStock() {
		long total = get("/api/v1/carts/me", "lectora@example.com").get("total").asLong();

		EntityExchangeResult<String> placed = call(HttpMethod.POST, "/api/v1/orders", "lectora@example.com",
				checkoutBody(total));

		assertThat(placed.getStatus().value()).as(placed.getResponseBody()).isEqualTo(409);
		assertThat(placed.getResponseHeaders().getContentType().toString()).contains("application/problem+json");
	}

	@Test
	@Order(95)
	@DisplayName("US2-4: un administrador cambia el rol de operaciones@ a CUSTOMER; su propia degradacion sigue siendo 409")
	void shouldChangeARoleButKeepTheSelfAdministrationGuard() {
		String roleUri = "/api/v1/admin/users/" + OPERACIONES_ID + "/role";

		assertThat(call(HttpMethod.PUT, roleUri, "admin@mangateca.example", "{\"role\":\"CUSTOMER\"}").getStatus()
			.value()).isEqualTo(200);
		EntityExchangeResult<String> self = call(HttpMethod.PUT, "/api/v1/admin/users/" + ADMIN_ID + "/role",
				"admin@mangateca.example", "{\"role\":\"CUSTOMER\"}");
		assertThat(self.getStatus().value()).isEqualTo(409);
		assertThat(self.getResponseBody()).contains("self-administration");

		// Se restablece el rol para que el resto de las comprobaciones (admin-actor) sigan validas.
		assertThat(call(HttpMethod.PUT, roleUri, "admin@mangateca.example", "{\"role\":\"ADMIN\"}").getStatus().value())
			.isEqualTo(200);
	}

	@Test
	@Order(104)
	@DisplayName("FR-016 / SC-005 (019): la semilla de auditoría tiene los 5 tipos, 2 autores y 2 fechas, sin entradas futuras")
	void shouldSeedEveryAuditChangeTypeWithSeveralAuthorsAndDays() {
		String seeded = " FROM admin_audit_entries WHERE id::text LIKE '5eed0000-0010-%'";

		Integer types = this.jdbc.queryForObject("SELECT count(DISTINCT change_type)" + seeded, Integer.class);
		Integer actors = this.jdbc.queryForObject("SELECT count(DISTINCT actor_id)" + seeded, Integer.class);
		Integer days = this.jdbc.queryForObject("SELECT count(DISTINCT date_trunc('day', occurred_at))" + seeded,
				Integer.class);
		Integer future = this.jdbc.queryForObject("SELECT count(*)" + seeded + " AND occurred_at > now()",
				Integer.class);

		assertThat(types).isEqualTo(6);
		assertThat(actors).isGreaterThanOrEqualTo(2);
		assertThat(days).isGreaterThanOrEqualTo(2);
		assertThat(future).isZero();
	}

	@Test
	@Order(104)
	@DisplayName("FR-016 (019): cada ajuste de stock auditado coincide con un movimiento manual de la semilla (producto, cantidad, motivo, nota, instante) y viceversa")
	void shouldMatchEveryAuditedStockAdjustmentWithAManualMovement() {
		Integer unmatchedEntries = this.jdbc.queryForObject("""
				SELECT count(*) FROM admin_audit_entries e
				WHERE e.id::text LIKE '5eed0000-0010-%' AND e.change_type = 'STOCK_ADJUSTMENT'
				  AND NOT EXISTS (SELECT 1 FROM stock_movements m
				    WHERE m.product_id = e.resource_id AND m.admin_id = e.actor_id
				      AND m.quantity_after::text = e.new_value AND (m.quantity_after - m.delta)::text = e.previous_value
				      AND m.reason = e.reason AND m.note IS NOT DISTINCT FROM e.note AND m.created_at = e.occurred_at)
				""", Integer.class);
		Integer manualMovements = this.jdbc.queryForObject(
				"SELECT count(*) FROM stock_movements WHERE admin_id IS NOT NULL AND id::text LIKE '5eed0000-000d-%'",
				Integer.class);
		Integer auditedAdjustments = this.jdbc.queryForObject("""
				SELECT count(*) FROM admin_audit_entries
				WHERE id::text LIKE '5eed0000-0010-%' AND change_type = 'STOCK_ADJUSTMENT'
				""", Integer.class);

		assertThat(unmatchedEntries).isZero();
		assertThat(auditedAdjustments).isPositive().isEqualTo(manualMovements);
	}

	@Test
	@Order(104)
	@DisplayName("FR-016 (019): cada cambio de estado de orden auditado coincide con una fila de historial administrativo (orden, estado, nota, autor, instante) y viceversa")
	void shouldMatchEveryAuditedOrderTransitionWithAnAdministrativeHistoryRow() {
		Integer unmatchedEntries = this.jdbc.queryForObject("""
				SELECT count(*) FROM admin_audit_entries e
				WHERE e.id::text LIKE '5eed0000-0010-%' AND e.change_type = 'ORDER_STATUS'
				  AND NOT EXISTS (SELECT 1 FROM order_status_changes c
				    WHERE c.order_id = e.resource_id AND c.admin_id = e.actor_id AND c.status = e.new_value
				      AND c.note IS NOT DISTINCT FROM e.note AND c.changed_at = e.occurred_at)
				""", Integer.class);
		Integer adminTransitions = this.jdbc.queryForObject(
				"SELECT count(*) FROM order_status_changes WHERE admin_id IS NOT NULL AND id::text LIKE '5eed0000-000a-%'",
				Integer.class);
		Integer auditedTransitions = this.jdbc.queryForObject("""
				SELECT count(*) FROM admin_audit_entries
				WHERE id::text LIKE '5eed0000-0010-%' AND change_type = 'ORDER_STATUS'
				""", Integer.class);
		Integer refundedCancellations = this.jdbc.queryForObject("""
				SELECT count(*) FROM admin_audit_entries e JOIN refunds r ON r.order_id = e.resource_id
				WHERE e.id::text LIKE '5eed0000-0010-%' AND e.new_value = 'CANCELLED'
				  AND e.refund_reference = r.gateway_reference
				""", Integer.class);

		assertThat(unmatchedEntries).isZero();
		assertThat(auditedTransitions).isPositive().isEqualTo(adminTransitions);
		assertThat(refundedCancellations).isPositive();
	}

	// ------------------------------------------------------------------ 021: informes del panel de administración
	// Los cuatro tests van con @Order 1 a 4: leen la semilla antes de que otros tests paguen, despachen o creen órdenes.

	private static final String STORE_ZONE = "America/Santiago";

	private static String salesRange() {
		java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of(STORE_ZONE));
		return "from=" + today.minusDays(119) + "&to=" + today;
	}

	/** Totales de ventas calculados con SQL independiente: fecha de pago en la zona de la tienda, sin pasar por la API. */
	private Map<String, Object> independentSales() {
		java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of(STORE_ZONE));
		return this.jdbc.queryForMap("""
				SELECT coalesce(sum(o.products_subtotal), 0) AS amount, count(*) AS orders, coalesce(sum(o.total_quantity), 0) AS units
				FROM orders o JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
				WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
				  AND CAST(c.changed_at AT TIME ZONE 'America/Santiago' AS date) BETWEEN ? AND ?
				""", java.sql.Date.valueOf(today.minusDays(119)), java.sql.Date.valueOf(today));
	}

	@Test
	@Order(1)
	@DisplayName("021 SC-002: las ventas por DAY, WEEK y MONTH coinciden entre sí y con un SQL independiente; las reembolsadas no suman")
	void shouldReportSalesThatMatchAnIndependentCalculation() {
		Map<String, Object> expected = independentSales();
		long expectedAmount = ((Number) expected.get("amount")).longValue();
		long expectedOrders = ((Number) expected.get("orders")).longValue();
		long expectedUnits = ((Number) expected.get("units")).longValue();

		for (String grouping : List.of("DAY", "WEEK", "MONTH")) {
			JsonNode totals = get("/api/v1/admin/reports/sales?" + salesRange() + "&groupBy=" + grouping,
					"admin@mangateca.example")
				.get("totals");
			assertThat(totals.get("amount").asLong()).as(grouping + " amount").isEqualTo(expectedAmount);
			assertThat(totals.get("orders").asLong()).as(grouping + " orders").isEqualTo(expectedOrders);
			assertThat(totals.get("units").asLong()).as(grouping + " units").isEqualTo(expectedUnits);
		}
		assertThat(expectedOrders).isPositive();
		JsonNode daily = get("/api/v1/admin/reports/sales?" + salesRange(), "admin@mangateca.example").get("intervals");
		long daysWithSales = 0;
		for (JsonNode interval : daily) {
			if (interval.get("orders").asLong() > 0) {
				daysWithSales++;
			}
		}
		assertThat(daysWithSales).isGreaterThanOrEqualTo(3);
		Integer refundedStatus = this.jdbc.queryForObject("""
				SELECT count(*) FROM orders WHERE status = 'CANCELLED'
				  AND id IN ('5eed0000-0008-4000-8000-000000001017', '5eed0000-0008-4000-8000-000000001027',
				             '5eed0000-0008-4000-8000-000000003009')
				""", Integer.class);
		Integer paidThenCancelled = this.jdbc.queryForObject("""
				SELECT count(*) FROM orders o WHERE o.status = 'CANCELLED'
				  AND EXISTS (SELECT 1 FROM order_status_changes c WHERE c.order_id = o.id AND c.status = 'PAID')
				""", Integer.class);
		assertThat(refundedStatus).isEqualTo(3);
		assertThat(paidThenCancelled).isEqualTo(3);
	}

	@Test
	@Order(2)
	@DisplayName("021 SC-002: el ranking de más vendidos coincide en orden, unidades y montos con un SQL independiente")
	void shouldReportBestSellersThatMatchAnIndependentCalculation() {
		java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of(STORE_ZONE));
		List<Map<String, Object>> expected = this.jdbc.queryForList("""
				SELECT l.product_id AS id, sum(l.quantity) AS units, sum(l.subtotal) AS amount
				FROM orders o
				JOIN order_status_changes c ON c.order_id = o.id AND c.status = 'PAID'
				JOIN order_lines l ON l.order_id = o.id
				WHERE o.status IN ('PAID', 'SHIPPED', 'DELIVERED')
				  AND CAST(c.changed_at AT TIME ZONE 'America/Santiago' AS date) BETWEEN ? AND ?
				GROUP BY l.product_id ORDER BY units DESC, amount DESC, l.product_id ASC LIMIT 50
				""", java.sql.Date.valueOf(today.minusDays(119)), java.sql.Date.valueOf(today));

		JsonNode items = get("/api/v1/admin/reports/best-sellers?" + salesRange() + "&limit=50",
				"admin@mangateca.example")
			.get("items");

		assertThat(expected).isNotEmpty();
		assertThat(items).hasSize(expected.size());
		for (int i = 0; i < expected.size(); i++) {
			assertThat(items.get(i).get("productId").asString()).as("producto " + i)
				.isEqualTo(expected.get(i).get("id").toString());
			assertThat(items.get(i).get("units").asLong()).as("unidades " + i)
				.isEqualTo(((Number) expected.get(i).get("units")).longValue());
			assertThat(items.get(i).get("amount").asLong()).as("monto " + i)
				.isEqualTo(((Number) expected.get(i).get("amount")).longValue());
		}
	}

	@Test
	@Order(3)
	@DisplayName("021: 7 órdenes PAID pendientes de despacho y las PENDING_PAYMENT coinciden con el conteo SQL")
	void shouldReportPendingOrders() {
		JsonNode report = get("/api/v1/admin/reports/pending-orders", "admin@mangateca.example");

		long pendingPayment = count("SELECT count(*) FROM orders WHERE status = 'PENDING_PAYMENT'");
		assertThat(report.get("paidCount").asLong()).isEqualTo(7);
		assertThat(report.get("pendingPaymentCount").asLong()).isEqualTo(pendingPayment);
		assertThat(report.get("totalCount").asLong()).isEqualTo(7 + pendingPayment);
		Set<String> paidIds = new HashSet<>();
		report.get("orders").forEach(order -> {
			if ("PAID".equals(order.get("status").asString())) {
				paidIds.add(order.get("id").asString());
			}
		});
		assertThat(paidIds).containsExactlyInAnyOrder("5eed0000-0008-4000-8000-000000000004",
				"5eed0000-0008-4000-8000-000000001018", "5eed0000-0008-4000-8000-000000001020",
				"5eed0000-0008-4000-8000-000000001024", "5eed0000-0008-4000-8000-000000001028",
				"5eed0000-0008-4000-8000-000000001030", "5eed0000-0008-4000-8000-000000003002");
	}

	@Test
	@Order(4)
	@DisplayName("021: el stock bajo informa umbral 5, al menos 2 agotados publicados y ningún borrador ni despublicado")
	void shouldReportLowStockOfPublishedProducts() {
		JsonNode report = get("/api/v1/admin/reports/low-stock-products", "admin@mangateca.example");

		assertThat(report.get("threshold").asInt()).isEqualTo(5);
		assertThat(report.get("outOfStockCount").asLong()).isGreaterThanOrEqualTo(2);
		List<String> titles = new ArrayList<>();
		report.get("products").forEach(product -> {
			titles.add(product.get("title").asString());
			assertThat(product.get("quantity").asInt()).isLessThanOrEqualTo(5);
			assertThat(count("SELECT count(*) FROM products WHERE status <> 'PUBLISHED' AND id = '"
					+ product.get("productId").asString() + "'")).isZero();
		});
		assertThat(titles).contains("The Walking Dead, Vol. 1", "Saga, Vol. 2", "Tokyo Ghoul, Vol. 1");
		long lowPublished = count("""
				SELECT count(*) FROM stock_levels s JOIN products p ON p.id = s.product_id
				WHERE p.status = 'PUBLISHED' AND s.quantity <= 5""");
		assertThat(report.get("lowStockCount").asLong()).isEqualTo(lowPublished);
	}

	private static final String REVIEWED_P = "5eed0000-0005-4000-8000-000000000010";

	private static final String REVIEW_Q = "5eed0000-0005-4000-8000-000000000039";

	private static final String REVIEW_R = "5eed0000-0005-4000-8000-000000000003";

	private static final String REVIEW_S = "5eed0000-0005-4000-8000-000000000022";

	@Test
	@Order(5)
	@DisplayName("023: cada escenario de reseñas existe (P con 3 visibles y 3 calificaciones, editada, oculta, Q, R y S)")
	void shouldHaveEveryReviewScenario() {
		assertThat(count("SELECT count(*) FROM reviews WHERE product_id = '" + REVIEWED_P + "' AND status = 'VISIBLE'"))
			.isGreaterThanOrEqualTo(3);
		assertThat(count("SELECT count(DISTINCT rating) FROM reviews WHERE product_id = '" + REVIEWED_P
				+ "' AND status = 'VISIBLE'")).isGreaterThanOrEqualTo(3);
		assertThat(count("SELECT count(*) FROM reviews WHERE product_id = '" + REVIEWED_P
				+ "' AND edited_at IS NOT NULL AND edited_at > created_at")).isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM reviews r JOIN users a ON a.id = r.hidden_by WHERE r.product_id = '"
				+ REVIEWED_P + "' AND r.status = 'HIDDEN' AND r.hidden_reason IS NOT NULL"
				+ " AND r.hidden_at > r.created_at AND lower(a.email) = 'admin@mangateca.example'"))
			.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM reviews WHERE product_id = '" + REVIEW_Q + "'")).isZero();
		assertThat(count("SELECT count(*) FROM products WHERE status = 'PUBLISHED' AND id = '" + REVIEW_Q + "'"))
			.isEqualTo(1);

		JsonNode reviewable = get("/api/v1/users/me/reviewable-products?size=100", "cliente@mangateca.example");
		List<String> reviewableIds = new ArrayList<>();
		reviewable.get("content").forEach(item -> reviewableIds.add(item.get("productId").asString()));
		assertThat(reviewableIds).contains(REVIEW_R);
		assertThat(reviewableIds).doesNotContain(REVIEWED_P);

		int before = count("SELECT count(*) FROM reviews");
		EntityExchangeResult<String> notReceived = call(HttpMethod.POST, "/api/v1/users/me/reviews",
				"otaku@example.com", "{\"productId\":\"" + REVIEW_S + "\",\"rating\":4}");
		assertThat(notReceived.getStatus().value()).as(notReceived.getResponseBody()).isEqualTo(409);
		assertThat(json(notReceived).get("type").asString())
			.isEqualTo("urn:mangateca:problem:review-product-not-received");
		assertThat(count("SELECT count(*) FROM reviews")).isEqualTo(before);
	}

	@Test
	@Order(6)
	@DisplayName("023 SC-003: el resumen de calificaciones de P, Q y R coincide con un cálculo SQL independiente")
	void shouldMatchRatingSummariesWithIndependentSql() {
		for (String productId : List.of(REVIEWED_P, REVIEW_Q, REVIEW_R)) {
			long visible = count("SELECT count(*) FROM reviews WHERE status = 'VISIBLE' AND product_id = '" + productId
					+ "'");
			String average = this.jdbc.queryForObject("SELECT round(avg(rating)::numeric, 1)::text FROM reviews"
					+ " WHERE status = 'VISIBLE' AND product_id = '" + productId + "'", String.class);

			JsonNode detail = get("/api/v1/products/" + productId, null).get("rating");

			assertThat(detail.get("count").asLong()).as(productId).isEqualTo(visible);
			if (average == null) {
				assertThat(detail.has("average")).as(productId).isFalse();
			}
			else {
				assertThat(detail.get("average").decimalValue()).as(productId)
					.isEqualByComparingTo(new java.math.BigDecimal(average));
			}
			for (JsonNode star : detail.get("distribution")) {
				assertThat(star.get("count").asLong()).as(productId + " " + star.get("stars"))
					.isEqualTo(count("SELECT count(*) FROM reviews WHERE status = 'VISIBLE' AND product_id = '"
							+ productId + "' AND rating = " + star.get("stars").asInt()));
			}
			JsonNode listed = null;
			for (JsonNode card : get("/api/v1/products?size=100", null).get("content")) {
				if (productId.equals(card.get("id").asString())) {
					listed = card.get("rating");
				}
			}
			assertThat(listed).as("tarjeta de " + productId).isNotNull();
			assertThat(listed.get("count").asLong()).isEqualTo(visible);
		}
	}

	@Test
	@Order(7)
	@DisplayName("023: la lista pública de P no contiene la reseña oculta")
	void shouldNotListTheHiddenReview() {
		JsonNode page = get("/api/v1/products/" + REVIEWED_P + "/reviews?size=100", null);

		assertThat(page.get("content")).hasSize(count("SELECT count(*) FROM reviews WHERE status = 'VISIBLE'"
				+ " AND product_id = '" + REVIEWED_P + "'"));
		page.get("content").forEach(review -> assertThat(review.get("comment").asString())
			.doesNotContain("Pésimo"));
	}

	private static final String WISH_D = "5eed0000-0005-4000-8000-000000000003";

	private static final String WISH_Q = "5eed0000-0005-4000-8000-000000000010";

	private static final String WISH_WALKING_DEAD = "5eed0000-0005-4000-8000-000000000031";

	private static final String WISH_ALCHEMIST = "5eed0000-0005-4000-8000-000000000012";

	private static final String WISH_X = "5eed0000-0005-4000-8000-000000000043";

	private static final String LECTORA_ID = "5eed0000-0006-4000-8000-000000000003";

	private static final String CLIENTE01_ID = "5eed0000-0006-4000-8000-000000001003";

	private static final String CLIENTE02_ID = "5eed0000-0006-4000-8000-000000001004";

	private static final String OTAKU_ID = "5eed0000-0006-4000-8000-000000000004";

	@Test
	@Order(8)
	@DisplayName("024: cada escenario de lista de deseos y avisos existe (D, agotado, despublicado, X, avisos de cliente01, otaku vacío, Q fuera)")
	void shouldHaveEveryWishlistScenario() {
		for (String product : List.of(WISH_D, WISH_Q)) {
			assertThat(count("SELECT count(*) FROM products p JOIN stock_levels s ON s.product_id = p.id WHERE p.id = '"
					+ product + "' AND p.status = 'PUBLISHED' AND s.quantity >= 1")).as(product).isEqualTo(1);
		}
		assertThat(count("SELECT count(DISTINCT added_at) FROM wishlist_items WHERE customer_id = '" + LECTORA_ID
				+ "' AND product_id IN ('" + WISH_D + "', '" + WISH_WALKING_DEAD + "', '" + WISH_ALCHEMIST + "')"))
			.isEqualTo(3);
		assertThat(count("SELECT count(*) FROM wishlist_items WHERE product_id = '" + WISH_X + "' AND customer_id IN ('"
				+ CLIENTE01_ID + "', '" + CLIENTE02_ID + "')")).isEqualTo(2);
		assertThat(count("SELECT quantity FROM stock_levels WHERE product_id = '" + WISH_X + "'")).isZero();
		assertThat(count("SELECT count(*) FROM restock_alerts WHERE customer_id = '" + CLIENTE01_ID
				+ "' AND NOT read")).isGreaterThanOrEqualTo(2);
		assertThat(count("SELECT count(*) FROM restock_alerts WHERE customer_id = '" + CLIENTE01_ID + "' AND read"))
			.isGreaterThanOrEqualTo(1);
		assertThat(count("SELECT count(*) FROM restock_alerts WHERE id::text LIKE '5eed0000-0012-4000-8000-%'"))
			.isEqualTo(count("SELECT count(*) FROM restock_alerts"));
		assertThat(count("SELECT count(*) FROM wishlist_items WHERE customer_id = '" + OTAKU_ID + "'")).isZero();
		assertThat(count("SELECT count(*) FROM restock_alerts WHERE customer_id = '" + OTAKU_ID + "'")).isZero();
		assertThat(count("SELECT count(*) FROM wishlist_items WHERE product_id = '" + WISH_Q + "'")).isZero();

		JsonNode items = get("/api/v1/users/me/wishlist-items", "lectora@example.com").get("content");
		assertThat(items).hasSize(3);
		Map<String, JsonNode> byProduct = new HashMap<>();
		items.forEach(item -> byProduct.put(item.get("productId").asString(), item));
		assertThat(byProduct.get(WISH_D).get("available").asBoolean()).isTrue();
		assertThat(byProduct.get(WISH_D).has("price")).isTrue();
		assertThat(byProduct.get(WISH_WALKING_DEAD).get("available").asBoolean()).isFalse();
		assertThat(byProduct.get(WISH_WALKING_DEAD).has("price")).isTrue();
		assertThat(byProduct.get(WISH_ALCHEMIST).get("available").asBoolean()).isFalse();
		assertThat(byProduct.get(WISH_ALCHEMIST).has("price")).isFalse();
		assertThat(get("/api/v1/users/me/restock-alerts/unread-count", "cliente01@example.com").get("unreadCount")
			.asLong()).isGreaterThanOrEqualTo(2);
		assertThat(get("/api/v1/users/me/wishlist-items", "otaku@example.com").get("content")).isEmpty();
	}

	private static final String CLIENTE_ID = "5eed0000-0006-4000-8000-000000000002";

	@Test
	@Order(9)
	@DisplayName("012: tokens usado, expirado e invalidado por cuenta, ninguno vigente, y preferencia desactivada de cliente02")
	void shouldHaveEveryAccountRecoveryScenario() {
		for (String user : List.of(CLIENTE_ID, OTAKU_ID)) {
			assertThat(count("SELECT count(*) FROM password_recovery_tokens WHERE user_id = '" + user
					+ "' AND used_at IS NOT NULL")).as("usado de " + user).isEqualTo(1);
			assertThat(count("SELECT count(*) FROM password_recovery_tokens WHERE user_id = '" + user
					+ "' AND used_at IS NULL AND invalidated_at IS NULL AND expires_at < now()"))
				.as("expirado de " + user)
				.isEqualTo(1);
			assertThat(count("SELECT count(*) FROM password_recovery_tokens WHERE user_id = '" + user
					+ "' AND invalidated_at IS NOT NULL")).as("invalidado de " + user).isEqualTo(1);
		}
		assertThat(count("SELECT count(*) FROM password_recovery_tokens WHERE used_at IS NULL AND invalidated_at IS NULL"
				+ " AND expires_at >= now()")).as("ningún token vigente").isZero();
		assertThat(count("SELECT count(*) FROM password_recovery_tokens WHERE id::text LIKE '5eed0000-0013-4000-8000-%'"))
			.isEqualTo(count("SELECT count(*) FROM password_recovery_tokens"));
		assertThat(count("SELECT count(*) FROM password_recovery_tokens WHERE octet_length(token_hash) <> 32")).isZero();

		assertThat(count("SELECT count(*) FROM restock_email_preferences WHERE customer_id = '" + CLIENTE02_ID
				+ "' AND enabled = false")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM restock_email_preferences")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM restock_email_preferences WHERE customer_id = '" + CLIENTE01_ID + "'"))
			.as("cliente01 sin fila = activada")
			.isZero();
		assertThat(count("SELECT count(*) FROM restock_email_log")).isZero();

		assertThat(get("/api/v1/users/me/restock-email-preference", "cliente02@example.com").get("enabled").asBoolean())
			.isFalse();
		assertThat(get("/api/v1/users/me/restock-email-preference", "cliente01@example.com").get("enabled").asBoolean())
			.isTrue();
	}

	@Test
	@Order(9)
	@DisplayName("028: V10 cubre PENDING_PAYMENT con intento PENDING, PAID con notificaciones APPLIED+DUPLICATE y EXPIRED con aprobación tardía y Refund LATE_APPROVAL")
	void shouldHaveEveryAsyncPaymentScenario() {
		String pendingOrderId = "5eed0000-0008-4000-8000-000000001029";
		String paidOrderId = "5eed0000-0008-4000-8000-000000001030";
		String lateOrderId = "5eed0000-0008-4000-8000-000000001031";

		JsonNode pending = get("/api/v1/orders/" + pendingOrderId, "cliente11@example.com");
		assertThat(pending.get("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(pending.get("paymentAttempts")).singleElement()
			.satisfies(attempt -> assertThat(attempt.get("result").asString()).isEqualTo("PENDING"));

		JsonNode paid = get("/api/v1/orders/" + paidOrderId, "cliente12@example.com");
		assertThat(paid.get("status").asString()).isEqualTo("PAID");
		assertThat(paid.get("paymentAttempts")).singleElement()
			.satisfies(attempt -> assertThat(attempt.get("result").asString()).isEqualTo("APPROVED"));
		assertThat(count("SELECT count(*) FROM payment_notifications n JOIN payment_attempts p ON p.id = n.payment_attempt_id "
				+ "WHERE p.order_id = '" + paidOrderId + "' AND n.outcome = 'APPLIED'")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM payment_notifications n JOIN payment_attempts p ON p.id = n.payment_attempt_id "
				+ "WHERE p.order_id = '" + paidOrderId + "' AND n.outcome = 'DUPLICATE'")).isEqualTo(1);

		JsonNode late = get("/api/v1/orders/" + lateOrderId, "cliente13@example.com");
		assertThat(late.get("status").asString()).isEqualTo("CANCELLED");
		assertThat(late.get("cancellationReason").asString()).isEqualTo("EXPIRED");
		assertThat(late.get("paymentAttempts")).singleElement()
			.satisfies(attempt -> assertThat(attempt.get("result").asString()).isEqualTo("APPROVED"));
		assertThat(late.get("refund").isNull()).isFalse();
		assertThat(late.at("/refund/reason").asString()).isEqualTo("LATE_APPROVAL");
		assertThat(late.at("/refund/amount").asLong()).isEqualTo(late.get("total").asLong());
		assertThat(count("SELECT count(*) FROM payment_notifications n JOIN payment_attempts p ON p.id = n.payment_attempt_id "
				+ "WHERE p.order_id = '" + lateOrderId + "' AND n.outcome = 'APPLIED' AND p.resolved_at > "
				+ "(SELECT c.changed_at FROM order_status_changes c WHERE c.order_id = p.order_id AND c.status = 'CANCELLED')"))
			.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM payment_notifications WHERE id::text LIKE '5eed0000-0014-4000-8000-%'"))
			.isEqualTo(count("SELECT count(*) FROM payment_notifications"))
			.isEqualTo(3);
	}

	@Test
	@Order(10)
	@DisplayName("029: V11 cubre estados con envío, envío gratis, 4 transportistas, entregada con despacho, corrección con auditoría, reembolso con envío y orden V4 previa")
	void shouldHaveEveryOrderShippingScenario() {
		for (String id : List.of("3001", "3002", "3003", "3004", "3005", "3006", "3007", "3009")) {
			JsonNode order = get("/api/v1/admin/orders/5eed0000-0008-4000-8000-00000000" + id, "admin@mangateca.example");
			assertThat(order.get("shippingCost").asLong()).as("envío orden " + id).isEqualTo(3990L);
			assertThat(order.get("total").asLong())
				.isEqualTo(order.get("productsSubtotal").asLong() + 3990L);
		}
		assertThat(get("/api/v1/admin/orders/5eed0000-0008-4000-8000-000000003001", "admin@mangateca.example")
			.get("status").asString()).isEqualTo("PENDING_PAYMENT");
		assertThat(get("/api/v1/admin/orders/5eed0000-0008-4000-8000-000000003002", "admin@mangateca.example")
			.get("status").asString()).isEqualTo("PAID");

		Set<String> carriers = new HashSet<>();
		for (String id : List.of("3003", "3004", "3005", "3006")) {
			JsonNode shipped = get("/api/v1/orders/5eed0000-0008-4000-8000-00000000" + id,
					"3003".equals(id) ? "cliente14@example.com" : "cliente15@example.com");
			assertThat(shipped.get("status").asString()).isEqualTo("SHIPPED");
			assertThat(shipped.at("/shipment/carrier").asString()).isNotBlank();
			assertThat(shipped.at("/shipment/trackingNumber").asString()).isNotBlank();
			assertThat(shipped.at("/shipment/trackingUrl").asString()).contains(
					shipped.at("/shipment/trackingNumber").asString());
			carriers.add(shipped.at("/shipment/carrier").asString());
		}
		assertThat(carriers).containsExactlyInAnyOrder("CHILEXPRESS", "STARKEN", "CORREOS_CHILE", "BLUE_EXPRESS");

		JsonNode delivered = get("/api/v1/orders/5eed0000-0008-4000-8000-000000003007", "cliente14@example.com");
		assertThat(delivered.get("status").asString()).isEqualTo("DELIVERED");
		assertThat(delivered.at("/shipment/carrier").asString()).isEqualTo("CHILEXPRESS");

		JsonNode freeShipping = get("/api/v1/orders/5eed0000-0008-4000-8000-000000003008", "cliente15@example.com");
		assertThat(freeShipping.get("productsSubtotal").asLong()).isGreaterThanOrEqualTo(50_000L);
		assertThat(freeShipping.get("shippingCost").asLong()).isZero();
		assertThat(freeShipping.get("total").asLong()).isEqualTo(freeShipping.get("productsSubtotal").asLong());
		assertThat(freeShipping.at("/shipment/carrier").asString()).isEqualTo("STARKEN");

		String correctedId = "5eed0000-0008-4000-8000-000000003006";
		JsonNode corrected = get("/api/v1/admin/orders/" + correctedId, "admin@mangateca.example");
		assertThat(corrected.get("shipmentCorrections")).singleElement().satisfies(entry -> {
			assertThat(entry.get("previousCarrier").asString()).isEqualTo("CHILEXPRESS");
			assertThat(entry.get("previousTrackingNumber").asString()).isEqualTo("CHX-3006000");
			assertThat(entry.get("carrier").asString()).isEqualTo("BLUE_EXPRESS");
			assertThat(entry.get("trackingNumber").asString()).isEqualTo("BX-3006001");
		});
		assertThat(count("SELECT count(*) FROM admin_audit_entries WHERE resource_id = '" + correctedId
				+ "' AND change_type = 'ORDER_SHIPMENT' AND previous_value IS NULL")).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM admin_audit_entries WHERE resource_id = '" + correctedId
				+ "' AND change_type = 'ORDER_SHIPMENT' AND previous_value = 'CHILEXPRESS CHX-3006000' "
				+ "AND new_value = 'BLUE_EXPRESS BX-3006001'")).isEqualTo(1);

		JsonNode refunded = get("/api/v1/orders/5eed0000-0008-4000-8000-000000003009", "cliente14@example.com");
		assertThat(refunded.get("status").asString()).isEqualTo("CANCELLED");
		assertThat(refunded.get("cancellationReason").asString()).isEqualTo("ADMIN");
		assertThat(refunded.at("/refund/amount").asLong()).isEqualTo(refunded.get("total").asLong()).isEqualTo(13_980L);

		JsonNode legacyV4 = get("/api/v1/orders/5eed0000-0008-4000-8000-000000000003", "otaku@example.com");
		assertThat(legacyV4.get("shippingCost").asLong()).isZero();
		assertThat(legacyV4.get("total").asLong()).isEqualTo(legacyV4.get("productsSubtotal").asLong());
		assertThat(legacyV4.path("shipment").isNull() || legacyV4.path("shipment").isMissingNode()).isTrue();
	}

	private static String checkoutBody(long expectedTotal) {
		return "{\"expectedTotal\":" + expectedTotal + ",\"shippingAddress\":{\"recipient\":\"Cliente Demo\","
				+ "\"street\":\"Av. Providencia 1234\",\"additionalInfo\":\"Depto 56\",\"commune\":\"Providencia\","
				+ "\"region\":\"Metropolitana\",\"phone\":\"+56911111111\"}}";
	}

	private java.util.List<Integer> counts() {
		return java.util.stream.Stream
			.of("products", "users", "shipping_addresses", "orders", "order_lines", "order_status_changes",
					"payment_attempts", "payment_notifications", "refunds", "stock_movements", "stock_levels", "carts",
					"cart_items", "publishers", "authors", "genres", "series")
			.map(table -> this.jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class))
			.toList();
	}

	/** FR-005: un caso por regla de seed.assert_invariants(), con filas propias fuera del patron semilla. */
	@Nested
	@DisplayName("Reglas de seed.assert_invariants()")
	class InvariantRules {

		private static final String PUB = "f0000000-0001-4000-8000-000000000001";

		private static final String PRODUCT = "f0000000-0005-4000-8000-000000000001";

		private static final String ADMIN = "f0000000-0006-4000-8000-000000000001";

		private static final String CUSTOMER = "f0000000-0006-4000-8000-000000000002";

		private static final String ORDER = "f0000000-0008-4000-8000-000000000001";

		private static final String PAYMENT = "f0000000-000b-4000-8000-000000000001";

		private static final String HASH = "{bcrypt}$2a$10$abcdefghijklmnopqrstuuabcdefghijklmnopqrstuvwxyz01234";

		@Autowired
		private TransactionTemplate transactions;

		@Autowired
		private JdbcTemplate sql;

		private void expectViolation(String rule, String table, String id, Consumer<JdbcTemplate> setup) {
			assertThatThrownBy(() -> this.transactions.executeWithoutResult(status -> {
				setup.accept(this.sql);
				this.sql.queryForObject("SELECT seed.assert_invariants()::text", String.class);
			})).hasMessageContaining("seed invariant " + rule + " violated by " + table + " " + id);
		}

		private void admin(JdbcTemplate db) {
			db.update("INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at) "
					+ "VALUES (?::uuid, 'admin-test@test.com', 'Admin', ?, 'ADMIN', now(), now())", ADMIN, HASH);
		}

		private void customer(JdbcTemplate db) {
			db.update("INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at) "
					+ "VALUES (?::uuid, 'customer-test@test.com', 'Customer', ?, 'CUSTOMER', now(), now())",
					CUSTOMER, HASH);
		}

		private void product(JdbcTemplate db, String isbn) {
			db.update("INSERT INTO publishers (id, name) VALUES (?::uuid, 'Test publisher')", PUB);
			db.update("INSERT INTO products (id, type, status, title, synopsis, price, isbn, language, page_count, "
					+ "publication_date, cover_url, publisher_id, created_at, updated_at) VALUES (?::uuid, 'MANGA', "
					+ "'DRAFT', 'Test', 'Test', 1000, ?, 'es', 10, DATE '2020-01-01', 'https://x.test/c.jpg', "
					+ "?::uuid, now(), now())", PRODUCT, isbn, PUB);
		}

		private void stock(JdbcTemplate db, int quantity, int version) {
			db.update("INSERT INTO stock_levels (product_id, quantity, version, updated_at) VALUES (?::uuid, ?, ?, now())",
					PRODUCT, quantity, version);
		}

		private void restock(JdbcTemplate db, int quantityAfter, String adminId) {
			db.update("INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, admin_id, "
					+ "admin_email, stock_version, created_at) VALUES ('f0000000-000d-4000-8000-000000000001', "
					+ "?::uuid, 10, ?, 'RESTOCK', ?::uuid, 'admin-test@test.com', 1, now() - interval '2 hours')",
					PRODUCT, quantityAfter, adminId);
		}

		/** Orden PENDING_PAYMENT valida: usuarios, producto, stock 10 -> 8, linea, historial y movimiento. */
		private void validOrder(JdbcTemplate db) {
			admin(db);
			customer(db);
			product(db, null);
			stock(db, 8, 2);
			restock(db, 10, ADMIN);
			db.update("INSERT INTO orders (id, customer_id, customer_email, status, total, total_quantity, "
					+ "ship_recipient, ship_street, ship_commune, ship_region, ship_phone, created_at, "
					+ "payment_deadline, updated_at) VALUES (?::uuid, ?::uuid, 'customer-test@test.com', "
					+ "'PENDING_PAYMENT', 2000, 2, 'R', 'S', 'C', 'RM', '+56911111111', now() - interval '1 hour', "
					+ "now() - interval '30 minutes', now())", ORDER, CUSTOMER);
			db.update("INSERT INTO order_lines (id, order_id, position, product_id, title, unit_price, quantity, "
					+ "subtotal) VALUES ('f0000000-0009-4000-8000-000000000001', ?::uuid, 1, ?::uuid, 'Test', 1000, "
					+ "2, 2000)", ORDER, PRODUCT);
			db.update("INSERT INTO order_status_changes (id, order_id, sequence, status, changed_at) VALUES "
					+ "('f0000000-000a-4000-8000-000000000001', ?::uuid, 1, 'PENDING_PAYMENT', "
					+ "now() - interval '1 hour')", ORDER);
			db.update("INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, "
					+ "created_at, order_id) VALUES ('f0000000-000d-4000-8000-000000000002', ?::uuid, -2, 8, "
					+ "'ORDER', 2, now() - interval '1 hour', ?::uuid)", PRODUCT, ORDER);
		}

		private void markPaid(JdbcTemplate db, boolean withPayment) {
			db.update("UPDATE orders SET status = 'PAID' WHERE id = ?::uuid", ORDER);
			db.update("INSERT INTO order_status_changes (id, order_id, sequence, status, changed_at) VALUES "
					+ "('f0000000-000a-4000-8000-000000000002', ?::uuid, 2, 'PAID', now() - interval '50 minutes')",
					ORDER);
			if (withPayment) {
				db.update("INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, "
						+ "attempted_at, resolved_at) VALUES (?::uuid, ?::uuid, 'APPROVED', 2000, 'sim_test', "
						+ "now() - interval '51 minutes', now() - interval '50 minutes')", PAYMENT, ORDER);
			}
		}

		@Test
		@DisplayName("isbn-checksum")
		void isbnChecksum() {
			expectViolation("isbn-checksum", "products", PRODUCT, db -> product(db, "9780060883288"));
		}

		@Test
		@DisplayName("email-format")
		void emailFormat() {
			expectViolation("email-format", "users", CUSTOMER, db -> db.update(
					"INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at) "
							+ "VALUES (?::uuid, 'Mixed@Case.com', 'X', ?, 'CUSTOMER', now(), now())", CUSTOMER, HASH));
		}

		@Test
		@DisplayName("password-hash")
		void passwordHash() {
			expectViolation("password-hash", "users", CUSTOMER, db -> db.update(
					"INSERT INTO users (id, email, display_name, password_hash, role, created_at, updated_at) "
							+ "VALUES (?::uuid, 'plain@test.com', 'X', 'plain-text', 'CUSTOMER', now(), now())",
					CUSTOMER));
		}

		@Test
		@DisplayName("default-address")
		void defaultAddress() {
			expectViolation("default-address", "users", CUSTOMER, db -> {
				customer(db);
				db.update("INSERT INTO shipping_addresses (id, user_id, recipient, phone, street, commune, region, "
						+ "is_default, created_at, updated_at) VALUES ('f0000000-0007-4000-8000-000000000001', "
						+ "?::uuid, 'R', '+56911111111', 'S', 'C', 'RM', false, now(), now())", CUSTOMER);
			});
		}

		@Test
		@DisplayName("stock-sum")
		void stockSum() {
			expectViolation("stock-sum", "stock_levels", PRODUCT, db -> {
				product(db, null);
				stock(db, 5, 0);
			});
		}

		@Test
		@DisplayName("stock-chain")
		void stockChain() {
			expectViolation("stock-chain", "stock_movements", "f0000000-000d-4000-8000-000000000001", db -> {
				admin(db);
				product(db, null);
				stock(db, 10, 1);
				restock(db, 4, ADMIN);
			});
		}

		@Test
		@DisplayName("order-total")
		void orderTotal() {
			expectViolation("order-total", "orders", ORDER, db -> {
				validOrder(db);
				db.update("UPDATE orders SET total = 3000 WHERE id = ?::uuid", ORDER);
			});
		}

		@Test
		@DisplayName("order-deadline")
		void orderDeadline() {
			expectViolation("order-deadline", "orders", ORDER, db -> {
				validOrder(db);
				db.update("UPDATE orders SET payment_deadline = created_at + interval '31 minutes' WHERE id = ?::uuid",
						ORDER);
			});
		}

		@Test
		@DisplayName("order-history")
		void orderHistory() {
			expectViolation("order-history", "orders", ORDER, db -> {
				validOrder(db);
				db.update("UPDATE order_status_changes SET changed_at = changed_at + interval '1 minute' "
						+ "WHERE order_id = ?::uuid", ORDER);
			});
		}

		@Test
		@DisplayName("order-payment")
		void orderPayment() {
			expectViolation("order-payment", "orders", ORDER, db -> {
				validOrder(db);
				markPaid(db, false);
			});
		}

		@Test
		@DisplayName("order-refund")
		void orderRefund() {
			expectViolation("order-refund", "refunds", "f0000000-000c-4000-8000-000000000001", db -> {
				validOrder(db);
				markPaid(db, true);
				db.update("INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, "
						+ "refunded_at, reason) VALUES ('f0000000-000c-4000-8000-000000000001', ?::uuid, ?::uuid, 2000, "
						+ "'sim_refund', now(), 'ADMIN_CANCELLATION')", ORDER, PAYMENT);
			});
		}

		@Test
		@DisplayName("order-payment: aprobado tardío sin reembolso LATE_APPROVAL ni estado PAID")
		void orderPaymentLateApprovalWithoutRefund() {
			expectViolation("order-payment", "orders", ORDER, db -> {
				validOrder(db);
				db.update("UPDATE orders SET status = 'CANCELLED', cancellation_reason = 'EXPIRED' WHERE id = ?::uuid",
						ORDER);
				db.update("INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, "
						+ "changed_at) VALUES ('f0000000-000a-4000-8000-000000000002', ?::uuid, 2, 'CANCELLED', "
						+ "'EXPIRED', now() - interval '30 minutes')", ORDER);
				db.update("INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, "
						+ "created_at, order_id) VALUES ('f0000000-000d-4000-8000-000000000003', ?::uuid, 2, 10, "
						+ "'RELEASE', 3, now() - interval '30 minutes', ?::uuid)", PRODUCT, ORDER);
				db.update("UPDATE stock_levels SET quantity = 10, version = 3 WHERE product_id = ?::uuid", PRODUCT);
				db.update("INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, "
						+ "attempted_at, resolved_at) VALUES (?::uuid, ?::uuid, 'APPROVED', 2000, 'sim_late', "
						+ "now() - interval '50 minutes', now() - interval '25 minutes')", PAYMENT, ORDER);
			});
		}

		@Test
		@DisplayName("order-payment: intento PENDING en orden PAID")
		void orderPaymentPendingOnPaidOrder() {
			expectViolation("order-payment", "orders", ORDER, db -> {
				validOrder(db);
				markPaid(db, true);
				db.update("INSERT INTO payment_attempts (id, order_id, result, amount, gateway_reference, "
						+ "attempted_at, resolved_at) VALUES ('f0000000-000b-4000-8000-000000000002', ?::uuid, "
						+ "'PENDING', 2000, 'sim_pending', now() - interval '52 minutes', NULL)", ORDER);
			});
		}

		@Test
		@DisplayName("order-refund: LATE_APPROVAL en orden que sí tuvo PAID")
		void orderRefundLateApprovalAfterPaid() {
			expectViolation("order-refund", "refunds", "f0000000-000c-4000-8000-000000000002", db -> {
				validOrder(db);
				markPaid(db, true);
				db.update("UPDATE orders SET status = 'CANCELLED', cancellation_reason = 'ADMIN' WHERE id = ?::uuid",
						ORDER);
				db.update("INSERT INTO order_status_changes (id, order_id, sequence, status, cancellation_reason, "
						+ "changed_at, admin_id, admin_email) VALUES ('f0000000-000a-4000-8000-000000000003', "
						+ "?::uuid, 3, 'CANCELLED', 'ADMIN', now() - interval '40 minutes', ?::uuid, "
						+ "'admin-test@test.com')", ORDER, ADMIN);
				db.update("INSERT INTO stock_movements (id, product_id, delta, quantity_after, reason, stock_version, "
						+ "created_at, order_id) VALUES ('f0000000-000d-4000-8000-000000000003', ?::uuid, 2, 10, "
						+ "'RELEASE', 3, now() - interval '40 minutes', ?::uuid)", PRODUCT, ORDER);
				db.update("UPDATE stock_levels SET quantity = 10, version = 3 WHERE product_id = ?::uuid", PRODUCT);
				db.update("INSERT INTO refunds (id, order_id, payment_attempt_id, amount, gateway_reference, "
						+ "refunded_at, reason) VALUES ('f0000000-000c-4000-8000-000000000002', ?::uuid, ?::uuid, 2000, "
						+ "'sim_refund_late', now(), 'LATE_APPROVAL')", ORDER, PAYMENT);
			});
		}

		@Test
		@DisplayName("payment-notification: referencia inconsistente con el intento apuntado")
		void paymentNotification() {
			expectViolation("payment-notification", "payment_notifications", "f0000000-0014-4000-8000-000000000001",
					db -> {
						validOrder(db);
						markPaid(db, true);
						db.update("INSERT INTO payment_notifications (id, request_id, gateway_payment_id, "
								+ "payment_attempt_id, outcome, received_at) VALUES "
								+ "('f0000000-0014-4000-8000-000000000001', 'req-mismatch', 'sim_other', ?::uuid, "
								+ "'APPLIED', now())", PAYMENT);
					});
		}

		@Test
		@DisplayName("order-customer")
		void orderCustomer() {
			expectViolation("order-customer", "orders", ORDER, db -> {
				validOrder(db);
				db.update("UPDATE orders SET customer_email = 'other@test.com' WHERE id = ?::uuid", ORDER);
			});
		}

		@Test
		@DisplayName("order-stock")
		void orderStock() {
			expectViolation("order-stock", "orders", ORDER, db -> {
				validOrder(db);
				db.update("DELETE FROM stock_movements WHERE order_id = ?::uuid", ORDER);
				db.update("UPDATE stock_levels SET quantity = 10, version = 1 WHERE product_id = ?::uuid", PRODUCT);
			});
		}

		@Test
		@DisplayName("admin-actor")
		void adminActor() {
			expectViolation("admin-actor", "stock_movements", "f0000000-000d-4000-8000-000000000001", db -> {
				customer(db);
				product(db, null);
				stock(db, 10, 1);
				restock(db, 10, CUSTOMER);
			});
		}

		@Test
		@DisplayName("order-shipment")
		void orderShipment() {
			expectViolation("order-shipment", "orders", ORDER, db -> {
				validOrder(db);
				markPaid(db, true);
				db.update("UPDATE orders SET status = 'SHIPPED', shipment_carrier = 'CHILEXPRESS', "
						+ "shipment_tracking_number = 'CHX-1234', shipped_at = now() - interval '30 minutes' "
						+ "WHERE id = ?::uuid", ORDER);
				db.update("INSERT INTO order_status_changes (id, order_id, sequence, status, changed_at, "
						+ "admin_id, admin_email) VALUES ('f0000000-000a-4000-8000-000000000003', ?::uuid, 3, "
						+ "'SHIPPED', now() - interval '40 minutes', ?::uuid, 'admin-test@test.com')", ORDER, ADMIN);
			});
		}

		@Test
		@DisplayName("shipment-correction")
		void shipmentCorrection() {
			expectViolation("shipment-correction", "orders", ORDER, db -> {
				validOrder(db);
				markPaid(db, true);
				db.update("UPDATE orders SET status = 'SHIPPED', shipment_carrier = 'CHILEXPRESS', "
						+ "shipment_tracking_number = 'CHX-1234', shipped_at = now() - interval '40 minutes' "
						+ "WHERE id = ?::uuid", ORDER);
				db.update("INSERT INTO order_status_changes (id, order_id, sequence, status, changed_at, "
						+ "admin_id, admin_email) VALUES ('f0000000-000a-4000-8000-000000000003', ?::uuid, 3, "
						+ "'SHIPPED', now() - interval '40 minutes', ?::uuid, 'admin-test@test.com')", ORDER, ADMIN);
				db.update("INSERT INTO shipment_corrections (id, order_id, sequence, admin_id, admin_email, "
						+ "previous_carrier, previous_tracking_number, carrier, tracking_number, corrected_at) "
						+ "VALUES ('f0000000-0015-4000-8000-000000000001', ?::uuid, 1, ?::uuid, "
						+ "'admin-test@test.com', 'CHILEXPRESS', 'CHX-1234', 'STARKEN', 'STK-OTHER', "
						+ "now() - interval '20 minutes')", ORDER, ADMIN);
			});
		}

	}

	/** FR-018: el administrador configurado se conserva y la cuenta semilla con el mismo correo se omite. */
	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
			properties = { "mangateca.seed.enabled=true",
					"mangateca.identity.bootstrap-admin.email=lectora@example.com",
					"mangateca.identity.bootstrap-admin.password=Bootstrap-Pass-2026" })
	@AutoConfigureRestTestClient
	@Import(TestcontainersConfiguration.class)
	@DisplayName("Colision con el administrador de bootstrap")
	class BootstrapCollision {

		@Autowired
		private RestTestClient nestedClient;

		@Autowired
		private JdbcTemplate nestedJdbc;

		private int nestedCount(String sql) {
			Integer value = this.nestedJdbc.queryForObject(sql, Integer.class);
			return value == null ? 0 : value;
		}

		private int loginStatus(String password) {
			return this.nestedClient.post()
				.uri("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"email\":\"lectora@example.com\",\"password\":\"" + password + "\"}")
				.exchange()
				.returnResult(String.class)
				.getStatus()
				.value();
		}

		@Test
		@DisplayName("US2-5 / FR-018: lectora@ existe una vez, es ADMIN, entra con la contrasena de bootstrap y no tiene datos semilla")
		void shouldKeepTheConfiguredAdministrator() {
			assertThat(nestedCount("SELECT count(*) FROM users WHERE lower(email) = 'lectora@example.com'"))
				.isEqualTo(1);
			assertThat(nestedCount("SELECT count(*) FROM users WHERE lower(email) = 'lectora@example.com' "
					+ "AND role = 'ADMIN'")).isEqualTo(1);
			assertThat(loginStatus("Bootstrap-Pass-2026")).isEqualTo(200);
			assertThat(loginStatus("Mangateca2026!")).isEqualTo(401);

			String owner = "(SELECT id FROM users WHERE lower(email) = 'lectora@example.com')";
			assertThat(nestedCount("SELECT count(*) FROM shipping_addresses WHERE user_id = " + owner)).isZero();
			assertThat(nestedCount("SELECT count(*) FROM carts WHERE customer_id = " + owner)).isZero();
			assertThat(nestedCount("SELECT count(*) FROM orders WHERE customer_id = " + owner)).isZero();
		}

		@Test
		@DisplayName("R7: las invariantes y el stock siguen cuadrando aunque se omitan cuentas y ordenes")
		void shouldKeepTheInvariantsWhenSomethingIsOmitted() {
			assertThat(this.nestedJdbc.queryForObject("SELECT seed.assert_invariants()::text", String.class))
				.isNotNull();
			assertThat(nestedCount("SELECT count(*) FROM stock_levels s WHERE s.quantity <> COALESCE((SELECT "
					+ "sum(delta) FROM stock_movements m WHERE m.product_id = s.product_id), 0)")).isZero();
			assertThat(nestedCount("SELECT count(*) FROM users WHERE id::text LIKE '5eed0000-%'")).isEqualTo(21);
		}

	}

	@Nested
	@NestedTestConfiguration(EnclosingConfiguration.OVERRIDE)
	@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "mangateca.seed.enabled=false")
	@AutoConfigureRestTestClient
	@Import(TestcontainersConfiguration.class)
	@DisplayName("Sin la propiedad de semilla (produccion)")
	class WithoutSeed {

		@Autowired
		private ApplicationContext context;

		@Autowired
		private JdbcTemplate nestedJdbc;

		@Test
		@DisplayName("FR-002 / SC-011: no hay runner, historial, esquema seed ni registros semilla")
		void shouldNotLoadAnythingOutsideDev() {
			assertThat(this.context.getBeanNamesForType(SeedDataRunner.class)).isEmpty();
			assertThat(this.nestedJdbc.queryForObject("SELECT to_regclass('public.flyway_seed_history')::text",
					String.class))
				.isNull();
			assertThat(this.nestedJdbc.queryForObject(
					"SELECT count(*) FROM information_schema.schemata WHERE schema_name = 'seed'", Integer.class))
				.isZero();
			for (String table : new String[] { "products", "users", "orders", "carts", "publishers" }) {
				assertThat(this.nestedJdbc.queryForObject(
						"SELECT count(*) FROM " + table + " WHERE id::text LIKE '5eed0000-%'", Integer.class))
					.as(table)
					.isZero();
			}
		}

	}

}
