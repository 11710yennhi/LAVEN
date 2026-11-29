package iuh.fit.laven.service;

import iuh.fit.laven.dto.response.StaffVariantResponse;
import iuh.fit.laven.model.Product;
import iuh.fit.laven.model.Variant;
import iuh.fit.laven.repository.ProductRepository;
import iuh.fit.laven.repository.VariantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
@Transactional
public class VariantService {
    private final VariantRepository variantRepository;
    private final ProductRepository productRepository;

    public VariantService(VariantRepository variantRepository, ProductRepository productRepository) {
        this.variantRepository = variantRepository;
        this.productRepository = productRepository;
    }

    @Transactional(readOnly = true)
    public List<Variant> findByProduct(String productId, boolean includeInactiveProduct) {
        requireProduct(productId, includeInactiveProduct);
        return variantRepository.findByProductProductId(productId);
    }

    @Transactional(readOnly = true)
    public List<Variant> search(String productId, String productName, String keyword,
                                String variantId, String size,
                                Double minWeight, Double maxWeight,
                                Double minCapacity, Double maxCapacity,
                                Double minLength, Double maxLength,
                                Double minWidth, Double maxWidth,
                                Double minHeight, Double maxHeight) {
        return search(productId, productName, keyword, variantId, size, minWeight, maxWeight, minCapacity, maxCapacity,
            minLength, maxLength, minWidth, maxWidth, minHeight, maxHeight, true);
    }

    @Transactional(readOnly = true)
    public List<Variant> search(String productId, String productName, String keyword,
                                String variantId, String size,
                                Double minWeight, Double maxWeight,
                                Double minCapacity, Double maxCapacity,
                                Double minLength, Double maxLength,
                                Double minWidth, Double maxWidth,
                                Double minHeight, Double maxHeight, boolean includeInactive) {
        return search(productId, productName, keyword, variantId, size, minWeight, maxWeight, minCapacity, maxCapacity,
            minLength, maxLength, minWidth, maxWidth, minHeight, maxHeight, includeInactive, null, null);
    }

    @Transactional(readOnly = true)
    public List<Variant> search(String productId, String productName, String keyword,
                                String variantId, String size,
                                Double minWeight, Double maxWeight,
                                Double minCapacity, Double maxCapacity,
                                Double minLength, Double maxLength,
                                Double minWidth, Double maxWidth,
                                Double minHeight, Double maxHeight, boolean includeInactive,
                                Integer page, Integer pageSize) {
        validateRange(minWeight, maxWeight, "cân nặng");
        validateRange(minCapacity, maxCapacity, "dung tích");
        validateRange(minLength, maxLength, "chiều dài");
        validateRange(minWidth, maxWidth, "chiều rộng");
        validateRange(minHeight, maxHeight, "chiều cao");

        return variantRepository.search(
            blank(productId), blank(productName), blank(keyword),
            blank(variantId), blank(size),
            minWeight, maxWeight,
            minCapacity, maxCapacity,
            minLength, maxLength,
            minWidth, maxWidth,
            minHeight, maxHeight, includeInactive,
            toPageable(page, pageSize)
        );
    }

    private static org.springframework.data.domain.Pageable toPageable(Integer page, Integer pageSize) {
        if (page == null && pageSize == null) {
            return org.springframework.data.domain.Pageable.unpaged();
        }
        int p = page == null ? 0 : page;
        int s = pageSize == null ? 20 : pageSize;
        if (p < 0 || s < 1 || s > 100 || p > Integer.MAX_VALUE / s) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số trang không hợp lệ");
        }
        return org.springframework.data.domain.PageRequest.of(p, s);
    }

    @Transactional(readOnly = true)
    public List<Variant> searchPublic(String productId, String productName, String keyword, String variantId, String size,
                                      Double minWeight, Double maxWeight, Double minCapacity, Double maxCapacity,
                                      Double minLength, Double maxLength, Double minWidth, Double maxWidth,
                                      Double minHeight, Double maxHeight, Integer page, Integer pageSize) {
        return search(productId, productName, keyword, variantId, size, minWeight, maxWeight, minCapacity, maxCapacity,
            minLength, maxLength, minWidth, maxWidth, minHeight, maxHeight, false, page, pageSize);
    }

    public StaffVariantResponse create(String productId, Variant variant) {
        validatePrice(variant.getOriginalPrice());
        Product product = requireProduct(productId, true);
        if (!product.getCategory().isStatus()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh mục đã ngừng kinh doanh");
        }
        variant.setProduct(product);
        variant.setVariantId(nextVariantId());
        return new StaffVariantResponse(variantRepository.save(variant));
    }

    public StaffVariantResponse update(String id, Variant request) {
        Variant variant = variantRepository.findByVariantId(id)
            .orElseThrow(() -> notFound("Biến thể"));
        validatePrice(request.getOriginalPrice());
        variant.setOriginalPrice(request.getOriginalPrice());
        variant.setSize(request.getSize());
        variant.setWeight(request.getWeight());
        variant.setCapacity(request.getCapacity());
        variant.setLength(request.getLength());
        variant.setWidth(request.getWidth());
        variant.setHeight(request.getHeight());
        return new StaffVariantResponse(variantRepository.save(variant));
    }

    /** Giá nhập theo size, phải lớn hơn 1.000 đồng (giống ràng buộc cũ của Product). */
    private void validatePrice(Integer originalPrice) {
        if (originalPrice == null || originalPrice <= 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giá nhập phải lớn hơn 1.000 đồng");
        }
    }

    private void validateRange(Double min, Double max, String fieldName) {
        if ((min != null && min < 0) || (max != null && max < 0)
            || (min != null && max != null && min > max)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng " + fieldName + " không hợp lệ");
        }
    }

    private String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private Product requireProduct(String id, boolean includeInactive) {
        Product product = productRepository.findById(id)
            .orElseThrow(() -> notFound("Sản phẩm"));
        if (!includeInactive && (!product.isStatus() || !product.getCategory().isStatus())) {
            throw notFound("Sản phẩm");
        }
        return product;
    }

    private String nextVariantId() {
        LocalDateTime now = LocalDateTime.now();
        String second = now.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        int hundredth = now.getNano() / 10_000_000;
        for (int offset = 0; offset < 100; offset++) {
            String id = "VAR" + second + String.format("%02d", (hundredth + offset) % 100);
            if (!variantRepository.existsById(id)) {
                return id;
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể sinh mã biến thể, vui lòng thử lại");
    }

    private ResponseStatusException notFound(String entity) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, entity + " không tồn tại");
    }
}
