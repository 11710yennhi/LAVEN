package iuh.fit.laven.dto.response;

import iuh.fit.laven.model.enums.OrderStatus;
import iuh.fit.laven.model.enums.PromotionApplyType;
import iuh.fit.laven.model.enums.ReturnType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/** UC31 - Thống kê (quy trình 17). */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StatisticsResponse {

    private int year;
    private int month;

    /** Doanh thu đã chốt tháng M = Σ (totalAmount − refundAmount) của đơn có finalizedAt trong M */
    private long finalizedRevenue;
    private long finalizedOrderCount;
    /** Tổng tiền hoàn đã trừ trong doanh thu đã chốt tháng M */
    private long finalizedRefundAmount;

    /** Doanh thu tạm tính = Σ totalAmount của đơn COMPLETED chưa chốt sổ (mọi thời điểm), chỉ để tham khảo */
    private long provisionalRevenue;
    private long provisionalOrderCount;

    /** Sản phẩm bán chạy trong các đơn chốt sổ tháng M: Σ (số mua − số trả) */
    private List<BestSeller> bestSellers;

    /** Biến thể-màu sắp hết hàng (stock ≤ 5) của sản phẩm đang bán */
    private List<LowStock> lowStocks;

    /** Số đơn đặt trong tháng M (theo createdAt), nhóm theo trạng thái hiện tại */
    private Map<OrderStatus, Long> orderCountByStatus;

    /** Chi phí ship chiều về phát sinh trong tháng M theo loại phiếu */
    private List<ReturnCost> returnCosts;

    /** Tồn kho hiện tại theo danh mục (cộng các dòng biến thể-màu của sản phẩm đang bán) */
    private List<CategoryStock> stockByCategory;

    /** Khuyến mãi của tháng M (đơn đặt trong M, không tính đơn đã hủy) */
    private PromotionSummary promotionSummary;

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BestSeller {
        private String productId;
        private String productName;
        private long soldQuantity;
        private long returnedQuantity;
        private long netQuantity;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LowStock {
        private String productId;
        private String productName;
        private String variantId;
        private String size;
        private String colorId;
        private String colorName;
        private int stock;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReturnCost {
        private ReturnType returnType;
        private long recordCount;
        private long totalReturnShippingCost;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CategoryStock {
        private String categoryId;
        private String categoryName;
        /** Tổng stock của mọi biến thể-màu trong danh mục */
        private long totalStock;
        /** Số dòng biến thể-màu */
        private long variantColorCount;
        /** Số biến thể-màu còn 1..5 */
        private long lowStockCount;
        /** Số biến thể-màu đã hết (stock = 0) */
        private long outOfStockCount;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PromotionSummary {
        /** Số chương trình/mã còn hiệu lực hôm nay, theo applyType */
        private long activeProductPromotionCount;
        private long activeOrderCodeCount;
        private long activeShippingCodeCount;
        /** Σ orderDiscount, Σ shippingDiscount đã lưu trong đơn */
        private long orderDiscountTotal;
        private long shippingDiscountTotal;
        /** Khuyến mãi sản phẩm: chỉ đếm số lượng, vì OrderDetail không lưu tiền giảm */
        private long productDiscountedQuantity;
        private long productDiscountedOrderCount;
        /** Mã ORDER/SHIPPING dùng nhiều nhất trong tháng */
        private List<PromotionUsage> topCodes;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PromotionUsage {
        private String promotionId;
        private String code;
        private String name;
        private PromotionApplyType applyType;
        private long usageCount;
        private long discountTotal;
    }
}
