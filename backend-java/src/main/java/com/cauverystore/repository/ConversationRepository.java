package com.cauverystore.repository;

import com.cauverystore.entities.Conversation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    Optional<Conversation> findByChannelAndExternalId(String channel, String externalId);
    Optional<Conversation> findFirstByChannelAndWaUserId(String channel, String waUserId);

    @Modifying
    @Query("update Conversation c set c.waUserId = :userId where c.channel = :channel and c.externalId = :sender "
            + "and (c.waUserId is null or c.waUserId <> :userId)")
    int rememberWaUserId(@Param("channel") String channel, @Param("sender") String sender, @Param("userId") String userId);
    List<Conversation> findByUserId(Long userId);
    long countByStatus(String status);
    long countByUnreadCountGreaterThan(int n);

    @Query("select c from Conversation c where (:channel is null or c.channel = :channel) "
            + "and (:status is null or c.status = :status) order by c.lastMessageAt desc")
    Page<Conversation> search(@Param("channel") String channel, @Param("status") String status, Pageable pageable);

    @Query("select max(c.lastInboundAt) from Conversation c where c.channel = :channel")
    LocalDateTime lastInbound(@Param("channel") String channel);

    /** Updated in the database, so two messages arriving together are both counted. */
    @Modifying
    @Query("update Conversation c set c.unreadCount = c.unreadCount + 1, c.lastPreview = :preview, c.lastMessageAt = :at, "
            + "c.lastInboundAt = :at, c.status = case when c.status = 'CLOSED' then 'OPEN' else c.status end where c.id = :id")
    int recordInbound(@Param("id") Long id, @Param("preview") String preview, @Param("at") LocalDateTime at);

    @Modifying
    @Query("update Conversation c set c.lastPreview = :preview, c.lastMessageAt = :at where c.id = :id")
    int recordOutbound(@Param("id") Long id, @Param("preview") String preview, @Param("at") LocalDateTime at);

    @Modifying
    @Query("update Conversation c set c.status = :status where c.id = :id")
    int setStatus(@Param("id") Long id, @Param("status") String status);

    @Modifying
    @Query("update Conversation c set c.unreadCount = 0 where c.id = :id")
    int markRead(@Param("id") Long id);

    /** Only when the chat has no name yet, so a name typed by staff is never replaced. */
    @Modifying
    @Query("update Conversation c set c.customerName = :name where c.id = :id and (c.customerName is null or trim(c.customerName) = '')")
    int fillName(@Param("id") Long id, @Param("name") String name);

    @Modifying
    @Query("update Conversation c set c.customerName = :name where c.id = :id")
    int rename(@Param("id") Long id, @Param("name") String name);

    /** Returns 1 for the one caller that should send the alert. */
    @Modifying
    @Query("update Conversation c set c.lastNotifiedAt = :now where c.id = :id and (c.lastNotifiedAt is null or c.lastNotifiedAt < :before)")
    int claimNotice(@Param("id") Long id, @Param("now") LocalDateTime now, @Param("before") LocalDateTime before);
}
