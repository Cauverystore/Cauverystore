package com.cauverystore.service;

import com.cauverystore.entities.Faq;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The live FAQ questions, asked the way customers actually word them. */
class FaqSynonymsTest {

    private static final List<Faq> LIVE = new ArrayList<>();

    static {
        String[] questions = {
                "How do I place an order?", "Can I cancel my order?", "How do I track my order?",
                "What if I receive a damaged or wrong item?", "What are the shipping charges?", "How long does delivery take?",
                "Do you ship internationally?", "Can I change my delivery address after ordering?", "What is the return policy?",
                "How do I initiate a return?", "When will I get my refund?", "Are there any items that cannot be returned?",
                "How do I create an account?", "I forgot my password. What should I do?", "How do I update my profile?",
                "Can I delete my account?", "What payment methods do you accept?", "Is my payment information secure?",
                "What should I do if my payment fails?", "Do you offer cash on delivery?"};
        for (String q : questions) {
            Faq f = new Faq();
            f.setQuestion(q);
            f.setAnswer("Answer to: " + q);
            LIVE.add(f);
        }
    }

    private static String match(String message) {
        Faq f = SupportReplyService.bestFaq(message, LIVE);
        return f == null ? null : f.getQuestion();
    }

    @Test
    void deliveryChargesFindShippingCharges() {
        assertEquals("What are the shipping charges?", match("What are your delivery charges"));
        assertEquals("What are the shipping charges?", match("delivery fee?"));
        assertEquals("What are the shipping charges?", match("What is the courier cost"));
    }

    @Test
    void deliveryTimeFindsHowLong() {
        assertEquals("How long does delivery take?", match("How many days for delivery?"));
        assertEquals("How long does delivery take?", match("How much time does shipping take"));
    }

    @Test
    void cashOnDeliveryAndCod() {
        assertEquals("Do you offer cash on delivery?", match("Is cash on delivery available?"));
        assertEquals("Do you offer cash on delivery?", match("Is COD available"));
        assertEquals("Do you offer cash on delivery?", match("do you accept pay on delivery"));
    }

    @Test
    void outsideIndiaFindsInternational() {
        assertEquals("Do you ship internationally?", match("Do you deliver outside India?"));
        assertEquals("Do you ship internationally?", match("Can you ship overseas"));
    }

    @Test
    void refundCancelReturnWordings() {
        assertEquals("When will I get my refund?", match("When will I get my money back?"));
        assertEquals("Can I cancel my order?", match("Can I cancel my purchase?"));
        assertEquals("Can I cancel my order?", match("cancellation of order"));
        assertTrue(SupportReplyService.tokens("Can I send it back").contains("return"));
    }

    @Test
    void unrelatedQuestionsStillGoToAPerson() {
        assertNull(match("Do you sell blue curtains?"));
        assertNull(match("hello"));
        assertNull(match("What are your charges"));
    }
}
