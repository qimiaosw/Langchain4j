package org.example.langchain4j;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class Langchain4jApplication {

    public static void main(String[] args) {
        SpringApplication.run(Langchain4jApplication.class, args);
        System.out.println("=== LangChain4j RAG系统启动成功 ===");
        System.out.println("✅ 使用 qwen3:8b 模型的客户端已就绪");
        System.out.println("✅ RAG（检索增强生成）功能已启用");
        System.out.println("");
        System.out.println("📋 API 端点:");
        System.out.println("💬 对话接口:");
        System.out.println("   POST http://localhost:8080/api/chat");
        System.out.println("   GET  http://localhost:8080/api/chat/models");
        System.out.println("");
        System.out.println("📚 RAG知识库接口:");
        System.out.println("   POST http://localhost:8080/api/rag/upload    (上传文档)");
        System.out.println("   POST http://localhost:8080/api/rag/query      (知识问答)");
        System.out.println("   GET  http://localhost:8080/api/rag/stats     (统计信息)");
        System.out.println("   POST http://localhost:8080/api/rag/clear      (清空知识库)");
        System.out.println("");
        System.out.println("🌐 Web界面:");
        System.out.println("   http://localhost:8080/         (对话界面)");

        System.out.println("");
        System.out.println("⚠️  使用前请确保:");
        System.out.println("   1. Ollama服务正在运行 (http://localhost:11434)");
        System.out.println("   2. 已安装 qwen3:8b 模型: ollama pull qwen3:8b");
        System.out.println("   3. 已安装嵌入模型: ollama pull nomic-embed-text");
    }
}