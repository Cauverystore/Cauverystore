package com.cauverystore.controller;

import com.cauverystore.entities.*;
import com.cauverystore.repository.*;
import com.cauverystore.service.AccountDeletionService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What the /delete-account page promises, against a real database. */
@SpringBootTest
@ActiveProfiles("test")
@Tag("integration")
class AccountDeletionIntegrationTest {

    @Autowired AccountDeletionService service;
    @Autowired UserRepository users;
    @Autowired AddressRepository addresses;
    @Autowired CartRepository carts;
    @Autowired CartItemRepository cartItems;
    @Autowired OrderRepository orders;
    @Autowired ProductRepository products;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    private User shopper(String name) {
        User u = new User();
        u.setFullName(name);
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPhone("9876543210");
        u.setRole(Role.CUSTOMER);
        u.setStatus("ACTIVE");
        u.setActive(true);
        return users.save(u);
    }

    private Address address(User u, String line) {
        Address a = new Address();
        a.setUser(u);
        a.setFullName(u.getFullName());
        a.setLine1(line);
        return addresses.save(a);
    }

    private Long cartItem(User u, Product p) {
        Cart c = new Cart();
        c.setUser(u);
        c = carts.save(c);
        CartItem i = new CartItem();
        i.setCart(c);
        i.setProduct(p);
        i.setQuantity(1);
        return cartItems.save(i).getId();
    }

    @Test
    void removesTheCartAndUnusedAddressesButKeepsTheOneOnAnOrder() {
        Product p = new Product();
        p.setName("Deletion shirt");
        p.setPrice(100.0);
        p.setActive(true);
        p = products.save(p);

        User leaving = shopper("leaving-shopper");
        Address used = address(leaving, "Used on an order");
        Address unused = address(leaving, "Never used");
        Long leavingItem = cartItem(leaving, p);
        Order o = new Order();
        o.setUser(leaving);
        o.setAddress(used);
        o.setStatus("DELIVERED");
        Long orderId = orders.save(o).getId();
        // An order's date is stamped on saving and can't be edited, and the 30-day rule reads it.
        assertEquals(1, jdbc.update("UPDATE orders SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusDays(90)), orderId));

        User staying = shopper("staying-shopper");
        Address stayingAddress = address(staying, "Someone else's");
        Long stayingItem = cartItem(staying, p);

        // As in a web request: the user, with their address book and cart, is already loaded.
        tx.executeWithoutResult(s -> {
            User loaded = users.findById(leaving.getId()).orElseThrow();
            loaded.getAddresses().size();
            service.deleteAccount(loaded, null, "DELETE");
        });

        User after = users.findById(leaving.getId()).orElseThrow();
        assertEquals("DELETED", after.getStatus());
        assertEquals("Deleted user", after.getFullName());
        assertNull(after.getPhone());
        assertNull(users.findByEmail("leaving-shopper@example.com"));

        assertTrue(addresses.findById(unused.getId()).isEmpty(), "unused address");
        assertTrue(addresses.findById(used.getId()).isPresent(), "address on an order");
        assertTrue(orders.findById(orderId).isPresent());
        assertTrue(cartItems.findById(leavingItem).isEmpty());
        assertTrue(carts.findByUser(after).isEmpty());

        assertTrue(addresses.findById(stayingAddress.getId()).isPresent());
        assertTrue(cartItems.findById(stayingItem).isPresent());
        assertEquals(List.of(stayingAddress.getId()),
                addresses.findByUser(staying).stream().map(Address::getId).toList());
    }
}
