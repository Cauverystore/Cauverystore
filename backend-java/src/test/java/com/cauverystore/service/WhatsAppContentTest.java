package com.cauverystore.service;

import com.cauverystore.entities.Conversation;
import com.cauverystore.entities.ConversationMessage;
import com.cauverystore.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Every WhatsApp message type is saved with something a person can read. Payloads follow Meta's webhook reference. */
class WhatsAppContentTest {
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final ConversationMessageRepository messages = mock(ConversationMessageRepository.class);

    /** Sends one message through the real webhook path and returns what was saved. Quotes are written as '. */
    private ConversationMessage receive(String content) throws Exception {
        ChannelGateway gateway = mock(ChannelGateway.class);
        when(gateway.isOurWhatsApp("111")).thenReturn(true);
        when(conversations.findByChannelAndExternalId(anyString(), anyString())).thenReturn(Optional.empty());
        when(conversations.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        MessagingService service = new MessagingService(conversations, messages, mock(FaqRepository.class), mock(UserRepository.class),
                gateway, mock(EmailService.class), mock(AuditService.class), new ObjectMapper(), mock(PlatformTransactionManager.class));
        String raw = ("{'object':'whatsapp_business_account','entry':[{'changes':[{'value':{'metadata':{'phone_number_id':'111'},"
                + "'contacts':[{'wa_id':'919000000001','profile':{'name':'Asha'}}],'messages':[{'from':'919000000001','id':'wamid.X',"
                + content + "}]}}]}]}").replace('\'', '"');
        service.receiveMeta(raw.getBytes(StandardCharsets.UTF_8));
        ArgumentCaptor<ConversationMessage> m = ArgumentCaptor.forClass(ConversationMessage.class);
        verify(messages).saveAndFlush(m.capture());
        return m.getValue();
    }

    @Test
    void locationBecomesAMapLinkAndTheCustomersOwnLinkIsDropped() throws Exception {
        ConversationMessage m = receive("'type':'location','location':{'latitude':11.0168,'longitude':-76.9558,'name':'Home','address':'Coimbatore','url':'https://evil.example/x'}");
        assertEquals("[Location]\nHome\nCoimbatore\nhttps://www.google.com/maps?q=11.0168,-76.9558", m.getBody());
        assertEquals("NEEDS_PERSON", m.getStatus());
    }

    @Test
    void contactShowsNamePhonesAndEmail() throws Exception {
        ConversationMessage m = receive("'type':'contacts','contacts':[{'name':{'formatted_name':'Ravi K'},'phones':[{'phone':'+91 90000 00002'},{'wa_id':'919000000003'}],"
                + "'emails':[{'email':'ravi@example.com'}],'org':{'company':'Ravi Tex'},'addresses':[{'street':'1 Mill Rd','city':'Tirupur'}]},{'name':{'first_name':'Mala'}}]");
        assertEquals("[Contact] Ravi K\nPhone: +91 90000 00002\nPhone: 919000000003\nEmail: ravi@example.com\nCompany: Ravi Tex\nAddress: 1 Mill Rd, Tirupur\n\n[Contact] Mala", m.getBody());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "'type':'button','button':{'text':'Delivery charges','payload':'p'}",
            "'type':'interactive','interactive':{'type':'button_reply','button_reply':{'id':'1','title':'Delivery charges'}}",
            "'type':'interactive','interactive':{'type':'list_reply','list_reply':{'id':'1','title':'Delivery charges','description':'d'}}"})
    void tapsAreTreatedLikeTypedText(String content) throws Exception {
        ConversationMessage m = receive(content);
        assertEquals("Delivery charges", m.getBody());
        assertEquals("NEW", m.getStatus());
    }

    @Test
    void orderListsItems() throws Exception {
        ConversationMessage m = receive("'type':'order','order':{'catalog_id':'9','text':'Please pack well','product_items':["
                + "{'product_retailer_id':'CS-P84','quantity':2,'item_price':149.5,'currency':'INR'},{'product_retailer_id':'CS-P85','quantity':1}]}");
        assertEquals("[Order request - not paid]\n2 x CS-P84 at INR 149.5\n1 x CS-P85\nPlease pack well", m.getBody());
        assertEquals("NEEDS_PERSON", m.getStatus());
    }

    @Test
    void productPriceIsInThousandths() throws Exception {
        ConversationMessage m = receive("'type':'interactive','interactive':{'type':'product','product':{'retailer_id':'P1','title':'Egg box','currency_code':'INR','price_amount':149500}}");
        assertEquals("[Product] Egg box\nPrice: INR 149.5", m.getBody());
    }

    @Test
    void formAnswersAreShownWithoutTheToken() throws Exception {
        ConversationMessage m = receive("'type':'interactive','interactive':{'type':'nfm_reply','nfm_reply':{'body':'Sent','response_json':'{\\'flow_token\\':\\'secret\\',\\'first_name\\':\\'Asha\\'}'}}");
        assertEquals("[Form filled in]\nfirst name: Asha", m.getBody());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "'type':'reaction','reaction':{'message_id':'w','emoji':'\\uD83D\\uDC4D'}",
            "'type':'reaction','reaction':{'message_id':'w'}",
            "'type':'revoke','revoke':{'original_message_id':'w'}"})
    void reactionsAndDeletionsAreOnlyInformation(String content) throws Exception {
        ConversationMessage m = receive(content);
        assertEquals("DONE", m.getStatus());
        assertTrue(m.getBody().startsWith("["));
        verify(conversations, never()).setStatus(any(), any());
    }

    @Test
    void editShowsTheNewText() throws Exception {
        ConversationMessage m = receive("'type':'edit','edit':{'original_message_id':'w','message':{'type':'text','text':{'body':'Size L please'}}}");
        assertEquals("[Changed an earlier message]\nSize L please", m.getBody());
    }

    @Test
    void whatWhatsAppHidesIsNamed() throws Exception {
        ConversationMessage m = receive("'type':'unsupported','errors':[{'code':131051}],'unsupported':{'type':'poll_creation'}");
        assertEquals("[WhatsApp did not share this message with the store - it was a poll]", m.getBody());
        assertEquals(WhatsAppContent.ASK_AGAIN, m.getSuggestion());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "'type':'unsupported'", "'type':'unsupported','unsupported':{'type':'brand_new'}", "'type':'hologram','hologram':{}", "'timestamp':'1'",
            "'type':'location','location':{}", "'type':'contacts'", "'type':'interactive'", "'type':'button'", "'type':'image','image':{}",
            "'type':'location','location':{'latitude':'javascript:1','longitude':'2'}"})
    void nothingIsEverLostOrBlank(String content) throws Exception {
        ConversationMessage m = receive(content);
        assertTrue(m.getBody().startsWith("[") && m.getBody().length() > 10, m.getBody());
        assertFalse(m.getBody().contains("javascript"));
        assertEquals("NEEDS_PERSON", m.getStatus());
    }

    @Test
    void photoKeepsItsFileAndTextSaysWhichAdOrProduct() throws Exception {
        ConversationMessage photo = receive("'type':'image','image':{'id':'77','caption':'this one'}");
        assertEquals("[Photo - see below] this one", photo.getBody());
        assertEquals("77", photo.getMediaId());
        reset(messages);
        ConversationMessage text = receive("'type':'text','text':{'body':'Price?'},'referral':{'headline':'Winter sale'},'context':{'referred_product':{'product_retailer_id':'CS-P84'}}");
        assertEquals("Price?\n[Came from your ad: Winter sale]\n[About product: CS-P84]", text.getBody());
    }
}
