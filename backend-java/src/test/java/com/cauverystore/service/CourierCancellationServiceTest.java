package com.cauverystore.service;

import com.cauverystore.entities.Order;
import com.cauverystore.repository.OrderRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A cancelled order must not leave a courier on the way without the owner knowing. */
class CourierCancellationServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private ShiprocketClient client;
    private EmailService email;
    private Order order;
    private CourierCancellationService service;

    @BeforeEach
    void setUp() {
        client = mock(ShiprocketClient.class);
        email = mock(EmailService.class);
        OrderRepository orders = mock(OrderRepository.class);
        order = new Order();
        order.setId(13L);
        when(orders.findById(13L)).thenReturn(Optional.of(order));
        service = new CourierCancellationService(client, orders, email, mock(PlatformTransactionManager.class),
                "owner@example.com", Runnable::run, 0);
    }

    private void cancel() { service.onOrderCancelled(new OrderCancelledEvent(13L, 555L, "AWB1")); }

    private void ownerIsTold(String reason) {
        verify(email).sendOwnerAlert(eq("owner@example.com"), contains("#13"),
                argThat(m -> m.contains("AWB1") && m.contains(reason)), anyString(), anyString());
        assertTrue(order.getTimeline().isEmpty());
    }

    @Test
    void theBookingIsCancelledByItsShiprocketId() throws Exception {
        when(client.post(any(), any())).thenReturn(mapper.readTree("{\"status_code\":200,\"message\":\"Order cancelled successfully.\"}"));
        cancel();
        verify(client).post("/orders/cancel", Map.of("ids", List.of(555L)));
        assertEquals("Courier booking cancelled", order.getTimeline().get(0).getMessage());
        verifyNoInteractions(email);
    }

    @Test
    void anOrderNeverBookedIsLeftAlone() {
        service.onOrderCancelled(new OrderCancelledEvent(13L, null, null));
        verifyNoInteractions(client, email);
    }

    @Test
    void aRefusalIsNotRetriedAndTheOwnerIsTold() {
        when(client.post(any(), any())).thenThrow(new ShiprocketClient.ShiprocketException(400, "Cannot cancel order when shipment status is Picked Up"));
        cancel();
        verify(client, times(1)).post(any(), any());
        ownerIsTold("Picked Up");
    }

    @Test
    void aRefusalInsideASuccessfulAnswerCounts() throws Exception {
        when(client.post(any(), any())).thenReturn(mapper.readTree("{\"status\":400,\"error_msg\":\"Awb not found\"}"));
        cancel();
        ownerIsTold("Awb not found");
    }

    @Test
    void anOutageIsRetried() throws Exception {
        when(client.post(any(), any())).thenThrow(new ShiprocketClient.ShiprocketException(0, "Could not reach Shiprocket"))
                .thenReturn(mapper.readTree("{\"status_code\":200}"));
        cancel();
        verify(client, times(2)).post(any(), any());
        verifyNoInteractions(email);
    }

    @Test
    void anOutageThatLastsIsReported() {
        when(client.post(any(), any())).thenThrow(new ShiprocketClient.ShiprocketException(503, "Service unavailable"));
        cancel();
        verify(client, times(3)).post(any(), any());
        ownerIsTold("Service unavailable");
    }
}
