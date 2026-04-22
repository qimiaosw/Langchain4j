package org.example.langchain4j.repository;

import org.example.langchain4j.entity.KnowledgeDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DocumentRepository extends JpaRepository<KnowledgeDocument, Long> {

    Optional<KnowledgeDocument> findByFileName(String fileName);

    List<KnowledgeDocument> findAllByOrderByUploadTimeDesc();

    boolean existsByFileName(String fileName);

    @Query("SELECT d FROM KnowledgeDocument d ORDER BY d.uploadTime DESC")
    List<KnowledgeDocument> findTop10ByOrderByUploadTimeDesc();
}
