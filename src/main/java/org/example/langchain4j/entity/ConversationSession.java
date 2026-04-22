package org.example.langchain4j.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "conversation_session")
@Data
public class ConversationSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id; // 使用UUID作为主键，对应之前的sessionId

    @Column(nullable = false, unique = true)
    private String sessionId; // 用户自定义或系统生成的会话标识，如 "user_123_chat"

    @Column
    private String title; // 可选的会话标题，例如第一条消息的摘要

    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    // 定义一对多关系，级联删除
    @OneToMany(mappedBy = "session", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("createdAt ASC") // 按创建时间排序
    private List<ChatMessageEntity> messages = new ArrayList<>();
}