package iuh.fit.laven.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
public class RefundChatNotificationListener {
    private final FirebaseChatService chat;
    private static final String PUSH_CHARS = "-0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz";

    static String messageId(RefundChatNotification event) {
        long time = event.confirmedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        char[] prefix = new char[8];
        for (int i = 7; i >= 0; i--) { prefix[i] = PUSH_CHARS.charAt((int) (time % 64)); time /= 64; }
        return new String(prefix) + event.orderId().substring(3);
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(RefundChatNotification event) {
        String content = "LAVEN đã xác nhận " + (event.cancelled() ? "hủy đơn " : "yêu cầu trả hàng của đơn ")
                + event.orderId() + ". Vui lòng gửi tên ngân hàng, số tài khoản và tên chủ tài khoản ngay trong khung chat này để cửa hàng chuyển khoản hoàn tiền cho bạn.";
        Map<String, Object> message = Map.of("senderId", "LAVEN", "senderRole", "SYSTEM", "content", content,
                "sentAt", event.confirmedAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")));
        // Reuse the same message key on retry so a timeout cannot create duplicate messages.
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                chat.sendRefundNotification(event.customerId(), messageId(event), message);
                return;
            } catch (Exception error) {
                if (error instanceof InterruptedException) { Thread.currentThread().interrupt(); return; }
                if (attempt == 3) log.error("Không gửi được thông báo hoàn tiền cho đơn {}", event.orderId(), error);
            }
        }
    }
}
