package kz.maksflower.order;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;
import kz.maksflower.common.messaging.InventoryCommand.ConfirmStock;
import kz.maksflower.common.messaging.InventoryCommand.ReleaseStock;
import kz.maksflower.common.messaging.InventoryEvent.StockConfirmed;
import kz.maksflower.common.messaging.InventoryEvent.StockRejected;
import kz.maksflower.common.messaging.InventoryEvent.StockReserved;
import kz.maksflower.common.messaging.PaymentCommand.CancelPayment;
import kz.maksflower.common.messaging.PaymentCommand.RequestPayment;
import kz.maksflower.common.messaging.PaymentEvent.PaymentCancelled;
import kz.maksflower.common.messaging.PaymentEvent.PaymentCaptured;
import kz.maksflower.common.messaging.PaymentEvent.PaymentDeclined;
import kz.maksflower.common.messaging.Topics;
import kz.maksflower.common.outbox.OutboxWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Оркестратор саги: по событию меняет статус заказа и в той же транзакции отправляет следующую команду.
 *
 * <pre>
 * StockReserved    → RESERVED  → RequestPayment
 * StockRejected    → CANCELLED
 * PaymentCaptured  → PAID      → ConfirmStock
 * PaymentDeclined  → CANCELLED → ReleaseStock   (компенсация)
 * PaymentCancelled → CANCELLED → ReleaseStock   (компенсация)
 * StockConfirmed   → CONFIRMED
 * </pre>
 *
 * Срок брони и отмена покупателем сначала закрывают платёж. Букет возвращается в продажу, только когда платёжный сервис
 * подтвердил, что денег по заказу уже не спишут.
 */
@Component
class OrderSaga {
    private static final Logger log = LoggerFactory.getLogger(OrderSaga.class);

    private final OrderRepository orders;
    private final OrderJournal journal;
    private final OutboxWriter outbox;
    private final Duration reservationTtl;

    OrderSaga(
            OrderRepository orders,
            OrderJournal journal,
            OutboxWriter outbox,
            @Value("${maksflower.orders.reservation-ttl}") Duration reservationTtl) {
        this.orders = orders;
        this.journal = journal;
        this.outbox = outbox;
        this.reservationTtl = reservationTtl;
    }

    @Transactional
    public void on(StockReserved event) {
        advance(event.orderId(), OrderStatus.RESERVED, order -> {
            order.reserve(
                    event.bouquetName(), event.unitPriceKzt(), Instant.now().plus(reservationTtl));
            toPayments(order, new RequestPayment(order.id(), order.customerId(), order.totalKzt()));
        });
    }

    @Transactional
    public void on(StockRejected event) {
        advance(
                event.orderId(),
                OrderStatus.CANCELLED,
                order -> order.cancel(CancelReason.valueOf(event.reason().name())));
    }

    @Transactional
    public void on(PaymentCaptured event) {
        advance(event.orderId(), OrderStatus.PAID, order -> {
            order.pay();
            toInventory(order, new ConfirmStock(order.id(), order.bouquetId()));
        });
    }

    @Transactional
    public void on(PaymentDeclined event) {
        advance(event.orderId(), OrderStatus.CANCELLED, order -> compensate(order, CancelReason.PAYMENT_DECLINED));
    }

    @Transactional
    public void on(PaymentCancelled event) {
        advance(event.orderId(), OrderStatus.CANCELLED, order -> compensate(order, order.cancelReason()));
    }

    @Transactional
    public void on(StockConfirmed event) {
        advance(event.orderId(), OrderStatus.CONFIRMED, Order::confirm);
    }

    /** Вызывать внутри транзакции, удерживая блокировку заказа. */
    void requestCancel(Order order, CancelReason reason) {
        order.requestCancel(reason);
        toPayments(order, new CancelPayment(order.id(), order.customerId()));
    }

    @Scheduled(fixedDelayString = "${maksflower.orders.expiry-scan:1s}")
    @Transactional
    public void expireReservations() {
        var expired = orders.lockExpired();
        expired.forEach(order -> requestCancel(order, CancelReason.EXPIRED));
        if (!expired.isEmpty()) {
            log.info("Reservation expired for {} orders", expired.size());
        }
    }

    private void compensate(Order order, CancelReason reason) {
        order.cancel(reason);
        toInventory(order, new ReleaseStock(order.id(), order.bouquetId()));
    }

    /** Повтор события или событие не к месту — заказ уже ушёл дальше, ничего не делаем. */
    private void advance(UUID orderId, OrderStatus next, Consumer<Order> step) {
        Order order =
                orders.lock(orderId).orElseThrow(() -> new IllegalStateException("Event for unknown order " + orderId));
        if (!order.status().canBecome(next)) {
            log.info("Order {} is {}, event leading to {} ignored", orderId, order.status(), next);
            return;
        }
        step.accept(order);
        journal.record(order);
    }

    private void toInventory(Order order, Object command) {
        outbox.publish(Topics.INVENTORY_COMMANDS, order.bouquetId(), command);
    }

    private void toPayments(Order order, Object command) {
        outbox.publish(Topics.PAYMENT_COMMANDS, order.id(), command);
    }
}
