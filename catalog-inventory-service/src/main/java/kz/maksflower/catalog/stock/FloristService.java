package kz.maksflower.catalog.stock;

import java.util.List;
import java.util.UUID;
import kz.maksflower.catalog.catalog.CatalogCache;
import kz.maksflower.common.messaging.Topics;
import kz.maksflower.common.outbox.OutboxWriter;
import kz.maksflower.common.web.ApiException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class FloristService {
    private final StockRepository stock;
    private final BouquetRepository bouquets;
    private final CatalogCache cache;
    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final OutboxWriter outbox;

    FloristService(
            StockRepository stock,
            BouquetRepository bouquets,
            CatalogCache cache,
            TransactionTemplate tx,
            JdbcClient jdbc,
            OutboxWriter outbox) {
        this.stock = stock;
        this.bouquets = bouquets;
        this.cache = cache;
        this.tx = tx;
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    record StockRow(
            UUID bouquetId,
            String slug,
            String name,
            long priceKzt,
            long version,
            int available,
            int reserved,
            int sold,
            int supplied) {}

    private static final String SELECT = """
            SELECT b.id AS bouquet_id, b.slug, b.name, b.price_kzt, b.version, s.available, s.reserved, s.sold, s.supplied
            FROM bouquets b JOIN stock s ON s.bouquet_id = b.id
            """;

    List<StockRow> list() {
        return jdbc.sql(SELECT + " WHERE NOT b.lab ORDER BY b.name")
                .query(StockRow.class)
                .list();
    }

    StockRow restock(UUID id, int quantity) {
        if (!stock.supply(id, quantity)) {
            throw ApiException.notFound("Букет не найден");
        }
        cache.evictAll();
        return row(id);
    }

    StockRow edit(UUID id, long priceKzt, String description, long expectedVersion) {
        try {
            tx.executeWithoutResult(status -> {
                Bouquet bouquet = bouquets.findById(id).orElseThrow(() -> ApiException.notFound("Букет не найден"));
                if (bouquet.version() != expectedVersion) {
                    throw stale();
                }
                bouquet.changePrice(priceKzt);
                if (description != null) {
                    bouquet.describe(description);
                }
                outbox.publish(Topics.CATALOG_EVENTS, id, bouquet.changedEvent());
            });
        } catch (OptimisticLockingFailureException e) {
            throw stale();
        }
        cache.evictAll(); // Строго после коммита: иначе в кэш вернётся старая цена
        return row(id);
    }

    private StockRow row(UUID id) {
        return jdbc.sql(SELECT + " WHERE b.id = :id")
                .param("id", id)
                .query(StockRow.class)
                .single();
    }

    private static ApiException stale() {
        return ApiException.conflict("stale-version", "Цену уже изменил кто-то другой. Обновите страницу");
    }
}
