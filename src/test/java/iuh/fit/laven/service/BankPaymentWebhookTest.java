package iuh.fit.laven.service;

import iuh.fit.laven.controller.PaymentWebhookController;
import iuh.fit.laven.model.BankTransaction;
import iuh.fit.laven.model.Order;
import iuh.fit.laven.model.enums.OrderStatus;
import iuh.fit.laven.model.enums.PaymentMethod;
import iuh.fit.laven.model.enums.PaymentStatus;
import iuh.fit.laven.repository.BankTransactionRepository;
import iuh.fit.laven.repository.OrderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BankPaymentWebhookTest {
    @Test
    @DisplayName("Nhận chuyển khoản đúng số tiền và mã đơn qua webhook SePay")
    void validWebhookConfirmsPaymentAndRecordsTransfer() throws Exception {
        OrderRepository orders = mock(OrderRepository.class);
        BankTransactionRepository transactions = mock(BankTransactionRepository.class);
        BankPaymentService service = new BankPaymentService(orders, transactions);
        ReflectionTestUtils.setField(service, "sepayApiKey", "laven-test-key");
        ReflectionTestUtils.setField(service, "accountNumber", "5817102004");
        MockMvc api = MockMvcBuilders.standaloneSetup(new PaymentWebhookController(service)).build();

        Order order = new Order();
        order.setOrderId("ORD2026113010300001");
        order.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        order.setOrderStatus(OrderStatus.PENDING);
        order.setPaymentStatus(PaymentStatus.PENDING);
        order.setTotalAmount(1290000);
        when(orders.findByOrderIdForUpdate(order.getOrderId())).thenReturn(Optional.of(order));

        api.perform(post("/api/payments/webhook")
                        .header("Authorization", "Apikey laven-test-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "id": "TEST202611300001",
                                  "gateway": "MBBank",
                                  "transactionDate": "2026-11-30 10:30:00",
                                  "accountNumber": "5817102004",
                                  "content": "Thanh toan ORD2026113010300001",
                                  "transferType": "in",
                                  "transferAmount": 1290000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Đã xác nhận thanh toán đơn ORD2026113010300001"));

        assertEquals(PaymentStatus.PAID, order.getPaymentStatus());
        assertEquals(OrderStatus.PENDING, order.getOrderStatus());
        assertNotNull(order.getPaidAt());
        assertNull(order.getConfirmedAt());
        ArgumentCaptor<BankTransaction> saved = ArgumentCaptor.forClass(BankTransaction.class);
        verify(transactions, times(1)).save(saved.capture());
        BankTransaction transfer = saved.getValue();
        assertEquals("TEST202611300001", transfer.getTransactionId());
        assertSame(order, transfer.getOrder());
        assertEquals(1290000L, transfer.getAmountIn().longValue());
        assertEquals("5817102004", transfer.getAccountNumber());
        assertEquals("MBBank", transfer.getGateway());
        assertEquals("Thanh toan ORD2026113010300001", transfer.getRawContent());
        assertEquals(LocalDateTime.of(2026, 11, 30, 10, 30), transfer.getTransactionDate());
        assertNotNull(transfer.getProcessedAt());
    }
}
