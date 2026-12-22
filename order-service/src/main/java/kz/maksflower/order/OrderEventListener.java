package kz.maksflower.order;

import kz.maksflower.common.messaging.InventoryEvent;
import kz.maksflower.common.messaging.InventoryEvent.StockConfirmed;
import kz.maksflower.common.messaging.InventoryEvent.StockRejected;
import kz.maksflower.common.messaging.InventoryEvent.StockReserved;
import kz.maksflower.common.messaging.MessageCodec;
import kz.maksflower.common.messaging.PaymentEvent;
import kz.maksflower.common.messaging.PaymentEvent.PaymentCancelled;
import kz.maksflower.common.messaging.PaymentEvent.PaymentCaptured;
import kz.maksflower.common.messaging.PaymentEvent.PaymentDeclined;
import kz.maksflower.common.messaging.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class OrderEventListener {
    private final OrderSaga saga;
    private final MessageCodec codec;

    OrderEventListener(OrderSaga saga, MessageCodec codec) {
        this.saga = saga;
        this.codec = codec;
    }

    @KafkaListener(topics = Topics.INVENTORY_EVENTS)
    void onInventory(ConsumerRecord<String, String> record) {
        switch (codec.decode(record, InventoryEvent.class)) {
            case StockReserved e -> saga.on(e);
            case StockRejected e -> saga.on(e);
            case StockConfirmed e -> saga.on(e);
        }
    }

    @KafkaListener(topics = Topics.PAYMENT_EVENTS)
    void onPayment(ConsumerRecord<String, String> record) {
        switch (codec.decode(record, PaymentEvent.class)) {
            case PaymentCaptured e -> saga.on(e);
            case PaymentDeclined e -> saga.on(e);
            case PaymentCancelled e -> saga.on(e);
        }
    }
}
