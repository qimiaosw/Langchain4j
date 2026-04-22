package org.example.langchain4j.service;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.input.Prompt;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.langchain4j.config.RagConfig;
import org.example.langchain4j.entity.KnowledgeDocument;
import org.example.langchain4j.repository.DocumentRepository;
import org.example.langchain4j.utils.PdfUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class RagService {

    private final DocumentRepository documentRepository;
    private final ChatLanguageModel chatLanguageModel;
    private final EmbeddingModel embeddingModel;
    private final EmbeddingStore<TextSegment> embeddingStore;
    private final RagConfig ragConfig;

    @Value("${rag.knowledge-base.max-results:10}")
    private int maxResults;

    @Value("${rag.knowledge-base.min-score:0.0}")
    private double minScore;

    @Value("${rag.knowledge-base.chunk-size:1000}")
    private int chunkSize;

    @Value("${rag.knowledge-base.chunk-overlap:100}")
    private int chunkOverlap;

    private static final PromptTemplate RAG_PROMPT_TEMPLATE = PromptTemplate.from("""
            # 角色
            你是一个专业的 RAG 问答系统助手，严格基于下方提供的【参考上下文】回答用户问题。

            # 约束条件
            1. 绝对禁止编造任何未在上下文出现的信息、数据、规则或链接。如果上下文不含问题的答案，直接回答"根据提供的资料，无法回答该问题"。
            2. 引用溯源：回答中需明确关联上下文片段的编号（如 [1]、[2]），说明信息来源。
            3. 格式规范：
                * 单条答案：直接给出精炼、准确的结论，不冗余。
                * 多条规则/信息：使用 Markdown 无序列表展示，每条信息加粗核心关键词。
            4. 场景适配：涉及金融、医疗、法律等专业领域时，保持回答严谨；技术类问题需步骤化、清晰化。

            # 参考上下文
            {{context}}

            # 用户问题
            {{question}}

            # 回答要求
            请严格遵守上述约束，提供准确、简洁、格式规范的回答：
            """);
    
    private static final PromptTemplate SUMMARY_PROMPT_TEMPLATE = PromptTemplate.from("""
            你是一位专业的文档分析和总结专家。请对以下文档进行全面、深入的总结。

            【文档内容】
            {{content}}

            【总结要求】
            1. **核心主旨**：用 1-2 句话概括文档的中心思想
            2. **结构梳理**：识别并说明文档的组织结构和逻辑层次
            3. **关键要点**：提取 3-5 个最重要的观点、发现或结论
            4. **重要数据**：列出文档中的关键数据、统计信息或事实
            5. **专业术语**：解释文档中出现的重要概念或术语
            6. **应用价值**：说明文档内容的实际应用场景或意义

            【输出格式】
            请使用清晰的 Markdown 格式，包含标题、列表和重点标注。

            请开始总结：
            """);

    /**
     * 添加文档到知识库（支持会话化）
     * @param documentName 文档名称
     * @param documentContent 文档内容
     * @param sessionId 会话ID（可为null，表示全局文档）
     */
    public void addDocumentToKnowledgeBase(String documentName, String documentContent, String sessionId) {
        try {
            log.info("正在处理文档: {} (会话ID: {})", documentName, sessionId != null ? sessionId : "global");

            // 创建文档并添加元数据
            Document document = Document.from(documentContent);

            // 构建元数据
            Metadata metadata = document.metadata();
            metadata.put("document_name", documentName);
            metadata.put("upload_time", String.valueOf(System.currentTimeMillis()));
            metadata.put("session_id", sessionId != null ? sessionId : "global");

            log.debug("文档元数据: {}", metadata.toMap());

            // 创建文档向量化器并注入
            EmbeddingStoreIngestor ingestor = EmbeddingStoreIngestor.builder()
                    .documentSplitter(DocumentSplitters.recursive(chunkSize, chunkOverlap))
                    .embeddingModel(embeddingModel)
                    .embeddingStore(embeddingStore)
                    .build();

            ingestor.ingest(document);

            // 计算实际的片段数量
            int estimatedChunks = (documentContent.length() + chunkSize - 1) / chunkSize;

            // 保存到数据库
            KnowledgeDocument docEntity = KnowledgeDocument.builder()
                    .fileName(documentName)
                    .content(documentContent)
                    .chunkCount(estimatedChunks)
                    .fileSize((long) documentContent.length())
                    .build();
            documentRepository.save(docEntity);

            log.info("文档 {} 已成功添加到知识库，共 {} 个片段，已保存到数据库", documentName, estimatedChunks);
        } catch (Exception e) {
            log.error("添加文档到知识库失败: {}", documentName, e);
            throw new RuntimeException("添加文档失败: " + e.getMessage());
        }
    }

    /**
     * 重载方法：向后兼容的文档上传
     * @param documentName 文档名称
     * @param documentContent 文档内容
     */
    public void addDocumentToKnowledgeBase(String documentName, String documentContent) {
        addDocumentToKnowledgeBase(documentName, documentContent, "global");
    }

    /**
     * 从知识库获取答案（支持会话化检索）
     * @param question 用户问题
     * @param sessionId 会话ID（可为null，表示检索全局文档）
     * @return 答案
     */
    public String answerFromKnowledgeBase(String question, String sessionId) {
        try {
            log.info("正在处理问题: {} (会话ID: {})", question, sessionId != null ? sessionId : "global");

            // 1. 将问题向量化
            Embedding questionEmbedding = embeddingModel.embed(question).content();

            // 2. 检索相关文档片段
            log.info("检索参数: maxResults={}, minScore={}, sessionId={}",
                    maxResults, minScore, sessionId);

            // 获取所有相关片段（不过滤session_id）
            List<dev.langchain4j.store.embedding.EmbeddingMatch<TextSegment>> allRelevant = embeddingStore
                    .findRelevant(questionEmbedding, maxResults * 2); // 获取更多结果用于筛选

            // 根据sessionId过滤文档片段
            List<dev.langchain4j.store.embedding.EmbeddingMatch<TextSegment>> relevant;

            if (sessionId != null && !sessionId.equals("global")) {
                // 优先检索当前会话的文档
                relevant = allRelevant.stream()
                        .filter(match -> {
                            TextSegment segment = match.embedded();
                            String segmentSessionId = segment.metadata().get("session_id");
                            return sessionId.equals(segmentSessionId);
                        })
                        .limit(maxResults)
                        .collect(Collectors.toList());

                log.info("会话 {} 检索到 {} 个相关片段", sessionId, relevant.size());

                // 如果当前会话没有足够的相关文档，补充全局文档
                if (relevant.size() < Math.max(1, maxResults / 2)) {
                    List<dev.langchain4j.store.embedding.EmbeddingMatch<TextSegment>> globalRelevant = allRelevant.stream()
                            .filter(match -> {
                                TextSegment segment = match.embedded();
                                String segmentSessionId = segment.metadata().get("session_id");
                                return segmentSessionId == null || segmentSessionId.equals("global");
                            })
                            .limit(maxResults - relevant.size())
                            .collect(Collectors.toList());
                    relevant.addAll(globalRelevant);
                    log.info("补充全局文档，共 {} 个相关片段", relevant.size());
                }
            } else {
                // 全局检索
                relevant = allRelevant.stream()
                        .limit(maxResults)
                        .collect(Collectors.toList());
                log.info("全局检索到 {} 个相关片段", relevant.size());
            }

            // 打印调试信息
            for (int i = 0; i < relevant.size(); i++) {
                var match = relevant.get(i);
                String textPreview = match.embedded().text().substring(
                        0, Math.min(100, match.embedded().text().length()));
                log.info("片段[{}]: score={}, text={}...", i, match.score(), textPreview);
            }

            if (relevant.isEmpty()) {
                log.warn("未找到与问题相关的文档片段");
                return "抱歉，根据当前知识库，我找不到相关信息来回答您的问题。";
            }

            // 3. 构建上下文
            StringBuilder context = new StringBuilder();
            for (int i = 0; i < relevant.size(); i++) {
                TextSegment segment = relevant.get(i).embedded();
                context.append(String.format("[%d] %s\n\n", i + 1, segment.text()));
            }

            // 4. 构建提示词
            Map<String, Object> variables = new HashMap<>();
            variables.put("context", context.toString());
            variables.put("question", question);
            Prompt prompt = RAG_PROMPT_TEMPLATE.apply(variables);

            // 5. 调用LLM生成回答
            AiMessage aiMessage = chatLanguageModel.generate(UserMessage.from(prompt.text())).content();
            String answer = aiMessage.text();

            log.info("成功生成回答，长度: {} 字符", answer.length());
            return answer;

        } catch (Exception e) {
            log.error("RAG问答过程失败", e);
            return "抱歉，处理您的问题时出现错误: " + e.getMessage();
        }
    }

    /**
     * 重载方法：向后兼容的问答
     * @param question 用户问题
     */
    public String answerFromKnowledgeBase(String question) {
        return answerFromKnowledgeBase(question, "global");
    }

    /**
     * 添加PDF文档到知识库（支持会话化）
     * @param file PDF文件
     * @param sessionId 会话ID
     * @return 处理结果信息
     */
    public String addPdfToKnowledgeBase(MultipartFile file, String sessionId) {
        try {
            log.info("正在处理PDF文件: {} (会话ID: {})", file.getOriginalFilename(), sessionId);

            // 使用增强版 PdfUtils 处理PDF
            PdfUtils.PdfProcessingResult result = PdfUtils.processPdf(file);

            if (!result.isSuccess()) {
                throw new RuntimeException("PDF处理失败: " + result.getErrorMessage());
            }

            String documentName = file.getOriginalFilename();
            String documentContent = result.getTextContent();

            // 调用现有的文档处理逻辑
            addDocumentToKnowledgeBase(documentName, documentContent, sessionId);

            log.info("PDF文档 {} 处理完成，页数: {}, 文本长度: {}, 耗时: {}ms",
                    documentName, result.getPageCount(), result.getTextContent().length(),
                    result.getProcessingTimeMs());

            return String.format("PDF文档 '%s' 已成功添加到知识库，共 %d 页，%d 字符",
                    documentName, result.getPageCount(), result.getTextContent().length());

        } catch (Exception e) {
            log.error("添加PDF到知识库失败", e);
            throw new RuntimeException("添加PDF文档失败: " + e.getMessage());
        }
    }

    /**
     * 获取知识库统计信息
     */
    public Map<String, Object> getKnowledgeBaseStats() {
        Map<String, Object> stats = new HashMap<>();
        try {
            long docCount = documentRepository.count();

            stats.put("status", "active");
            stats.put("document_count", docCount);
            stats.put("embedding_store_type", embeddingStore.getClass().getSimpleName());
            stats.put("max_results", maxResults);
            stats.put("min_score", minScore);
            stats.put("chunk_size", chunkSize);
            stats.put("chunk_overlap", chunkOverlap);
            return stats;
        } catch (Exception e) {
            log.error("获取知识库统计信息失败", e);
            stats.put("status", "error");
            stats.put("error", e.getMessage());
            return stats;
        }
    }

    /**
     * 获取知识库统计信息（增强版）
     */
    public Map<String, Object> getEnhancedKnowledgeBaseStats() {
        Map<String, Object> stats = getKnowledgeBaseStats();

        try {
            // 添加数据库统计信息
            long documentCount = documentRepository.count();
            List<KnowledgeDocument> recentDocuments = documentRepository.findTop10ByOrderByUploadTimeDesc();

            stats.put("database_document_count", documentCount);
            stats.put("recent_documents", recentDocuments.stream()
                    .map(doc -> Map.of(
                            "id", doc.getId(),
                            "fileName", doc.getFileName(),
                            "uploadTime", doc.getUploadTime(),
                            "chunkCount", doc.getChunkCount()
                    ))
                    .collect(Collectors.toList()));

            stats.put("system_time", LocalDateTime.now());

        } catch (Exception e) {
            log.error("获取增强统计信息失败", e);
            stats.put("database_error", e.getMessage());
        }

        return stats;
    }

    public void clearKnowledgeBase() {
        try {
            if (ragConfig != null) {
                ragConfig.clearEmbeddingStore();
                log.info("向量存储已重置");
            }
            documentRepository.deleteAll();
            log.info("数据库记录已清空");
            log.info("知识库已完全清空（向量存储 + 数据库）");
        } catch (Exception e) {
            log.error("清空知识库失败", e);
            throw new RuntimeException("清空知识库失败：" + e.getMessage());
        }
    }


    public List<KnowledgeDocument> getAllDocuments() {
        return documentRepository.findAllByOrderByUploadTimeDesc();
    }

    public void deleteDocument(Long id) {
        documentRepository.deleteById(id);
        log.info("文档 {} 已从数据库删除", id);
    }
    
    /**
     * 对指定文档进行全文总结（完整版）
     */
    public String summarizeDocument(Long documentId) {
        KnowledgeDocument doc = documentRepository.findById(documentId)
                .orElseThrow(() -> new RuntimeException("文档不存在，ID: " + documentId));

        String content = doc.getContent();
        String fileName = doc.getFileName();
        
        log.info("开始总结文档：{} (长度：{} 字符)", fileName, content.length());

        try {
            String summary;
            
            if (content.length() < 8000) {
                summary = generateSummary(content, false);
            } else {
                log.info("文档较长，采用分段总结策略");
                summary = generateChunkedSummary(content);
            }
            
            log.info("文档总结完成：{}", fileName);
            return summary;
            
        } catch (Exception e) {
            log.error("文档总结失败：{}", fileName, e);
            return "文档总结失败：" + e.getMessage();
        }
    }
    
    /**
     * 生成文档总结
     */
    private String generateSummary(String content, boolean isChunk) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("content", content);
        
        Prompt prompt = SUMMARY_PROMPT_TEMPLATE.apply(variables);
        AiMessage aiMessage = chatLanguageModel.generate(UserMessage.from(prompt.text())).content();
        return aiMessage.text();
    }
    
    /**
     * 分段总结长文档
     */
    private String generateChunkedSummary(String content) {
        int chunkLength = 7000;
        int overlap = 500;
        
        List<String> chunks = new ArrayList<>();
        int start = 0;
        
        while (start < content.length()) {
            int end = Math.min(start + chunkLength, content.length());
            
            if (end < content.length()) {
                int lastPeriod = content.lastIndexOf('.', end);
                if (lastPeriod > start) {
                    end = lastPeriod + 1;
                }
            }
            
            String chunk = content.substring(start, end).trim();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            
            start = end - overlap;
            if (start >= content.length()) {
                break;
            }
        }
        
        log.info("文档被分为 {} 个片段进行总结", chunks.size());
        
        StringBuilder summaries = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            log.info("处理片段 {}/{}", i + 1, chunks.size());
            String chunkSummary = generateSummary(chunks.get(i), true);
            summaries.append("## 部分 ").append(i + 1).append("\n\n");
            summaries.append(chunkSummary).append("\n\n");
        }
        
        if (chunks.size() > 1) {
            log.info("生成最终整合总结...");
            String mergePromptText = String.format("""
                以下是同一文档的不同部分的总结：

                %s

                请将以上各部分的总结整合为一个连贯、完整的文档总结。要求：
                1. 保持原文的逻辑结构和层次
                2. 合并重复信息，突出核心要点
                3. 使用清晰的 Markdown 格式
                4. 确保总结全面且精炼

                整合后的总结：
                """, summaries.toString());
            
            AiMessage aiMessage = chatLanguageModel.generate(UserMessage.from(mergePromptText)).content();
            return aiMessage.text();
        }
        
        return summaries.toString();
    }
    
    /**
     * 对指定文档进行快速摘要（精简版）
     */
    public String quickSummarizeDocument(Long documentId) {
        KnowledgeDocument doc = documentRepository.findById(documentId)
                .orElseThrow(() -> new RuntimeException("文档不存在，ID: " + documentId));

        String content = doc.getContent();
        int maxLength = 5000;
        
        if (content.length() > maxLength) {
            content = content.substring(0, maxLength) + "...";
        }

        String promptText = String.format("""
            请用 300-500 字简要总结以下文档的核心内容：

            %s

            请直接给出精炼的总结：
            """, content);
        
        AiMessage aiMessage = chatLanguageModel.generate(UserMessage.from(promptText)).content();
        return aiMessage.text();
    }
    
    /**
     * 基于 RAG 检索的总结（适合多文档综合总结）
     */
    public String ragBasedSummarize(String question, String sessionId) {
        log.info("执行基于 RAG 的智能总结：问题长度={}, 会话={}", 
                question != null ? question.length() : 0, sessionId);
        
        if (question == null || question.trim().isEmpty()) {
            question = "请总结相关文档的主要内容";
        }
        
        int originalMaxResults = this.maxResults;
        this.maxResults = Math.max(15, this.maxResults);
        
        try {
            String answer = answerFromKnowledgeBase(question, sessionId);
            return answer;
        } finally {
            this.maxResults = originalMaxResults;
        }
    }

}