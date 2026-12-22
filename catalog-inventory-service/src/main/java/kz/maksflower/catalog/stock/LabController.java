package kz.maksflower.catalog.stock;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import kz.maksflower.common.web.ApiException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** «Тест 8 Марта»: копия букета с одной штукой. Дальше гонка идёт настоящим путём заказа. */
@RestController
@RequestMapping("/api/lab/race")
@ConditionalOnProperty(name = "maksflower.lab.enabled", havingValue = "true")
class LabController {
    private final JdbcClient jdbc;

    LabController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record StartRequest(@NotNull(message = "Выберите букет") UUID bouquetId) {}

    record Started(UUID bouquetId, String name, int available) {}

    record Outcome(UUID bouquetId, int available, int reserved, int sold, int supplied, int rejected) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Started start(@Valid @RequestBody StartRequest request) {
        UUID copy = UUID.randomUUID();
        String name = jdbc.sql("""
                        INSERT INTO bouquets (id, slug, name, description, category, price_kzt, composition, lab)
                        SELECT :copy, 'lab-' || :copy, name, description, category, price_kzt, composition, true
                        FROM bouquets WHERE id = :id AND NOT lab
                        RETURNING name
                        """)
                .param("copy", copy)
                .param("id", request.bouquetId())
                .query(String.class)
                .optional()
                .orElseThrow(() -> ApiException.notFound("Букет не найден"));
        jdbc.sql("INSERT INTO stock (bouquet_id, available, supplied) VALUES (:id, 1, 1)")
                .param("id", copy)
                .update();
        return new Started(copy, name, 1);
    }

    @GetMapping("/{id}")
    Outcome outcome(@PathVariable UUID id) {
        return jdbc.sql("""
                        SELECT s.bouquet_id, s.available, s.reserved, s.sold, s.supplied,
                            (SELECT count(*) FROM reservations r WHERE r.bouquet_id = s.bouquet_id AND r.status = 'REJECTED')
                                AS rejected
                        FROM stock s JOIN bouquets b ON b.id = s.bouquet_id AND b.lab WHERE s.bouquet_id = :id
                        """)
                .param("id", id)
                .query(Outcome.class)
                .optional()
                .orElseThrow(() -> ApiException.notFound("Тест не найден"));
    }
}
