package kz.maksflower.catalog.stock;

import java.util.List;
import kz.maksflower.common.messaging.BatchProcessor;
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
    private final BatchProcessor batches;

    InventoryCommandListener(StockService stock, MessageCodec codec, BatchProcessor batches) {
        this.stock = stock;
        this.codec = codec;
        this.batches = batches;
    }

    @KafkaListener(topics = Topics.INVENTORY_COMMANDS, batch = "true", properties = "max.poll.records=100")
    void on(List<ConsumerRecord<String, String>> records) {
        batches.process(records, this::handle);
    }

    private void handle(ConsumerRecord<String, String> record) {
        switch (codec.decode(record, InventoryCommand.class)) {
            case ReserveStock c -> stock.reserve(c);
            case ConfirmStock c -> stock.confirm(c);
            case ReleaseStock c -> stock.release(c);
        }
    }
}
