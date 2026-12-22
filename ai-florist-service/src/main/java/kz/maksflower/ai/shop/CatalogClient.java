package kz.maksflower.ai.shop;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

public class CatalogClient {
    public record Bouquet(
            UUID id, String slug, String name, String description, String category, long priceKzt, int available) {}

    private final RestClient http;
    private final ShopClients.Guard guard;

    CatalogClient(RestClient http, ShopClients.Guard guard) {
        this.http = http;
        this.guard = guard;
    }

    public List<Bouquet> all() {
        return guard.call(() ->
                http.get().uri("/api/bouquets").retrieve().body(new ParameterizedTypeReference<List<Bouquet>>() {}));
    }

    public Optional<Bouquet> find(UUID id) {
        try {
            return Optional.ofNullable(guard.call(
                    () -> http.get().uri("/api/bouquets/{id}", id).retrieve().body(Bouquet.class)));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }
}
