package com.cauverystore.config;

import com.cauverystore.service.SellerGstinResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * Tells the GSTIN resolver which seller accounts are the store's own business, from the same
 * setting the ERPNext sync and the no-GST mode use (erpnext.store-seller-ids, default 46).
 */
@Configuration
public class StoreSellerIdsConfig {

    public StoreSellerIdsConfig(@Value("${erpnext.store-seller-ids:}") String ids) {
        SellerGstinResolver.setStoreSellerIds(SellerGstinResolver.parseIds(ids));
    }
}
