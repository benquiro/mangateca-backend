package com.mangateca.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Recorrido HTTP de las mejoras de {@code backend-pendiente.md} (feature 037) contra la semilla completa, con
 * seguridad JWT real y PostgreSQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = { "mangateca.seed.enabled=true" })
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class BackendPendingFlowIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String SEED_PASSWORD = "Mangateca2026!";

	private static final String ADMIN_EMAIL = "operaciones@mangateca.example";

	private static final String TOKYO_GHOUL_1 = "5eed0000-0005-4000-8000-000000000006";

	private static final String TOKYO_GHOUL_SERIES = "5eed0000-0004-4000-8000-000000000003";

	private static final String WALKING_DEAD_1 = "5eed0000-0005-4000-8000-000000000031";

	private static final String BERSERK_1 = "5eed0000-0005-4000-8000-000000000003";

	@Autowired
	private RestTestClient client;

	@Autowired
	private org.springframework.jdbc.core.simple.JdbcClient jdbc;

	@Test
	@DisplayName("S13-S15, S20: las listas administrativas traen la portada del producto")
	void shouldExposeCoverUrlInAdminLists() {
		String admin = login(ADMIN_EMAIL);

		assertCovers(json(get("/api/v1/admin/stock-levels?size=5", admin)).path("content"));
		assertCovers(json(get("/api/v1/admin/reports/low-stock-products", admin)).path("products"));
		assertCovers(json(get("/api/v1/admin/reports/best-sellers", admin)).path("items"));
		assertCovers(json(get("/api/v1/admin/reviews?size=5", admin)).path("content"));

		JsonNode returns = json(get("/api/v1/admin/return-requests?size=5", admin)).path("content");
		assertThat(returns).isNotEmpty();
		for (JsonNode request : returns) {
			assertCovers(request.path("lines"));
		}

		JsonNode collections = json(get("/api/v1/admin/collections?size=20", admin)).path("content");
		for (JsonNode collection : collections) {
			JsonNode detail = json(get("/api/v1/admin/collections/" + collection.path("id").asString(), admin));
			assertCovers(detail.path("products"));
		}
	}

	@Test
	@DisplayName("S1, S5, S7: stock bajo, fechas y total de tomos en el catálogo público")
	void shouldExposeLowStockDatesAndSeriesVolumeCount() {
		JsonNode low = json(get("/api/v1/products/" + TOKYO_GHOUL_1, null));
		assertThat(low.path("available").asBoolean()).isTrue();
		assertThat(low.path("lowStock").asBoolean()).isTrue();
		assertThat(low.path("stockQuantity").asInt()).isBetween(1, 5);
		JsonNode series = low.path("series");
		assertThat(series.path("id").asString()).isEqualTo(TOKYO_GHOUL_SERIES);
		assertThat(series.path("name").asString()).isNotBlank();
		assertThat(series.path("volumeCount").asLong())
			.isEqualTo(json(get("/api/v1/series/" + TOKYO_GHOUL_SERIES, null)).path("volumeCount").asLong());

		JsonNode soldOut = json(get("/api/v1/products/" + WALKING_DEAD_1, null));
		assertThat(soldOut.path("available").asBoolean()).isFalse();
		assertThat(soldOut.path("lowStock").asBoolean()).isFalse();
		assertThat(soldOut.path("stockQuantity").isNull()).isTrue();

		JsonNode ample = json(get("/api/v1/products/" + BERSERK_1, null));
		assertThat(ample.path("available").asBoolean()).isTrue();
		assertThat(ample.path("lowStock").asBoolean()).isFalse();
		assertThat(ample.path("stockQuantity").isNull()).as("no revela el inventario exacto").isTrue();
		assertThat(ample.path("series").path("volumeCount").asLong()).isPositive();

		JsonNode list = json(get("/api/v1/products?size=50", null)).path("content");
		assertThat(list).anySatisfy(card -> {
			assertThat(card.path("id").asString()).isEqualTo(TOKYO_GHOUL_1);
			assertThat(card.path("lowStock").asBoolean()).isTrue();
			assertThat(card.path("stockQuantity").asInt()).isBetween(1, 5);
		});
		for (JsonNode card : list) {
			assertThat(card.path("publicationDate").asString()).isNotBlank();
			assertThat(card.path("addedAt").asString()).isNotBlank();
			assertThat(card.has("lowStock")).isTrue();
		}
	}

	@Test
	@DisplayName("S2, S10: plazo de pago en el listado de órdenes y autores y editorial en el carrito")
	void shouldExposePaymentDeadlineAndCartCredits() {
		JsonNode orders = json(get("/api/v1/orders?size=20", login("cliente@mangateca.example"))).path("content");
		assertThat(orders).isNotEmpty();
		for (JsonNode order : orders) {
			assertThat(order.path("paymentDeadline").asString()).isNotBlank();
		}

		JsonNode cart = json(get("/api/v1/carts/me", login("lectora@example.com")));
		assertThat(cart.path("items")).isNotEmpty();
		for (JsonNode item : cart.path("items")) {
			assertThat(item.path("authors")).isNotEmpty();
			assertThat(item.path("authors").get(0).path("name").asString()).isNotBlank();
			assertThat(item.path("publisher").path("name").asString()).isNotBlank();
		}
	}

	@Test
	@DisplayName("S16, S18, S20, S23, S24: enriquecimiento de las respuestas administrativas")
	void shouldEnrichAdminResponses() {
		String admin = login(ADMIN_EMAIL);

		// S18: perfil en las listas de autores y editoriales (campos presentes aunque sean nulos)
		for (String kind : new String[] { "authors", "publishers" }) {
			JsonNode items = json(get("/api/v1/admin/" + kind + "?size=5", admin)).path("content");
			assertThat(items).isNotEmpty();
			for (JsonNode item : items) {
				assertThat(item.has("imageUrl")).as(kind).isTrue();
				assertThat(item.has(kind.equals("authors") ? "biography" : "description")).as(kind).isTrue();
			}
		}

		// S20: recuento y hasta 2 portadas por colección, iguales a las del detalle
		JsonNode collections = json(get("/api/v1/admin/collections?size=20", admin)).path("content");
		assertThat(collections).isNotEmpty();
		for (JsonNode collection : collections) {
			JsonNode detail = json(get("/api/v1/admin/collections/" + collection.path("id").asString(), admin));
			assertThat(collection.path("productCount").asInt()).isEqualTo(detail.path("products").size());
			assertThat(collection.path("coverUrls").size()).isEqualTo(Math.min(2, detail.path("products").size()));
			for (int i = 0; i < collection.path("coverUrls").size(); i++) {
				assertThat(collection.path("coverUrls").get(i).asString())
					.isEqualTo(detail.path("products").get(i).path("coverUrl").asString());
			}
		}

		// S23: pedidos y reseñas en el detalle de la cuenta
		JsonNode users = json(get("/api/v1/admin/users?q=cliente@mangateca.example", admin)).path("content");
		assertThat(users).hasSize(1);
		JsonNode user = json(get("/api/v1/admin/users/" + users.get(0).path("id").asString(), admin));
		assertThat(user.path("orderCount").asLong()).isPositive();
		assertThat(user.path("reviewCount").asLong()).isGreaterThanOrEqualTo(0L);
		assertThat(user.has("reviewCount")).isTrue();

		// S24: extracto del mensaje (máximo 140 caracteres más la elipsis)
		JsonNode messages = json(get("/api/v1/admin/contact-messages?size=20", admin)).path("content");
		assertThat(messages).isNotEmpty();
		for (JsonNode message : messages) {
			assertThat(message.path("messageExcerpt").asString()).isNotBlank().hasSizeLessThanOrEqualTo(141);
		}

		// S16: correo del administrador que ocultó la reseña
		JsonNode reviews = json(get("/api/v1/admin/reviews?status=VISIBLE&size=1", admin)).path("content");
		String reviewId = reviews.get(0).path("id").asString();
		assertThat(reviews.get(0).has("hiddenByEmail")).isFalse();
		EntityExchangeResult<String> hidden = putJson("/api/v1/admin/reviews/" + reviewId + "/status", admin,
				Map.of("status", "HIDDEN", "reason", "Prueba de moderación"));
		assertThat(hidden.getStatus().value()).isEqualTo(200);
		assertThat(json(hidden).path("hiddenByEmail").asString()).isEqualTo(ADMIN_EMAIL);
		assertThat(json(get("/api/v1/admin/reviews?status=HIDDEN&size=50", admin)).path("content"))
			.anySatisfy(review -> {
				assertThat(review.path("id").asString()).isEqualTo(reviewId);
				assertThat(review.path("hiddenByEmail").asString()).isEqualTo(ADMIN_EMAIL);
			});
		assertThat(putJson("/api/v1/admin/reviews/" + reviewId + "/status", admin, Map.of("status", "VISIBLE"))
			.getStatus()
			.value()).isEqualTo(200);
	}

	@Test
	@DisplayName("S11, S12: id del tomo anunciado y títulos por tipo en las fichas de autor y editorial")
	void shouldExposeNextVolumeProductAndTitlesByType() {
		JsonNode series = json(get("/api/v1/series?size=100", null)).path("content");
		boolean checked = false;
		for (JsonNode item : series) {
			if (!item.path("nextVolume").isNull()) {
				String productId = item.path("nextVolume").path("productId").asString();
				assertThat(get("/api/v1/products/" + productId, null).getStatus().value()).isEqualTo(200);
				checked = true;
			}
		}
		assertThat(checked).as("la semilla incluye una serie con tomo anunciado").isTrue();

		JsonNode authors = json(get("/api/v1/authors?size=100", null)).path("content");
		JsonNode publishers = json(get("/api/v1/publishers?size=100", null)).path("content");
		assertTypeCounts(json(get("/api/v1/authors/" + authors.get(0).path("id").asString(), null)));
		assertTypeCounts(json(get("/api/v1/publishers/" + publishers.get(0).path("id").asString(), null)));
	}

	@Test
	@DisplayName("S4, S8, S23: filtros q (autores, editoriales), rating (reseñas públicas) y userId (reseñas admin)")
	void shouldFilterByQueryRatingAndUser() {
		String admin = login(ADMIN_EMAIL);

		JsonNode miura = json(get("/api/v1/authors?q=miura", null)).path("content");
		assertThat(miura).isNotEmpty().allSatisfy(a -> assertThat(a.path("name").asString()).containsIgnoringCase("miura"));
		assertThat(json(get("/api/v1/authors?q=KENTARÓ mIuRa", null)).path("content")).as("sin tildes ni mayúsculas")
			.isNotEmpty();
		assertThat(json(get("/api/v1/authors?q=zzzz-no-existe", null)).path("content")).isEmpty();
		assertThat(json(get("/api/v1/authors?q=", null)).path("totalElements").asLong())
			.isEqualTo(json(get("/api/v1/authors", null)).path("totalElements").asLong());
		assertThat(get("/api/v1/authors?q=" + "a".repeat(101), null).getStatus().value()).isEqualTo(400);

		JsonNode publishers = json(get("/api/v1/publishers", null)).path("content");
		String publisherName = publishers.get(0).path("name").asString();
		assertThat(json(get("/api/v1/publishers?q=" + publisherName.split(" ")[0], null)).path("content"))
			.anySatisfy(p -> assertThat(p.path("name").asString()).isEqualTo(publisherName));

		// S8: rating en las reseñas públicas de un producto
		JsonNode allReviews = json(get("/api/v1/admin/reviews?status=VISIBLE&size=100", admin)).path("content");
		JsonNode sample = allReviews.get(0);
		String productId = sample.path("productId").asString();
		int rating = sample.path("rating").asInt();
		JsonNode filtered = json(get("/api/v1/products/" + productId + "/reviews?rating=" + rating + "&size=100", null))
			.path("content");
		assertThat(filtered).isNotEmpty().allSatisfy(r -> assertThat(r.path("rating").asInt()).isEqualTo(rating));
		long expected = 0;
		for (JsonNode review : allReviews) {
			if (productId.equals(review.path("productId").asString()) && review.path("rating").asInt() == rating) {
				expected++;
			}
		}
		assertThat(filtered).hasSize((int) expected);
		assertThat(get("/api/v1/products/" + productId + "/reviews?rating=6", null).getStatus().value()).isEqualTo(400);
		assertThat(get("/api/v1/products/" + productId + "/reviews?rating=0", null).getStatus().value()).isEqualTo(400);

		// S23: userId en las reseñas administrativas
		String authorId = sample.path("authorId").asString();
		JsonNode byUser = json(get("/api/v1/admin/reviews?userId=" + authorId + "&size=100", admin)).path("content");
		assertThat(byUser).isNotEmpty().allSatisfy(r -> assertThat(r.path("authorId").asString()).isEqualTo(authorId));
		assertThat(json(get("/api/v1/admin/reviews?userId=" + java.util.UUID.randomUUID(), admin)).path("content"))
			.isEmpty();
	}

	@Test
	@DisplayName("S22, S26: resumen de cuentas y auditoría filtrada solo por resourceType")
	void shouldSummarizeAccountsAndFilterAuditByResourceType() {
		String admin = login(ADMIN_EMAIL);

		JsonNode summary = json(get("/api/v1/admin/users/summary", admin));
		assertThat(summary.path("totalAccounts").asLong())
			.isEqualTo(json(get("/api/v1/admin/users?size=1", admin)).path("page").path("totalElements").asLong());
		assertThat(summary.path("adminCount").asLong())
			.isEqualTo(json(get("/api/v1/admin/users?role=ADMIN&size=1", admin)).path("page")
				.path("totalElements")
				.asLong());
		assertThat(summary.path("adminCount").asLong()).isPositive().isLessThan(summary.path("totalAccounts").asLong());
		assertThat(get("/api/v1/admin/users/summary", null).getStatus().value()).isEqualTo(401);
		assertThat(get("/api/v1/admin/users/summary", login("cliente@mangateca.example")).getStatus().value())
			.isEqualTo(403);

		JsonNode products = json(get("/api/v1/admin/audit-entries?resourceType=PRODUCT&size=50", admin)).path("content");
		assertThat(products).isNotEmpty()
			.allSatisfy(entry -> assertThat(entry.path("resource").path("type").asString()).isEqualTo("PRODUCT"));
		JsonNode all = json(get("/api/v1/admin/audit-entries?size=1", admin));
		assertThat(json(get("/api/v1/admin/audit-entries?resourceType=PRODUCT&size=1", admin)).path("page")
			.path("totalElements")
			.asLong()).isLessThan(all.path("page").path("totalElements").asLong());
		assertThat(get("/api/v1/admin/audit-entries?resourceId=" + java.util.UUID.randomUUID(), admin).getStatus()
			.value()).as("resourceId sin resourceType sigue siendo inválido").isEqualTo(400);
	}

	@Test
	@DisplayName("S3: filtros de lista con varios valores (unión por filtro, «y» entre filtros); uno solo se comporta como siempre")
	void shouldAcceptMultiValueListFilters() {
		for (String filter : new String[] { "genreId", "authorId", "publisherId", "seriesId" }) {
			String listing = filter.equals("genreId") ? "genres"
					: filter.equals("authorId") ? "authors" : filter.equals("publisherId") ? "publishers" : "series";
			JsonNode options = json(get("/api/v1/" + listing + "?size=100", null)).path("content");
			String a = options.get(0).path("id").asString();
			String b = options.get(1).path("id").asString();

			Set<String> onlyA = productIds("?" + filter + "=" + a);
			Set<String> onlyB = productIds("?" + filter + "=" + b);
			Set<String> union = new HashSet<>(onlyA);
			union.addAll(onlyB);
			assertThat(onlyA).as(filter + " con un valor").isNotEmpty();
			assertThat(productIds("?" + filter + "=" + a + "&" + filter + "=" + b)).as(filter + " repetido")
				.isEqualTo(union);
			assertThat(productIds("?" + filter + "=" + a + "," + filter.substring(0, 0) + b)).as(filter + " con comas")
				.isEqualTo(union);
			assertThat(productIds("?" + filter + "=" + a + "&" + filter + "=" + a)).as("valor repetido").isEqualTo(onlyA);
		}

		Set<String> manga = productIds("?type=MANGA");
		Set<String> comic = productIds("?type=COMIC");
		Set<String> both = new HashSet<>(manga);
		both.addAll(comic);
		assertThat(productIds("?type=MANGA&type=COMIC")).isEqualTo(both);
		assertThat(productIds("?type=MANGA,COMIC")).isEqualTo(both);

		// «y» entre filtros distintos: tipos MANGA|COMIC y editorial concreta
		JsonNode publisher = json(get("/api/v1/publishers?size=1", null)).path("content").get(0);
		Set<String> byPublisher = productIds("?publisherId=" + publisher.path("id").asString());
		Set<String> expected = new HashSet<>(both);
		expected.retainAll(byPublisher);
		assertThat(productIds("?type=MANGA&type=COMIC&publisherId=" + publisher.path("id").asString()))
			.isEqualTo(expected);

		// los recuentos de facetas usan el mismo conjunto que el listado
		String twoGenres = "genreId=" + json(get("/api/v1/genres?size=2", null)).path("content").get(0).path("id").asString()
				+ "&genreId=" + json(get("/api/v1/genres?size=2", null)).path("content").get(1).path("id").asString();
		assertThat(json(get("/api/v1/product-facets?" + twoGenres, null)).path("total").asLong())
			.isEqualTo(json(get("/api/v1/products?size=1&" + twoGenres, null)).path("page").path("totalElements").asLong());

		// límites: más de 20 valores y un UUID inválido siguen siendo 400
		String many = String.join("&", java.util.Collections.nCopies(21, "genreId=" + java.util.UUID.randomUUID()));
		assertThat(get("/api/v1/products?" + many, null).getStatus().value()).isEqualTo(400);
		assertThat(get("/api/v1/products?genreId=no-es-uuid", null).getStatus().value()).isEqualTo(400);
		assertThat(get("/api/v1/products?type=NOPE", null).getStatus().value()).isEqualTo(400);
	}

	private Set<String> productIds(String query) {
		Set<String> ids = new HashSet<>();
		int page = 0;
		while (true) {
			JsonNode body = json(get("/api/v1/products" + query + (query.isEmpty() ? "?" : "&") + "size=100&page=" + page,
					null));
			body.path("content").forEach(item -> ids.add(item.path("id").asString()));
			if (page + 1 >= body.path("page").path("totalPages").asInt()) {
				return ids;
			}
			page++;
		}
	}

	@Test
	@DisplayName("S6: rol de cada autor (STORY/ART/STORY_AND_ART) en la ficha pública; se define y se reemplaza desde administración")
	void shouldExposeAndManageAuthorRoles() {
		String admin = login(ADMIN_EMAIL);

		JsonNode seeded = json(get("/api/v1/products/5eed0000-0005-4000-8000-000000000024", null)).path("authors");
		assertThat(seeded).hasSize(2);
		Map<String, String> rolesById = new java.util.HashMap<>();
		seeded.forEach(author -> rolesById.put(author.path("id").asString(), author.path("role").asString()));
		assertThat(rolesById).containsEntry("5eed0000-0002-4000-8000-000000000025", "STORY")
			.containsEntry("5eed0000-0002-4000-8000-000000000026", "ART");
		assertThat(json(get("/api/v1/products/" + BERSERK_1, null)).path("authors").get(0).path("role").asString())
			.isEqualTo("STORY_AND_ART");
		assertThat(json(get("/api/v1/products/" + WALKING_DEAD_1, null)).path("authors").get(0).has("role")).isTrue();
		assertThat(json(get("/api/v1/products/" + WALKING_DEAD_1, null)).path("authors").get(0).path("role").isNull())
			.as("sin rol definido").isTrue();

		// alta con roles por la API de administración
		JsonNode authors = json(get("/api/v1/authors?size=2", null)).path("content");
		String a = authors.get(0).path("id").asString();
		String b = authors.get(1).path("id").asString();
		Map<String, Object> body = new java.util.LinkedHashMap<>();
		body.put("title", "Prueba de roles");
		body.put("type", "MANGA");
		body.put("synopsis", "Sinopsis");
		body.put("authorIds", java.util.List.of(a, b));
		body.put("publisherId", json(get("/api/v1/publishers?size=1", null)).path("content").get(0).path("id").asString());
		body.put("genreIds",
				java.util.List.of(json(get("/api/v1/genres?size=1", null)).path("content").get(0).path("id").asString()));
		body.put("language", "es");
		body.put("pageCount", 100);
		body.put("publicationDate", "2026-01-01");
		body.put("price", 5990);
		body.put("coverUrl", "https://cdn.example/roles.jpg");
		body.put("authorRoles", Map.of(a, "STORY", b, "ART"));
		EntityExchangeResult<String> created = postJson("/api/v1/admin/products", admin, body);
		assertThat(created.getStatus().value()).as(created.getResponseBody()).isEqualTo(201);
		String id = json(created).path("id").asString();
		JsonNode createdBody = json(created);
		assertThat(createdBody.path("authorRoles").path(a).asString()).isEqualTo("STORY");
		assertThat(createdBody.path("authorRoles").path(b).asString()).isEqualTo("ART");

		// reemplazo que quita un autor: su rol desaparece y el otro cambia
		body.put("authorIds", java.util.List.of(a));
		body.put("authorRoles", Map.of(a, "STORY_AND_ART"));
		body.put("version", createdBody.path("version").asLong());
		EntityExchangeResult<String> replaced = putJson("/api/v1/admin/products/" + id, admin, body);
		assertThat(replaced.getStatus().value()).as(replaced.getResponseBody()).isEqualTo(200);
		assertThat(json(replaced).path("authorRoles").size()).isEqualTo(1);
		assertThat(json(get("/api/v1/admin/products/" + id, admin)).path("authorRoles").path(a).asString())
			.isEqualTo("STORY_AND_ART");

		// un rol para un autor que no es del producto: 400 sin cambios
		body.put("authorRoles", Map.of(b, "ART"));
		body.put("version", json(replaced).path("version").asLong());
		assertThat(putJson("/api/v1/admin/products/" + id, admin, body).getStatus().value()).isEqualTo(400);
		assertThat(json(get("/api/v1/admin/products/" + id, admin)).path("authorRoles").path(a).asString())
			.isEqualTo("STORY_AND_ART");

		// reemplazar sin roles los quita todos
		body.remove("authorRoles");
		EntityExchangeResult<String> cleared = putJson("/api/v1/admin/products/" + id, admin, body);
		assertThat(cleared.getStatus().value()).isEqualTo(200);
		assertThat(json(cleared).path("authorRoles").size()).isZero();

		assertThat(delete("/api/v1/admin/products/" + id + "?version=" + json(cleared).path("version").asLong(), admin)
			.getStatus()
			.value()).isEqualTo(204);
	}

	@Test
	@DisplayName("S6 / V40: la base rechaza un rol desconocido y un rol para un autor que no es del producto")
	void shouldEnforceAuthorRoleConstraintsInTheDatabase() {
		String insert = "INSERT INTO product_author_roles (product_id, author_id, role) VALUES (:p, :a, :r)";
		java.util.UUID product = java.util.UUID.fromString(WALKING_DEAD_1);
		java.util.UUID member = java.util.UUID
			.fromString(json(get("/api/v1/products/" + WALKING_DEAD_1, null)).path("authors").get(0).path("id").asString());
		java.util.UUID stranger = java.util.UUID.fromString("5eed0000-0002-4000-8000-000000000025");

		org.assertj.core.api.Assertions
			.assertThatThrownBy(
					() -> this.jdbc.sql(insert).param("p", product).param("a", member).param("r", "DIRECTOR").update())
			.isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
			.hasMessageContaining("product_author_roles_role_ck");
		org.assertj.core.api.Assertions
			.assertThatThrownBy(
					() -> this.jdbc.sql(insert).param("p", product).param("a", stranger).param("r", "ART").update())
			.isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
			.hasMessageContaining("product_author_roles_member_fk");
	}

	private EntityExchangeResult<String> delete(String uri, String token) {
		return this.client.delete()
			.uri(uri)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.exchange()
			.expectBody(String.class)
			.returnResult();
	}

	private static void assertTypeCounts(JsonNode profile) {
		long total = 0;
		for (JsonNode entry : profile.path("titlesByType")) {
			assertThat(entry.path("type").asString()).isIn("MANGA", "LIBRO", "COMIC");
			assertThat(entry.path("titleCount").asLong()).isPositive();
			total += entry.path("titleCount").asLong();
		}
		assertThat(total).isEqualTo(profile.path("publishedTitleCount").asLong());
	}

	private static void assertCovers(JsonNode items) {
		assertThat(items).isNotEmpty();
		for (JsonNode item : items) {
			assertThat(item.path("coverUrl").asString()).startsWith("https://");
		}
	}

	private String login(String email) {
		EntityExchangeResult<String> res = postJson("/api/v1/auth/login", null,
				Map.of("email", email, "password", SEED_PASSWORD));
		assertThat(res.getStatus().value()).isEqualTo(200);
		return json(res).path("access_token").asString();
	}

	private EntityExchangeResult<String> get(String uri, String token) {
		RestTestClient.RequestHeadersSpec<?> spec = this.client.get().uri(uri);
		if (token != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return spec.exchange().expectBody(String.class).returnResult();
	}

	private EntityExchangeResult<String> putJson(String uri, String token, Object body) {
		return this.client.put()
			.uri(uri)
			.contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.body(MAPPER.writeValueAsString(body))
			.exchange()
			.expectBody(String.class)
			.returnResult();
	}

	private EntityExchangeResult<String> postJson(String uri, String token, Object body) {
		RestTestClient.RequestBodySpec spec = this.client.post().uri(uri).contentType(MediaType.APPLICATION_JSON);
		if (token != null) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		}
		return spec.body(MAPPER.writeValueAsString(body)).exchange().expectBody(String.class).returnResult();
	}

	private static JsonNode json(EntityExchangeResult<String> result) {
		return MAPPER.readTree(result.getResponseBody());
	}

}
