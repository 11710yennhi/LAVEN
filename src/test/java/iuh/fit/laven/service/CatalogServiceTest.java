package iuh.fit.laven.service;

import iuh.fit.laven.dto.request.CatalogFilter;
import iuh.fit.laven.repository.CatalogRepository;
import iuh.fit.laven.repository.ProductRepository;
import iuh.fit.laven.repository.ColorStockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CatalogServiceTest {
    private final CatalogRepository repository = mock(CatalogRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final ProductImageService images = mock(ProductImageService.class);
    private final ColorStockRepository stocks = mock(ColorStockRepository.class);
    private final CatalogService service = new CatalogService(repository, products, images, stocks);

    static Stream<CatalogFilter> invalidFilters() {
        return Stream.of(filter(-1, 20, null, null, null), filter(0, 0, null, null, null),
            filter(0, 101, null, null, null), filter(Integer.MAX_VALUE, 20, null, null, null),
            filter(0, 20, -1, null, null), filter(0, 20, null, -1, null),
            filter(0, 20, 200, 100, null), filter(0, 20, null, null, -1), filter(0, 20, null, null, 101));
    }

    @ParameterizedTest @MethodSource("invalidFilters")
    void invalidInputIsRejectedBeforeAnyQuery(CatalogFilter filter) {
        var error = assertThrows(ResponseStatusException.class, () -> service.search(filter));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(repository, products, images, stocks);
    }

    @Test void defaultsAndEmptyListsAreNormalizedBeforeQueries() {
        var result = service.search(filter(null, null, null, null, null));
        assertEquals(0, result.total());
        var captor = org.mockito.ArgumentCaptor.forClass(CatalogRepository.SearchParameters.class);
        verify(repository).countMatching(captor.capture());
        var q = captor.getValue();
        assertEquals(0, q.values().page());
        assertEquals(20, q.values().pageSize());
        assertEquals("newest", q.values().sort());
        assertEquals(List.of(""), q.values().categoryIds());
        assertEquals(List.of(""), q.values().sizes());
        assertTrue(q.active().isEmpty());
        verifyNoMoreInteractions(repository);
    }

    @Test void normalizationKeepsExplicitBlankListDistinctFromMissingFilter() {
        service.search(new CatalogFilter(" 50%_! ", List.of(""), List.of(" ALPHA ", "alpha"),
            null, List.of(" S "), List.of(), null, null, null, null,
            null, null, null, null, "unknown", null, null, null));
        var captor = org.mockito.ArgumentCaptor.forClass(CatalogRepository.SearchParameters.class);
        verify(repository).countMatching(captor.capture());
        var q = captor.getValue();
        assertEquals("%50!%!_!!%", q.values().keyword());
        assertEquals(List.of("alpha"), q.values().brands());
        assertEquals(List.of("s"), q.values().sizes());
        assertEquals(java.util.Set.of("categories", "brands", "sizes", "variant"), q.active());
        assertEquals("newest", q.values().sort());
    }

    @Test void emptyPageDoesNotLoadProductsImagesOrColors() {
        assertTrue(service.publicPage(filter(null, null, null, null, null)).products().isEmpty());
        verifyNoInteractions(products, images, stocks);
    }

    @Test void filterOptionsCacheIsReusedExpiredAndInvalidated() {
        when(repository.findFilterOptions()).thenReturn(List.of());
        when(repository.findBrandCategories()).thenReturn(List.of());
        when(repository.findCatalogColors()).thenReturn(List.of());
        var first = service.cachedFilterOptions();
        assertSame(first, service.cachedFilterOptions());
        verify(repository, times(1)).findFilterOptions();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "filterOptionsCachedAtMs", System.currentTimeMillis() - 120_001L);
        assertNotSame(first, service.cachedFilterOptions());
        verify(repository, times(2)).findFilterOptions();
        service.invalidateFilterOptions();
        service.cachedFilterOptions();
        verify(repository, times(3)).findFilterOptions();
    }

    private static CatalogFilter filter(Integer page, Integer size, Integer min, Integer max, Integer discount) {
        return new CatalogFilter(null, null, null, null, null, null, null, null, null, null,
            min, max, null, discount, null, page, size, null);
    }
}
