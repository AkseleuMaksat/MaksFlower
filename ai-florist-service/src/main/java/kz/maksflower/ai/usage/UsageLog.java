package kz.maksflower.ai.usage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import kz.maksflower.ai.AiProperties;
import kz.maksflower.ai.chat.Turn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Одна строка и набор метрик на каждое обращение к модели. */
@Component
public class UsageLog {
    private static final Logger log = LoggerFactory.getLogger(UsageLog.class);

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final MeterRegistry metrics;
    private final AiProperties properties;

    UsageLog(JdbcClient jdbc, ObjectMapper json, MeterRegistry metrics, AiProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.metrics = metrics;
        this.properties = properties;
    }

    public record Call(
            String model,
            long promptTokens,
            long completionTokens,
            Duration latency,
            List<String> tools,
            String error) {}

    public void record(Turn turn, Call call) {
        String status = call.error() == null ? "OK" : "ERROR";
        BigDecimal cost = properties.tariff().cost(call.promptTokens(), call.completionTokens());
        metrics.counter("ai.tokens", "model", call.model(), "type", "prompt").increment(call.promptTokens());
        metrics.counter("ai.tokens", "model", call.model(), "type", "completion")
                .increment(call.completionTokens());
        metrics.counter("ai.cost.usd", "model", call.model()).increment(cost.doubleValue());
        metrics.timer("ai.llm.latency", "model", call.model(), "status", status).record(call.latency());
        try {
            jdbc.sql("""
                            INSERT INTO ai_usage_logs (request_id, session_id, model, prompt_tokens, completion_tokens,
                                total_tokens, estimated_cost_usd, latency_ms, tools_called, rag_chunks_used, status,
                                error_message)
                            VALUES (:request, :session, :model, :prompt, :completion, :total, :cost, :latency,
                                :tools::jsonb, :chunks, :status, :error)
                            """)
                    .param("request", turn.requestId())
                    .param("session", turn.conversationId())
                    .param("model", call.model())
                    .param("prompt", call.promptTokens())
                    .param("completion", call.completionTokens())
                    .param("total", call.promptTokens() + call.completionTokens())
                    .param("cost", cost)
                    .param("latency", call.latency().toMillis())
                    .param("tools", json.writeValueAsString(call.tools()))
                    .param("chunks", turn.ragChunks())
                    .param("status", status)
                    .param("error", shorten(call.error()))
                    .update();
        } catch (JsonProcessingException | RuntimeException e) {
            // Учёт не важнее покупателя: ответ он всё равно получит
            log.error("Cannot save AI usage", e);
        }
    }

    private static String shorten(String text) {
        return text == null || text.length() <= 500 ? text : text.substring(0, 500);
    }
}
