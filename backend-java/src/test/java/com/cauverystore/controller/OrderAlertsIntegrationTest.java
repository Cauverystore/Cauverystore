package com.cauverystore.controller;

import com.cauverystore.entities.*;
import com.cauverystore.repository.*;
import com.cauverystore.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The alerts and the courier cancellation as the running store wires them: only after a real save. */
@SpringBootTest
@ActiveProfiles("test")
@Tag("integration")
class OrderAlertsIntegrationTest {
    @Autowired ProductRepository products;
    @Autowired ProductVariantRepository variants;
    @Autowired OrderRepository orders;
    @Autowired UserRepository users;
    @Autowired InventoryService inventory;
    @Autowired OrderService orderService;
    @Autowired TransactionTemplate tx;
    @MockBean EmailService email;
    @MockBean ShiprocketClient shiprocket;

    private Product shirt;
    private ProductVariant xl;

    @BeforeEach
    void setUp() throws Exception {
        shirt = new Product();
        shirt.setName("Alert shirt");
        shirt.setPrice(450.0);
        shirt.setHsnCode("610910");
        shirt.setStock(8);
        shirt.setActive(true);
        shirt = products.save(shirt);
        xl = new ProductVariant();
        xl.setProduct(shirt);
        xl.setVariantType("Size");
        xl.setVariantValue("XL");
        xl.setStock(2);
        xl = variants.save(xl);
        when(shiprocket.post(any(), any())).thenReturn(new ObjectMapper().readTree("{\"status_code\":200}"));
    }

    private Order bookedOrder(Long shiprocketId) {
        User u = new User();
        String name = "alert" + System.nanoTime();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword("x");
        u = users.save(u);
        Order o = new Order();
        o.setUser(u);
        o.setStatus("PACKED");
        o.setTotalAmount(515.0);
        o.setTrackingNumber("AWB" + System.nanoTime());
        o.setShiprocketOrderId(shiprocketId);
        OrderItem line = new OrderItem();
        line.setOrder(o);
        line.setProduct(shirt);
        line.setVariant(xl);
        line.setQuantity(1);
        line.setPrice(450.0);
        o.setItems(new java.util.ArrayList<>(List.of(line)));
        return orders.save(o);
    }

    private void courierCancelled(Order o, long shiprocketId) throws Exception {
        verify(shiprocket, timeout(5000)).post("/orders/cancel", Map.of("ids", List.of(shiprocketId)));
        for (int i = 0; i < 50; i++) {
            boolean noted = Boolean.TRUE.equals(tx.execute(s -> orders.findById(o.getId()).orElseThrow().getTimeline().stream()
                    .anyMatch(t -> "Courier booking cancelled".equals(t.getMessage()))));
            if (noted) return;
            Thread.sleep(100);
        }
        fail("the order history never showed the courier cancellation");
    }

    @Test
    void theLastPieceIsEmailedOnceTheSaleIsSaved() {
        inventory.deductStock(shirt, xl, 1);
        verify(email).sendOwnerAlert(any(), eq("Only 1 left: Alert shirt - XL"), any(), any(), any());
        inventory.deductStock(shirt, xl, 1);
        verify(email).sendOwnerAlert(any(), eq("Sold out: Alert shirt - XL"), any(), any(), any());
    }

    @Test
    void anOrderThatFailsRaisesNoAlarm() {
        tx.executeWithoutResult(s -> {
            inventory.deductStock(shirt, xl, 2);
            s.setRollbackOnly();
        });
        assertEquals(2, variants.findStockById(xl.getId()));
        verify(email, never()).sendOwnerAlert(any(), any(), any(), any(), any());
    }

    @Test
    void theAdminCancelButtonCancelsTheCourier() throws Exception {
        Order o = bookedOrder(701L);
        orderService.adminCancelOrder(o.getId());
        courierCancelled(o, 701L);
        assertEquals(3, variants.findStockById(xl.getId()));
    }

    @Test
    void theAdminStatusListCancelsTheCourier() throws Exception {
        Order o = bookedOrder(702L);
        orderService.updateOrderStatus(o.getId(), "CANCELLED");
        courierCancelled(o, 702L);
    }

    @Test
    void aCustomerCancellationCancelsTheCourier() throws Exception {
        Order o = bookedOrder(703L);
        orderService.cancelOrder(o.getId(), "Changed my mind");
        courierCancelled(o, 703L);
    }

    @Test
    void anUnbookedOrderNeverCallsShiprocket() throws Exception {
        Order o = bookedOrder(null);
        orderService.adminCancelOrder(o.getId());
        Thread.sleep(300);
        verify(shiprocket, never()).post(any(), any());
    }
}
