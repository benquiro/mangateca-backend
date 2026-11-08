package com.mangateca.api.catalog.domain;

/**
 * Estado de publicación; solo los productos PUBLISHED son visibles públicamente.
 */
public enum PublicationStatus {

	DRAFT, PUBLISHED, UNPUBLISHED;

	/**
	 * Indica si la transición desde este estado hacia {@code target} es válida:
	 * DRAFT→PUBLISHED, PUBLISHED→UNPUBLISHED y UNPUBLISHED→PUBLISHED.
	 */
	public boolean canTransitionTo(PublicationStatus target) {
		return switch (this) {
			case DRAFT -> target == PUBLISHED;
			case PUBLISHED -> target == UNPUBLISHED;
			case UNPUBLISHED -> target == PUBLISHED;
		};
	}

}
