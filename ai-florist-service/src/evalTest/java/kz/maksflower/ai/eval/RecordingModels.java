package kz.maksflower.ai.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.config.BeanPostProcessor;

/** Записывает, какие инструменты и с какими параметрами просила модель. */
class RecordingModels implements BeanPostProcessor {
    record ToolCall(String name, JsonNode args) {}

    static final List<ToolCall> CALLS = new ArrayList<>();
    private final ObjectMapper json = new ObjectMapper();

    @Override
    public Object postProcessAfterInitialization(Object bean, String name) {
        return bean instanceof ChatModel model ? new Recording(model) : bean;
    }

    private class Recording implements ChatModel {
        private final ChatModel model;

        Recording(ChatModel model) {
            this.model = model;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            ChatResponse response = model.call(prompt);
            response.getResults().forEach(g -> g.getOutput()
                    .getToolCalls()
                    .forEach(c -> CALLS.add(new ToolCall(c.name(), read(c.arguments())))));
            return response;
        }

        @Override
        public ChatOptions getDefaultOptions() {
            return model.getDefaultOptions();
        }
    }

    private JsonNode read(String args) {
        try {
            return json.readTree(args == null || args.isBlank() ? "{}" : args);
        } catch (Exception e) {
            return json.createObjectNode();
        }
    }
}
