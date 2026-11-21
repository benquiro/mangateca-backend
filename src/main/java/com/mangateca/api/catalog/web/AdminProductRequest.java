package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.application.admin.ProductCommand;
import com.mangateca.api.catalog.domain.Isbn;
import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.mangateca.api.catalog.domain.AuthorRole;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import org.hibernate.validator.constraints.UniqueElements;
import org.jspecify.annotations.Nullable;

/** Cuerpo de creación y reemplazo de productos. {@code version} solo es obligatoria en el reemplazo. */
@ValidSeriesVolume
public record AdminProductRequest(
		@NotBlank @Size(max = Product.TITLE_MAX_LENGTH) String title,
		@NotNull ProductType type,
		@NotBlank String synopsis,
		@ArraySchema(uniqueItems = true) @NotEmpty @UniqueElements(message = "No puede haber autores repetidos") List<@NotNull UUID> authorIds,
		@NotNull UUID publisherId,
		@ArraySchema(uniqueItems = true) @NotEmpty @UniqueElements(message = "No puede haber géneros repetidos") List<@NotNull UUID> genreIds,
		@Nullable @ValidIsbn String isbn,
		@NotBlank @Size(max = Product.LANGUAGE_MAX_LENGTH) String language,
		@NotNull @Positive Integer pageCount,
		@NotNull LocalDate publicationDate,
		@NotNull @Positive Long price,
		@NotBlank @Size(max = Product.COVER_URL_MAX_LENGTH) @Pattern(regexp = Product.COVER_URL_REGEX) String coverUrl,
		@Nullable UUID seriesId,
		@Nullable @Positive Integer volumeNumber,
		@Nullable @NotNull(groups = OnReplace.class) @PositiveOrZero Long version,
		@Schema(nullable = true, description = "Papel de los autores por id de autor (`STORY`, `ART` o `STORY_AND_ART`); solo puede incluir ids de `authorIds`. Los autores sin entrada quedan sin rol. Al reemplazar, la ausencia quita todos los roles.") @Nullable Map<UUID, AuthorRole> authorRoles) {

	/** Grupo de validación del reemplazo completo. */
	public interface OnReplace {

	}

	public ProductCommand toCommand() {
		Isbn parsed = isbn == null ? null : Isbn.parse(isbn).orElseThrow();
		return new ProductCommand(type, title, synopsis, new LinkedHashSet<>(authorIds), publisherId,
				new LinkedHashSet<>(genreIds), parsed, language, pageCount,
				publicationDate, Money.clp(price), coverUrl, seriesId, volumeNumber, authorRoles);
	}

}
