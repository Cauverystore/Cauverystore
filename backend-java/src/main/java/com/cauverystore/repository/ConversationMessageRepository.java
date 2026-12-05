package com.cauverystore.repository;

import com.cauverystore.entities.ConversationMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface ConversationMessageRepository extends JpaRepository<ConversationMessage, Long> {
    boolean existsByChannelAndExternalId(String channel, String externalId);
    List<ConversationMessage> findByConversationIdOrderByIdDesc(Long conversationId, Pageable pageable);
    List<ConversationMessage> findByAuthorAndStatusOrderByIdAsc(String author, String status, Pageable pageable);
    long countByConversationIdAndAuthorAndCreatedAtAfter(Long conversationId, String author, LocalDateTime after);
    long countByConversationIdAndAuthorAndStatusAndCreatedAtAfter(Long conversationId, String author, String status, LocalDateTime after);
    ConversationMessage findFirstByChannelAndStatusOrderByIdDesc(String channel, String status);

    @Modifying
    @Query("update ConversationMessage m set m.status = 'WORKING' where m.id = :id and m.status = 'NEW'")
    int claim(@Param("id") Long id);

    @Modifying
    @Query("update ConversationMessage m set m.status = :status, m.reason = :reason, m.suggestion = :suggestion where m.id = :id")
    int record(@Param("id") Long id, @Param("status") String status, @Param("reason") String reason, @Param("suggestion") String suggestion);

    @Modifying
    @Query("update ConversationMessage m set m.status = 'DONE' where m.conversationId = :id and m.author = 'CUSTOMER' "
            + "and m.status in ('NEW', 'WORKING', 'PREVIEW', 'NEEDS_PERSON')")
    int markAnswered(@Param("id") Long conversationId);

    @Modifying
    @Query("update ConversationMessage m set m.status = :status, m.reason = :reason, m.externalId = :externalId where m.id = :id")
    int finishSend(@Param("id") Long id, @Param("status") String status, @Param("reason") String reason, @Param("externalId") String externalId);

    @Modifying
    @Query("update ConversationMessage m set m.status = 'FAILED', m.reason = :reason where m.channel = :channel "
            + "and m.externalId = :externalId and m.author <> 'CUSTOMER'")
    int markFailed(@Param("channel") String channel, @Param("externalId") String externalId, @Param("reason") String reason);

    @Modifying
    @Query("delete from ConversationMessage m where m.conversationId = :id")
    int deleteForConversation(@Param("id") Long conversationId);
}
