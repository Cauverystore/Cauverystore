package com.cauverystore.service;

import com.cauverystore.entities.GstConfiguration;
import com.cauverystore.entities.Role;
import com.cauverystore.entities.SellerRegistration;
import com.cauverystore.repository.GstConfigurationRepository;
import com.cauverystore.repository.SellerRegistrationRepository;
import com.cauverystore.repository.UserRepository;
import com.cauverystore.util.GstComplianceUtil;

import java.util.Optional;

/**
 * Whose GSTIN a sale goes out under.
 *
 * In order: the seller's own GST configuration, then the GSTIN on their seller registration.
 * Products listed by store staff (ADMIN / SUPER_ADMIN) belong to the store itself, which has
 * no seller registration; for those the store's own registration (the GST configuration saved
 * in Admin → GST Compliance, the one with no seller attached) is used. Without that last step
 * every product the store lists itself is blocked at checkout and gets no tax invoice.
 *
 * A seller is never given the store's GSTIN: a sale by an unregistered seller must stay without
 * one rather than be invoiced under someone else's registration.
 */
public class SellerGstinResolver {

    private final GstConfigurationRepository configRepo;
    private final SellerRegistrationRepository sellerRegRepo;
    private final UserRepository userRepo;

    public SellerGstinResolver(GstConfigurationRepository configRepo,
                               SellerRegistrationRepository sellerRegRepo,
                               UserRepository userRepo) {
        this.configRepo = configRepo;
        this.sellerRegRepo = sellerRegRepo;
        this.userRepo = userRepo;
    }

    public Optional<String> gstinOf(Long sellerId) {
        if (sellerId == null) return Optional.empty();
        Optional<String> own = configRepo.findBySellerId(sellerId)
                .map(GstConfiguration::getGstin)
                .filter(SellerGstinResolver::usable);
        if (own.isPresent()) return own.map(SellerGstinResolver::clean);
        Optional<String> registered = sellerRegRepo.findByUserId(sellerId)
                .map(SellerRegistration::getGstin)
                .filter(SellerGstinResolver::usable);
        if (registered.isPresent()) return registered.map(SellerGstinResolver::clean);
        return isStoreStaff(sellerId) ? storeGstin() : Optional.empty();
    }

    /** The store's own registration: the active GST configuration with no seller attached. */
    public Optional<String> storeGstin() {
        return storeConfig().map(GstConfiguration::getGstin).map(SellerGstinResolver::clean);
    }

    /** The store's own registration when this seller is store staff; a real seller never gets it. */
    public Optional<GstConfiguration> storeConfigFor(Long sellerId) {
        return sellerId != null && isStoreStaff(sellerId) ? storeConfig() : Optional.empty();
    }

    private Optional<GstConfiguration> storeConfig() {
        return configRepo.findByIsActiveTrue().stream()
                .filter(c -> c.getSellerId() == null && usable(c.getGstin()))
                .findFirst();
    }

    /** True when this seller is the store itself (a product listed by ADMIN / SUPER_ADMIN). */
    public boolean isStore(Long sellerId) {
        return sellerId != null && isStoreStaff(sellerId);
    }

    private boolean isStoreStaff(Long userId) {
        if (userRepo == null) return false;
        return userRepo.findById(userId)
                .map(u -> u.getRole() == Role.ADMIN || u.getRole() == Role.SUPER_ADMIN)
                .orElse(false);
    }

    /**
     * A made-up or mistyped number counts as no number: it would otherwise be printed on real tax
     * invoices. Checkout then refuses the order before any money is taken.
     */
    private static boolean usable(String gstin) {
        return GstComplianceUtil.hasValidCheckDigit(gstin);
    }

    private static String clean(String gstin) {
        return gstin.trim().toUpperCase();
    }
}
