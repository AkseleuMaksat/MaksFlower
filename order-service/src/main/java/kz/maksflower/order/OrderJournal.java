package kz.maksflower.order;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** История статусов: её видит покупатель, по ней же считаются метрики. */
@Component
class OrderJournal {
    private final JdbcClient jdbc;
    private final MeterRegistry metrics;

    OrderJournal(JdbcClient jdbc, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.metrics = metrics;
    }

    record Entry(OrderStatus status, Instant at, CancelReason reason) {}

    /** Вызывать после сохранения заказа: на него ссылается внешний ключ. */
    void record(Order order) {
        String reason =
                order.status() == OrderStatus.CANCELLED ? order.cancelReason().name() : null;
        jdbc.sql("INSERT INTO order_status_history (order_id, status, reason) VALUES (:id, :status, :reason)")
                .param("id", order.id())
                .param("status", order.status().name())
                .param("reason", reason)
                .update();
        metrics.counter(
                        "maksflower.orders.transitions",
                        "status",
                        order.status().name())
                .increment();
    }

    List<Entry> of(UUID orderId) {
        return jdbc.sql("SELECT status, at, reason FROM order_status_history WHERE order_id = :id ORDER BY id")
                .param("id", orderId)
                .query((rs, n) -> new Entry(
                        OrderStatus.valueOf(rs.getString("status")),
                        rs.getObject("at", OffsetDateTime.class).toInstant(),
                        rs.getString("reason") == null ? null : CancelReason.valueOf(rs.getString("reason"))))
                .list();
    }
}
