package iuh.fit.laven.repository;

import iuh.fit.laven.model.UserEvent;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserEventRepository extends JpaRepository<UserEvent, Long> {
    interface RankedProductView {
        String getProductId();
        String getSize();
        long getScore();
        long getSoldCount();
        long getViewCount();
        long getAddToCartCount();
        long getPurchaseCount();
    }

    @Modifying(flushAutomatically = true)
    @Query(value = """
        INSERT INTO user_events(userId, productId, eventType, createdAt, purchaseOrderId)
        VALUES (:userId, :productId, 'PURCHASE', :createdAt, :orderId)
        ON DUPLICATE KEY UPDATE id = id
        """, nativeQuery = true)
    int insertPurchaseIfAbsent(@Param("userId") String userId,
                               @Param("productId") String productId,
                               @Param("orderId") String orderId,
                               @Param("createdAt") LocalDateTime createdAt);

    @Query(value = """

            SELECT p.productId, inventory.size,
                   COALESCE(activity.viewCount, 0) AS viewCount,
                   COALESCE(activity.addToCartCount, 0) AS addToCartCount,
                   COALESCE(activity.purchaseCount, 0) AS purchaseCount,
                   COALESCE(activity.viewCount + 2 * activity.addToCartCount + 5 * activity.purchaseCount, 0) AS score,
                   (SELECT COALESCE(SUM(d.quantity), 0) FROM order_details d
                    JOIN variants v ON v.variantId = d.variantId JOIN orders o ON o.orderId = d.orderId
                    WHERE v.productId = p.productId AND o.orderStatus = 'COMPLETED') AS soldCount
            FROM products p
            JOIN categories c ON c.categoryId = p.categoryId
            JOIN (
                SELECT v.productId, MIN(v.size) AS size
                FROM variants v JOIN color_stocks s ON s.variantId = v.variantId
                WHERE s.stock > 0 GROUP BY v.productId
            ) inventory ON inventory.productId = p.productId
            LEFT JOIN (
                SELECT e.productId,
                       COUNT(CASE WHEN e.eventType = 'VIEW' THEN 1 END) AS viewCount,
                       COUNT(CASE WHEN e.eventType = 'ADD_TO_CART' THEN 1 END) AS addToCartCount,
                       SUM(CASE WHEN e.eventType = 'PURCHASE' THEN COALESCE(purchased.quantity, 0) ELSE 0 END) AS purchaseCount
                FROM user_events e
                LEFT JOIN (
                    SELECT d.orderId, v.productId, SUM(d.quantity) AS quantity
                    FROM order_details d JOIN variants v ON v.variantId = d.variantId
                    GROUP BY d.orderId, v.productId
                ) purchased ON e.eventType = 'PURCHASE'
                           AND purchased.orderId = e.purchaseOrderId AND purchased.productId = e.productId
                WHERE e.createdAt BETWEEN :start AND :end GROUP BY e.productId
            ) activity ON activity.productId = p.productId
            WHERE p.status = TRUE AND c.status = TRUE AND (:categoryId IS NULL OR p.categoryId = :categoryId)
            ORDER BY score DESC, p.productName ASC, p.productId ASC
            LIMIT 5
        """, nativeQuery = true)
    List<RankedProductView> findFeatured(@Param("start") LocalDateTime start,
                                       @Param("end") LocalDateTime end,
                                       @Param("categoryId") String categoryId);
}