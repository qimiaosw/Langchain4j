package org.example.langchain4j.controller;

import org.example.langchain4j.service.OllamaService;
import org.example.langchain4j.service.OllamaService.ChatMessage;
import org.example.langchain4j.service.RagService;
import org.example.langchain4j.utils.PdfUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
@Slf4j
public class OllamaController {

    @Autowired
    private OllamaService ollamaService;

    @Autowired
    private RagService ragService;

    /**
     * 带记忆功能的对话接口
     * 支持会话ID来区分不同用户或对话
     */
    @PostMapping(value = "/chat", consumes = "application/json")
    public String chat(@RequestBody ChatRequest request) {
        String sessionId = request.getSessionId() != null ? request.getSessionId() : "default";
        return ollamaService.chatWithMemory(request.getMessage(), sessionId);
    }

    /**
     * 简单的对话接口（无记忆功能，用于前端"无记忆模式"）
     */
    @PostMapping(value = "/chat/simple", consumes = "text/plain")
    public String simpleChat(@RequestBody String message) {
        return ollamaService.chatSimple(message);
    }

    @GetMapping("/chat/models")
    public List<String> listModels() {
        return ollamaService.listModels();
    }

    @GetMapping("/chat/info")
    public String getModelInfo() {
        return "当前使用的模型：qwen3:8b\n" +
                "模型版本：通义千问第三代\n" +
                "参数规模：80亿\n" +
                "运行模式：本地(Ollama)\n" +
                "特色功能：支持对话记忆";
    }

    @GetMapping("/chat/test")
    public String testConnection() {
        try {
            List<String> models = ollamaService.listModels();
            if (models.isEmpty()) {
                return "连接Ollama成功，但未找到任何模型。请使用ollama pull qwen3:8b安装模型。";
            } else {
                return "连接Ollama成功！\n已安装的模型：\n" + String.join("\n", models);
            }
        } catch (Exception e) {
            return "连接Ollama失败：" + e.getMessage();
        }
    }

    @PostMapping("/chat/clear")
    public String clearChat(@RequestParam(required = false) String sessionId) {
        String targetSessionId = sessionId != null ? sessionId : "default";
        ollamaService.clearMemory(targetSessionId);
        return "对话历史已清空 (会话ID: " + targetSessionId + ")";
    }

    /**
     * 获取会话历史
     */
    @GetMapping("/chat/history")
    public List<ChatMessage> getHistory(@RequestParam(required = false) String sessionId) {
        String targetSessionId = sessionId != null ? sessionId : "default";
        return ollamaService.getConversationHistory(targetSessionId);
    }

    /**
     * 获取活跃会话列表
     */
    @GetMapping("/chat/sessions")
    public Set<String> getActiveSessions() {
        return ollamaService.getActiveSessions();
    }

    // ======== RAG相关接口 ========

