package kz.maksflower.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("maksflower.ai")
public record AiProperties(
        String provider,
        String catalogUrl,
        String orderUrl,
        int maxConcurrentChats,
        int maxLlmCalls,
        int memoryMessages,
        Duration syncInterval,
        Rag rag,
        Tariff tariff) {

    public record Rag(int topK, Map<String, Double> thresholds) {}

    public record Tariff(String name, BigDecimal inputUsdPerMillion, BigDecimal outputUsdPerMillion) {
        private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

        public BigDecimal cost(long promptTokens, long completionTokens) {
            return inputUsdPerMillion
                    .multiply(BigDecimal.valueOf(promptTokens))
                    .add(outputUsdPerMillion.multiply(BigDecimal.valueOf(completionTokens)))
                    .divide(MILLION, 8, RoundingMode.HALF_UP);
        }
    }

    public double similarityThreshold() {
        return rag.thresholds().getOrDefault(provider, 0.3);
    }
}
