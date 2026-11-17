package com.mangateca.api.review.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReviewTests {

	private static final Instant NOW = Instant.parse("2026-11-12T15:00:00Z");

	private final UUID productId = UUID.randomUUID();

	private final UUID authorId = UUID.randomUUID();

	private final UUID adminId = UUID.randomUUID();

	private Review visible() {
		return Review.create(productId, authorId, 4, "Muy buena edición", NOW);
	}

	private Review hidden() {
		Review review = visible();
		review.hide("Lenguaje ofensivo", adminId, NOW);
		return review;
	}

	@Test
	@DisplayName("create: nace VISIBLE con el comentario recortado y sin datos de edición ni ocultación")
	void createsVisibleReview() {
		Review review = Review.create(productId, authorId, 4, "  Muy buena edición  ", NOW);

		assertThat(review.getId()).isNotNull();
		assertThat(review.getProductId()).isEqualTo(productId);
		assertThat(review.getAuthorId()).isEqualTo(authorId);
		assertThat(review.getStatus()).isEqualTo(ReviewStatus.VISIBLE);
		assertThat(review.getRating()).isEqualTo(4);
		assertThat(review.getComment()).isEqualTo("Muy buena edición");
		assertThat(review.getCreatedAt()).isEqualTo(NOW);
		assertThat(review.getEditedAt()).isNull();
		assertThat(review.getHiddenReason()).isNull();
		assertThat(review.getHiddenBy()).isNull();
		assertThat(review.getHiddenAt()).isNull();
	}

	@Test
	@DisplayName("create: un comentario en blanco o nulo queda sin comentario")
	void blankCommentBecomesNull() {
		assertThat(Review.create(productId, authorId, 5, "   ", NOW).getComment()).isNull();
		assertThat(Review.create(productId, authorId, 5, null, NOW).getComment()).isNull();
	}

	@Test
	@DisplayName("create: la calificación debe estar entre 1 y 5")
	void rejectsRatingOutOfRange() {
		assertThatThrownBy(() -> Review.create(productId, authorId, 0, null, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Review.create(productId, authorId, 6, null, NOW))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("create: 2000 caracteres tras recortar se aceptan y 2001 se rechazan")
	void commentLengthIsMeasuredAfterTrimming() {
		String max = "a".repeat(2000);

		assertThat(Review.create(productId, authorId, 3, "  " + max + "  ", NOW).getComment()).isEqualTo(max);
		assertThatThrownBy(() -> Review.create(productId, authorId, 3, max + "a", NOW))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("edit: reemplaza calificación y comentario, fija editedAt y conserva createdAt")
	void editReplacesContent() {
		Review review = visible();
		Instant later = NOW.plus(Duration.ofDays(1));

		review.edit(5, "Nuevo", later);

		assertThat(review.getRating()).isEqualTo(5);
		assertThat(review.getComment()).isEqualTo("Nuevo");
		assertThat(review.getEditedAt()).isEqualTo(later);
		assertThat(review.getCreatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("edit: sin comentario borra el comentario anterior")
	void editWithoutCommentClearsIt() {
		Review review = visible();

		review.edit(3, null, NOW.plusSeconds(60));

		assertThat(review.getComment()).isNull();
	}

	@Test
	@DisplayName("hide: pasa a HIDDEN con el motivo recortado, el administrador y la fecha")
	void hideRecordsReasonAdminAndDate() {
		Review review = visible();
		Instant at = NOW.plusSeconds(3600);

		review.hide("  Lenguaje ofensivo  ", adminId, at);

		assertThat(review.getStatus()).isEqualTo(ReviewStatus.HIDDEN);
		assertThat(review.getHiddenReason()).isEqualTo("Lenguaje ofensivo");
		assertThat(review.getHiddenBy()).isEqualTo(adminId);
		assertThat(review.getHiddenAt()).isEqualTo(at);
	}

	@Test
	@DisplayName("hide: el motivo vacío o de más de 500 caracteres se rechaza; 500 se acepta")
	void hideValidatesReason() {
		Review review = visible();

		assertThatThrownBy(() -> review.hide("   ", adminId, NOW)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> review.hide("a".repeat(501), adminId, NOW))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(review.getStatus()).isEqualTo(ReviewStatus.VISIBLE);

		review.hide("a".repeat(500), adminId, NOW);

		assertThat(review.getStatus()).isEqualTo(ReviewStatus.HIDDEN);
	}

	@Test
	@DisplayName("hide sobre HIDDEN, show sobre VISIBLE y edit sobre HIDDEN lanzan ReviewTransitionException sin cambios")
	void invalidTransitionsLeaveTheReviewUntouched() {
		Review hidden = hidden();
		Review visible = visible();

		assertThatThrownBy(() -> hidden.hide("Otro", UUID.randomUUID(), NOW.plusSeconds(1)))
			.isInstanceOf(ReviewTransitionException.class);
		assertThatThrownBy(() -> hidden.edit(1, "Cambio", NOW.plusSeconds(1)))
			.isInstanceOf(ReviewTransitionException.class);
		assertThatThrownBy(visible::show).isInstanceOf(ReviewTransitionException.class);

		assertThat(hidden.getHiddenReason()).isEqualTo("Lenguaje ofensivo");
		assertThat(hidden.getHiddenBy()).isEqualTo(adminId);
		assertThat(hidden.getRating()).isEqualTo(4);
		assertThat(hidden.getEditedAt()).isNull();
		assertThat(visible.getStatus()).isEqualTo(ReviewStatus.VISIBLE);
	}

	@Test
	@DisplayName("show: vuelve a VISIBLE y borra motivo, administrador y fecha; después se puede editar")
	void showClearsModerationData() {
		Review review = hidden();

		review.show();

		assertThat(review.getStatus()).isEqualTo(ReviewStatus.VISIBLE);
		assertThat(review.getHiddenReason()).isNull();
		assertThat(review.getHiddenBy()).isNull();
		assertThat(review.getHiddenAt()).isNull();

		review.edit(2, "Ya no me gustó", NOW.plusSeconds(60));

		assertThat(review.getRating()).isEqualTo(2);
	}

	@Test
	@DisplayName("035 S2 (#4): create y edit normalizan title opcional (hasta 100 caracteres tras recortar; vacío cuenta como ausente)")
	void normalizesAndValidatesOptionalTitle() {
		Review withTitle = Review.create(productId, authorId, 5, "  Obra maestra  ", "Excelente", NOW);
		assertThat(withTitle.getTitle()).isEqualTo("Obra maestra");

		Review blankTitle = Review.create(productId, authorId, 5, "   ", "Excelente", NOW);
		assertThat(blankTitle.getTitle()).isNull();

		String maxTitle = "t".repeat(100);
		assertThat(Review.create(productId, authorId, 5, "  " + maxTitle + "  ", null, NOW).getTitle())
			.isEqualTo(maxTitle);
		assertThatThrownBy(() -> Review.create(productId, authorId, 5, maxTitle + "x", null, NOW))
			.isInstanceOf(IllegalArgumentException.class);

		withTitle.edit(4, "  Título editado  ", "Editado", NOW.plusSeconds(60));
		assertThat(withTitle.getTitle()).isEqualTo("Título editado");

		withTitle.edit(4, "   ", "Editado", NOW.plusSeconds(120));
		assertThat(withTitle.getTitle()).isNull();
	}

}
