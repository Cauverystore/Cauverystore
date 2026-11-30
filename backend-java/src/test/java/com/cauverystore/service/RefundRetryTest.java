package com.cauverystore.service;

import com.cauverystore.entities.Payment;
import com.cauverystore.entities.Refund;
import com.cauverystore.repository.OrderRepository;
import com.cauverystore.repository.PaymentRepository;
import com.cauverystore.repository.RefundRepository;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Trying a failed refund again moves real money, so above all it must never pay twice. */
class RefundRetryTest {

    private final PaymentRepository paymentRepo = mock(PaymentRepository.class);
    private final RefundRepository refundRepo = mock(RefundRepository.class);
    private final List<Refund> onOrder = new ArrayList<>();
    private final List<JSONObject> atGateway = new ArrayList<>();
    private final List<JSONObject> sent = new ArrayList<>();
    private String gatewayError;
    private String lookupError;
    private Refund refund;
    private Payment payment;

    private final PaymentService service = new PaymentService(paymentRepo, mock(OrderRepository.class), refundRepo,
            mock(AuthorizationService.class)) {
        @Override
        List<JSONObject> gatewayRefunds(String paymentId) {
            if (lookupError != null) throw new IllegalStateException(lookupError);
            return atGateway;
        }

        @Override
        JSONObject sendGatewayRefund(String paymentId, JSONObject request) {
            sent.add(request);
            if (gatewayError != null) throw new IllegalStateException(gatewayError);
            return new JSONObject().put("id", "rfnd_new").put("status", "processed").put("amount", request.getInt("amount"));
        }
    };

    @BeforeEach
    void setUp() {
        refund = refund(1L, 41.0, "FAILED");
        refund.setReason("Order cancelled [Gateway refund failed: not enough balance]");
        payment = new Payment();
        payment.setRazorpayPaymentId("pay_1");
        payment.setAmount(41.0);
        payment.setStatus("COMPLETED");
        when(refundRepo.findByIdForUpdate(1L)).thenReturn(Optional.of(refund));
        when(refundRepo.findByOrderId(7L)).thenReturn(onOrder);
        when(refundRepo.save(any(Refund.class))).thenAnswer(i -> i.getArgument(0));
        when(paymentRepo.findByOrderId(7L)).thenReturn(Optional.of(payment));
    }

    private Refund refund(Long id, double amount, String status) {
        Refund r = new Refund();
        r.setId(id);
        r.setOrderId(7L);
        r.setAmount(amount);
        r.setStatus(status);
        onOrder.add(r);
        return r;
    }

    private void refused() {
        assertThrows(IllegalArgumentException.class, () -> service.retryFailedRefund(1L));
        assertTrue(sent.isEmpty(), "no money may be sent");
    }

    @Test
    void sendsTheMoneyOnceAndUpdatesTheSameRecord() {
        Refund done = service.retryFailedRefund(1L);
        assertSame(refund, done);
        assertEquals("COMPLETED", done.getStatus());
        assertEquals("rfnd_new", done.getGatewayRefundId());
        assertEquals("Order cancelled", done.getReason());
        assertEquals(4100, sent.get(0).getInt("amount"));
        assertThrows(IllegalArgumentException.class, () -> service.retryFailedRefund(1L));
        assertEquals(1, sent.size(), "pressing it again sends nothing");
    }

    @Test
    void anotherRefundOnTheOrderStopsIt() {
        refund(2L, 41.0, "PENDING");
        refused();
    }

    @Test
    void otherFailedOrRejectedRefundsDoNotCount() {
        refund(2L, 41.0, "FAILED");
        refund(3L, 41.0, "REJECTED");
        assertEquals("COMPLETED", service.retryFailedRefund(1L).getStatus());
    }

    @Test
    void neverMoreThanWasPaid() {
        payment.setAmount(40.0);
        refused();
    }

    @Test
    void aRefundAlreadyMadeAtRazorpayIsRecordedNotRepeated() {
        atGateway.add(new JSONObject().put("id", "rfnd_old").put("status", "processed").put("amount", 4100));
        Refund done = service.retryFailedRefund(1L);
        assertEquals("COMPLETED", done.getStatus());
        assertEquals("rfnd_old", done.getGatewayRefundId());
        assertTrue(sent.isEmpty());
    }

    @Test
    void anUnknownRefundAtRazorpayStopsIt() {
        atGateway.add(new JSONObject().put("id", "rfnd_other").put("status", "processed").put("amount", 1000));
        assertEquals("FAILED", service.retryFailedRefund(1L).getStatus());
        assertTrue(sent.isEmpty());
    }

    @Test
    void nothingIsSentWhenRazorpayCannotBeAsked() {
        lookupError = "timeout";
        assertEquals("FAILED", service.retryFailedRefund(1L).getStatus());
        assertTrue(sent.isEmpty());
    }

    @Test
    void anotherRefusalKeepsItFailedWithTheNewReason() {
        gatewayError = "x".repeat(400);
        Refund r = service.retryFailedRefund(1L);
        assertEquals("FAILED", r.getStatus());
        assertFalse(r.getReason().contains("not enough balance"));
        assertTrue(r.getReason().startsWith("Order cancelled [Gateway refund failed: x"));
        assertEquals(255, r.getReason().length());
    }

    @Test
    void returnsAndCashOrdersAreLeftToTheirOwnPages() {
        refund.setReturnRequestId(9L);
        refused();
        refund.setReturnRequestId(null);
        payment.setStatus("COD_PENDING");
        refused();
    }
}
