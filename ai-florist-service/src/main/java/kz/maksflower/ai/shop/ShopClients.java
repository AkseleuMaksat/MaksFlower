package kz.maksflower.ai.shop;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.time.Duration;
import java.util.function.Supplier;
import kz.maksflower.ai.AiProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Каждый вызов: таймаут 3 с внутри, предохранитель вокруг него, повтор снаружи. */
@Configuration
class ShopClients {

    @Bean
    CatalogClient catalogClient(
            RestClient.Builder http, AiProperties p, CircuitBreakerRegistry breakers, RetryRegistry retries) {
        return new CatalogClient(
                client(http, p.catalogUrl()), new Guard(breakers.circuitBreaker("catalog"), retries.retry("catalog")));
    }

    @Bean
    OrderClient orderClient(
            RestClient.Builder http, AiProperties p, CircuitBreakerRegistry breakers, RetryRegistry retries) {
        return new OrderClient(
                client(http, p.orderUrl()), new Guard(breakers.circuitBreaker("orders"), retries.retry("orders")));
    }

    private static RestClient client(RestClient.Builder builder, String baseUrl) {
        var factory = new JdkClientHttpRequestFactory(java.net.http.HttpClient.newBuilder()
                .version(java.net.http.HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(1))
                .build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        return builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }

    record Guard(CircuitBreaker breaker, Retry retry) {
        <T> T call(Supplier<T> request) {
            return Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(breaker, request))
                    .get();
        }
    }
}
