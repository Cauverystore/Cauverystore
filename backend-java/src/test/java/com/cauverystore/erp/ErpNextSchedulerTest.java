package com.cauverystore.erp;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** The timed sync has no web request, so it must hold its own database session while it runs. */
class ErpNextSchedulerTest {

    private final ErpNextSyncService sync = mock(ErpNextSyncService.class);
    private final EntityManagerFactory emf = mock(EntityManagerFactory.class);
    private final EntityManager em = mock(EntityManager.class);
    private final ErpNextScheduler scheduler =
            new ErpNextScheduler(sync, mock(ErpNextStoreSyncService.class), emf);

    @Test
    void sessionIsOpenDuringTheSyncAndClosedAfter() {
        when(emf.createEntityManager()).thenReturn(em);
        when(em.isOpen()).thenReturn(true);
        AtomicBoolean openDuringSync = new AtomicBoolean();
        when(sync.syncAll(false)).thenAnswer(a -> {
            openDuringSync.set(TransactionSynchronizationManager.hasResource(emf));
            return Map.of("synced", 0, "failed", 0);
        });

        scheduler.run();

        assertTrue(openDuringSync.get());
        assertFalse(TransactionSynchronizationManager.hasResource(emf));
        verify(em).close();
    }

    @Test
    void sessionIsClosedWhenTheSyncFails() {
        when(emf.createEntityManager()).thenReturn(em);
        when(em.isOpen()).thenReturn(true);
        when(sync.syncAll(false)).thenThrow(new IllegalStateException("ERP down"));

        scheduler.run();

        assertFalse(TransactionSynchronizationManager.hasResource(emf));
        verify(em).close();
    }
}
