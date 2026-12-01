package iuh.fit.laven.repository;

import iuh.fit.laven.dto.response.CategoryProductPage;
import iuh.fit.laven.model.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.productId = :productId")
    Optional<Product> findByProductIdForUpdate(@Param("productId") String productId);

    @Query("""
        SELECT p FROM Product p JOIN FETCH p.category c
        WHERE p.productId IN :ids AND p.status = true AND c.status = true
        """)
    List<Product> findActiveByIds(@Param("ids") List<String> ids);

    @Query("""
        SELECT p FROM Product p JOIN FETCH p.category
        WHERE (:includeInactive = true
               OR (p.status = true AND p.category.status = true))
          AND (:keyword IS NULL
               OR LOWER(p.productId) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(p.productName) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(p.brand) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(p.origin) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(p.material) LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:productId IS NULL OR LOWER(p.productId) LIKE LOWER(CONCAT('%', :productId, '%')))
          AND (:productName IS NULL OR LOWER(p.productName) LIKE LOWER(CONCAT('%', :productName, '%')))
          AND (:categoryId IS NULL OR p.category.categoryId = :categoryId)
          AND (:brand IS NULL OR LOWER(p.brand) LIKE LOWER(CONCAT('%', :brand, '%')))
          AND (:origin IS NULL OR LOWER(p.origin) LIKE LOWER(CONCAT('%', :origin, '%')))
          AND (:material IS NULL OR LOWER(p.material) LIKE LOWER(CONCAT('%', :material, '%')))
          AND ((:size IS NULL AND :colorId IS NULL AND :minPrice IS NULL AND :maxPrice IS NULL
                AND :minOriginalPrice IS NULL AND :maxOriginalPrice IS NULL) OR EXISTS (
              SELECT 1 FROM Variant v WHERE v.product = p
                AND (:size IS NULL OR LOWER(v.size) = LOWER(:size))
                AND (:colorId IS NULL OR EXISTS (
                    SELECT 1 FROM ColorStock s WHERE s.variant = v AND LOWER(s.color.colorId) = LOWER(:colorId)
                ))
                AND (:minPrice IS NULL OR CEILING((v.originalPrice + p.category.packagingCost) / 700.0) * 1000 >= :minPrice)
                AND (:maxPrice IS NULL OR CEILING((v.originalPrice + p.category.packagingCost) / 700.0) * 1000 <= :maxPrice)
                AND (:minOriginalPrice IS NULL OR v.originalPrice >= :minOriginalPrice)
                AND (:maxOriginalPrice IS NULL OR v.originalPrice <= :maxOriginalPrice)
          ))
          AND (:status IS NULL
               OR (:status = true AND p.status = true AND p.category.status = true)
               OR (:status = false AND (p.status = false OR p.category.status = false)))
        ORDER BY p.productId DESC
        """)
    List<Product> search(
        @Param("keyword") String keyword,
        @Param("productId") String productId,
        @Param("productName") String productName,
        @Param("categoryId") String categoryId,
        @Param("brand") String brand,
        @Param("origin") String origin,
        @Param("material") String material,
        @Param("size") String size,
        @Param("colorId") String colorId,
        @Param("minPrice") Integer minPrice,
        @Param("maxPrice") Integer maxPrice,
        @Param("minOriginalPrice") Integer minOriginalPrice,
        @Param("maxOriginalPrice") Integer maxOriginalPrice,
        @Param("status") Boolean status,
        @Param("includeInactive") boolean includeInactive,
        Pageable pageable
    );

    default List<Product> search(
        String keyword, String productId, String productName, String categoryId, String brand,
        String origin, String material, String size, String colorId, Boolean status, boolean includeInactive
    ) {
        return search(keyword, productId, productName, categoryId, brand, origin, material, size, colorId,
            null, null, null, null, status, includeInactive, Pageable.unpaged());
    }

    @EntityGraph(attributePaths = "category")
    @Query("""
        SELECT p FROM Product p
        WHERE (:keyword IS NULL OR LOWER(CONCAT(p.brand, ' ', p.productName)) LIKE :keyword ESCAPE '!'
               OR LOWER(p.productId) LIKE :keyword ESCAPE '!')
          AND (:categoryId IS NULL OR p.category.categoryId = :categoryId)
          AND (:status IS NULL
               OR (:status = true AND p.status = true AND p.category.status = true)
               OR (:status = false AND (p.status = false OR p.category.status = false)))
          AND (:prefix IS NULL OR p.productId LIKE :prefix ESCAPE '!')
          AND (:comingSoon IS NULL
               OR (:comingSoon = true AND p.status = true AND p.category.status = true AND NOT EXISTS (
                   SELECT 1 FROM ColorStock s WHERE s.variant.product = p
               ))
               OR (:comingSoon = false AND (p.status = false OR p.category.status = false OR EXISTS (
                   SELECT 1 FROM ColorStock s WHERE s.variant.product = p
               ))))
          AND (:lowStock = false OR (p.status = true AND p.category.status = true AND EXISTS (
              SELECT 1 FROM ColorStock s WHERE s.variant.product = p AND s.stock <= :threshold
          )))
        ORDER BY p.productId DESC
        """)
    Page<Product> searchStaffPage(
        @Param("keyword") String keyword, @Param("categoryId") String categoryId,
        @Param("status") Boolean status, @Param("prefix") String prefix,
        @Param("comingSoon") Boolean comingSoon, @Param("lowStock") boolean lowStock,
        @Param("threshold") int threshold, Pageable pageable
    );

    @Query("""
        SELECT LOWER(TRIM(p.brand)) AS brandKey, MIN(TRIM(p.brand)) AS brandLabel, p.status AS status,
               COUNT(p) AS productCount,
               SUM(CASE WHEN :brand IS NULL OR LOWER(TRIM(p.brand)) = :brand THEN 1 ELSE 0 END) AS matchingCount
        FROM Product p
        WHERE p.category.categoryId = :categoryId
        GROUP BY LOWER(TRIM(p.brand)), p.status
        """)
    List<CategoryProductCount> countCategoryProducts(@Param("categoryId") String categoryId, @Param("brand") String brand);

    interface CategoryProductCount {
        String getBrandKey();
        String getBrandLabel();
        boolean getStatus();
        long getProductCount();
        long getMatchingCount();
    }

    @Query("""
        SELECT new iuh.fit.laven.dto.response.CategoryProductPage$Item(
            p.productId, p.productName, p.brand, p.status, p.stopSellingReason)
        FROM Product p
        WHERE p.category.categoryId = :categoryId
          AND (:brand IS NULL OR LOWER(TRIM(p.brand)) = :brand)
          AND (:status IS NULL OR p.status = :status)
        ORDER BY LOWER(p.productName), p.productId
        """)
    Slice<CategoryProductPage.Item> findCategoryProducts(
        @Param("categoryId") String categoryId, @Param("brand") String brand,
        @Param("status") Boolean status, Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT p FROM Product p
        WHERE p.category.categoryId = :categoryId AND p.productId IN :ids
        ORDER BY p.productId
        """)
    List<Product> findSelectedProductsForStatusUpdate(
        @Param("categoryId") String categoryId, @Param("ids") java.util.Set<String> ids
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT p FROM Product p
        WHERE p.category.categoryId = :categoryId
          AND (:brand IS NULL OR LOWER(TRIM(p.brand)) = :brand)
          AND (:status IS NULL OR p.status = :status)
        ORDER BY p.productId
        """)
    List<Product> findCategoryProductsForStatusUpdate(
        @Param("categoryId") String categoryId, @Param("brand") String brand, @Param("status") Boolean status
    );
}
