package kz.maksflower.catalog.stock;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import kz.maksflower.common.messaging.InventoryCommand.ConfirmStock;
import kz.maksflower.common.messaging.InventoryCommand.ReleaseStock;
import kz.maksflower.common.messaging.InventoryCommand.ReserveStock;
import kz.maksflower.common.messaging.InventoryEvent;
import kz.maksflower.common.messaging.InventoryEvent.Reason;
import kz.maksflower.common.messaging.InventoryEvent.StockConfirmed;
import kz.maksflower.common.messaging.InventoryEvent.StockRejected;
import kz.maksflower.common.messaging.InventoryEvent.StockReserved;
import kz.maksflower.common.messaging.Topics;
import kz.maksflower.common.outbox.OutboxWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Изменение остатка, запись о брони и ответное событие — всегда одна транзакция. Повтор любой команды безвреден. */
@Service
public class StockService {
    private final StockRepository stock;
    private final OutboxWriter outbox;
    private final MeterRegistry metrics;

    StockService(StockRepository stock, OutboxWriter outbox, MeterRegistry metrics) {
        this.stock = stock;
        this.outbox = outbox;
        this.metrics = metrics;
    }

    @Transactional
    public void reserve(ReserveStock command) {
        UUID orderId = command.orderId();
        if (!stock.registerReservation(orderId, command.bouquetId(), command.quantity())) {
            return; // Повтор: ответ уже ушёл вместе с первой обработкой
        }
        var product = stock.product(command.bouquetId());
        if (product.isEmpty()) {
            reject(orderId, Reason.UNKNOWN_BOUQUET);
        } else if (!stock.take(command.bouquetId(), command.quantity())) {
            reject(orderId, Reason.OUT_OF_STOCK);
        } else {
            reply(new StockReserved(orderId, product.get().name(), product.get().priceKzt()));
            count("reserved");
        }
    }

    @Transactional
    public void confirm(ConfirmStock command) {
        stock.close(command.orderId(), "CONFIRMED").ifPresent(reservation -> {
            stock.sell(reservation);
            reply(new StockConfirmed(command.orderId()));
            count("confirmed");
        });
    }

    @Transactional
    public void release(ReleaseStock command) {
        stock.close(command.orderId(), "RELEASED").ifPresent(reservation -> {
            stock.giveBack(reservation);
            count("released");
        });
    }

    private void reject(UUID orderId, Reason reason) {
        stock.markRejected(orderId);
        reply(new StockRejected(orderId, reason));
        count("rejected");
    }

    private void reply(InventoryEvent event) {
        outbox.publish(Topics.INVENTORY_EVENTS, event.orderId(), event);
    }

    private void count(String result) {
        metrics.counter("maksflower.reservations", "result", result).increment();
    }
}
