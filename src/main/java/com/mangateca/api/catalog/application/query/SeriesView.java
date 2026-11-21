package com.mangateca.api.catalog.application.query;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.mangateca.api.catalog.domain.Product;
import com.mangateca.api.catalog.domain.ProductType;
import com.mangateca.api.catalog.domain.Series;

/** Vista inmutable de una serie, con los campos de {@code SeriesResponse} y lanzamientos para resolver {@code nextVolume}. */
public record SeriesView(UUID id, String name, String description, @Nullable ProductType type,
		List<NamedView> genres, List<NamedView> authors, @Nullable NamedView publisher, long volumeCount,
		@Nullable String coverUrl, List<VolumeRelease> releases) {

	public SeriesView(UUID id, String name, String description) {
		this(id, name, description, null, List.of(), List.of(), null, 0L, null, List.of());
	}

	public SeriesView {
		genres = genres == null ? List.of() : List.copyOf(genres);
		authors = authors == null ? List.of() : List.copyOf(authors);
		releases = releases == null ? List.of() : List.copyOf(releases);
	}

	public record VolumeRelease(UUID productId, @Nullable Integer volumeNumber, LocalDate publicationDate) {
	}

	public @Nullable VolumeRelease nextVolume(LocalDate today) {
		for (VolumeRelease release : this.releases) {
			if (release.publicationDate().isAfter(today)) {
				return release;
			}
		}
		return null;
	}

	/** Agrega los metadatos de una serie a partir de sus volúmenes (ordenados por {@code volumeNumber ASC, id ASC}). */
	public static SeriesView of(Series series, List<Product> orderedVolumes) {
		return of(series, orderedVolumes, orderedVolumes.size());
	}

	public static SeriesView of(Series series, List<Product> orderedVolumes, long volumeCount) {
		if (orderedVolumes.isEmpty()) {
			return new SeriesView(series.getId(), series.getName(), series.getDescription(), null, List.of(),
					List.of(), null, volumeCount, null, List.of());
		}
		Product first = orderedVolumes.getFirst();
		NamedView publisher = new NamedView(first.getPublisher().getId(), first.getPublisher().getName());
		List<NamedView> genres = orderedVolumes.stream()
			.flatMap(p -> p.getGenres().stream())
			.map(g -> new NamedView(g.getId(), g.getName()))
			.distinct()
			.sorted(Comparator.comparing(NamedView::name).thenComparing(NamedView::id))
			.toList();
		List<NamedView> authors = orderedVolumes.stream()
			.flatMap(p -> p.getAuthors().stream())
			.map(a -> new NamedView(a.getId(), a.getName()))
			.distinct()
			.sorted(Comparator.comparing(NamedView::name).thenComparing(NamedView::id))
			.toList();
		List<VolumeRelease> releases = orderedVolumes.stream()
			.sorted(Comparator.comparing(Product::getPublicationDate)
				.thenComparing(Product::getVolumeNumber, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(Product::getId))
			.map(p -> new VolumeRelease(p.getId(), p.getVolumeNumber(), p.getPublicationDate()))
			.toList();
		return new SeriesView(series.getId(), series.getName(), series.getDescription(), first.getType(), genres,
				authors, publisher, volumeCount, first.getCoverUrl(), releases);
	}

}
