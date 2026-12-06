package com.cauverystore.controller;

import com.cauverystore.service.CodLimitService;
import com.cauverystore.service.NoGstModeService;
import com.cauverystore.service.PlatformSettingsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class PublicSettingsController {

    private final PlatformSettingsService platformSettingsService;
    private final CodLimitService codLimitService;
    private final NoGstModeService noGstMode;

    public PublicSettingsController(PlatformSettingsService platformSettingsService, CodLimitService codLimitService,
                                    NoGstModeService noGstMode) {
        this.platformSettingsService = platformSettingsService;
        this.codLimitService = codLimitService;
        this.noGstMode = noGstMode;
    }

    /**
     * Where the store delivers. While it sells without GST it delivers only inside Tamil Nadu,
     * and the website says so before a customer fills in an address.
     */
    @GetMapping("/delivery-area")
    public ResponseEntity<Map<String, Object>> getDeliveryArea() {
        boolean tnOnly = noGstMode.active();
        return ResponseEntity.ok(Map.of(
                "stateOnly", tnOnly,
                "state", tnOnly ? NoGstModeService.HOME_STATE_NAME : "",
                "noGst", tnOnly));
    }

    /** The COD order-value range (max 0 = no upper limit) and whether COD / online payment are switched on. */
    @GetMapping("/cod")
    public ResponseEntity<Map<String, Object>> getCodLimits() {
        var l = codLimitService.current();
        return ResponseEntity.ok(Map.of(
                "minOrderValue", l.min(), "maxOrderValue", l.max(),
                "codEnabled", codLimitService.codEnabled(),
                "onlineEnabled", codLimitService.onlineEnabled()));
    }

    @GetMapping("/homepage")
    public ResponseEntity<Map<String, Boolean>> getHomepageSettings() {
        var setting = platformSettingsService.getSetting("homepage.brandStoresEnabled");
        boolean enabled = setting != null && Boolean.parseBoolean(setting.getSettingValue());
        return ResponseEntity.ok(Map.of("brandStoresEnabled", enabled));
    }
}
