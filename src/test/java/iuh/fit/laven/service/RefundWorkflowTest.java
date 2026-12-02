package iuh.fit.laven.service;

import iuh.fit.laven.model.*;
import iuh.fit.laven.model.enums.*;
import iuh.fit.laven.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListenerFactory;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefundWorkflowTest {
    private static final String ID = "ORD2026120210000001";
    private final OrderRepository orders = mock(OrderRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ApplicationEventPublisher notifications = mock(ApplicationEventPublisher.class);
    private final ReturnRecordRepository records = mock(ReturnRecordRepository.class);
    private final OrderDetailRepository details = mock(OrderDetailRepository.class);
    private final ReturnItemRepository items = mock(ReturnItemRepository.class);
    private final ReturnEvidenceRepository evidence = mock(ReturnEvidenceRepository.class);
    private final OrderService orderService = new OrderService(orders, null, users, null, null,
            details, null, null, records, items, mock(UserService.class), mock(PromotionService.class),
            mock(CancellationRepository.class), notifications);

    private Order order(PaymentMethod method, PaymentStatus payment) {
        User customer = mock(User.class); when(customer.getUserId()).thenReturn("CUSTOMER");
        Order order = new Order(); order.setOrderId(ID); order.setCustomer(customer);
        order.setOrderStatus(OrderStatus.PENDING); order.setPaymentMethod(method); order.setPaymentStatus(payment);
        when(orders.findByOrderIdForUpdate(ID)).thenReturn(Optional.of(order));
        when(orders.findByOrderIdAndCustomer_UserIdForUpdate(ID, "CUSTOMER")).thenReturn(Optional.of(order));
        return order;
    }

    @Test void staffAndCustomerCancellationNotifyOnlyForPaidBankTransfer() {
        when(users.findById("STAFF")).thenReturn(Optional.of(mock(User.class)));
        for (boolean staff : List.of(true, false)) {
            for (PaymentMethod method : PaymentMethod.values()) {
                for (PaymentStatus payment : List.of(PaymentStatus.PENDING, PaymentStatus.PAID, PaymentStatus.FAILED)) {
                    clearInvocations(notifications);
                    order(method, payment);
                    if (staff) orderService.cancelStaffOrder("STAFF", ID, "Hết hàng");
                    else orderService.cancelCustomerOrder("CUSTOMER", ID, "Đổi ý");
                    if (method == PaymentMethod.BANK_TRANSFER && payment == PaymentStatus.PAID) {
                        verify(notifications).publishEvent(argThat((Object event) -> event instanceof RefundChatNotification message
                                && message.cancelled() && message.customerId().equals("CUSTOMER") && message.orderId().equals(ID)));
                    } else verifyNoInteractions(notifications);
                }
            }
        }
    }

    @Test void approvedPaidReturnsNotifyForBankTransferAndCod() {
        ReturnService returns = new ReturnService(orders, details, records, items, evidence, null, null, users, null, notifications);
        for (PaymentMethod method : PaymentMethod.values()) {
            for (PaymentStatus payment : List.of(PaymentStatus.PAID, PaymentStatus.PENDING)) {
                clearInvocations(notifications);
                Order order = order(method, payment); order.setOrderStatus(OrderStatus.COMPLETED);
                ReturnRecord record = new ReturnRecord(); record.setOrderId(ID); record.setOrder(order);
                record.setReturnType(ReturnType.CUSTOMER_RETURN); record.setReturnReason(ReturnReason.OTHER);
                record.setStatus(ReturnStatus.REQUESTED); order.setReturnRecord(record);
                when(records.findById(ID)).thenReturn(Optional.of(record));
                returns.approveReturn(ID);
                if (payment == PaymentStatus.PAID) verify(notifications).publishEvent(argThat((Object event) ->
                        event instanceof RefundChatNotification message && !message.cancelled() && message.orderId().equals(ID)));
                else verifyNoInteractions(notifications);
            }
        }
    }

    private RefundChatNotification event(boolean cancelled) {
        return new RefundChatNotification("CUSTOMER", ID, cancelled, LocalDateTime.of(2026, 12, 2, 14, 0));
    }

    @Test void notificationUsesOrdinaryMessageFieldsAndAsksForReplyInChat() throws Exception {
        FirebaseChatService chat = mock(FirebaseChatService.class);
        var listener = new RefundChatNotificationListener(chat);
        listener.send(event(false));
        verify(chat).sendRefundNotification(eq("CUSTOMER"), anyString(), argThat(message ->
                message.keySet().equals(Set.of("senderId", "senderRole", "content", "sentAt"))
                        && message.get("content").toString().contains("ngay trong khung chat này")
                        && message.get("content").toString().contains("yêu cầu trả hàng")));
    }

    @Test void transientFailureRetriesTheSameMessageKey() throws Exception {
        FirebaseChatService chat = mock(FirebaseChatService.class);
        String key = RefundChatNotificationListener.messageId(event(true));
        doThrow(new IllegalStateException("offline")).doNothing()
                .when(chat).sendRefundNotification(eq("CUSTOMER"), eq(key), anyMap());
        new RefundChatNotificationListener(chat).send(event(true));
        verify(chat, times(2)).sendRefundNotification(eq("CUSTOMER"), eq(key), anyMap());
    }

    @Test void rolledBackCancellationSendsNothingAndCommittedCancellationSendsAfterCommit() throws Exception {
        FirebaseChatService chat = mock(FirebaseChatService.class);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(TransactionalEventListenerFactory.class);
            context.registerBean(FirebaseChatService.class, () -> chat);
            context.registerBean(RefundChatNotificationListener.class);
            context.refresh();
            var manager = new AbstractPlatformTransactionManager() {
                protected Object doGetTransaction() { return new Object(); }
                protected void doBegin(Object transaction, TransactionDefinition definition) {}
                protected void doCommit(DefaultTransactionStatus status) {}
                protected void doRollback(DefaultTransactionStatus status) {}
            };
            var transactions = new TransactionTemplate(manager);
            transactions.executeWithoutResult(status -> { context.publishEvent(event(true)); status.setRollbackOnly(); });
            verifyNoInteractions(chat);
            transactions.executeWithoutResult(status -> { context.publishEvent(event(true)); verifyNoInteractions(chat); });
            verify(chat).sendRefundNotification(eq("CUSTOMER"), anyString(), anyMap());
        }
    }

    @Test void orderEntityKeepsItsOriginalFields() {
        for (String name : List.of("refundBankName", "refundAccountNumber", "refundAccountName", "refundRequestedAt", "refundNotifiedAt")) {
            assertThrows(NoSuchFieldException.class, () -> Order.class.getDeclaredField(name));
        }
    }
}
