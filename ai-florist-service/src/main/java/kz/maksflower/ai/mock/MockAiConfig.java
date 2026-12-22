package kz.maksflower.ai.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "maksflower.ai.provider", havingValue = "mock")
class MockAiConfig {

    @Bean
    ChatModel mockChatModel(ObjectMapper json) {
        return new MockChatModel(json);
    }

    @Bean
    EmbeddingModel mockEmbeddingModel() {
        return new HashEmbeddingModel();
    }
}
