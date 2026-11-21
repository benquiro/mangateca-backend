package com.mangateca.api.catalog.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.mangateca.api.catalog.ProductRating;
import com.mangateca.api.catalog.application.CatalogNotFoundException;
import com.mangateca.api.catalog.application.query.CatalogReads;
import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.Series;
import com.mangateca.api.catalog.support.CatalogFixtures;
import com.mangateca.api.catalog.support.CatalogViews;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@WebMvcTest(SeriesController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, CatalogMapperImpl.class,
		com.mangateca.api.catalog.application.query.ProductPricing.class })
class SeriesControllerTests {

	private static final String SERIES = "/api/v1/series";

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private CatalogReads reads;

	@Test
	@DisplayName("US4 Escenario 1 / FR-011: GET /series/{id} responde 200 con id, name y description")
	void shouldReturnSeriesDetailWithIdNameAndDescription() {
		Series series = CatalogFixtures.series("Dragon Ball", "Historia de Goku");
		when(this.reads.series(series.getId())).thenReturn(CatalogViews.series(series));

		MvcTestResult result = this.mvc.get().uri(SERIES + "/" + series.getId()).exchange();

		assertThat(result).hasStatusOk();
		JsonNode body = json(result);
		assertThat(body.path("id").asString()).isEqualTo(series.getId().toString());
		assertThat(body.path("name").asString()).isEqualTo("Dragon Ball");
		assertThat(body.path("description").asString()).isEqualTo("Historia de Goku");
		assertThat(body.has("volumes")).isFalse();
	}

	@Test
	@DisplayName("US5 Escenario 2 / FR-013: GET /series responde 200 PageResponse de series con metadatos")
	void shouldReturnPageOfSeries() {
		Series dragonBall = CatalogFixtures.series("Dragon Ball", "Historia de Goku");
		Series naruto = CatalogFixtures.series("Naruto", "Historia de un ninja");
		when(this.reads.seriesPage(any(Pageable.class))).thenAnswer(invocation -> {
			Pageable pageable = invocation.getArgument(0);
			return CatalogViews.page(List.of(dragonBall, naruto), pageable, 2, CatalogViews::series);
		});

		MvcTestResult result = this.mvc.get().uri(SERIES).exchange();

		assertThat(result).hasStatusOk();
		JsonNode body = json(result);
		assertThat(body.path("content")).hasSize(2);
		assertThat(body.path("content").path(0).path("id").asString()).isEqualTo(dragonBall.getId().toString());
		assertThat(body.path("content").path(0).path("name").asString()).isEqualTo("Dragon Ball");
		assertThat(body.path("content").path(1).path("name").asString()).isEqualTo("Naruto");
		assertThat(body.path("page").path("size").asInt()).isEqualTo(20);
		assertThat(body.path("page").path("number").asInt()).isZero();
		assertThat(body.path("page").path("totalElements").asLong()).isEqualTo(2);
		assertThat(body.path("page").path("totalPages").asInt()).isEqualTo(1);
	}

	@Test
	@DisplayName("US4 Escenario 1 / FR-011: GET /series/{id}/volumes responde 200 PageResponse en el orden del servicio")
	void shouldReturnVolumesPageInServiceOrder() {
		Series series = CatalogFixtures.series("Dragon Ball", "Historia de Goku");
		Product first = CatalogFixtures.productInSeries("Dragon Ball 1", series, 1);
		Product third = CatalogFixtures.productInSeries("Dragon Ball 3", series, 3);
		when(this.reads.volumes(any(UUID.class), any(Pageable.class))).thenAnswer(invocation -> {
			Pageable pageable = invocation.getArgument(1);
			return CatalogViews.cards(List.of(first, third), pageable, 2);
		});

		MvcTestResult result = this.mvc.get().uri(SERIES + "/" + series.getId() + "/volumes").exchange();

		assertThat(result).hasStatusOk();
		JsonNode body = json(result);
		assertThat(body.path("content")).hasSize(2);
		assertThat(body.path("content").path(0).path("title").asString()).isEqualTo("Dragon Ball 1");
		assertThat(body.path("content").path(0).path("volumeNumber").asInt()).isEqualTo(1);
		assertThat(body.path("content").path(1).path("title").asString()).isEqualTo("Dragon Ball 3");
		assertThat(body.path("page").path("size").asInt()).isEqualTo(20);
		assertThat(body.path("page").path("totalElements").asLong()).isEqualTo(2);
	}

