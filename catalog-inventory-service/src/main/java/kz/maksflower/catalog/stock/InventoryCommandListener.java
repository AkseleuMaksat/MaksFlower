package kz.maksflower.catalog.stock;

import kz.maksflower.common.messaging.InventoryCommand;
import kz.maksflower.common.messaging.InventoryCommand.ConfirmStock;
import kz.maksflower.common.messaging.InventoryCommand.ReleaseStock;
import kz.maksflower.common.messaging.InventoryCommand.ReserveStock;
import kz.maksflower.common.messaging.MessageCodec;
import kz.maksflower.common.messaging.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class InventoryCommandListener {
    private final StockService stock;
    private final MessageCodec codec;

    InventoryCommandListener(StockService stock, MessageCodec codec) {
        this.stock = stock;
        this.codec = codec;
    }

    @KafkaListener(topics = Topics.INVENTORY_COMMANDS)
    void on(ConsumerRecord<String, String> record) {
        switch (codec.decode(record, InventoryCommand.class)) {
            case ReserveStock c -> stock.reserve(c);
            case ConfirmStock c -> stock.confirm(c);
            case ReleaseStock c -> stock.release(c);
        }
    }
}
