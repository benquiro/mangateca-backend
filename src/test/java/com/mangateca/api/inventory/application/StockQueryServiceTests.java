package com.mangateca.api.inventory.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductStatus;
import com.mangateca.api.catalog.domain.ProductHeader;
import com.mangateca.api.catalog.domain.ProductRepository;
import com.mangateca.api.catalog.domain.PublicationStatus;
import com.mangateca.api.inventory.config.InventoryProperties;
import com.mangateca.api.inventory.domain.StockLevelFixtures;
import com.mangateca.api.inventory.domain.StockLevelRepository;
import com.mangateca.api.inventory.domain.StockMovementRepository;

@ExtendWith(MockitoExtension.class)
class StockQueryServiceTests {

	private static final Pageable PAGE = PageRequest.of(0, 20);

	/** Frontera de I/O del módulo catalog: la fachada {@code CatalogProducts} es real (Constitución VI). */
	@Mock
	private ProductRepository productRepository;

	@Mock
	private com.mangateca.api.catalog.domain.ProductOfferRepository offerRepository;

	@Mock
	private StockLevelRepository stockLevels;

	@Mock
	private StockMovementRepository movements;

	private StockQueryService service() {
		return new StockQueryService(new CatalogProducts(this.productRepository, this.offerRepository, java.time.Clock.systemUTC()), this.stockLevels, this.movements,
				new InventoryProperties(5));
	}

	@Test
	@DisplayName("R8: los datos de toda la página se piden a catalog en una sola llamada, sin N+1")
	void shouldLoadProductsOfThePageInOneCall() {
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		UUID c = UUID.randomUUID();
		given(this.stockLevels.findPage(null, null, PAGE)).willReturn(new PageImpl<>(
				List.of(StockLevelFixtures.withQuantity(a, 1), StockLevelFixtures.withQuantity(b, 2),
						StockLevelFixtures.withQuantity(c, 9)),
				PAGE, 3));
		given(this.productRepository.findHeadersByIdIn(anyCollection())).willReturn(List.of(header(a), header(b),
				header(c)));

		Page<StockLevelItem> result = service().list(false, null, PAGE);

		assertThat(result.getContent()).extracting(StockLevelItem::productId).containsExactly(a, b, c);
		assertThat(result.getContent()).extracting(StockLevelItem::lowStock).containsExactly(true, true, false);
		Mockito.verify(this.productRepository, Mockito.times(1)).findHeadersByIdIn(anyCollection());
		Mockito.verify(this.productRepository, Mockito.never()).findIdsByStatus(any());
	}

	@Test
	@DisplayName("T065: una fila sin producto en catalog se omite y el resto conserva el orden de la página")
	void shouldSkipRowWithoutSnapshot() {
		UUID a = UUID.randomUUID();
		UUID orphan = UUID.randomUUID();
		UUID c = UUID.randomUUID();
		given(this.stockLevels.findPage(null, null, PAGE)).willReturn(new PageImpl<>(
				List.of(StockLevelFixtures.withQuantity(a, 1), StockLevelFixtures.withQuantity(orphan, 2),
						StockLevelFixtures.withQuantity(c, 3)),
				PAGE, 3));
		given(this.productRepository.findHeadersByIdIn(anyCollection())).willReturn(List.of(header(c), header(a)));

		Page<StockLevelItem> result = service().list(false, null, PAGE);

		assertThat(result.getContent()).extracting(StockLevelItem::productId).containsExactly(a, c);
	}

	@Test
	@DisplayName("T065: un estado sin productos devuelve página vacía sin consultar el stock")
	void shouldReturnEmptyPageWithoutQueryingStockWhenStatusHasNoProducts() {
		given(this.productRepository.findIdsByStatus(PublicationStatus.DRAFT)).willReturn(Set.of());

		Page<StockLevelItem> result = service().list(true, ProductStatus.DRAFT, PAGE);

		assertThat(result.getContent()).isEmpty();
		assertThat(result.getTotalElements()).isZero();
		Mockito.verifyNoInteractions(this.stockLevels);
	}

	@Test
	@DisplayName("FR-013: lowStock aplica el umbral configurado y status pasa los IDs del estado")
	void shouldPassThresholdAndStatusIdsToRepository() {
		UUID id = UUID.randomUUID();
		given(this.productRepository.findIdsByStatus(PublicationStatus.PUBLISHED)).willReturn(Set.of(id));
		given(this.stockLevels.findPage(eq(5), eq(Set.of(id)), eq(PAGE))).willReturn(Page.empty(PAGE));

		service().list(true, ProductStatus.PUBLISHED, PAGE);

		Mockito.verify(this.stockLevels).findPage(5, Set.of(id), PAGE);
	}

	private static ProductHeader header(UUID id) {
		return new ProductHeader(id, "Producto " + id, PublicationStatus.PUBLISHED, Instant.parse("2025-01-01T00:00:00Z"),
				"https://cdn.example/" + id + ".jpg");
	}

}
