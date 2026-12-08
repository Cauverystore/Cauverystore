package com.cauverystore.service;

import com.cauverystore.entities.GstConfiguration;
import com.cauverystore.entities.Role;
import com.cauverystore.entities.SellerRegistration;
import com.cauverystore.repository.GstConfigurationRepository;
import com.cauverystore.repository.SellerRegistrationRepository;
import com.cauverystore.repository.UserRepository;
import com.cauverystore.util.GstComplianceUtil;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Whose GSTIN a sale goes out under.
 *
 * In order: the seller's own GST configuration, then the GSTIN on their seller registration.
 * Products listed by store staff (ADMIN / SUPER_ADMIN) belong to the store itself, which has
 * no seller registration; for those the store's own registration (the GST configuration saved
 * in Admin → GST Compliance, the one with no seller attached) is used. Without that last step
 * every product the store lists itself is blocked at checkout and gets no tax invoice.
 *
 * The store's own seller accounts (erpnext.store-seller-ids, e.g. "Cauvery Retail Store") are the
 * store too: the owner lists the store's goods from a normal seller login, and without this the
 * store's GSTIN would never reach them and every one of its products would be refused at checkout.
 *
 * Any other seller is never given the store's GSTIN: a sale by an unregistered seller must stay
 * without one rather than be invoiced under someone else's registration.
 */
public class SellerGstinResolver {

    /** Seller accounts that are the store's own business; set once at startup by StoreSellerIdsConfig. */
    private static volatile Set<Long> storeSellerIds = Set.of();

    public static void setStoreSellerIds(Set<Long> ids) {
        storeSellerIds = ids == null ? Set.of() : Set.copyOf(ids);
    }

    /** Parses "46, 52" into ids; a bad entry is skipped and the rest still count. */
    public static Set<Long> parseIds(String ids) {
        Set<Long> parsed = new HashSet<>();
        if (ids == null) return parsed;
        for (String part : ids.split(",")) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            try {
                parsed.add(Long.parseLong(t));
            } catch (NumberFormatException ignored) {
                // skipped
            }
        }
        return parsed;
    }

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

    /** True when this seller is the store itself: ADMIN / SUPER_ADMIN or one of the store's own seller accounts. */
    public boolean isStore(Long sellerId) {
        return sellerId != null && isStoreStaff(sellerId);
    }

    private boolean isStoreStaff(Long userId) {
        if (storeSellerIds.contains(userId)) return true;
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
