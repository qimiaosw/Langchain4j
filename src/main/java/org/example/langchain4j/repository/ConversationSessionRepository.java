package org.example.langchain4j.repository;

import org.example.langchain4j.entity.ConversationSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface ConversationSessionRepository extends JpaRepository<ConversationSession, String> {
    // 通过自定义的sessionId查找会话
    Optional<ConversationSession> findBySessionId(String sessionId);
    // 删除会话
    void deleteBySessionId(String sessionId);
    // 检查会话是否存在
    boolean existsBySessionId(String sessionId);
}