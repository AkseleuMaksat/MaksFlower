package kz.maksflower.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.memory.repository.jdbc.JdbcChatMemoryRepository;
import org.springframework.ai.chat.memory.repository.jdbc.PostgresChatMemoryRepositoryDialect;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.ollama.api.ThinkOption;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
class AiConfig {

    @Bean
    ChatMemory chatMemory(JdbcTemplate jdbc, AiProperties properties) {
        var repository = JdbcChatMemoryRepository.builder()
                .jdbcTemplate(jdbc)
                .dialect(new PostgresChatMemoryRepositoryDialect())
                .build();
        return MessageWindowChatMemory.builder()
                .chatMemoryRepository(repository)
                .maxMessages(properties.memoryMessages())
                .build();
    }

    @Bean
    ChatClient floristChatClient(ChatModel model) {
        var builder = ChatClient.builder(model);
        if (model.getDefaultOptions() instanceof OllamaChatOptions options) {
            // «Размышления» замедляют локальную модель в разы, а задачи здесь простые
            OllamaChatOptions quick = options.copy();
            quick.setThinkOption(ThinkOption.ThinkBoolean.DISABLED);
            builder.defaultOptions(quick);
        }
        return builder.build();
    }
}
