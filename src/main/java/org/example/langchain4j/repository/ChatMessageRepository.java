package org.example.langchain4j.repository;

import org.example.langchain4j.entity.ChatMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessageEntity, Long> {
    // 根据会话ID查找所有消息，按时间排序
    List<ChatMessageEntity> findBySession_SessionIdOrderByCreatedAtAsc(String sessionId);
    // 根据会话ID删除所有消息
    void deleteBySession_SessionId(String sessionId);
}