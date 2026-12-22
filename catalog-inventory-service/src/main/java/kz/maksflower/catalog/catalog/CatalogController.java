package kz.maksflower.catalog.catalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import kz.maksflower.common.web.ApiException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/bouquets", produces = MediaType.APPLICATION_JSON_VALUE)
class CatalogController {
    private static final String SELECT = """
            SELECT b.id, b.slug, b.name, b.description, b.category, b.price_kzt, s.available,
                b.composition, b.occasions
            FROM bouquets b JOIN stock s ON s.bouquet_id = b.id
            """;

    private final JdbcClient jdbc;
    private final CatalogCache cache;
    private final ObjectMapper json;

    CatalogController(JdbcClient jdbc, CatalogCache cache, ObjectMapper json) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.json = json;
    }

    record BouquetView(
            UUID id,
            String slug,
            String name,
            String description,
            Category category,
            long priceKzt,
            int available,
            String composition,
            List<String> occasions) {}

    @GetMapping
    ResponseEntity<String> list(@RequestParam(required = false) Category category) {
        return respond(cache.get("list:" + (category == null ? "ALL" : category), () -> {
            String filter = " WHERE NOT b.lab" + (category == null ? "" : " AND b.category = :category");
            var query = jdbc.sql(SELECT + filter + " ORDER BY b.name");
            if (category != null) {
                query = query.param("category", category.name());
            }
            return toJson(query.query(BouquetView.class).list());
        }));
    }

    @GetMapping("/{id}")
    ResponseEntity<String> one(@PathVariable UUID id) {
        return respond(cache.get(
                "one:" + id,
                () -> toJson(jdbc.sql(SELECT + " WHERE b.id = :id")
                        .param("id", id)
                        .query(BouquetView.class)
                        .optional()
                        .orElseThrow(() -> ApiException.notFound("Букет не найден")))));
    }

    private static ResponseEntity<String> respond(CatalogCache.Cached cached) {
        return ResponseEntity.ok().header("X-Cache", cached.source().name()).body(cached.json());
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
