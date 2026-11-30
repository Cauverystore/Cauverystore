package com.cauverystore.service;

import com.cauverystore.entities.GstConfiguration;
import com.cauverystore.entities.Role;
import com.cauverystore.entities.SellerRegistration;
import com.cauverystore.entities.User;
import com.cauverystore.repository.GstConfigurationRepository;
import com.cauverystore.repository.SellerRegistrationRepository;
import com.cauverystore.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** The compliance check and checkout must agree about whose GSTIN a product is sold under. */
class ComplianceSellerIdentityTest {

    private final GstConfigurationRepository configs = mock(GstConfigurationRepository.class);
    private final SellerRegistrationRepository regs = mock(SellerRegistrationRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private ProductComplianceService service;

    @BeforeEach
    void setUp() {
        service = new ProductComplianceService(null, null, null, null, configs, regs, null, users);
        when(configs.findBySellerId(anyLong())).thenReturn(Optional.empty());
        when(regs.findByUserId(anyLong())).thenReturn(Optional.empty());
        user(1L, Role.ADMIN);
        user(9L, Role.SELLER);
        store("33ABCDE1234F1Z7");
    }

    private void user(long id, Role role) {
        User u = new User();
        u.setId(id);
        u.setRole(role);
        when(users.findById(id)).thenReturn(Optional.of(u));
    }

    private void store(String gstin) {
        GstConfiguration c = new GstConfiguration();
        c.setGstin(gstin);
        c.setLegalName("The Store");
        c.setAddress("1 Main Road");
        when(configs.findByIsActiveTrue()).thenReturn(List.of(c));
    }

    @Test
    void storeProductsUseTheStoresOwnRegistration() {
        var s = service.sellerIdentity(1L);
        assertEquals("33ABCDE1234F1Z7", s.gstin());
        assertEquals("The Store", s.businessName());
        assertEquals("1 Main Road", s.businessAddress());
    }

    @Test
    void aSellerNeverGetsTheStoresRegistration() {
        var s = service.sellerIdentity(9L);
        assertNull(s.gstin());
        assertNull(s.businessName());
    }

    @Test
    void aMadeUpStoreNumberDoesNotCount() {
        store("33ABCDE1234F1Z5");
        assertNull(service.sellerIdentity(1L).gstin());
    }

    @Test
    void aSellersOwnWrongNumberIsStillShownSoItCanBeCalledWrong() {
        SellerRegistration r = new SellerRegistration();
        r.setGstin("29PQRST5678K1Z0");
        when(regs.findByUserId(9L)).thenReturn(Optional.of(r));
        assertEquals("29PQRST5678K1Z0", service.sellerIdentity(9L).gstin());
    }
}
