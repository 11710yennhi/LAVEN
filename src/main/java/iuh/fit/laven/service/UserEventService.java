package iuh.fit.laven.service;

import iuh.fit.laven.model.UserEvent;
import iuh.fit.laven.model.UserEvent.Type;
import iuh.fit.laven.repository.ProductRepository;
import iuh.fit.laven.repository.UserEventRepository;
import iuh.fit.laven.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserEventService {
    private final UserEventRepository userEventRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;

    public record RankedProduct(String productId, String size, long score, long soldCount,
                                long viewCount, long addToCartCount, long purchaseCount) {}

    @Transactional
    public void record(String userId, String productId, Type type) {
        userEventRepository.save(new UserEvent(
            userRepository.getReferenceById(userId),
            productRepository.getReferenceById(productId), type, LocalDateTime.now()));
    }

    @Transactional
    public void recordPurchase(String userId, String productId, String orderId) {
        userEventRepository.insertPurchaseIfAbsent(userId, productId, orderId, LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public List<RankedProduct> featured(String categoryId) {
        var now = LocalDateTime.now();
        return userEventRepository.findFeatured(now.minusDays(7), now, categoryId).stream()
            .map(row -> new RankedProduct(row.getProductId(), row.getSize(), row.getScore(),
                row.getSoldCount(), row.getViewCount(), row.getAddToCartCount(), row.getPurchaseCount()))
            .toList();
    }
}