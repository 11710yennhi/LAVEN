package iuh.fit.laven.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import iuh.fit.laven.dto.response.ProductResponse;
import iuh.fit.laven.dto.response.StaffProductPage;
import iuh.fit.laven.dto.response.StaffProductResponse;
import iuh.fit.laven.model.Product;
import iuh.fit.laven.model.UserEvent.Type;
import iuh.fit.laven.security.CustomUserDetails;
import iuh.fit.laven.service.UserEventService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import iuh.fit.laven.service.ProductImageService;
import iuh.fit.laven.service.ProductService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProductController {
    private final ProductService productService;
    private final ProductImageService productImageService;

    private final UserEventService events;
    private final iuh.fit.laven.service.PromotionService promotions;
    private final iuh.fit.laven.repository.ColorStockRepository stocks;

    public ProductController(ProductService productService, ProductImageService productImageService, UserEventService events,
                             iuh.fit.laven.service.PromotionService promotions, iuh.fit.laven.repository.ColorStockRepository stocks,
                             iuh.fit.laven.repository.CatalogRepository catalog) {
        this.catalog = catalog;
        this.promotions = promotions;
        this.stocks = stocks;
        this.events = events;
        this.productService = productService;
        this.productImageService = productImageService;
    }

    private final iuh.fit.laven.repository.CatalogRepository catalog;

    public record PublicProductPage(List<ProductResponse> products, long total, Integer nextPage) {}

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    @GetMapping("/public/products/page")
    public PublicProductPage publicPage(@ModelAttribute iuh.fit.laven.dto.request.CatalogFilter filter) {
        var page = catalog.search(filter);
        var ids = page.items().stream().map(iuh.fit.laven.repository.CatalogRepository.Item::productId).toList();
        var products = productService.findActiveByIds(ids).stream().collect(java.util.stream.Collectors.toMap(Product::getProductId, p -> p));
        var covers = productImageService.findCoverUrls(ids);
        var colors = ids.isEmpty() ? Map.<String, List<ProductResponse.ColorOption>>of()
            : stocks.findProductColors(ids).stream().collect(java.util.stream.Collectors.groupingBy(row -> row.getProductId(),
                java.util.stream.Collectors.mapping(row -> new ProductResponse.ColorOption(row.getColorId(), row.getName()), java.util.stream.Collectors.toList())));
        return new PublicProductPage(page.items().stream().filter(row -> products.containsKey(row.productId())).map(row ->
            new ProductResponse(products.get(row.productId()), new iuh.fit.laven.dto.response.SalePriceRange(row.minSalePrice(), row.maxSalePrice()),
                covers.get(row.productId()), row.finalPrice(), colors.getOrDefault(row.productId(), List.of()))).toList(), page.total(), page.nextPage());
    }

    private volatile Map<String, Object> cachedFilterOptions;
    private volatile long filterOptionsCachedAtMs;

    @GetMapping("/public/filter-options")
    public Map<String, Object> filterOptions() {
        long now = System.currentTimeMillis();
        if (cachedFilterOptions != null && now - filterOptionsCachedAtMs < 120_000L) {
            return cachedFilterOptions;
        }
        Map<String, Object> fresh = catalog.filterOptions();
        cachedFilterOptions = fresh;
        filterOptionsCachedAtMs = now;
        return fresh;
    }

    @GetMapping("/public/products")
    public List<ProductResponse> searchPublicProducts(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String productId,
        @RequestParam(required = false) String productName,
        @RequestParam(required = false) String categoryId,
        @RequestParam(required = false) String brand,
        @RequestParam(required = false) String origin,
        @RequestParam(required = false) String material,
        @RequestParam(required = false) String size,
        @RequestParam(required = false) String colorId,
        @RequestParam(required = false) Integer minPrice,
        @RequestParam(required = false) Integer maxPrice,
        @RequestParam(required = false) Integer page,
        @RequestParam(required = false) Integer pageSize
    ) {
        List<Product> products = productService.search(
            keyword, productId, productName, categoryId, brand, origin,
            material, size, colorId, minPrice, maxPrice,
            null, null, null, false, page, pageSize
        );
        var coverUrls = productImageService.findCoverUrls(products.stream().map(Product::getProductId).toList());
        var priceRanges = productService.findSalePriceRanges(products);
        var actives = promotions.loadActiveProductPromotions();
        var colors = products.isEmpty() ? java.util.Map.<String, List<ProductResponse.ColorOption>>of()
            : stocks.findProductColors(products.stream().map(Product::getProductId).toList()).stream()
                .collect(java.util.stream.Collectors.groupingBy(row -> row.getProductId(),
                    java.util.stream.Collectors.mapping(row -> new ProductResponse.ColorOption(row.getColorId(), row.getName()),
                        java.util.stream.Collectors.toList())));
        return products.stream().map(product -> {
            var id = product.getProductId();
            var range = priceRanges.get(id);
            return new ProductResponse(product, range, coverUrls.get(id),
                promotions.finalProductPrice(product, range.min(), actives), colors.getOrDefault(id, List.of()));
        }).toList();
    }

    public record FeaturedProduct(ProductResponse product, String size, long score, long soldCount,
                                  long viewCount, long addToCartCount, long purchaseCount) {}

    @GetMapping("/public/products/featured")
    public List<FeaturedProduct> featured(@RequestParam(required = false) String categoryId) {
        var ranked = events.featured(categoryId);
        var ids = ranked.stream().map(UserEventService.RankedProduct::productId).toList();
        var covers = productImageService.findCoverUrls(ids);
        var products = productService.findActiveByIds(ids);
        var byId = products.stream().collect(java.util.stream.Collectors.toMap(Product::getProductId, product -> product));
        var ranges = productService.findSalePriceRanges(products);
        var actives = promotions.loadActiveProductPromotions();
        return ranked.stream().filter(row -> byId.containsKey(row.productId())).map(row -> {
            var product = byId.get(row.productId());
            var range = ranges.get(row.productId());
            var response = new ProductResponse(product, range, covers.get(row.productId()),
                promotions.finalProductPrice(product, range.min(), actives), List.of());
            return new FeaturedProduct(response, row.size(), row.score(), row.soldCount(),
                row.viewCount(), row.addToCartCount(), row.purchaseCount());
        }).toList();
    }

    @GetMapping("/staff/products")
    public List<StaffProductResponse> searchProducts(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String productId,
        @RequestParam(required = false) String productName,
        @RequestParam(required = false) String categoryId,
        @RequestParam(required = false) String brand,
        @RequestParam(required = false) String origin,
        @RequestParam(required = false) String material,
        @RequestParam(required = false) String size,
        @RequestParam(required = false) String colorId,
        @RequestParam(required = false) Integer minPrice,
        @RequestParam(required = false) Integer maxPrice,
        @RequestParam(required = false) Integer minOriginalPrice,
        @RequestParam(required = false) Integer maxOriginalPrice,
        @RequestParam(required = false) Boolean status, @RequestParam(defaultValue = "false") boolean lowStock,
        @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer pageSize
    ) {
        // minOriginalPrice/maxOriginalPrice: lọc theo giá nhập của biến thể (có ít nhất 1 size nằm trong khoảng)
        List<Product> products = productService.search(
            keyword, productId, productName, categoryId, brand, origin,
            material, size, colorId, minPrice, maxPrice,
            minOriginalPrice, maxOriginalPrice, status, true, page, pageSize
        );
        if (lowStock) {
            var lowStockIds = stocks.findActiveLowStockProductIds(
                iuh.fit.laven.repository.ColorStockRepository.LOW_STOCK_THRESHOLD);
            products = products.stream().filter(product -> lowStockIds.contains(product.getProductId())).toList();
        }
        return toStaffResponses(products);
    }

    @GetMapping("/staff/products/page")
    public StaffProductPage listProductPage(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String categoryId,
        @RequestParam(required = false) Boolean status,
        @RequestParam(required = false) String productIdPrefix,
        @RequestParam(required = false) Boolean comingSoon,
        @RequestParam(defaultValue = "false") boolean lowStock,
        @RequestParam(defaultValue = "0") int page
    ) {
        var result = productService.searchStaffPage(keyword, categoryId, status, productIdPrefix, comingSoon, lowStock, page);
        return new StaffProductPage(toStaffResponses(result.getContent()), result.getTotalElements(),
            result.hasNext() ? page + 1 : null);
    }

    private List<StaffProductResponse> toStaffResponses(List<Product> products) {
        var summaries = productService.findStaffVariantSummaries(products);
        var covers = productImageService.findCoverUrls(products.stream().map(Product::getProductId).toList());
        return products.stream().map(product -> {
            var id = product.getProductId();
            var summary = summaries.get(id);
            return new StaffProductResponse(product, summary.priceRange(), covers.get(id), summary.comingSoon());
        }).toList();
    }

    @GetMapping("/public/products/{productId}")
    public ProductResponse getPublicProduct(@PathVariable String productId, @AuthenticationPrincipal CustomUserDetails principal) {
        Product product = productService.findById(productId, false);
        if (principal != null && principal.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_CUSTOMER"))) {
            events.record(principal.getUserId(), productId, Type.VIEW);
        }
        return new ProductResponse(product, productService.findSalePriceRange(product));
    }

    @GetMapping("/staff/products/{productId}")
    public StaffProductResponse getProduct(@PathVariable String productId) {
        return toStaffResponse(productService.findById(productId, true));
    }

    @PostMapping("/staff/products")
    public StaffProductResponse createProduct(@Valid @RequestBody Product product) {
        StaffProductResponse created = toStaffResponse(productService.create(product));
        cachedFilterOptions = null;
        return created;
    }

    @PutMapping("/staff/products/{productId}")
    public StaffProductResponse updateProduct(
        @PathVariable String productId,
        @Valid @RequestBody Product product
    ) {
        StaffProductResponse updated = toStaffResponse(productService.update(productId, product));
        cachedFilterOptions = null;
        return updated;
    }

    @PostMapping("/staff/products/{productId}/changes")
    public StaffProductResponse patchProduct(@PathVariable String productId, @RequestBody Map<String, JsonNode> changes) {
        StaffProductResponse updated = toStaffResponse(productService.patch(productId, changes));
        cachedFilterOptions = null;
        return updated;
    }

    @DeleteMapping("/staff/products/{productId}")
    public StaffProductResponse deactivateProduct(
        @PathVariable String productId,
        @RequestParam(required = false) String reason
    ) {
        StaffProductResponse deactivated = toStaffResponse(productService.deactivate(productId, reason));
        cachedFilterOptions = null;
        return deactivated;
    }

    private StaffProductResponse toStaffResponse(Product product) {
        return toStaffResponses(List.of(product)).getFirst();
    }
}
