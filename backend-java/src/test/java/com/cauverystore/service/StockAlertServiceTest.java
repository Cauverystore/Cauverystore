package com.cauverystore.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StockAlertServiceTest {
    private final EmailService email = mock(EmailService.class);
    private final StockAlertService service = new StockAlertService(email, "owner@example.com", 1);

    private void sold(String size, int left) { service.onStockSold(new StockSoldEvent(85L, "T-Shirt, White", size, left)); }

    private void subject(String title) {
        verify(email).sendOwnerAlert(eq("owner@example.com"), eq(title), anyString(), anyString(), anyString());
    }

    @Test
    void plentyLeftSaysNothing() { sold("XL", 2); verifyNoInteractions(email); }

    @Test
    void theLastPieceNamesTheSize() { sold("XL", 1); subject("Only 1 left: T-Shirt, White - XL"); }

    @Test
    void soldOutIsSaid() { sold("XL", 0); subject("Sold out: T-Shirt, White - XL"); }

    @Test
    void aProductWithoutSizes() { sold(null, 0); subject("Sold out: T-Shirt, White"); }

    @Test
    void aMailProblemNeverReachesTheOrder() {
        doThrow(new RuntimeException("mail down")).when(email).sendOwnerAlert(any(), any(), any(), any(), any());
        assertDoesNotThrow(() -> sold("XL", 0));
    }
}
