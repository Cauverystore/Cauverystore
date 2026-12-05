package com.cauverystore.service;

import com.cauverystore.entities.Conversation;
import com.cauverystore.entities.ConversationMessage;
import com.cauverystore.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** After WhatsApp's 24-hour window, staff can send one approved follow-up per customer message, for up to 7 days. */
class WhatsAppFollowUpTest {
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final ConversationMessageRepository messages = mock(ConversationMessageRepository.class);
    private final ChannelGateway gateway = mock(ChannelGateway.class);
    private MessagingService service;
    private final Conversation chat = new Conversation();

    @BeforeEach
    void setUp() throws Exception {
        service = new MessagingService(conversations, messages, mock(FaqRepository.class), mock(UserRepository.class), gateway,
                mock(EmailService.class), mock(AuditService.class), new ObjectMapper(), mock(PlatformTransactionManager.class));
        ReflectionTestUtils.setField(chat, "id", 7L);
        chat.setChannel(ChannelGateway.WHATSAPP);
        chat.setExternalId("919600000000");
        when(conversations.findById(7L)).thenReturn(Optional.of(chat));
        when(gateway.followUpReady()).thenReturn(true);
        when(gateway.sendWhatsAppFollowUp(anyString())).thenReturn("wamid.1");
        when(messages.saveAndFlush(any())).thenAnswer(i -> {
            ConversationMessage m = i.getArgument(0);
            ReflectionTestUtils.setField(m, "id", 99L);
            return m;
        });
    }

    private void lastWrote(LocalDateTime t) {
        chat.setLastInboundAt(t);
    }

    @Test
    void allowedBetweenOneAndSevenDays() {
        lastWrote(LocalDateTime.now().minusHours(2));
        assertFalse(service.canFollowUp(chat), "normal replies still allowed");
        lastWrote(LocalDateTime.now().minusDays(2));
        assertTrue(service.canFollowUp(chat));
        lastWrote(LocalDateTime.now().minusDays(8));
        assertFalse(service.canFollowUp(chat), "older than a week");
    }

    @Test
    void onlyOnePerCustomerMessage() {
        lastWrote(LocalDateTime.now().minusDays(2));
        when(messages.countByConversationIdAndAuthorAndStatusAndCreatedAtAfter(eq(7L), eq(ConversationMessage.FOLLOW_UP), eq("SENT"), any())).thenReturn(1L);
        assertFalse(service.canFollowUp(chat));
        assertThrows(IllegalStateException.class, () -> service.followUp(7L, "admin"));
    }

    @Test
    void failedFollowUpCanBeRetried() throws Exception {
        lastWrote(LocalDateTime.now().minusDays(2));
        when(gateway.sendWhatsAppFollowUp(anyString())).thenThrow(new ChannelGateway.SendException("WhatsApp refused it (400)."));
        assertThrows(IllegalStateException.class, () -> service.followUp(7L, "admin"));
        // Only delivered follow-ups count, so the button stays available.
        assertTrue(service.canFollowUp(chat));
    }

    @Test
    void notWhenTemplateMissingOrOtherChannel() {
        lastWrote(LocalDateTime.now().minusDays(2));
        when(gateway.followUpReady()).thenReturn(false);
        assertFalse(service.canFollowUp(chat));
        when(gateway.followUpReady()).thenReturn(true);
        chat.setChannel(ChannelGateway.INSTAGRAM);
        assertFalse(service.canFollowUp(chat));
    }

    @Test
    void sendsTheTemplate() throws Exception {
        lastWrote(LocalDateTime.now().minusDays(3));
        ConversationMessage sent = service.followUp(7L, "admin");
        assertEquals("SENT", sent.getStatus());
        assertEquals(ConversationMessage.FOLLOW_UP, sent.getAuthor());
        verify(gateway).sendWhatsAppFollowUp("919600000000");
        verify(gateway, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void refusedWhileNormalRepliesAreAllowed() throws Exception {
        lastWrote(LocalDateTime.now().minusHours(1));
        assertThrows(IllegalStateException.class, () -> service.followUp(7L, "admin"));
        verify(gateway, never()).sendWhatsAppFollowUp(anyString());
    }
}
