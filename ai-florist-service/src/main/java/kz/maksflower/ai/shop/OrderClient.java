package kz.maksflower.ai.shop;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.maksflower.common.web.IdempotencyKeys;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Ходит с токеном покупателя: чужой заказ не увидеть, даже если модель придумает его номер. */
public class OrderClient {
    public record NewOrder(
            UUID bouquetId,
            int quantity,
            String recipientName,
            String phone,
            String address,
            LocalDate deliveryDate,
            String cardMessage) {}

    public record Order(
            UUID id, String bouquetName, int quantity, Long totalKzt, String status, LocalDate deliveryDate) {}

    private final RestClient http;
    private final ShopClients.Guard guard;

    OrderClient(RestClient http, ShopClients.Guard guard) {
        this.http = http;
        this.guard = guard;
    }

    /** Повтор безопасен: order-service вернёт тот же заказ по тому же ключу. */
    public Order create(String token, String idempotencyKey, NewOrder order) {
        return guard.call(() -> http.post()
                .uri("/api/orders")
                .headers(h -> h.setBearerAuth(token))
                .header(IdempotencyKeys.HEADER, idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(order)
                .retrieve()
                .body(Order.class));
    }

    public Optional<Order> find(String token, UUID id) {
        try {
            return Optional.ofNullable(guard.call(() -> http.get()
                    .uri("/api/orders/{id}", id)
                    .headers(h -> h.setBearerAuth(token))
                    .retrieve()
                    .body(Order.class)));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    /** Новые первыми. */
    public List<Order> list(String token) {
        return guard.call(() -> http.get()
                .uri("/api/orders")
                .headers(h -> h.setBearerAuth(token))
                .retrieve()
                .body(new ParameterizedTypeReference<List<Order>>() {}));
    }
}
