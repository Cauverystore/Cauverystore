package com.cauverystore.service;

import com.cauverystore.entities.SellerRegistration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShippingLabelReturnAddressTest {

    private static SellerRegistration seller(String street) {
        SellerRegistration s = new SellerRegistration();
        s.setBusinessAddress(street);
        s.setCity("Coimbatore");
        s.setState("Tamil Nadu");
        s.setPincode("641001");
        return s;
    }

    @Test
    void theReturnAddressCarriesCityStateAndPincode() {
        assertEquals("1 Test Street, Coimbatore, Tamil Nadu, 641001",
                ShippingLabelService.returnAddress(seller("1 Test Street")));
    }

    @Test
    void partsAlreadyInTheStreetLineAreNotRepeated() {
        assertEquals("1 Test Street, Coimbatore, Tamil Nadu 641001",
                ShippingLabelService.returnAddress(seller("1 Test Street, Coimbatore, Tamil Nadu 641001")));
    }
}
