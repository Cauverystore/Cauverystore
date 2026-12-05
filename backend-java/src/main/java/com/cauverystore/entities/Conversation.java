package com.cauverystore.entities;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** One customer's thread on one channel. Threads on different channels are never mixed. */
@Entity
@Table(name = "msg_conversations",
        uniqueConstraints = @UniqueConstraint(name = "uq_msg_conversation_sender", columnNames = {"channel", "external_id"}),
        indexes = @Index(name = "idx_msg_conversation_last", columnList = "last_message_at"))
public class Conversation extends BaseEntity {
    public static final String OPEN = "OPEN";
    public static final String NEEDS_PERSON = "NEEDS_PERSON";
    public static final String CLOSED = "CLOSED";

    /** TELEGRAM, WHATSAPP, INSTAGRAM, FACEBOOK or WEB. */
    @Column(nullable = false, length = 20)
    private String channel;
    /** The sender's id on that channel. For WEB, the SHA-256 of the visitor's secret token. */
    @Column(name = "external_id", nullable = false, length = 100)
    private String externalId;
    /** WhatsApp's business-scoped user id (e.g. "IN.1349..."). Kept so customers who hide their number stay in one chat. */
    @Column(name = "wa_user_id", length = 140)
    private String waUserId;
    @Column(name = "customer_name", length = 200)
    private String customerName;
    /** Only for WEB, when the visitor was signed in. */
    @Column(name = "user_id")
    private Long userId;
    @Column(nullable = false, length = 20)
    private String status = OPEN;
    @Column(name = "unread_count", nullable = false)
    private int unreadCount = 0;
    @Column(name = "last_preview", length = 200)
    private String lastPreview;
    @Column(name = "last_message_at")
    private LocalDateTime lastMessageAt;
    /** When the customer last wrote: Meta allows ordinary replies for 24 hours after this. */
    @Column(name = "last_inbound_at")
    private LocalDateTime lastInboundAt;
    @Column(name = "last_notified_at")
    private LocalDateTime lastNotifiedAt;

    public String getChannel() { return channel; }
    public void setChannel(String v) { channel = v; }
    public String getExternalId() { return externalId; }
    public void setExternalId(String v) { externalId = v; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String v) { customerName = v; }
    public Long getUserId() { return userId; }
    public void setUserId(Long v) { userId = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { status = v; }
    public int getUnreadCount() { return unreadCount; }
    public void setUnreadCount(int v) { unreadCount = v; }
    public String getLastPreview() { return lastPreview; }
    public void setLastPreview(String v) { lastPreview = v; }
    public LocalDateTime getLastMessageAt() { return lastMessageAt; }
    public void setLastMessageAt(LocalDateTime v) { lastMessageAt = v; }
    public String getWaUserId() { return waUserId; }
    public void setWaUserId(String v) { waUserId = v; }
    public LocalDateTime getLastInboundAt() { return lastInboundAt; }
    public void setLastInboundAt(LocalDateTime v) { lastInboundAt = v; }
    public LocalDateTime getLastNotifiedAt() { return lastNotifiedAt; }
    public void setLastNotifiedAt(LocalDateTime v) { lastNotifiedAt = v; }
}
