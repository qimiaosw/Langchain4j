package org.example.langchain4j.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * 知识文档实体类 - 用于存储上传到知识库的文档信息
 *
 * @author Your Name
 * @since 2025-03-20
 */
@Entity
@Table(name = "knowledge_documents")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class KnowledgeDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String fileName;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(name = "chunk_count")
    private Integer chunkCount;

    @Column(name = "file_size")
    private Long fileSize;

    @Column(name = "session_id")
    private String sessionId; // 关联的会话ID，支持会话化知识库

    @Column(name = "upload_time")
    @CreationTimestamp
    private LocalDateTime uploadTime;

    @Column(name = "update_time")
    @UpdateTimestamp
    private LocalDateTime updateTime;

    /**
     * 获取文档摘要（前200字符）
     */
    public String getSummary() {
        if (content == null || content.length() <= 200) {
            return content;
        }
        return content.substring(0, 200) + "...";
    }

    /**
     * 获取文件大小的人性化显示
     */
    public String getFormattedFileSize() {
        if (fileSize == null) return "Unknown";

        if (fileSize < 1024) return fileSize + " B";
        if (fileSize < 1024 * 1024) return String.format("%.1f KB", fileSize / 1024.0);
        return String.format("%.1f MB", fileSize / (1024.0 * 1024.0));
    }
}