	@Test
	@DisplayName("023 FR-015: los volúmenes publican el resumen de calificaciones de cada tarjeta")
	void shouldPublishRatingOverviewInVolumes() {
		Series series = CatalogFixtures.series("Dragon Ball", "Historia de Goku");
		Product first = CatalogFixtures.productInSeries("Dragon Ball 1", series, 1);
		Product second = CatalogFixtures.productInSeries("Dragon Ball 2", series, 2);
		when(this.reads.volumes(any(UUID.class), any(Pageable.class))).thenAnswer(invocation -> {
			Pageable pageable = invocation.getArgument(1);
			return CatalogViews.cards(List.of(first, second), pageable, 2);
		});
		when(this.reads.ratingsOf(any()))
			.thenReturn(Map.of(first.getId(), ProductRating.of(Map.of(5, 1L, 4, 1L))));

		JsonNode content = json(this.mvc.get().uri(SERIES + "/" + series.getId() + "/volumes").exchange())
			.path("content");

		assertThat(content.path(0).path("rating").path("average").decimalValue()).isEqualByComparingTo("4.5");
		assertThat(content.path(0).path("rating").path("count").asInt()).isEqualTo(2);
		assertThat(content.path(1).path("rating").path("count").asInt()).isZero();
		assertThat(content.path(1).path("rating").has("average")).isFalse();
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-011, FR-022: serie inexistente da el mismo 404 problem+json en detalle y volúmenes")
	void shouldReturnIdentical404ForDetailAndVolumes() {
		UUID id = UUID.randomUUID();
		when(this.reads.series(any(UUID.class))).thenThrow(new CatalogNotFoundException());
		when(this.reads.volumes(any(UUID.class), any(Pageable.class)))
			.thenThrow(new CatalogNotFoundException());

		MvcTestResult detail = this.mvc.get().uri(SERIES + "/" + id).exchange();
		MvcTestResult volumes = this.mvc.get().uri(SERIES + "/" + id + "/volumes").exchange();

		for (MvcTestResult result : List.of(detail, volumes)) {
			assertThat(result).hasStatus(404);
			assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		}
		ObjectNode bodyDetail = (ObjectNode) json(detail);
		ObjectNode bodyVolumes = (ObjectNode) json(volumes);
		bodyDetail.remove("instance");
		bodyVolumes.remove("instance");
		assertThat(bodyDetail).isEqualTo(bodyVolumes);
		assertThat(bodyDetail.get("title").asString()).isEqualTo("Not Found");
		assertThat(bodyDetail.get("detail").asString()).isEqualTo("Recurso no encontrado.");
		assertThat(bodyDetail.toString()).doesNotContain(id.toString());
	}

	@Test
	@DisplayName("US4 / FR-008: size=101 en volúmenes responde 400 problem+json con errors[field=size]")
	void shouldReturn400ProblemJsonWhenVolumesSizeExceedsMaximum() {
		MvcTestResult result = this.mvc.get()
			.uri(SERIES + "/" + UUID.randomUUID() + "/volumes")
			.param("size", "101")
			.exchange();

		assertInvalidParameter(result, "size", null);
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-008, FR-022: un id de serie que no es UUID responde 400 sin el valor")
	void shouldReturn400WithoutEchoWhenSeriesIdIsNotUuid() {
		assertInvalidParameter(this.mvc.get().uri(SERIES + "/no-uuid").exchange(), "id", "no-uuid");
	}

	@Test
	@DisplayName("US4 Escenario 3 / FR-008, FR-022: un id de serie no UUID en volúmenes responde 400 sin el valor")
	void shouldReturn400WithoutEchoWhenVolumesSeriesIdIsNotUuid() {
		assertInvalidParameter(this.mvc.get().uri(SERIES + "/no-uuid/volumes").exchange(), "id", "no-uuid");
	}

	@Test
	@DisplayName("035 S1 (#1): GET /series/{id} expone type, genres, authors, publisher, volumeCount, coverUrl y nextVolume")
	void shouldExposeEnrichedSeriesFieldsInDetail() {
		UUID seriesId = UUID.randomUUID();
		UUID authorId = UUID.randomUUID();
		UUID genreId = UUID.randomUUID();
		UUID publisherId = UUID.randomUUID();
		UUID nextProductId = UUID.randomUUID();
		com.mangateca.api.catalog.application.query.SeriesView view = new com.mangateca.api.catalog.application.query.SeriesView(
				seriesId, "Berserk", "Fantasía oscura", com.mangateca.api.catalog.domain.ProductType.MANGA,
				List.of(new com.mangateca.api.catalog.application.query.NamedView(genreId, "Fantasía")),
				List.of(new com.mangateca.api.catalog.application.query.NamedView(authorId, "Kentaro Miura")),
				new com.mangateca.api.catalog.application.query.NamedView(publisherId, "Dark Horse Comics"), 3L,
				"https://covers.example/berserk-1.jpg",
				List.of(new com.mangateca.api.catalog.application.query.SeriesView.VolumeRelease(nextProductId,
						4, java.time.LocalDate.of(2099, 5, 20))));
		when(this.reads.series(seriesId)).thenReturn(view);

		MvcTestResult result = this.mvc.get().uri(SERIES + "/" + seriesId).exchange();

		assertThat(result).hasStatusOk();
		JsonNode body = json(result);
		assertThat(body.path("type").asString()).isEqualTo("MANGA");
		assertThat(body.path("volumeCount").asLong()).isEqualTo(3L);
		assertThat(body.path("coverUrl").asString()).isEqualTo("https://covers.example/berserk-1.jpg");
		assertThat(body.path("publisher").path("name").asString()).isEqualTo("Dark Horse Comics");
		assertThat(body.path("authors").path(0).path("name").asString()).isEqualTo("Kentaro Miura");
		assertThat(body.path("genres").path(0).path("name").asString()).isEqualTo("Fantasía");
		assertThat(body.path("nextVolume").path("productId").asString()).isEqualTo(nextProductId.toString());
		assertThat(body.path("nextVolume").path("volumeNumber").asInt()).isEqualTo(4);
		assertThat(body.path("nextVolume").path("publicationDate").asString()).isEqualTo("2099-05-20");
	}

	@Test
	@DisplayName("035 S1 (#2): GET /series rechaza q de más de 100 caracteres con 400 errors[field=q]")
	void shouldReturn400WhenSeriesQueryExceeds100Characters() {
		MvcTestResult result = this.mvc.get()
			.uri(SERIES)
			.param("q", "a".repeat(101))
			.exchange();

		assertInvalidParameter(result, "q", null);
	}

	@Test
	@DisplayName("035 S1 (#3): GET /series/{id}/volumes acepta available=true y sort=volumeNumber,desc y rechaza sort inválido")
	void shouldSupportAvailableAndVolumeNumberSortAndRejectInvalidSort() {
		Series series = CatalogFixtures.series("Dragon Ball", "Historia de Goku");
		Product third = CatalogFixtures.productInSeries("Dragon Ball 3", series, 3);
		Product first = CatalogFixtures.productInSeries("Dragon Ball 1", series, 1);
		when(this.reads.volumes(any(UUID.class), any(), any(Pageable.class))).thenAnswer(invocation -> {
			Pageable pageable = invocation.getArgument(2);
			return CatalogViews.cards(List.of(third, first), pageable, 2);
		});

		MvcTestResult valid = this.mvc.get()
			.uri(SERIES + "/" + series.getId() + "/volumes")
			.param("available", "true")
			.param("sort", "volumeNumber,desc")
			.exchange();
		assertThat(valid).hasStatusOk();
		assertThat(json(valid).path("content").path(0).path("volumeNumber").asInt()).isEqualTo(3);

		MvcTestResult invalid = this.mvc.get()
			.uri(SERIES + "/" + series.getId() + "/volumes")
			.param("sort", "title,asc")
			.exchange();
		assertThat(invalid).hasStatus(400);
	}

	private void assertInvalidParameter(MvcTestResult result, String field, String forbiddenInBody) {
		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		boolean hasField = false;
		for (JsonNode error : json(result).path("errors")) {
			hasField |= field.equals(error.path("field").asString());
		}
		assertThat(hasField).as("errors contiene field=" + field).isTrue();
		if (forbiddenInBody != null) {
			// `instance` es la URI de la petición; el valor no debe aparecer en el resto.
			ObjectNode body = (ObjectNode) json(result);
			body.remove("instance");
			assertThat(body.toString()).doesNotContain(forbiddenInBody);
		}
		verifyNoInteractions(this.reads);
	}

	private static JsonNode json(MvcTestResult result) {
		return MAPPER.readTree(result.getResponse().getContentAsByteArray());
	}

}
