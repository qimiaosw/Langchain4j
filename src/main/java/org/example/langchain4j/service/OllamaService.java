package org.example.langchain4j.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.langchain4j.entity.ConversationSession;
import org.example.langchain4j.entity.ChatMessageEntity;
import org.example.langchain4j.repository.ConversationSessionRepository;
import org.example.langchain4j.repository.ChatMessageRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class OllamaService {

    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    private final String chatModelName;
    private final ConversationSessionRepository sessionRepository;
    private final ChatMessageRepository messageRepository;
    private static final int MAX_HISTORY_MESSAGES = 20; // 数据库存储的总消息数上限

    public OllamaService(WebClient webClient,
                         @Value("${ollama.chat-model:qwen3:8b}") String chatModelName,
                         ConversationSessionRepository sessionRepository,
                         ChatMessageRepository messageRepository) {
        this.webClient = webClient;
        this.chatModelName = chatModelName;
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.objectMapper = new ObjectMapper()
                .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    }

    /**
     * 带记忆功能的对话方法（持久化到数据库）
     */
    public String chatWithMemory(String userMessage, String sessionId) {
        try {
            // 1. 获取或创建会话
            ConversationSession session = getOrCreateSession(sessionId, userMessage);

            // 2. 先获取历史消息（不包括将要保存的当前用户消息）
            List<ChatMessageEntity> historyBeforeCurrent = messageRepository
                    .findBySession_SessionIdOrderByCreatedAtAsc(sessionId);

            // 3. 保存用户消息到数据库
            saveMessageToDatabase(session, "user", userMessage);

            // 4. 构建带历史上下文的 messages 数组（排除刚保存的当前消息）
            List<Map<String, String>> messages = buildMessagesWithHistory(historyBeforeCurrent, userMessage);

            // 5. 调用 Ollama API
            String aiResponse = callOllamaApi(messages);

            // 6. 保存AI回复到数据库
            saveMessageToDatabase(session, "assistant", aiResponse);

            // 7. 清理过旧的消息
            cleanupOldMessages(sessionId);

            return aiResponse;

        } catch (Exception e) {
            e.printStackTrace();
            return "Error: " + e.getMessage();
        }
    }

    /**
     * 获取或创建会话
     */
    private ConversationSession getOrCreateSession(String sessionId, String firstMessage) {
        return sessionRepository.findBySessionId(sessionId)
                .orElseGet(() -> {
                    ConversationSession newSession = new ConversationSession();
                    newSession.setSessionId(sessionId);
                    // 用第一条消息的前30个字符作为标题
                    String title = firstMessage.length() > 30 ?
                            firstMessage.substring(0, 30) + "..." : firstMessage;
                    newSession.setTitle(title);
                    return sessionRepository.save(newSession);
                });
    }

    /**
     * 保存消息到数据库
     */
    private void saveMessageToDatabase(ConversationSession session, String role, String content) {
        ChatMessageEntity message = new ChatMessageEntity();
        message.setSession(session);
        message.setRole(role);
        message.setContent(content);
        messageRepository.save(message);
    }

    /**
     * 构建符合 Ollama /api/chat 接口格式的 messages 数组
     */
    private List<Map<String, String>> buildMessagesWithHistory(
            List<ChatMessageEntity> historyBeforeCurrent,
            String currentUserMessage) {

        List<Map<String, String>> messages = new ArrayList<>();

        // 添加系统提示
        Map<String, String> systemMessage = new HashMap<>();
        systemMessage.put("role", "system");
        systemMessage.put("content", "你是一个智能AI助手，请根据对话历史来回复，保持上下文的一致性。");
        messages.add(systemMessage);

        // 添加历史消息
        for (ChatMessageEntity msg : historyBeforeCurrent) {
            Map<String, String> historyMsg = new HashMap<>();
            historyMsg.put("role", msg.getRole());
            historyMsg.put("content", msg.getContent());
            messages.add(historyMsg);
        }

        // 添加当前用户消息
        Map<String, String> currentMessageMap = new HashMap<>();
        currentMessageMap.put("role", "user");
        currentMessageMap.put("content", currentUserMessage);
        messages.add(currentMessageMap);

        return messages;
    }

    /**
     * 调用 Ollama API
     */
    private String callOllamaApi(List<Map<String, String>> messages) throws Exception {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", chatModelName);
        requestBody.put("stream", false);
        requestBody.put("messages", messages);

        Mono<String> response = webClient.post()
                .uri("/api/chat")
                .header("Content-Type", "application/json")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(String.class);

        String responseBody = response.block();
        Map<String, Object> responseMap = objectMapper.readValue(responseBody, Map.class);

        @SuppressWarnings("unchecked")
        Map<String, Object> messageObj = (Map<String, Object>) responseMap.get("message");
        return (String) messageObj.get("content");
    }

    /**
     * 清理超出数量限制的旧消息
     */
    private void cleanupOldMessages(String sessionId) {
        List<ChatMessageEntity> allMessages = messageRepository
                .findBySession_SessionIdOrderByCreatedAtAsc(sessionId);

        if (allMessages.size() > MAX_HISTORY_MESSAGES) {
            int messagesToDelete = allMessages.size() - MAX_HISTORY_MESSAGES;
            List<Long> idsToDelete = allMessages.stream()
                    .limit(messagesToDelete)
                    .map(ChatMessageEntity::getId)
                    .collect(Collectors.toList());

            if (!idsToDelete.isEmpty()) {
                messageRepository.deleteAllById(idsToDelete);
            }
        }
    }

    /**
     * 简单的对话方法（无记忆功能）
     */
    public String chatSimple(String message) {
        try {
            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("model", chatModelName);
            requestBody.put("stream", false);

            List<Map<String, String>> messages = new ArrayList<>();
            Map<String, String> userMessage = new HashMap<>();
            userMessage.put("role", "user");
            userMessage.put("content", message);
            messages.add(userMessage);

            requestBody.put("messages", messages);

            Mono<String> response = webClient.post()
                    .uri("/api/chat")
                    .header("Content-Type", "application/json")
                    .bodyValue(requestBody)
                    .retrieve()
                    .bodyToMono(String.class);

            String responseBody = response.block();
            Map<String, Object> responseMap = objectMapper.readValue(responseBody, Map.class);

            @SuppressWarnings("unchecked")
            Map<String, Object> messageObj = (Map<String, Object>) responseMap.get("message");
            return (String) messageObj.get("content");

        } catch (Exception e) {
            e.printStackTrace();
            return "Error: " + e.getMessage();
        }
    }

    /**
     * 获取会话历史（从数据库）
     */
    public List<ChatMessage> getConversationHistory(String sessionId) {
        return messageRepository.findBySession_SessionIdOrderByCreatedAtAsc(sessionId)
                .stream()
                .map(entity -> new ChatMessage(entity.getRole(), entity.getContent()))
                .collect(Collectors.toList());
    }

    /**
     * 清空会话记忆（从数据库删除）
     */
    public void clearMemory(String sessionId) {
        messageRepository.deleteBySession_SessionId(sessionId);
        sessionRepository.deleteBySessionId(sessionId);
    }

    /**
     * 获取所有活跃会话（从数据库查询）
     */
    public Set<String> getActiveSessions() {
        return sessionRepository.findAll().stream()
                .map(ConversationSession::getSessionId)
                .collect(Collectors.toSet());
    }

    /**
     * 获取已安装的模型列表
     */
    public List<String> listModels() {
        try {
            Mono<String> response = webClient.get()
                    .uri("/api/tags")
                    .retrieve()
                    .bodyToMono(String.class);

            String responseBody = response.block();
            Map<String, Object> responseMap = objectMapper.readValue(responseBody, Map.class);

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> models = (List<Map<String, Object>>) responseMap.get("models");

            return models.stream()
                    .map(model -> (String) model.get("name"))
                    .toList();

        } catch (Exception e) {
            e.printStackTrace();
            return List.of("Error: " + e.getMessage());
        }
    }

    /**
     * 内部类：表示一条消息（用于API返回）
     */
    public static class ChatMessage {
        private final String role;
        private final String content;
        private final long timestamp;

        public ChatMessage(String role, String content) {
            this.role = role;
            this.content = content;
            this.timestamp = System.currentTimeMillis();
        }

        public String getRole() {
            return role;
        }

        public String getContent() {
            return content;
        }

        public long getTimestamp() {
            return timestamp;
        }
    }
}