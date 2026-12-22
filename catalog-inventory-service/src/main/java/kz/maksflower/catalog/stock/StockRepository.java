package kz.maksflower.catalog.stock;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Единственное место, где меняется остаток. Каждое изменение — один UPDATE, без чтения в память. */
@Repository
class StockRepository {
    private final JdbcClient jdbc;

    StockRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record Reservation(UUID bouquetId, int quantity) {}

    record Product(String name, long priceKzt) {}

    /** @return false, если команда по этому заказу уже обработана */
    boolean registerReservation(UUID orderId, UUID bouquetId, int quantity) {
        return jdbc.sql("""
                                INSERT INTO reservations (order_id, bouquet_id, quantity, status)
                                VALUES (:orderId, :bouquetId, :quantity, 'RESERVED')
                                ON CONFLICT (order_id) DO NOTHING
                                """)
                        .param("orderId", orderId)
                        .param("bouquetId", bouquetId)
                        .param("quantity", quantity)
                        .update()
                == 1;
    }

    /**
     * Защита от overselling. Параллельный UPDATE той же строки ждёт первого, после чего Postgres заново проверяет WHERE на
     * новой версии строки — продать больше, чем есть, нельзя.
     */
    boolean take(UUID bouquetId, int quantity) {
        return jdbc.sql("""
                                UPDATE stock SET available = available - :q, reserved = reserved + :q
                                WHERE bouquet_id = :id AND available >= :q
                                """).param("q", quantity).param("id", bouquetId).update() == 1;
    }

    /** Отказ тоже запоминаем: повтор команды после пополнения не должен забронировать букет отменённому заказу. */
    void markRejected(UUID orderId) {
        jdbc.sql("UPDATE reservations SET status = 'REJECTED', updated_at = now() WHERE order_id = :id")
                .param("id", orderId)
                .update();
    }

    /** Закрывает активную бронь. Пусто — брони нет или она уже закрыта. */
    Optional<Reservation> close(UUID orderId, String newStatus) {
        return jdbc.sql("""
                        UPDATE reservations SET status = :status, updated_at = now()
                        WHERE order_id = :id AND status = 'RESERVED'
                        RETURNING bouquet_id, quantity
                        """)
                .param("status", newStatus)
                .param("id", orderId)
                .query(Reservation.class)
                .optional();
    }

    void sell(Reservation r) {
        change("UPDATE stock SET reserved = reserved - :q, sold = sold + :q WHERE bouquet_id = :id", r);
    }

    void giveBack(Reservation r) {
        change("UPDATE stock SET reserved = reserved - :q, available = available + :q WHERE bouquet_id = :id", r);
    }

    boolean supply(UUID bouquetId, int quantity) {
        return jdbc.sql("UPDATE stock SET available = available + :q, supplied = supplied + :q WHERE bouquet_id = :id")
                        .param("q", quantity)
                        .param("id", bouquetId)
                        .update()
                == 1;
    }

    Optional<Product> product(UUID bouquetId) {
        return jdbc.sql("SELECT name, price_kzt FROM bouquets WHERE id = :id")
                .param("id", bouquetId)
                .query(Product.class)
                .optional();
    }

    private void change(String sql, Reservation r) {
        jdbc.sql(sql).param("q", r.quantity()).param("id", r.bouquetId()).update();
    }
}
