package kz.maksflower.payment;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PaymentRepository {
    record Payment(
            UUID id,
            UUID orderId,
            UUID customerId,
            long amountKzt,
            PaymentStatus status,
            boolean cancelRequested,
            boolean leased) {}

    record StoredRequest(String requestHash, String response, boolean leased) {}

    private static final String SELECT = """
            SELECT id, order_id, customer_id, amount_kzt, status, cancel_requested,
                   coalesce(lease_until > clock_timestamp(), false) AS leased
            FROM payments
            """;

    private final JdbcClient jdbc;

    PaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false, если платёж по заказу уже есть */
    boolean create(UUID orderId, UUID customerId, long amountKzt, PaymentStatus status) {
        return jdbc.sql("""
                                INSERT INTO payments (id, order_id, customer_id, amount_kzt, status)
                                VALUES (:id, :orderId, :customerId, :amount, :status) ON CONFLICT (order_id) DO NOTHING
                                """)
                        .param("id", UUID.randomUUID())
                        .param("orderId", orderId)
                        .param("customerId", customerId)
                        .param("amount", amountKzt)
                        .param("status", status.name())
                        .update()
                == 1;
    }

    Optional<Payment> lockByOrder(UUID orderId) {
        return jdbc.sql(SELECT + " WHERE order_id = :id FOR UPDATE")
                .param("id", orderId)
                .query(Payment.class)
                .optional();
    }

    Optional<Payment> findByOrder(UUID orderId) {
        return jdbc.sql(SELECT + " WHERE order_id = :id")
                .param("id", orderId)
                .query(Payment.class)
                .optional();
    }

    void startProcessing(UUID id, Duration lease) {
        jdbc.sql("""
                        UPDATE payments SET status = 'PROCESSING', updated_at = now(),
                               lease_until = clock_timestamp() + make_interval(secs => :lease) WHERE id = :id
                        """).param("lease", lease.toSeconds()).param("id", id).update();
    }

    void finish(UUID id, PaymentStatus status, String bankReference, String failureReason) {
        jdbc.sql("""
                        UPDATE payments SET status = :status, bank_reference = :reference, failure_reason = :reason,
                               lease_until = NULL, updated_at = now() WHERE id = :id
                        """)
                .param("status", status.name())
                .param("reference", bankReference)
                .param("reason", failureReason)
                .param("id", id)
                .update();
    }

    void releaseLease(UUID id) {
        jdbc.sql("UPDATE payments SET lease_until = NULL WHERE id = :id")
                .param("id", id)
                .update();
    }

    void requestCancel(UUID id) {
        jdbc.sql("UPDATE payments SET cancel_requested = true, updated_at = now() WHERE id = :id")
                .param("id", id)
                .update();
    }

    List<UUID> ordersToVoid() {
        return jdbc.sql("""
                        SELECT order_id FROM payments
                        WHERE status = 'PROCESSING' AND cancel_requested
                          AND (lease_until IS NULL OR lease_until < clock_timestamp())
                        ORDER BY updated_at LIMIT 50
                        """).query(UUID.class).list();
    }

    /** @return true, если ключ новый. Параллельный запрос с тем же ключом ждёт здесь фиксации первого. */
    boolean claimKey(UUID customerId, String key, String hash, Duration lease) {
        return jdbc.sql("""
                                INSERT INTO idempotency_keys (customer_id, key, request_hash, lease_until)
                                VALUES (:customer, :key, :hash, clock_timestamp() + make_interval(secs => :lease))
                                ON CONFLICT DO NOTHING
                                """)
                        .param("customer", customerId)
                        .param("key", key)
                        .param("hash", hash)
                        .param("lease", lease.toSeconds())
                        .update()
                == 1;
    }

    StoredRequest lockKey(UUID customerId, String key) {
        return jdbc.sql("""
                        SELECT request_hash, response, lease_until > clock_timestamp() AS leased
                        FROM idempotency_keys WHERE customer_id = :customer AND key = :key FOR UPDATE
                        """)
                .param("customer", customerId)
                .param("key", key)
                .query(StoredRequest.class)
                .single();
    }

    void extendKey(UUID customerId, String key, Duration lease) {
        jdbc.sql("""
                        UPDATE idempotency_keys SET lease_until = clock_timestamp() + make_interval(secs => :lease)
                        WHERE customer_id = :customer AND key = :key
                        """)
                .param("lease", lease.toSeconds())
                .param("customer", customerId)
                .param("key", key)
                .update();
    }

    void saveResponse(UUID customerId, String key, String response) {
        jdbc.sql("UPDATE idempotency_keys SET response = :response WHERE customer_id = :customer AND key = :key")
                .param("response", response)
                .param("customer", customerId)
                .param("key", key)
                .update();
    }

    int bankCharges(UUID paymentId) {
        return jdbc.sql("SELECT count(*) FROM bank_ledger WHERE charge_key = :id AND outcome = 'CAPTURED'")
                .param("id", paymentId)
                .query(Integer.class)
                .single();
    }
}