    /**
     * 上传文档到知识库（支持会话化）
     */
    @PostMapping("/rag/upload")
    public ResponseEntity<Map<String, Object>> uploadDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "sessionId", required = false) String sessionId,
            @RequestParam(value = "description", required = false) String description) {

        Map<String, Object> response = new HashMap<>();
        try {
            if (file.isEmpty()) {
                response.put("success", false);
                response.put("message", "文件为空");
                return ResponseEntity.badRequest().body(response);
            }

            String fileName = file.getOriginalFilename();
            String content;
            String fileExt = fileName.substring(fileName.lastIndexOf(".") + 1).toLowerCase();

            // 1. 处理 TXT/MD 文件（原逻辑）
            if ("txt".equals(fileExt) || "md".equals(fileExt)) {
                content = new String(file.getBytes(), StandardCharsets.UTF_8);
            }
            // 2. 处理 PDF 文件（新增逻辑）
            else if ("pdf".equals(fileExt)) {
                content = PdfUtils.extractTextFromPdf(file); // 调用 PDF 提取工具
            }
            // 3. 不支持的文件类型
            else {
                response.put("success", false);
                response.put("message", "不支持的文件类型，请上传 TXT/MD/PDF");
                return ResponseEntity.badRequest().body(response);
            }

            // 3. 添加到知识库（复用原逻辑）
            String targetSessionId = sessionId != null ? sessionId : "global";
            ragService.addDocumentToKnowledgeBase(fileName, content, targetSessionId);

            response.put("success", true);
            response.put("message", "文档上传成功");
            response.put("fileName", fileName);
            response.put("fileSize", file.getSize());
            response.put("sessionId", targetSessionId);

            log.info("文档上传成功: {} (会话: {})", fileName, targetSessionId);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("文档上传失败", e);
            response.put("success", false);
            response.put("message", "文档上传失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }
    /**
     * RAG问答接口（支持会话化检索）
     */
    @PostMapping("/rag/query")
    public ResponseEntity<Map<String, Object>> ragQuery(@RequestBody Map<String, String> request) {

        Map<String, Object> response = new HashMap<>();

        try {
            String question = request.get("question");
            if (question == null || question.trim().isEmpty()) {
                response.put("success", false);
                response.put("message", "问题不能为空");
                return ResponseEntity.badRequest().body(response);
            }

            String sessionId = request.get("sessionId");
            String targetSessionId = sessionId != null ? sessionId : "global";

            // 调用支持会话化的RAG查询
            String answer = ragService.answerFromKnowledgeBase(question.trim(), targetSessionId);

            response.put("success", true);
            response.put("question", question);
            response.put("answer", answer);
            response.put("sessionId", targetSessionId);
            response.put("timestamp", System.currentTimeMillis());

            log.info("RAG问答成功: 问题长度={}, 会话={}", question.length(), targetSessionId);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("RAG问答失败", e);
            response.put("success", false);
            response.put("message", "问答处理失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * PDF文件上传到知识库（支持会话化）
     */
    @PostMapping("/rag/upload/pdf")
    public ResponseEntity<Map<String, Object>> uploadPdfDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "sessionId", required = false) String sessionId) {

        Map<String, Object> response = new HashMap<>();

        try {
            if (file.isEmpty()) {
                response.put("success", false);
                response.put("message", "PDF文件不能为空");
                return ResponseEntity.badRequest().body(response);
            }

            // 验证文件类型
            String originalFilename = file.getOriginalFilename();
            if (originalFilename == null || !originalFilename.toLowerCase().endsWith(".pdf")) {
                response.put("success", false);
                response.put("message", "请上传PDF格式的文件");
                return ResponseEntity.badRequest().body(response);
            }

            // 获取文件大小信息
            long fileSize = file.getSize();
            int pageCount = PdfUtils.getPdfInfo(file).get("pageCount") != null ? 
                    (Integer) PdfUtils.getPdfInfo(file).get("pageCount") : -1;

            // 使用增强版PDF处理
            String resultMessage = ragService.addPdfToKnowledgeBase(file, sessionId);

            response.put("success", true);
            response.put("message", resultMessage);
            response.put("fileName", originalFilename);
            response.put("fileSize", fileSize);
            response.put("pageCount", pageCount);
            response.put("sessionId", sessionId != null ? sessionId : "global");
            response.put("timestamp", System.currentTimeMillis());

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("PDF文档上传失败", e);
            response.put("success", false);
            response.put("message", "PDF上传失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 获取增强版知识库统计信息
     */
    @GetMapping("/rag/stats/enhanced")
    public ResponseEntity<Map<String, Object>> getEnhancedKnowledgeBaseStats() {
        Map<String, Object> response = new HashMap<>();
        
        try {
            Map<String, Object> stats = ragService.getEnhancedKnowledgeBaseStats();
            
            response.put("success", true);
            response.put("stats", stats);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("获取增强统计信息失败", e);
            response.put("success", false);
            response.put("message", "获取统计信息失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 获取知识库统计信息
     */
    @GetMapping("/rag/stats")
    public ResponseEntity<Map<String, Object>> getRagStats() {

        Map<String, Object> response = new HashMap<>();

        try {
            Map<String, Object> stats = ragService.getKnowledgeBaseStats();
            response.put("success", true);
            response.put("stats", stats);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("获取知识库统计信息失败", e);
            response.put("success", false);
            response.put("message", "获取统计信息失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 获取指定会话的知识库统计信息
     */
    @GetMapping("/rag/stats/{sessionId}")
    public ResponseEntity<Map<String, Object>> getRagStatsBySession(@PathVariable String sessionId) {

        Map<String, Object> response = new HashMap<>();

        try {
            Map<String, Object> stats = ragService.getKnowledgeBaseStats();
            response.put("success", true);
            response.put("stats", stats);
            response.put("sessionId", sessionId);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("获取知识库统计信息失败: sessionId={}", sessionId, e);
            response.put("success", false);
            response.put("message", "获取统计信息失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 清空知识库（全部）
     */
    @PostMapping("/rag/clear")
    public ResponseEntity<Map<String, Object>> clearKnowledgeBase() {

        Map<String, Object> response = new HashMap<>();

        try {
            ragService.clearKnowledgeBase();
            response.put("success", true);
            response.put("message", "知识库已清空");
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("清空知识库失败", e);
            response.put("success", false);
            response.put("message", "清空知识库失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 清空指定会话的知识库
     */
    @PostMapping("/rag/clear/{sessionId}")
    public ResponseEntity<Map<String, Object>> clearKnowledgeBaseBySession(@PathVariable String sessionId) {

        Map<String, Object> response = new HashMap<>();

        try {
            ragService.clearKnowledgeBase();
            response.put("success", true);
            response.put("message", "会话 " + sessionId + " 的知识库已清空");
            response.put("sessionId", sessionId);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("清空会话知识库失败: sessionId={}", sessionId, e);
            response.put("success", false);
            response.put("message", "清空会话知识库失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 测试RAG连接
     */
    @GetMapping("/rag/test")
    public ResponseEntity<Map<String, Object>> testRagConnection() {

        Map<String, Object> response = new HashMap<>();

        try {
            // 测试是否可以正常调用知识库
            String testAnswer = ragService.answerFromKnowledgeBase("测试连接", "test_session");

            response.put("success", true);
            response.put("message", "RAG连接正常");
            response.put("testAnswer", testAnswer);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("RAG连接测试失败", e);
            response.put("success", false);
            response.put("message", "RAG连接失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 获取所有文档列表
     */
    @GetMapping("/rag/documents")
    public ResponseEntity<Map<String, Object>> getDocumentList(
            @RequestParam(value = "sessionId", required = false) String sessionId) {

        Map<String, Object> response = new HashMap<>();

        try {
            List<Map<String, Object>> documents = ragService.getAllDocuments().stream()
                    .map(doc -> {
                        Map<String, Object> docInfo = new HashMap<>();
                        docInfo.put("id", doc.getId());
                        docInfo.put("fileName", doc.getFileName());
                        docInfo.put("uploadTime", doc.getUploadTime());
                        docInfo.put("chunkCount", doc.getChunkCount());
                        docInfo.put("fileSize", doc.getFileSize());
                        docInfo.put("sessionId", doc.getSessionId());
                        return docInfo;
                    })
                    .collect(Collectors.toList());

            response.put("success", true);
            response.put("documents", documents);
            response.put("count", documents.size());
            response.put("sessionId", sessionId != null ? sessionId : "global");
            
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("获取文档列表失败", e);
            response.put("success", false);
            response.put("message", "获取文档列表失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }
    
    /**
     * 总结指定文档
     */
    @PostMapping("/rag/summarize/{documentId}")
    public ResponseEntity<Map<String, Object>> summarizeDocument(@PathVariable Long documentId) {
        Map<String, Object> response = new HashMap<>();
        
        try {
            log.info("收到文档总结请求，文档 ID: {}", documentId);
            
            String summary = ragService.summarizeDocument(documentId);
            
            response.put("success", true);
            response.put("documentId", documentId);
            response.put("summary", summary);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("文档总结失败", e);
            response.put("success", false);
            response.put("message", "文档总结失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }
    
    /**
     * 快速摘要文档
     */
    @PostMapping("/rag/quick-summarize/{documentId}")
    public ResponseEntity<Map<String, Object>> quickSummarizeDocument(@PathVariable Long documentId) {
        Map<String, Object> response = new HashMap<>();
        
        try {
            String summary = ragService.quickSummarizeDocument(documentId);
            
            response.put("success", true);
            response.put("documentId", documentId);
            response.put("summary", summary);
            response.put("type", "quick");
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("快速摘要失败", e);
            response.put("success", false);
            response.put("message", "快速摘要失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }
    
    /**
     * 基于问题检索并总结
     */
    @PostMapping("/rag/smart-summarize")
    public ResponseEntity<Map<String, Object>> smartSummarize(@RequestBody Map<String, String> request) {
        Map<String, Object> response = new HashMap<>();
        
        try {
            String question = request.get("question");
            String sessionId = request.getOrDefault("sessionId", "global");
            
            String summary = ragService.ragBasedSummarize(question, sessionId);
            
            response.put("success", true);
            response.put("question", question);
            response.put("summary", summary);
            response.put("sessionId", sessionId);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("智能总结失败", e);
            response.put("success", false);
            response.put("message", "智能总结失败：" + e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    /**
     * 请求体类
     */
    public static class ChatRequest {
        private String message;
        private String sessionId;

        // getters and setters
        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public String getSessionId() {
            return sessionId;
        }

        public void setSessionId(String sessionId) {
            this.sessionId = sessionId;
        }
    }
}