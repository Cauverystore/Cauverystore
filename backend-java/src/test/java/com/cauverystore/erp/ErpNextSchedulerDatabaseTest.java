package com.cauverystore.erp;

import com.cauverystore.entities.*;
import com.cauverystore.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The timed sync against a real database, on a thread with no web request. Mocked repositories
 * cannot show this: only real entities load their lines on first use.
 */
@DataJpaTest(properties = {"erpnext.enabled=false", "erpnext.company=Cauvery Store", "erpnext.abbr=CS",
        "erpnext.first-order-id=0", "erpnext.store-seller-ids=987654", "erpnext.submit-invoices=false",
        "erpnext.require-matching-totals=false"})
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ErpNextSyncService.class, ErpNextStoreSyncService.class})
// A test transaction would keep a session open and hide the fault this is here to catch.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ErpNextSchedulerDatabaseTest {

    private static final long STORE_SELLER = 987654L;

    @MockBean ErpNextClient erp;
    @MockBean ErpNextSetupService setup;
    @Autowired ErpNextSyncService sync;
    @Autowired ErpNextStoreSyncService storeSync;
    @Autowired EntityManagerFactory emf;
    @Autowired ProductRepository products;
    @Autowired OrderRepository orders;
    @Autowired GstInvoiceRepository invoices;
    @Autowired ErpSyncRecordRepository records;

    private Long invoiceId;

    @BeforeEach
    void setUp() {
        ObjectMapper json = new ObjectMapper();
        when(erp.isConfigured()).thenReturn(true);
        when(erp.list(anyString(), anyMap(), anyList(), anyInt())).thenReturn(json.createArrayNode());
        when(erp.create(anyString(), anyMap())).thenAnswer(a ->
                json.createObjectNode().put("name", a.getArgument(0) + "-1").put("docstatus", 0).put("grand_total", 515.0));

        Product shirt = new Product();
        shirt.setName("Scheduler T-shirt");
        shirt.setHsnCode("610910");
        shirt.setGstPercentage(5.0);
        shirt.setPrice(450.0);
        shirt.setStock(4);
        shirt.setActive(true);
        shirt.setSellerId(STORE_SELLER);
        shirt = products.save(shirt);

        Order order = new Order();
        order.setSellerId(STORE_SELLER);
        order.setTotalAmount(515.0);
        OrderItem line = new OrderItem();
        line.setOrder(order);
        line.setProduct(shirt);
        line.setQuantity(1);
        line.setPrice(450.0);
        order.setItems(new java.util.ArrayList<>(List.of(line)));
        order = orders.save(order);

        GstInvoice inv = new GstInvoice();
        inv.setInvoiceNumber("SCHED-1");
        inv.setOrderId(order.getId());
        inv.setSellerId(STORE_SELLER);
        inv.setCustomerId(9L);
        inv.setSellerGstin("URP");
        inv.setBuyerGstin("URP");
        inv.setBuyerName("Priya");
        inv.setBuyerStateCode("33");
        inv.setPlaceOfSupply("33-Tamil Nadu");
        inv.setIsInterState(false);
        inv.setInvoiceDate(LocalDate.of(2026, 12, 29));
        inv.setStatus("PENDING_DISPATCH");
        inv.setTaxableAmount(428.57);
        inv.setCgstRate(2.5);
        inv.setSgstRate(2.5);
        inv.setTotalTax(21.43);
        inv.setTotalAmount(515.0);
        GstInvoiceItem item = new GstInvoiceItem();
        item.setInvoice(inv);
        item.setProductName("Scheduler T-shirt");
        item.setHsnCode("610910");
        item.setQuantity(1);
        item.setTaxableValue(428.57);
        item.setCgstRate(2.5);
        item.setSgstRate(2.5);
        inv.setItems(new java.util.ArrayList<>(List.of(item)));
        invoiceId = invoices.save(inv).getId();
    }

    @Test
    void timedSyncCanReadTheLinesOfAnInvoiceAndItsOrder() {
        new ErpNextScheduler(sync, storeSync, emf).run();

        ErpSyncRecord r = records.findByEntityTypeAndEntityId(ErpSyncRecord.SALES_INVOICE, invoiceId).orElseThrow();
        assertEquals(ErpSyncRecord.SYNCED, r.getStatus(), r.getErrorMessage());
        verify(erp).create(eq("Sales Invoice"), anyMap());
        assertFalse(TransactionSynchronizationManager.hasResource(emf), "the session must not leak to the next job");
    }
}
