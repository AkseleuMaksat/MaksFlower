package kz.maksflower.ai.usage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import kz.maksflower.ai.AiProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Данные вкладки «AI & Tokens». Текстов сообщений и номеров сессий здесь нет: вкладку видит любой посетитель. */
@RestController
@RequestMapping("/api/v1/ai/metrics")
class MetricsController {
    record ToolUsage(String name, long calls) {}

    record Recent(
            UUID requestId,
            Instant createdAt,
            String model,
            int promptTokens,
            int completionTokens,
            BigDecimal estimatedCostUsd,
            long latencyMs,
            List<String> toolsCalled,
            int ragChunksUsed,
            String status) {}

    record Summary(
            String provider,
            String model,
            String tariff,
            long requests,
            long llmCalls,
            long promptTokens,
            long completionTokens,
            long totalTokens,
            BigDecimal estimatedCostUsd,
            long errors,
            long avgLatencyMs,
            long p95LatencyMs,
            JsonNode evals,
            List<ToolUsage> topTools,
            List<Recent> recent) {}

    private record Totals(
            long requests,
            long calls,
            long prompt,
            long completion,
            BigDecimal cost,
            long errors,
            long avgLatency,
            long p95Latency) {}

    private final JdbcClient jdbc;
    private final AiProperties properties;
    private final JsonNode evals;

    MetricsController(
            JdbcClient jdbc,
            AiProperties properties,
            ObjectMapper json,
            @Value("classpath:eval-summary.json") Resource evals)
            throws IOException {
        this.jdbc = jdbc;
        this.properties = properties;
        this.evals = json.readTree(evals.getContentAsByteArray());
    }

    @GetMapping("/summary")
    Summary summary() {
        Totals t = jdbc.sql("""
                        SELECT count(DISTINCT request_id) AS requests, count(*) AS calls, coalesce(sum(prompt_tokens), 0) AS prompt,
                            coalesce(sum(completion_tokens), 0) AS completion,
                            coalesce(sum(estimated_cost_usd), 0) AS cost,
                            count(*) FILTER (WHERE status = 'ERROR') AS errors,
                            coalesce(round(avg(latency_ms)), 0)::bigint AS avg_latency,
                            coalesce(percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms), 0)::bigint AS p95_latency
                        FROM ai_usage_logs
                        """).query(Totals.class).single();
        List<ToolUsage> tools = jdbc.sql("""
                        SELECT tool AS name, count(*) AS calls
                        FROM ai_usage_logs, jsonb_array_elements_text(tools_called) AS tool
                        GROUP BY tool ORDER BY calls DESC, tool LIMIT 10
                        """).query(ToolUsage.class).list();
        List<Recent> recent = jdbc.sql("""
                        SELECT request_id, created_at, model, prompt_tokens, completion_tokens, estimated_cost_usd,
                            latency_ms, rag_chunks_used, status,
                            (SELECT coalesce(string_agg(x, ','), '') FROM jsonb_array_elements_text(tools_called) x) AS tools
                        FROM ai_usage_logs ORDER BY created_at DESC, id DESC LIMIT 30
                        """)
                .query((rs, i) -> new Recent(
                        rs.getObject("request_id", UUID.class),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getString("model"),
                        rs.getInt("prompt_tokens"),
                        rs.getInt("completion_tokens"),
                        rs.getBigDecimal("estimated_cost_usd"),
                        rs.getLong("latency_ms"),
                        Arrays.stream(rs.getString("tools").split(","))
                                .filter(s -> !s.isEmpty())
                                .toList(),
                        rs.getInt("rag_chunks_used"),
                        rs.getString("status")))
                .list();
        return new Summary(
                properties.provider(),
                recent.isEmpty() ? null : recent.getFirst().model(),
                properties.tariff().name(),
                t.requests(),
                t.calls(),
                t.prompt(),
                t.completion(),
                t.prompt() + t.completion(),
                t.cost(),
                t.errors(),
                t.avgLatency(),
                t.p95Latency(),
                evals,
                tools,
                recent);
    }
}
