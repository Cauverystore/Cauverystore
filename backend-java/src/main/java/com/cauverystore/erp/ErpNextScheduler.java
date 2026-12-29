package com.cauverystore.erp;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;

/** Pushes new records to ERPNext on an interval. Off unless erpnext.enabled=true. */
@Component
@ConditionalOnProperty(name = "erpnext.enabled", havingValue = "true")
public class ErpNextScheduler {
    private static final Logger log = LoggerFactory.getLogger(ErpNextScheduler.class);
    private final ErpNextSyncService sync;
    private final ErpNextStoreSyncService storeSync;
    private final EntityManagerFactory emf;

    public ErpNextScheduler(ErpNextSyncService sync, ErpNextStoreSyncService storeSync, EntityManagerFactory emf) {
        this.sync = sync;
        this.storeSync = storeSync;
        this.emf = emf;
    }

    @Scheduled(fixedRateString = "${erpnext.sync.interval-ms:600000}", initialDelayString = "${erpnext.sync.initial-delay-ms:60000}")
    public void run() {
        try {
            var r = syncWithOpenSession();
            Object store = r.get("store");
            boolean storeActivity = store instanceof java.util.Map<?, ?> m
                    && (!"0".equals(String.valueOf(m.get("synced"))) || !"0".equals(String.valueOf(m.get("failed")))
                        || m.containsKey("error"));
            if (storeActivity || !"0".equals(String.valueOf(r.get("synced"))) || !"0".equals(String.valueOf(r.get("failed")))) {
                log.info("ERPNext sync: {}", r);
            }
        } catch (Exception e) {
            log.error("ERPNext sync error: {}", e.getMessage());
        }
    }

    /**
     * The sync reads the lines of invoices, orders and purchases, which load on first use. "Send now"
     * has a database session for the whole web request; a timer has none, so those reads failed with
     * "no Session". This keeps one open for the run. It is not a transaction: each record is still
     * saved on its own, so one failure does not undo the others.
     */
    private Map<String, Object> syncWithOpenSession() {
        EntityManager em = emf.createEntityManager();
        TransactionSynchronizationManager.bindResource(emf, new EntityManagerHolder(em));
        try {
            return sync.syncAll(false);
        } finally {
            TransactionSynchronizationManager.unbindResource(emf);
            EntityManagerFactoryUtils.closeEntityManager(em);
        }
    }

    /** Nightly: make the ERP's stock count match the website's (only once documents are submitted). */
    @Scheduled(cron = "${erpnext.stock-align.cron:0 30 3 * * ?}", zone = "Asia/Kolkata")
    public void alignStock() {
        try {
            var r = storeSync.alignStock();
            log.info("ERPNext stock alignment: {}", r);
        } catch (Exception e) {
            log.error("ERPNext stock alignment error: {}", e.getMessage());
        }
    }
}
