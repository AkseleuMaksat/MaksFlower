package kz.maksflower.order;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface OrderRepository extends JpaRepository<Order, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> lock(UUID id);

    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    List<Order> findTop20ByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    /** SKIP LOCKED: несколько экземпляров сервиса берут разные заказы и не ждут друг друга. */
    @Query(value = """
                    SELECT * FROM orders
                    WHERE status = 'RESERVED' AND cancel_requested_at IS NULL AND reserved_until < now()
                    ORDER BY reserved_until LIMIT 200 FOR UPDATE SKIP LOCKED
                    """, nativeQuery = true)
    List<Order> lockExpired();
}
