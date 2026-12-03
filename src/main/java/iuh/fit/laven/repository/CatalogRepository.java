package iuh.fit.laven.repository;

import iuh.fit.laven.dto.request.CatalogFilter;
import iuh.fit.laven.model.Product;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public interface CatalogRepository extends JpaRepository<Product, String> {
    record SearchParameters(CatalogFilter values, Set<String> active) {}

    interface ItemRow {
        String getProductId();
        Integer getMinSalePrice();
        Integer getMaxSalePrice();
        Integer getFinalPrice();
    }
    interface FilterOption { String getKind(); String getLabel(); }
    interface BrandCategory { String getBrand(); String getCategoryName(); }
    interface ColorOption { String getColorId(); String getName(); }

    String FILTER_WHERE = """
        p.status = TRUE AND c.status = TRUE
        AND (:#{#q.active.contains('categories')} = FALSE OR p.categoryId IN (:#{#q.values.categoryIds}))
        AND (:#{#q.active.contains('brands')} = FALSE OR LOWER(TRIM(p.brand)) IN (:#{#q.values.brands}))
        AND (:#{#q.active.contains('materials')} = FALSE OR LOWER(TRIM(p.material)) IN (:#{#q.values.materials}))
        AND (:#{#q.active.contains('warranties')} = FALSE OR LOWER(TRIM(p.warranty)) IN (:#{#q.values.warranties}))
        AND (:#{#q.active.contains('waterResistances')} = FALSE OR LOWER(TRIM(p.waterResistance)) IN (:#{#q.values.waterResistances}))
        AND (:#{#q.active.contains('wheels')} = FALSE OR LOWER(TRIM(p.wheel)) IN (:#{#q.values.wheels}))
        AND (:#{#q.active.contains('zippers')} = FALSE OR LOWER(TRIM(p.zipper)) IN (:#{#q.values.zippers}))
        AND (:#{#q.values.keyword} IS NULL OR LOWER(p.productId) LIKE :#{#q.values.keyword} ESCAPE '!'
         OR LOWER(p.productName) LIKE :#{#q.values.keyword} ESCAPE '!'
         OR LOWER(p.brand) LIKE :#{#q.values.keyword} ESCAPE '!'
         OR LOWER(p.origin) LIKE :#{#q.values.keyword} ESCAPE '!'
         OR LOWER(p.material) LIKE :#{#q.values.keyword} ESCAPE '!'
         OR LOWER(CONCAT_WS(' ', c.categoryName, p.brand, p.productName)) LIKE :#{#q.values.keyword} ESCAPE '!')
        AND (:#{#q.active.contains('variant')} = FALSE OR EXISTS (
         SELECT 1 FROM variants v WHERE v.productId = p.productId
         AND (:#{#q.active.contains('sizes')} = FALSE OR LOWER(v.size) IN (:#{#q.values.sizes}))
         AND (:#{#q.values.minPrice} IS NULL OR CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000 >= :#{#q.values.minPrice})
         AND (:#{#q.values.maxPrice} IS NULL OR CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000 <= :#{#q.values.maxPrice})
         AND (:#{#q.active.contains('colors')} = FALSE OR EXISTS (
          SELECT 1 FROM color_stocks stock WHERE stock.variantId = v.variantId AND LOWER(stock.colorId) IN (:#{#q.values.colorIds})))
        ))
        AND (:#{#q.values.comingSoon} = FALSE OR NOT EXISTS (
         SELECT 1 FROM variants upcoming JOIN color_stocks upcoming_stock ON upcoming_stock.variantId = upcoming.variantId
         WHERE upcoming.productId = p.productId))
        """;
    String BASE_FROM = " FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE " + FILTER_WHERE;

    String PRICED_IDS = """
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
        ) priced
        """;

    String PRICED_ALL = """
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
        """ + FILTER_WHERE + ") priced";

    String DISCOUNT_WHERE = " WHERE (:#{#q.values.onSale} = FALSE OR discount > 0)"
        + " AND (:#{#q.values.minDiscount} IS NULL OR :#{#q.values.minDiscount} <= 0"
        + " OR ROUND(discount * 100.0 / NULLIF(minSalePrice, 0)) >= :#{#q.values.minDiscount})";
    String FILTERED = "SELECT * FROM (" + PRICED_ALL + ") catalog" + DISCOUNT_WHERE;
    String SORT = " ORDER BY"
        + " CASE WHEN :#{#q.values.sort} IN ('price_asc', 'price_desc') THEN finalPrice IS NULL ELSE FALSE END,"
        + " CASE WHEN :#{#q.values.sort} = 'price_asc' THEN finalPrice END ASC,"
        + " CASE WHEN :#{#q.values.sort} = 'price_desc' THEN finalPrice END DESC,"
        + " CASE WHEN :#{#q.values.sort} = 'discount' THEN discount END DESC,"
        + " CASE WHEN :#{#q.values.sort} = 'discount_percent' THEN ROUND(discount * 100.0 / NULLIF(minSalePrice, 0)) END DESC,"
        + " productId DESC";

    @Query(value = "SELECT COUNT(*) " + BASE_FROM, nativeQuery = true)
    long countMatching(@Param("q") SearchParameters parameters);

    @Query(value = "SELECT p.productId " + BASE_FROM + " ORDER BY p.productId DESC", nativeQuery = true)
    List<String> findPageIds(@Param("q") SearchParameters parameters, Pageable pageable);

    @Query(value = PRICED_IDS + " ORDER BY priced.productId DESC", nativeQuery = true)
    List<ItemRow> findPagePrices(@Param("pageIds") List<String> pageIds, @Param("today") LocalDate today);

    @Query(value = "SELECT COUNT(*) FROM (" + FILTERED + ") matches", nativeQuery = true)
    long countDiscounted(@Param("q") SearchParameters parameters, @Param("today") LocalDate today);

    @Query(value = FILTERED + SORT, nativeQuery = true)
    List<ItemRow> findSortedPage(@Param("q") SearchParameters parameters, @Param("today") LocalDate today, Pageable pageable);

    String OPTIONS = """
        SELECT DISTINCT 'brands' AS kind, TRIM(p.brand) AS label FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE UNION ALL
        SELECT DISTINCT 'materials' AS kind, TRIM(p.material) AS label FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE UNION ALL
        SELECT DISTINCT 'warranties' AS kind, TRIM(p.warranty) AS label FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE UNION ALL
        SELECT DISTINCT 'waterResistances' AS kind, TRIM(p.waterResistance) AS label FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE UNION ALL
        SELECT DISTINCT 'wheels' AS kind, TRIM(p.wheel) AS label FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE UNION ALL
        SELECT DISTINCT 'zippers' AS kind, TRIM(p.zipper) AS label FROM products p JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE UNION ALL
        SELECT DISTINCT 'sizes' AS kind, v.size AS label FROM variants v JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId WHERE p.status = TRUE AND c.status = TRUE ORDER BY kind, label
        """;

    @Query(value = OPTIONS, nativeQuery = true)
    List<FilterOption> findFilterOptions();

    @Query(value = "SELECT DISTINCT TRIM(p.brand) AS brand, c.categoryName AS categoryName"
        + " FROM products p JOIN categories c ON c.categoryId = p.categoryId"
        + " WHERE p.status = TRUE AND c.status = TRUE ORDER BY brand, categoryName", nativeQuery = true)
    List<BrandCategory> findBrandCategories();

    @Query(value = """
        SELECT DISTINCT color.colorId AS colorId, color.name AS name FROM colors color
        JOIN color_stocks s ON s.colorId = color.colorId JOIN variants v ON v.variantId = s.variantId
        JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId
        WHERE p.status = TRUE AND c.status = TRUE ORDER BY color.name, color.colorId
        """, nativeQuery = true)
    List<ColorOption> findCatalogColors();

    @Query(value = "SELECT COALESCE(MAX(CEIL((CAST(v.originalPrice AS DECIMAL(20,0)) + c.packagingCost) / 700) * 1000), 0)"
        + " FROM variants v JOIN products p ON p.productId = v.productId JOIN categories c ON c.categoryId = p.categoryId"
        + " WHERE p.status = TRUE AND c.status = TRUE", nativeQuery = true)
    long findMaxCatalogPrice();
}
