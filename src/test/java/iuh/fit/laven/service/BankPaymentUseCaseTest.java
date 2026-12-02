package iuh.fit.laven.service;

import iuh.fit.laven.dto.request.SepayWebhookRequest;
import iuh.fit.laven.dto.response.order.PaymentQrResponse;
import iuh.fit.laven.model.BankTransaction;
import iuh.fit.laven.model.Order;
import iuh.fit.laven.model.enums.OrderStatus;
import iuh.fit.laven.model.enums.PaymentMethod;
import iuh.fit.laven.model.enums.PaymentStatus;
import iuh.fit.laven.repository.BankTransactionRepository;
import iuh.fit.laven.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BankPaymentUseCaseTest {
    private static final String ORDER_ID = "ORD2026113014300001";
    private static final String CUSTOMER_ID = "USR2026113000000001";
    private final OrderRepository orders = mock(OrderRepository.class);
    private final BankTransactionRepository transactions = mock(BankTransactionRepository.class);
    private final BankPaymentService payment = new BankPaymentService(orders, transactions);
    private final OrderService checkout = new OrderService(orders, null, null, null, null,
            null, null, null, null, null, null, null, null, null);
    private Order order;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(payment, "sepayApiKey", "laven-usecase-test");
        ReflectionTestUtils.setField(payment, "accountNumber", "5817102004");
        ReflectionTestUtils.setField(checkout, "vietQrBankId", "MB");
        ReflectionTestUtils.setField(checkout, "vietQrBankName", "MB Bank");
        ReflectionTestUtils.setField(checkout, "vietQrAccountNumber", "5817102004");
        ReflectionTestUtils.setField(checkout, "vietQrAccountName", "NGUYEN THI YEN NHI");
        order = new Order();
        order.setOrderId(ORDER_ID);
        order.setOrderStatus(OrderStatus.PENDING);
        order.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        order.setPaymentStatus(PaymentStatus.PENDING);
        order.setTotalAmount(700000);
        when(orders.findOrderByOrderIdIsAndCustomer_UserId(ORDER_ID, CUSTOMER_ID)).thenReturn(order);
        when(orders.findByOrderIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));
    }

    @Test
    @DisplayName("10.2 - VietQR chứa đúng số tiền và mã đơn")
    void qrContainsOrderAmountAndTransferContent() {
        PaymentQrResponse qr = checkout.getCustomerPaymentQr(ORDER_ID, CUSTOMER_ID);
        assertEquals(700000, qr.getAmount().intValue());
        assertEquals(ORDER_ID, qr.getTransferContent());
        assertEquals("5817102004", qr.getBankAccount());
        assertTrue(qr.getQrCodeUrl().contains("MB-5817102004"));
        assertTrue(qr.getQrCodeUrl().contains("amount=700000"));
        assertTrue(qr.getQrCodeUrl().contains(ORDER_ID));
        assertEquals(PaymentStatus.PENDING, order.getPaymentStatus());
        verifyNoInteractions(transactions);
    }

    @Test
    @DisplayName("10.5 - Webhook khớp đơn thì lưu giao dịch và cập nhật PAID")
    void matchingWebhookStoresTransferAndMarksPaid() {
        payment.processWebhook("Apikey laven-usecase-test", transfer());
        assertEquals(PaymentStatus.PAID, order.getPaymentStatus());
        assertNotNull(order.getPaidAt());
        ArgumentCaptor<BankTransaction> saved = ArgumentCaptor.forClass(BankTransaction.class);
        verify(transactions).save(saved.capture());
        assertSame(order, saved.getValue().getOrder());
        assertEquals(700000L, saved.getValue().getAmountIn().longValue());
        assertEquals("5817102004", saved.getValue().getAccountNumber());
        assertEquals("TEST-UC-20261130-01", saved.getValue().getTransactionId());
    }

    @Test
    @DisplayName("10.5, 10.4a - Sai tài khoản nhận không xác nhận thanh toán")
    void wrongReceivingAccountKeepsPaymentPending() {
        SepayWebhookRequest transfer = transfer();
        transfer.setAccountNumber("0123456789");
        payment.processWebhook("Apikey laven-usecase-test", transfer);
        assertPendingWithoutSavedTransfer();
    }

    @Test
    @DisplayName("10.5, 10.4a - Số tiền không khớp không xác nhận thanh toán")
    void mismatchedAmountKeepsPaymentPending() {
        SepayWebhookRequest transfer = transfer();
        transfer.setTransferAmount(699000L);
        payment.processWebhook("Apikey laven-usecase-test", transfer);
        assertPendingWithoutSavedTransfer();
    }

    @Test
    @DisplayName("10.5, 10.4a - Mã đơn không khớp không xác nhận thanh toán")
    void mismatchedOrderCodeKeepsPaymentPending() {
        SepayWebhookRequest transfer = transfer();
        transfer.setContent("Thanh toan ORD2026113014300099");
        when(orders.findByOrderIdForUpdate("ORD2026113014300099")).thenReturn(Optional.empty());
        payment.processWebhook("Apikey laven-usecase-test", transfer);
        assertPendingWithoutSavedTransfer();
    }

    @Test
    @DisplayName("10.4a.1 - Chưa có webhook vẫn lấy được VietQR")
    void missingWebhookKeepsQrAvailableAndPaymentPending() {
        PaymentQrResponse first = checkout.getCustomerPaymentQr(ORDER_ID, CUSTOMER_ID);
        PaymentQrResponse again = checkout.getCustomerPaymentQr(ORDER_ID, CUSTOMER_ID);
        assertEquals(first.getQrCodeUrl(), again.getQrCodeUrl());
        assertEquals(700000, again.getAmount().intValue());
        assertEquals(ORDER_ID, again.getTransferContent());
        assertPendingWithoutSavedTransfer();
    }

    @Test
    @DisplayName("10.4a.2, 10.4a.3 - Khách báo đã thanh toán thì chờ nhân viên kiểm tra")
    void customerNotificationRequestsStaffReviewWithoutMarkingPaid() {
        var result = checkout.notifyCustomerPayment(ORDER_ID, CUSTOMER_ID);
        assertEquals(ORDER_ID, result.getOrderId());
        assertEquals(PaymentStatus.WAITING, result.getPaymentStatus());
        assertEquals(PaymentStatus.WAITING, order.getPaymentStatus());
        assertNull(order.getPaidAt());
        verify(transactions, never()).save(any());
    }

    @Test
    @DisplayName("10.5 - Webhook đến sau khi khách báo vẫn xác nhận được thanh toán")
    void delayedWebhookConfirmsPaymentAfterCustomerNotification() {
        checkout.notifyCustomerPayment(ORDER_ID, CUSTOMER_ID);
        payment.processWebhook("Apikey laven-usecase-test", transfer());
        assertEquals(PaymentStatus.PAID, order.getPaymentStatus());
        assertNotNull(order.getPaidAt());
        verify(transactions).save(any(BankTransaction.class));
    }

    private void assertPendingWithoutSavedTransfer() {
        assertEquals(PaymentStatus.PENDING, order.getPaymentStatus());
        assertNull(order.getPaidAt());
        verify(transactions, never()).save(any());
    }

    private SepayWebhookRequest transfer() {
        SepayWebhookRequest transfer = new SepayWebhookRequest();
        transfer.setId("TEST-UC-20261130-01");
        transfer.setGateway("MBBank");
        transfer.setAccountNumber("5817102004");
        transfer.setTransferType("in");
        transfer.setTransferAmount(700000L);
        transfer.setContent("Thanh toan " + ORDER_ID);
        transfer.setTransactionDate("2026-11-30 14:30:00");
        return transfer;
    }
}
