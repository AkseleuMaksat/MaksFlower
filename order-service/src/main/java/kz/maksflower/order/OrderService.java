package kz.maksflower.order;

import java.util.List;
import java.util.UUID;
import kz.maksflower.common.messaging.InventoryCommand.ReserveStock;
import kz.maksflower.common.messaging.Topics;
import kz.maksflower.common.outbox.OutboxWriter;
import kz.maksflower.common.web.ApiException;
import kz.maksflower.common.web.IdempotencyKeys;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class OrderService {
    private final OrderRepository orders;
    private final OrderJournal journal;
    private final OutboxWriter outbox;
    private final OrderSaga saga;
    private final TransactionTemplate tx;

    OrderService(
            OrderRepository orders, OrderJournal journal, OutboxWriter outbox, OrderSaga saga, TransactionTemplate tx) {
        this.orders = orders;
        this.journal = journal;
        this.outbox = outbox;
        this.saga = saga;
        this.tx = tx;
    }

    /** Повтор с тем же ключом возвращает уже созданный заказ, даже если два запроса пришли одновременно. */
    OrderView create(UUID customerId, String key, CreateOrderRequest request) {
        String hash = IdempotencyKeys.fingerprint(request);
        try {
            return tx.execute(status -> {
                var existing = orders.findByCustomerIdAndIdempotencyKey(customerId, key);
                return existing.isPresent()
                        ? replay(existing.get(), hash)
                        : place(new Order(customerId, key, hash, request));
            });
        } catch (DataIntegrityViolationException e) {
            var winner = orders.findByCustomerIdAndIdempotencyKey(customerId, key);
            if (winner.isEmpty()) {
                throw e;
            }
            return replay(winner.get(), hash);
        }
    }

    private OrderView place(Order order) {
        orders.saveAndFlush(order);
        journal.record(order);
        // Ключ — букет, а не заказ: команды по одному букету попадут в одну партицию
        outbox.publish(
                Topics.INVENTORY_COMMANDS,
                order.bouquetId(),
                new ReserveStock(order.id(), order.bouquetId(), order.quantity()));
        return OrderView.of(order, List.of(new OrderJournal.Entry(order.status(), order.createdAt(), null)));
    }

    private OrderView replay(Order order, String hash) {
        if (!order.requestHash().equals(hash)) {
            throw IdempotencyKeys.reused();
        }
        return withHistory(order);
    }

    @Transactional(readOnly = true)
    public OrderView get(UUID customerId, UUID orderId) {
        return withHistory(owned(orders.findById(orderId), customerId));
    }

    @Transactional(readOnly = true)
    public List<OrderView> list(UUID customerId) {
        return orders.findTop20ByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(o -> OrderView.of(o, List.of()))
                .toList();
    }

    @Transactional
    public OrderView cancel(UUID customerId, UUID orderId) {
        Order order = owned(orders.lock(orderId), customerId);
        if (order.status() != OrderStatus.RESERVED) {
            throw ApiException.conflict("not-cancellable", "Отменить можно только забронированный заказ");
        }
        if (!order.cancelRequested()) {
            saga.requestCancel(order, CancelReason.CUSTOMER);
        }
        return withHistory(order);
    }

    private static Order owned(java.util.Optional<Order> order, UUID customerId) {
        return order.filter(o -> o.customerId().equals(customerId))
                .orElseThrow(() -> ApiException.notFound("Заказ не найден"));
    }

    private OrderView withHistory(Order order) {
        return OrderView.of(order, journal.of(order.id()));
    }
}
