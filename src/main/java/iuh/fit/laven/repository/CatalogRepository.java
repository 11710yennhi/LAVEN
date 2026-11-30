package iuh.fit.laven.repository;

import iuh.fit.laven.dto.request.CatalogFilter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Repository
public class CatalogRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public CatalogRepository(JdbcTemplate jdbc) { this.jdbc = new NamedParameterJdbcTemplate(jdbc); }

    public record Item(String productId, Integer minSalePrice, Integer maxSalePrice, Integer finalPrice) {}
    public record Result(List<Item> items, long total, Integer nextPage) {}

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
        var params = new MapSqlParameterSource("today", LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")));
        var where = new StringBuilder("p.status = TRUE AND c.status = TRUE");
        addValues(where, params, "p.categoryId", "categories", filter.categoryIds());
        addValues(where, params, "LOWER(TRIM(p.brand))", "brands", normalized(filter.brands()));
        addValues(where, params, "LOWER(TRIM(p.material))", "materials", normalized(filter.materials()));
        addValues(where, params, "LOWER(TRIM(p.warranty))", "warranties", normalized(filter.warranties()));
        addValues(where, params, "LOWER(TRIM(p.waterResistance))", "waterResistances", normalized(filter.waterResistances()));
        addValues(where, params, "LOWER(TRIM(p.wheel))", "wheels", normalized(filter.wheels()));
        addValues(where, params, "LOWER(TRIM(p.zipper))", "zippers", normalized(filter.zippers()));
        if (filter.keyword() != null && !filter.keyword().isBlank()) {
            params.addValue("keyword", "%" + filter.keyword().strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
            where.append(" AND (LOWER(p.productId) LIKE :keyword ESCAPE '!' OR LOWER(p.productName) LIKE :keyword ESCAPE '!'"
                + " OR LOWER(p.brand) LIKE :keyword ESCAPE '!' OR LOWER(p.origin) LIKE :keyword ESCAPE '!'"
                + " OR LOWER(p.material) LIKE :keyword ESCAPE '!')");
        }
        var variant = new StringBuilder("v.productId = p.productId");
        addValues(variant, params, "LOWER(v.size)", "sizes", normalized(filter.sizes()));
        if (filter.minPrice() != null) {
            variant.append(" AND CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000 >= :minPrice");
            params.addValue("minPrice", filter.minPrice());
        }
        if (filter.maxPrice() != null) {
            variant.append(" AND CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000 <= :maxPrice");
            params.addValue("maxPrice", filter.maxPrice());
        }
        if (filter.colorIds() != null && !filter.colorIds().isEmpty()) {
            variant.append(" AND EXISTS (SELECT 1 FROM color_stocks stock WHERE stock.variantId = v.variantId AND LOWER(stock.colorId) IN (:colors))");
            params.addValue("colors", normalized(filter.colorIds()));
        }
        if (variant.length() > "v.productId = p.productId".length()) {
            where.append(" AND EXISTS (SELECT 1 FROM variants v WHERE ").append(variant).append(")");
        }
        if (Boolean.TRUE.equals(filter.comingSoon())) {
            where.append(" AND NOT EXISTS (SELECT 1 FROM variants upcoming JOIN color_stocks upcoming_stock ON upcoming_stock.variantId = upcoming.variantId WHERE upcoming.productId = p.productId)");
        }
        boolean hasDiscountFilter = Boolean.TRUE.equals(filter.onSale())
            || (filter.minDiscount() != null && filter.minDiscount() > 0);
        String sortKey = filter.sort() == null ? "newest" : filter.sort();
        boolean newestSort = switch (sortKey) {
            case "price_asc", "price_desc", "discount", "discount_percent" -> false;
            default -> true;
        };

        String baseFrom = " FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE " + where;
        params.addValue("limit", size).addValue("offset", (long) page * size);

        if (!hasDiscountFilter && newestSort) {
            Long totalObj = jdbc.queryForObject("SELECT COUNT(*)" + baseFrom, params, Long.class);
            long total = totalObj == null ? 0 : totalObj;
            if (total == 0) {
                return new Result(List.of(), 0, null);
            }
            List<String> pageIds = jdbc.queryForList(
                "SELECT p.productId" + baseFrom + " ORDER BY p.productId DESC LIMIT :limit OFFSET :offset",
                params, String.class);
            if (pageIds.isEmpty()) {
                return new Result(List.of(), total, null);
            }
            params.addValue("pageIds", pageIds);
            String pageSql = """
                SELECT priced.*, priced.minSalePrice - priced.discount AS finalPrice FROM (
                    SELECT p.productId, prices.minSalePrice, prices.maxSalePrice,
                           COALESCE((SELECT MAX(CASE WHEN promo.discountType = 'PERCENT' THEN
                               LEAST(FLOOR(prices.minSalePrice * CAST(promo.discountValue AS DECIMAL(20,0)) / 100),
                                     CASE WHEN promo.maxDiscountValue > 0 THEN promo.maxDiscountValue ELSE prices.minSalePrice END)
                               ELSE LEAST(promo.discountValue, prices.minSalePrice) END)
                             FROM promotions promo
                             WHERE promo.applyType = 'PRODUCT' AND promo.status = TRUE
                               AND promo.startDate <= :today AND promo.endDate >= :today
                               AND (EXISTS (SELECT 1 FROM promotion_products pp WHERE pp.promotionId = promo.promotionId AND pp.productId = p.productId)
                                 OR ((EXISTS (SELECT 1 FROM promotion_brands pb WHERE pb.promotionId = promo.promotionId)
                                   OR EXISTS (SELECT 1 FROM promotion_categories pc WHERE pc.promotionId = promo.promotionId))
                                   AND (NOT EXISTS (SELECT 1 FROM promotion_brands pb WHERE pb.promotionId = promo.promotionId)
                                     OR EXISTS (SELECT 1 FROM promotion_brands pb WHERE pb.promotionId = promo.promotionId AND LOWER(pb.brand) = LOWER(p.brand)))
                                   AND (NOT EXISTS (SELECT 1 FROM promotion_categories pc WHERE pc.promotionId = promo.promotionId)
                                     OR EXISTS (SELECT 1 FROM promotion_categories pc WHERE pc.promotionId = promo.promotionId AND pc.categoryId = p.categoryId)))))
                           , 0) AS discount
                    FROM products p JOIN categories c ON c.categoryId = p.categoryId
                    LEFT JOIN (
                        SELECT v.productId,
                               MIN(CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000) AS minSalePrice,
                               MAX(CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000) AS maxSalePrice
                        FROM variants v JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId
                        WHERE v.productId IN (:pageIds)
                        GROUP BY v.productId
                    ) prices ON prices.productId = p.productId
                    WHERE p.productId IN (:pageIds)
                ) priced ORDER BY priced.productId DESC
                """;
            var items = jdbc.query(pageSql, params,
                (rs, n) -> new Item(rs.getString("productId"), rs.getObject("minSalePrice", Integer.class),
                    rs.getObject("maxSalePrice", Integer.class), rs.getObject("finalPrice", Integer.class)));
            return new Result(items, total, (long) (page + 1) * size < total ? page + 1 : null);
        }

        // Same sale-price rounding and promotion scope as Variant / PromotionService.
        String sql = """
            SELECT priced.*, priced.minSalePrice - priced.discount AS finalPrice FROM (
                SELECT p.productId, prices.minSalePrice, prices.maxSalePrice,
                       COALESCE((SELECT MAX(CASE WHEN promo.discountType = 'PERCENT' THEN
                           LEAST(FLOOR(prices.minSalePrice * CAST(promo.discountValue AS DECIMAL(20,0)) / 100),
                                 CASE WHEN promo.maxDiscountValue > 0 THEN promo.maxDiscountValue ELSE prices.minSalePrice END)
                           ELSE LEAST(promo.discountValue, prices.minSalePrice) END)
                         FROM promotions promo
                         WHERE promo.applyType = 'PRODUCT' AND promo.status = TRUE
                           AND promo.startDate <= :today AND promo.endDate >= :today
                           AND (EXISTS (SELECT 1 FROM promotion_products pp WHERE pp.promotionId = promo.promotionId AND pp.productId = p.productId)
                             OR ((EXISTS (SELECT 1 FROM promotion_brands pb WHERE pb.promotionId = promo.promotionId)
                               OR EXISTS (SELECT 1 FROM promotion_categories pc WHERE pc.promotionId = promo.promotionId))
                               AND (NOT EXISTS (SELECT 1 FROM promotion_brands pb WHERE pb.promotionId = promo.promotionId)
                                 OR EXISTS (SELECT 1 FROM promotion_brands pb WHERE pb.promotionId = promo.promotionId AND LOWER(pb.brand) = LOWER(p.brand)))
                               AND (NOT EXISTS (SELECT 1 FROM promotion_categories pc WHERE pc.promotionId = promo.promotionId)
                                 OR EXISTS (SELECT 1 FROM promotion_categories pc WHERE pc.promotionId = promo.promotionId AND pc.categoryId = p.categoryId)))))
                       , 0) AS discount
                FROM products p JOIN categories c ON c.categoryId = p.categoryId
                LEFT JOIN (
                    SELECT v.productId,
                           MIN(CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000) AS minSalePrice,
                           MAX(CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000) AS maxSalePrice
                    FROM variants v JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId
                    WHERE p.status = TRUE AND c.status = TRUE
                    GROUP BY v.productId
                ) prices ON prices.productId = p.productId
                WHERE
            """ + where + ") priced";
        var saleWhere = new StringBuilder(" WHERE 1 = 1");
        if (Boolean.TRUE.equals(filter.onSale())) saleWhere.append(" AND discount > 0");
        if (filter.minDiscount() != null && filter.minDiscount() > 0) {
            saleWhere.append(" AND ROUND(discount * 100.0 / NULLIF(minSalePrice, 0)) >= :minDiscount");
            params.addValue("minDiscount", filter.minDiscount());
        }
        String filtered = "SELECT * FROM (" + sql + ") catalog" + saleWhere;
        String countSql = hasDiscountFilter
            ? "SELECT COUNT(*) FROM (" + filtered + ") matches"
            : "SELECT COUNT(*)" + baseFrom;
        Long totalObj = jdbc.queryForObject(countSql, params, Long.class);
        long total = totalObj == null ? 0 : totalObj;
        if (total == 0) {
            return new Result(List.of(), 0, null);
        }
        String sort = switch (sortKey) {
            case "price_asc" -> "finalPrice IS NULL, finalPrice ASC";
            case "price_desc" -> "finalPrice IS NULL, finalPrice DESC";
            case "discount" -> "discount DESC";
            case "discount_percent" -> "ROUND(discount * 100.0 / NULLIF(minSalePrice, 0)) DESC";
            default -> "productId DESC";
        };
        var items = jdbc.query(filtered + " ORDER BY " + sort + ", productId DESC LIMIT :limit OFFSET :offset", params,
            (rs, n) -> new Item(rs.getString("productId"), rs.getObject("minSalePrice", Integer.class),
                rs.getObject("maxSalePrice", Integer.class), rs.getObject("finalPrice", Integer.class)));
        return new Result(items, total, (long) (page + 1) * size < total ? page + 1 : null);
    }

    public Map<String, Object> filterOptions() {
        var result = new LinkedHashMap<String, Object>();
        String active = " FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE";
        var queries = new ArrayList<String>();
        for (var field : Map.of("brands", "brand", "materials", "material", "warranties", "warranty",
                "waterResistances", "waterResistance", "wheels", "wheel", "zippers", "zipper").entrySet()) {
            queries.add("SELECT DISTINCT '" + field.getKey() + "' AS kind, TRIM(p." + field.getValue() + ") AS label" + active);
            result.put(field.getKey(), new ArrayList<String>());
        }
        queries.add("SELECT DISTINCT 'sizes' AS kind, v.size AS label FROM variants v JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE");
        result.put("sizes", new ArrayList<String>());
        jdbc.query(String.join(" UNION ALL ", queries) + " ORDER BY kind, label", new MapSqlParameterSource(), rs -> {
            String value = rs.getString("label");
            if (value != null && !value.isBlank()) {
                @SuppressWarnings("unchecked") var values = (List<String>) result.get(rs.getString("kind"));
                values.add(value);
            }
        });
        var brandCategories = new LinkedHashMap<String, java.util.Set<String>>();
        jdbc.query("SELECT DISTINCT TRIM(p.brand) AS brand, c.categoryName AS categoryName" + active + " ORDER BY brand, categoryName",
            new MapSqlParameterSource(), rs -> {
                brandCategories.computeIfAbsent(rs.getString("brand"), ignored -> new java.util.LinkedHashSet<>()).add(rs.getString("categoryName"));
            });
        result.put("brandCategories", brandCategories.entrySet().stream()
            .map(entry -> Map.of("brand", entry.getKey(), "categories", entry.getValue())).toList());
        result.put("colors", jdbc.query("""
            SELECT DISTINCT color.colorId, color.name FROM colors color
            JOIN color_stocks s ON s.colorId = color.colorId JOIN variants v ON v.variantId = s.variantId
            JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId
            WHERE p.status = TRUE AND c.status = TRUE ORDER BY color.name, color.colorId
            """, new MapSqlParameterSource(), (rs, n) -> Map.of("colorId", rs.getString(1), "name", rs.getString(2))));
        result.put("maxCatalogPrice", jdbc.queryForObject("SELECT COALESCE(MAX(CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000), 0) FROM variants v JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE", new MapSqlParameterSource(), Long.class));
        return result;
    }

    private static List<String> normalized(List<String> values) {
        return values == null ? null : values.stream().map(v -> v.strip().toLowerCase(Locale.ROOT)).distinct().toList();
    }

    private static void addValues(StringBuilder where, MapSqlParameterSource params, String column, String key, List<String> values) {
        if (values != null && !values.isEmpty()) {
            where.append(" AND ").append(column).append(" IN (:").append(key).append(")");
            params.addValue(key, values);
        }
    }
}
