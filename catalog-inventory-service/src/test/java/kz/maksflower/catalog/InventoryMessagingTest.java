package kz.maksflower.catalog;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.util.UUID;
import kz.maksflower.common.messaging.Topics;
import kz.maksflower.testing.KafkaProbe;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;

class InventoryMessagingTest extends CatalogTestBase {
    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    KafkaContainer broker;

    @Test
    void repliesOnceToDuplicatedCommandAndParksGarbageInDlt() throws Exception {
        supply(1);
        UUID order = UUID.randomUUID();
        String reserve = "{\"orderId\":\"%s\",\"bouquetId\":\"%s\",\"quantity\":1}".formatted(order, bouquet);

        try (var probe = new KafkaProbe(
                broker.getBootstrapServers(), Topics.INVENTORY_EVENTS, Topics.INVENTORY_COMMANDS + Topics.DLT_SUFFIX)) {
            // Мусор идёт первым: он не должен остановить партицию
            KafkaProbe.send(kafka, Topics.INVENTORY_COMMANDS, bouquet, "Nonsense", "{\"id\":\"" + order + "\"}");
            KafkaProbe.send(kafka, Topics.INVENTORY_COMMANDS, bouquet, "ReserveStock", reserve);
            KafkaProbe.send(kafka, Topics.INVENTORY_COMMANDS, bouquet, "ReserveStock", reserve);
            KafkaProbe.send(kafka, Topics.INVENTORY_COMMANDS, bouquet, "ConfirmStock", reserve);

            await().atMost(30, SECONDS)
                    .until(() -> !probe.find("StockConfirmed", order).isEmpty());
            assertThat(probe.find("StockReserved", order)).singleElement().satisfies(e -> assertThat(e.payload())
                    .contains("\"unitPriceKzt\":1000"));
            await().atMost(10, SECONDS)
                    .until(() -> !probe.find("Nonsense", order).isEmpty());
        }
        assertThat(stock()).isEqualTo(new Stock(0, 0, 1, 1));
        await().atMost(5, SECONDS)
                .until(() -> jdbc.sql("SELECT count(*) FROM outbox")
                                .query(Long.class)
                                .single()
                        == 0);
    }
}
