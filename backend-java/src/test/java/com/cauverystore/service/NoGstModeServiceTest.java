package com.cauverystore.service;

import com.cauverystore.entities.Address;
import com.cauverystore.entities.GstConfiguration;
import com.cauverystore.entities.PlatformSetting;
import com.cauverystore.entities.Role;
import com.cauverystore.entities.User;
import com.cauverystore.repository.GstConfigurationRepository;
import com.cauverystore.repository.SellerRegistrationRepository;
import com.cauverystore.repository.UserRepository;
import com.cauverystore.util.GstComplianceUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Selling without GST rests on one promise: nothing is delivered outside Tamil Nadu, and the
 * mode never outlives the store's own registration. These check both.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NoGstModeServiceTest {

    @Mock private PlatformSettingsService settings;
    @Mock private GstConfigurationRepository gstConfigRepo;
    @Mock private SellerRegistrationRepository sellerRegRepo;
    @Mock private UserRepository userRepo;
    @Mock private GstInvoiceService invoiceService;

    private NoGstModeService service;

    @BeforeEach
    void setUp() {
        service = new NoGstModeService(settings, gstConfigRepo, sellerRegRepo, userRepo, invoiceService);
        User admin = new User();
        admin.setId(1L);
        admin.setRole(Role.ADMIN);
        when(userRepo.findById(1L)).thenReturn(Optional.of(admin));
        User seller = new User();
        seller.setId(2L);
        seller.setRole(Role.SELLER);
        when(userRepo.findById(2L)).thenReturn(Optional.of(seller));
        when(gstConfigRepo.findByIsActiveTrue()).thenReturn(List.of());
    }

    private void switchOn(String value) {
        PlatformSetting s = new PlatformSetting();
        s.setSettingKey(NoGstModeService.SETTING_KEY);
        s.setSettingValue(value);
        when(settings.getSetting(NoGstModeService.SETTING_KEY)).thenReturn(s);
    }

    private Address address(String state, String pincode) {
        Address a = new Address();
        a.setState(state);
        a.setPincode(pincode);
        return a;
    }

    @Test
    void offUntilTheSuperAdminSwitchesItOn() {
        assertFalse(service.active());
        switchOn("false");
        assertFalse(service.active());
        switchOn("true");
        assertTrue(service.active());
    }

    @Test
    void stopsByItselfOnceARealStoreGstinIsSaved() {
        switchOn("true");
        GstConfiguration store = new GstConfiguration();
        store.setGstin(withCheckDigit("33ABCDE1234F1Z"));
        store.setIsActive(true);
        when(gstConfigRepo.findByIsActiveTrue()).thenReturn(List.of(store));

        assertFalse(service.active());
        assertFalse(service.appliesTo(1L));
    }

    @Test
    void coversOnlyTheStoresOwnProducts() {
        switchOn("true");
        assertTrue(service.appliesTo(1L));
        // A third-party seller without a GSTIN is a marketplace case: still blocked.
        assertFalse(service.appliesTo(2L));
        assertFalse(service.appliesTo(null));
    }

    @Test
    void deliversOnlyWhenStateAndPincodeAreBothTamilNadu() {
        when(invoiceService.resolveDeliveryState(any())).thenAnswer(inv -> {
            Address a = inv.getArgument(0);
            return "Tamil Nadu".equals(a.getState()) ? "33" : "34";
        });
        when(invoiceService.stateCodeFromPincode("641001")).thenReturn("33");
        when(invoiceService.stateCodeFromPincode("605001")).thenReturn("34");
        when(invoiceService.stateCodeFromPincode("600")).thenReturn(null);

        assertTrue(service.deliversTo(address("Tamil Nadu", "641001")));
        // Typed Tamil Nadu but the pincode is in Puducherry: the parcel would leave the state.
        assertFalse(service.deliversTo(address("Tamil Nadu", "605001")));
        assertFalse(service.deliversTo(address("Puducherry", "605001")));
        // Unknown pincode: the stated state decides.
        assertTrue(service.deliversTo(address("Tamil Nadu", "600")));
        assertFalse(service.deliversTo(null));
    }

    @Test
    void anUnreadableStateIsNotDeliverable() {
        when(invoiceService.resolveDeliveryState(any())).thenThrow(new IllegalStateException("unknown state"));
        assertFalse(service.deliversTo(address("Narnia", "000000")));
    }

    @Test
    void requireDeliverableOnlyBitesWhileActive() {
        when(invoiceService.resolveDeliveryState(any())).thenReturn("29");
        assertDoesNotThrow(() -> service.requireDeliverable(address("Karnataka", "560001")));
        switchOn("true");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.requireDeliverable(address("Karnataka", "560001")));
        assertEquals(NoGstModeService.OUTSIDE_AREA_MESSAGE, e.getMessage());
    }

    private static String withCheckDigit(String first14) {
        for (char c : "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray()) {
            if (GstComplianceUtil.hasValidCheckDigit(first14 + c)) return first14 + c;
        }
        throw new IllegalStateException("no check digit");
    }

    @Test
    void coversTheStoresOwnSellerAccountButNoOtherSeller() {
        switchOn("true");
        service.setOwnSellerIds("46, x");
        User own = new User();
        own.setId(46L);
        own.setRole(Role.SELLER);
        when(userRepo.findById(46L)).thenReturn(Optional.of(own));
        assertTrue(service.appliesTo(46L));
        assertTrue(service.appliesTo(1L));
        assertFalse(service.appliesTo(2L));
        assertFalse(service.appliesTo(null));
    }
}
