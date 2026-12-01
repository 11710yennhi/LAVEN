package iuh.fit.laven.service;

import iuh.fit.laven.dto.request.CatalogFilter;
import iuh.fit.laven.dto.response.ProductResponse;
import iuh.fit.laven.dto.response.SalePriceRange;
import iuh.fit.laven.model.Product;
import iuh.fit.laven.repository.CatalogRepository;
import iuh.fit.laven.repository.ColorStockRepository;
import iuh.fit.laven.repository.ProductRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final CatalogRepository catalog;
    private final ProductRepository products;
    private final ProductImageService images;
    private final ColorStockRepository stocks;
    private volatile Map<String, Object> cachedFilterOptions;
    private volatile long filterOptionsCachedAtMs;

    public CatalogService(CatalogRepository catalog, ProductRepository products, ProductImageService images,
                          ColorStockRepository stocks) {
        this.catalog = catalog;
        this.products = products;
        this.images = images;
        this.stocks = stocks;
    }

    public record Item(String productId, Integer minSalePrice, Integer maxSalePrice, Integer finalPrice) {}
    public record Result(List<Item> items, long total, Integer nextPage) {}
    public record PublicProductPage(List<ProductResponse> products, long total, Integer nextPage) {}

    public Result search(CatalogFilter filter) {
        int page = filter.page() == null ? 0 : filter.page();
        int size = filter.pageSize() == null ? 20 : filter.pageSize();
        if (size < 1 || size > 100 || page < 0 || page > Integer.MAX_VALUE / size
            || filter.minPrice() != null && filter.minPrice() < 0
            || filter.maxPrice() != null && filter.maxPrice() < 0
            || filter.minPrice() != null && filter.maxPrice() != null && filter.minPrice() > filter.maxPrice()
            || filter.minDiscount() != null && (filter.minDiscount() < 0 || filter.minDiscount() > 100)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bộ lọc hoặc số trang không hợp lệ");
        }
        var active = new HashSet<String>();
        String keyword = filter.keyword() == null || filter.keyword().isBlank() ? null
            : "%" + filter.keyword().strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        String sort = Set.of("price_asc", "price_desc", "discount", "discount_percent").contains(
            filter.sort() == null ? "newest" : filter.sort()) ? filter.sort() : "newest";
        var values = new CatalogFilter(keyword,
            list(filter.categoryIds(), "categories", active, false), list(filter.brands(), "brands", active, true),
            list(filter.materials(), "materials", active, true), list(filter.sizes(), "sizes", active, true),
            list(filter.colorIds(), "colors", active, true), list(filter.warranties(), "warranties", active, true),
            list(filter.waterResistances(), "waterResistances", active, true), list(filter.wheels(), "wheels", active, true),
            list(filter.zippers(), "zippers", active, true), filter.minPrice(), filter.maxPrice(),
            Boolean.TRUE.equals(filter.onSale()), filter.minDiscount(), sort, page, size, Boolean.TRUE.equals(filter.comingSoon()));
        if (active.contains("sizes") || active.contains("colors") || filter.minPrice() != null || filter.maxPrice() != null) active.add("variant");
        var parameters = new CatalogRepository.SearchParameters(values, active);
        var pageable = PageRequest.of(page, size);
        var today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        boolean discounted = Boolean.TRUE.equals(filter.onSale()) || filter.minDiscount() != null && filter.minDiscount() > 0;
        long total = discounted ? catalog.countDiscounted(parameters, today) : catalog.countMatching(parameters);
        if (total == 0) return new Result(List.of(), 0, null);
        List<CatalogRepository.ItemRow> rows;
        if (!discounted && sort.equals("newest")) {
            var ids = catalog.findPageIds(parameters, pageable);
            if (ids.isEmpty()) return new Result(List.of(), total, null);
            rows = catalog.findPagePrices(ids, today);
        } else {
            rows = catalog.findSortedPage(parameters, today, pageable);
        }
        var items = rows.stream().map(row -> new Item(row.getProductId(), row.getMinSalePrice(), row.getMaxSalePrice(), row.getFinalPrice())).toList();
        return new Result(items, total, (long) (page + 1) * size < total ? page + 1 : null);
    }

    private List<String> list(List<String> values, String key, Set<String> active, boolean normalize) {
        // Bind a nonempty list even when its predicate is disabled; never generate IN ().
        if (values == null || values.isEmpty()) return List.of("");
        active.add(key);
        return normalize ? values.stream().map(value -> value.strip().toLowerCase(Locale.ROOT)).distinct().toList() : values;
    }

    public PublicProductPage publicPage(CatalogFilter filter) {
        var page = search(filter);
        var ids = page.items().stream().map(Item::productId).toList();
        if (ids.isEmpty()) return new PublicProductPage(List.of(), page.total(), page.nextPage());
        var byId = products.findActiveByIds(ids).stream().collect(Collectors.toMap(Product::getProductId, p -> p));
        var covers = images.findCoverUrls(ids);
        var colors = stocks.findProductColors(ids).stream().collect(Collectors.groupingBy(row -> row.getProductId(),
            Collectors.mapping(row -> new ProductResponse.ColorOption(row.getColorId(), row.getName()), Collectors.toList())));
        return new PublicProductPage(page.items().stream().filter(row -> byId.containsKey(row.productId())).map(row ->
            new ProductResponse(byId.get(row.productId()), new SalePriceRange(row.minSalePrice(), row.maxSalePrice()),
                covers.get(row.productId()), row.finalPrice(), colors.getOrDefault(row.productId(), List.of()))).toList(), page.total(), page.nextPage());
    }

    public Map<String, Object> filterOptions() {
        var result = new LinkedHashMap<String, Object>();
        for (var key : List.of("brands", "materials", "warranties", "waterResistances", "wheels", "zippers", "sizes")) result.put(key, new ArrayList<String>());
        for (var row : catalog.findFilterOptions()) {
            if (row.getLabel() != null && !row.getLabel().isBlank()) {
                @SuppressWarnings("unchecked") var options = (List<String>) result.get(row.getKind());
                options.add(row.getLabel());
            }
        }
        var brandCategories = new LinkedHashMap<String, Set<String>>();
        for (var row : catalog.findBrandCategories()) brandCategories.computeIfAbsent(row.getBrand(), ignored -> new LinkedHashSet<>()).add(row.getCategoryName());
        result.put("brandCategories", brandCategories.entrySet().stream().map(entry -> Map.of("brand", entry.getKey(), "categories", entry.getValue())).toList());
        result.put("colors", catalog.findCatalogColors().stream().map(row -> Map.of("colorId", row.getColorId(), "name", row.getName())).toList());
        result.put("maxCatalogPrice", catalog.findMaxCatalogPrice());
        return result;
    }

    public void invalidateFilterOptions() { cachedFilterOptions = null; }

    public Map<String, Object> cachedFilterOptions() {
        long now = System.currentTimeMillis();
        if (cachedFilterOptions != null && now - filterOptionsCachedAtMs < 120_000L) return cachedFilterOptions;
        var fresh = filterOptions();
        cachedFilterOptions = fresh;
        filterOptionsCachedAtMs = now;
        return fresh;
    }
}
