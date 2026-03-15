package com.directed_ai.lg_memory.config;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Wires LangChain4j OpenAI models as Spring beans.
 */
@Configuration
public class LangChain4jConfig {

    @Value("${openai.api-key}")
    private String apiKey;

    @Value("${openai.chat-model:gpt-4o}")
    private String chatModelName;

    @Value("${openai.fast-model:gpt-4o-mini}")
    private String fastModelName;

    @Value("${openai.embedding-model:text-embedding-3-small}")
    private String embeddingModelName;

    /** Primary (deep) chat model — used for deliberation, agent, finalize, and reflect nodes. */
    @Bean
    public ChatModel chatLanguageModel() {
        return OpenAiChatModel.builder()
                .apiKey(apiKey)
                .modelName(chatModelName)
                .temperature(0.2)
                .timeout(Duration.ofSeconds(60))
                .build();
    }

    /** Lightweight (fast) chat model — used when deliberation picks "fast" mode. */
    @Bean(name = "fastChatLanguageModel")
    public ChatModel fastChatLanguageModel() {
        return OpenAiChatModel.builder()
                .apiKey(apiKey)
                .modelName(fastModelName)
                .temperature(0.0)
                .timeout(Duration.ofSeconds(30))
                .build();
    }

    /** Embedding model for MemoryGraph similarity search. */
    @Bean
    public EmbeddingModel embeddingModel() {
        return OpenAiEmbeddingModel.builder()
                .apiKey(apiKey)
                .modelName(embeddingModelName)
                .build();
    }
}

