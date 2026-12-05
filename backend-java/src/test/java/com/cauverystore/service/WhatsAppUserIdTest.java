package com.cauverystore.service;

import com.cauverystore.entities.Conversation;
import com.cauverystore.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Customers with a WhatsApp username may hide their number; WhatsApp then sends only their user id (BSUID). */
class WhatsAppUserIdTest {
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final ConversationMessageRepository messages = mock(ConversationMessageRepository.class);
    private final ChannelGateway gateway = mock(ChannelGateway.class);
    private MessagingService service;

    @BeforeEach
    void setUp() {
        service = new MessagingService(conversations, messages, mock(FaqRepository.class), mock(UserRepository.class), gateway,
                mock(EmailService.class), mock(AuditService.class), new ObjectMapper(), mock(PlatformTransactionManager.class));
        when(gateway.isOurWhatsApp("111")).thenReturn(true);
        when(conversations.findByChannelAndExternalId(anyString(), anyString())).thenReturn(Optional.empty());
        when(conversations.findFirstByChannelAndWaUserId(anyString(), anyString())).thenReturn(Optional.empty());
        when(conversations.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
    }

    private static byte[] delivery(String contact, String message) {
        return ("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"field\":\"messages\",\"value\":{"
                + "\"metadata\":{\"phone_number_id\":\"111\"},\"contacts\":[" + contact + "],\"messages\":[" + message + "]}}]}]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void hiddenNumberStartsAChatUnderTheUserId() throws Exception {
        service.receiveMeta(delivery(
                "{\"profile\":{\"name\":\"\",\"username\":\"asha_shop\"},\"user_id\":\"IN.1349120865530274\"}",
                "{\"from_user_id\":\"IN.1349120865530274\",\"id\":\"wamid.A\",\"type\":\"text\",\"text\":{\"body\":\"Hello\"}}"));
        ArgumentCaptor<Conversation> c = ArgumentCaptor.forClass(Conversation.class);
        verify(conversations).saveAndFlush(c.capture());
        assertEquals("IN.1349120865530274", c.getValue().getExternalId());
        assertEquals("@asha_shop", c.getValue().getCustomerName());
        verify(conversations).rememberWaUserId("WHATSAPP", "IN.1349120865530274", "IN.1349120865530274");
    }

    @Test
    void hiddenNumberJoinsTheCustomersExistingChat() throws Exception {
        Conversation known = new Conversation();
        known.setChannel("WHATSAPP");
        known.setExternalId("919677340919");
        when(conversations.findFirstByChannelAndWaUserId("WHATSAPP", "IN.55")).thenReturn(Optional.of(known));
        when(conversations.findByChannelAndExternalId("WHATSAPP", "919677340919")).thenReturn(Optional.of(known));
        service.receiveMeta(delivery("{\"profile\":{\"name\":\"Veekay\"},\"user_id\":\"IN.55\"}",
                "{\"from_user_id\":\"IN.55\",\"id\":\"wamid.B\",\"type\":\"text\",\"text\":{\"body\":\"Hi again\"}}"));
        verify(conversations, never()).saveAndFlush(any());
        verify(messages).saveAndFlush(any());
    }

    @Test
    void numberPresentStillUsesTheNumberAndRemembersTheUserId() throws Exception {
        service.receiveMeta(delivery("{\"profile\":{\"name\":\"Veekay\"},\"wa_id\":\"919677340919\",\"user_id\":\"IN.55\"}",
                "{\"from\":\"919677340919\",\"from_user_id\":\"IN.55\",\"id\":\"wamid.C\",\"type\":\"text\",\"text\":{\"body\":\"Hi\"}}"));
        ArgumentCaptor<Conversation> c = ArgumentCaptor.forClass(Conversation.class);
        verify(conversations).saveAndFlush(c.capture());
        assertEquals("919677340919", c.getValue().getExternalId());
        assertEquals("Veekay", c.getValue().getCustomerName());
        verify(conversations).rememberWaUserId("WHATSAPP", "919677340919", "IN.55");
    }

    @Test
    void changedUserIdMovesTheChat() throws Exception {
        Conversation chat = new Conversation();
        chat.setChannel("WHATSAPP");
        chat.setExternalId("IN.OLD1");
        chat.setWaUserId("IN.OLD1");
        when(conversations.findFirstByChannelAndWaUserId("WHATSAPP", "IN.OLD1")).thenReturn(Optional.of(chat));
        service.receiveMeta(delivery("", "{\"id\":\"wamid.S\",\"type\":\"system\",\"system\":{\"type\":\"user_changed_user_id\","
                + "\"previous_user_id\":\"IN.OLD1\",\"user_id\":\"IN.NEW2\"}}"));
        assertEquals("IN.NEW2", chat.getWaUserId());
        assertEquals("IN.NEW2", chat.getExternalId());
        verify(conversations).save(chat);
        verify(messages, never()).saveAndFlush(any());
    }

    @Test
    void repliesGoToTheRightField() {
        Map<String, Object> phone = ChannelGateway.whatsAppTo("919677340919");
        assertEquals("919677340919", phone.get("to"));
        assertFalse(phone.containsKey("recipient"));
        Map<String, Object> hidden = ChannelGateway.whatsAppTo("IN.1349120865530274");
        assertEquals("IN.1349120865530274", hidden.get("recipient"));
        assertFalse(hidden.containsKey("to"));
    }
}
