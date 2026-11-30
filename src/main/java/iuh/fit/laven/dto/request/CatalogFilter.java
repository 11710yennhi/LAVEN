package iuh.fit.laven.dto.request;

import java.util.List;

public record CatalogFilter(String keyword, List<String> categoryIds, List<String> brands, List<String> materials,
                            List<String> sizes, List<String> colorIds, List<String> warranties,
                            List<String> waterResistances, List<String> wheels, List<String> zippers,
                            Integer minPrice, Integer maxPrice, Boolean onSale, Integer minDiscount,
                            String sort, Integer page, Integer pageSize, Boolean comingSoon) {}
