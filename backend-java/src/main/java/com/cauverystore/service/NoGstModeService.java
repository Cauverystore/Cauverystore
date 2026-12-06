package com.cauverystore.service;

import com.cauverystore.entities.Address;
import com.cauverystore.entities.PlatformSetting;
import com.cauverystore.repository.GstConfigurationRepository;
import com.cauverystore.repository.SellerRegistrationRepository;
import com.cauverystore.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Selling without a GST registration, inside Tamil Nadu only.
 *
 * <h2>Why this exists</h2>
 *
 * A trader who sells goods only inside their own state, through their own website, and stays
 * under the threshold for goods (₹40 lakh a year in Tamil Nadu) does not have to register for
 * GST (section 22). Selling to another state makes registration compulsory whatever the
 * turnover (section 24(i)), so the whole mode rests on never delivering outside Tamil Nadu.
 *
 * <h2>When it applies</h2>
 *
 * Only when the super admin has switched it on (Platform Settings → Tax / GST, key
 * {@link #SETTING_KEY}) AND the store has no usable GSTIN saved. The moment a real GSTIN is saved
 * in Admin → GST Compliance the store is registered, this mode stops by itself, and every sale is
 * taxed and invoiced as before. Leaving the switch on afterwards does nothing.
 *
 * It covers only products the store lists itself: products listed by an admin account, and
 * products of the seller accounts named in {@code erpnext.store-seller-ids} (the owner's own
 * trading account, "Cauvery Retail Store", id 46 by default). A third-party seller without a GSTIN stays
 * blocked: a marketplace selling for others must register, so that case is not this one.
 *
 * <h2>What changes while it applies</h2>
 *
 * No GST is shown or recorded on the store's goods (an unregistered person may not collect it),
 * delivery is refused outside Tamil Nadu at the bill, at payment and when the order is placed,
 * the order is marked {@code noGst} so its bill never says "includes GST", and the product
 * publishing check stops asking for a seller GSTIN for the store's own products.
 */
@Service
public class NoGstModeService {

    public static final String SETTING_KEY = "tax.sellWithoutGstTnOnly";
    public static final String HOME_STATE_CODE = "33";
    public static final String HOME_STATE_NAME = "Tamil Nadu";
    public static final String OUTSIDE_AREA_MESSAGE =
            "For now we deliver only within Tamil Nadu. Please use a Tamil Nadu delivery address.";

    private final PlatformSettingsService settings;
    private final SellerGstinResolver gstinResolver;
    private final GstInvoiceService invoiceService;
    private Set<Long> ownSellerIds = Collections.emptySet();

    public NoGstModeService(PlatformSettingsService settings,
                            GstConfigurationRepository gstConfigRepo,
                            SellerRegistrationRepository sellerRegRepo,
                            UserRepository userRepo,
                            GstInvoiceService invoiceService) {
        this.settings = settings;
        this.gstinResolver = new SellerGstinResolver(gstConfigRepo, sellerRegRepo, userRepo);
        this.invoiceService = invoiceService;
    }

    /** Seller accounts that are the store's own business (same setting the ERPNext sync uses). */
    @Value("${erpnext.store-seller-ids:}")
    public void setOwnSellerIds(String ids) {
        Set<Long> parsed = new HashSet<>();
        if (ids != null) {
            for (String part : ids.split(",")) {
                String t = part.trim();
                if (t.isEmpty()) continue;
                try {
                    parsed.add(Long.parseLong(t));
                } catch (NumberFormatException ignored) {
                    // a bad entry is skipped; the rest still count
                }
            }
        }
        this.ownSellerIds = parsed;
    }

    /** True when this seller is the store: an admin account or one of the store's own seller accounts. */
    public boolean isStoreOwned(Long sellerId) {
        return sellerId != null && (ownSellerIds.contains(sellerId) || gstinResolver.isStore(sellerId));
    }

    /** Whether the super admin has turned the switch on (it may still be inactive, see {@link #active()}). */
    public boolean switchedOn() {
        PlatformSetting s = settings.getSetting(SETTING_KEY);
        return s != null && s.getSettingValue() != null && "true".equalsIgnoreCase(s.getSettingValue().trim());
    }

    /** Switched on and the store has no GSTIN: the store is selling unregistered right now. */
    public boolean active() {
        return switchedOn() && gstinResolver.storeGstin().isEmpty();
    }

    /** True when this seller's goods are sold without GST right now: the mode is active and they are the store's own. */
    public boolean appliesTo(Long sellerId) {
        return isStoreOwned(sellerId) && active();
    }

    /**
     * Whether goods may be delivered to this address while the mode is active. Both the state
     * typed in the address and the state its pincode belongs to must be Tamil Nadu: a typed state
     * alone could be wrong, and a parcel that lands outside the state is an inter-state supply.
     */
    public boolean deliversTo(Address address) {
        if (address == null) return false;
        String stated;
        try {
            stated = invoiceService.resolveDeliveryState(address);
        } catch (RuntimeException e) {
            return false;
        }
        if (!HOME_STATE_CODE.equals(stated)) return false;
        String fromPincode = invoiceService.stateCodeFromPincode(address.getPincode());
        return fromPincode == null || HOME_STATE_CODE.equals(fromPincode);
    }

    /** Throws when the mode is active and the address is outside Tamil Nadu. */
    public void requireDeliverable(Address address) {
        if (active() && !deliversTo(address)) {
            throw new IllegalArgumentException(OUTSIDE_AREA_MESSAGE);
        }
    }
}
