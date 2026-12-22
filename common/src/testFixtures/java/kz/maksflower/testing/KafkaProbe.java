package kz.maksflower.testing;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.kafka.core.KafkaTemplate;

/** Второй участник переписки в тестах: отправляет сообщения сервису и собирает то, что он публикует. */
public class KafkaProbe implements AutoCloseable {
    public record Seen(String type, String key, String payload) {}

    private final List<Seen> seen = new CopyOnWriteArrayList<>();
    private final Thread thread;
    private volatile boolean running = true;

    public KafkaProbe(String bootstrapServers, String... topics) {
        thread = Thread.ofPlatform().daemon().start(() -> {
            Map<String, Object> config = Map.of(
                    ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                    bootstrapServers,
                    ConsumerConfig.GROUP_ID_CONFIG,
                    "probe-" + UUID.randomUUID(),
                    ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                    "earliest");
            try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
                consumer.subscribe(List.of(topics));
                while (running) {
                    consumer.poll(Duration.ofMillis(100)).forEach(r -> {
                        var type = r.headers().lastHeader("event-type");
                        seen.add(new Seen(
                                type == null ? "" : new String(type.value(), StandardCharsets.UTF_8),
                                r.key(),
                                r.value()));
                    });
                }
            }
        });
    }

    /** Сообщения указанного типа, в тексте которых встречается id. */
    public List<Seen> find(String type, UUID id) {
        return seen.stream()
                .filter(s -> s.type().equals(type) && s.payload().contains(id.toString()))
                .toList();
    }

    public static void send(KafkaTemplate<String, String> kafka, String topic, UUID key, String type, String payload) {
        var record = new ProducerRecord<>(topic, key.toString(), payload);
        record.headers().add("event-type", type.getBytes(StandardCharsets.UTF_8));
        kafka.send(record).join();
    }

    @Override
    public void close() throws InterruptedException {
        running = false;
        thread.join(2000);
    }
}
