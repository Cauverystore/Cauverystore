package com.cauverystore.entities;

import jakarta.persistence.*;

/** One message in a {@link Conversation}. */
@Entity
@Table(name = "msg_messages",
        uniqueConstraints = @UniqueConstraint(name = "uq_msg_message_external", columnNames = {"channel", "external_id"}),
        indexes = {@Index(name = "idx_msg_message_conversation", columnList = "conversation_id"),
                @Index(name = "idx_msg_message_status", columnList = "status")})
public class ConversationMessage extends BaseEntity {
    public static final String CUSTOMER = "CUSTOMER";
    public static final String BOT = "BOT";
    public static final String PERSON = "PERSON";
    /** A Meta-approved follow-up sent after WhatsApp's 24-hour window, asking the customer to reply. */
    public static final String FOLLOW_UP = "FOLLOWUP";

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;
    @Column(nullable = false, length = 20)
    private String channel;
    /** The channel's own id for the message. Unique, so a repeated webhook cannot save it twice. */
    @Column(name = "external_id", length = 250)
    private String externalId;
    @Column(nullable = false, length = 10)
    private String author;
    @Column(columnDefinition = "TEXT")
    private String body;
    /**
     * From a customer: NEW, WORKING, ANSWERED, PREVIEW, NEEDS_PERSON, DONE.
     * From the store: SENDING, SENT, FAILED.
     */
    @Column(nullable = false, length = 20)
    private String status;
    @Column(length = 250)
    private String reason;
    /** The reply the store would send (PREVIEW) or a draft for a person (NEEDS_PERSON). */
    @Column(columnDefinition = "TEXT")
    private String suggestion;
    /** WhatsApp's id for a photo, file, voice note or video, so the desk can fetch it. Never shown to customers. */
    @Column(name = "media_id", length = 64)
    private String mediaId;
    /** image, document, audio, video or sticker. */
    @Column(name = "media_type", length = 20)
    private String mediaType;
    /** The file name the customer's phone gave, for documents. */
    @Column(name = "media_name", length = 200)
    private String mediaName;

    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long v) { conversationId = v; }
    public String getChannel() { return channel; }
    public void setChannel(String v) { channel = v; }
    public String getExternalId() { return externalId; }
    public void setExternalId(String v) { externalId = v; }
    public String getAuthor() { return author; }
    public void setAuthor(String v) { author = v; }
    public String getBody() { return body; }
    public void setBody(String v) { body = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { status = v; }
    public String getReason() { return reason; }
    public void setReason(String v) { reason = v; }
    public String getSuggestion() { return suggestion; }
    public void setSuggestion(String v) { suggestion = v; }
    public String getMediaId() { return mediaId; }
    public void setMediaId(String v) { mediaId = v; }
    public String getMediaType() { return mediaType; }
    public void setMediaType(String v) { mediaType = v; }
    public String getMediaName() { return mediaName; }
    public void setMediaName(String v) { mediaName = v; }
}
