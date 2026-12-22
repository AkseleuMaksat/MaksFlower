package kz.maksflower.payment;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Повтор(Предохранитель(HTTP с таймаутом)). Повторять списание безопасно: банк узнаёт операцию по ключу. Каждая попытка
 * учитывается предохранителем, и когда банк лежит, запросы перестают ждать таймаут.
 */
@Component
public class BankClient {
    public enum Outcome {
        CAPTURED,
        DECLINED,
        VOIDED
    }

    public record Result(Outcome outcome, String reference) {}

    /** Исход неизвестен: деньги могли списаться. */
    public static class BankUnavailableException extends RuntimeException {
        BankUnavailableException(Throwable cause) {
            super(cause);
        }
    }

    private record ChargeRequest(UUID key, long amountKzt, String card) {}

    private final RestClient http;

    BankClient(
            RestClient.Builder builder,
            @Value("${maksflower.bank.url}") String url,
            @Value("${maksflower.bank.timeout}") Duration timeout) {
        // HTTP/1.1: иначе JDK-клиент пытается перейти на h2c в каждом новом соединении
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(500))
                .build());
        factory.setReadTimeout(timeout);
        this.http = builder.baseUrl(url).requestFactory(factory).build();
    }

    @Retry(name = "bank")
    @CircuitBreaker(name = "bank")
    public Result charge(UUID paymentId, long amountKzt, Card card) {
        return call(() -> http.post()
                .uri("/internal/bank/charges")
                .body(new ChargeRequest(paymentId, amountKzt, card.name()))
                .retrieve()
                .body(Result.class));
    }

    @CircuitBreaker(name = "bank")
    public Result voidCharge(UUID paymentId) {
        return call(() -> http.post()
                .uri("/internal/bank/charges/{id}/void", paymentId)
                .retrieve()
                .body(Result.class));
    }

    private static Result call(Supplier<Result> request) {
        try {
            return request.get();
        } catch (RestClientException e) {
            throw new BankUnavailableException(e);
        }
    }
}
