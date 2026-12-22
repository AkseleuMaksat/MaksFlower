package kz.maksflower.common.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import kz.maksflower.common.messaging.MessageCodec;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Переносит outbox в Kafka. Строки удаляются только после подтверждения брокера, поэтому доставка — «минимум один раз».
 *
 * <p>Advisory-лок оставляет одного активного публикатора на базу: несколько публикаторов с SKIP LOCKED могли бы отправить
 * сообщения одного заказа не по порядку.
 */
public class OutboxRelay implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final long LOCK_KEY = 7_308_2027L;
    private static final int BATCH = 500;
    private static final Duration ERROR_PAUSE = Duration.ofSeconds(1);

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String, String> kafka;
    private final Duration pollInterval;
    private volatile Thread worker;

    public OutboxRelay(
            JdbcClient jdbc,
            TransactionTemplate tx,
            KafkaTemplate<String, String> kafka,
            Duration pollInterval,
            MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.kafka = kafka;
        this.pollInterval = pollInterval;
        Gauge.builder("maksflower.outbox.pending", this, OutboxRelay::pending)
                .description("Сообщения, ещё не отправленные в Kafka")
                .register(metrics);
    }

    private record Row(long id, String topic, String messageKey, String type, String payload, String traceparent) {}

    private void run() {
        while (worker == Thread.currentThread()) {
            Duration pause = pollInterval;
            try {
                if (publishBatch() == BATCH) {
                    continue;
                }
            } catch (Exception e) {
                if (worker != Thread.currentThread()) {
                    return;
                }
                log.warn("Outbox batch failed, will retry: {}", e.toString());
                pause = ERROR_PAUSE;
            }
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    int publishBatch() {
        Integer sent = tx.execute(status -> {
            boolean leader = jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)")
                    .param("key", LOCK_KEY)
                    .query(Boolean.class)
                    .single();
            if (!leader) {
                return 0;
            }
            List<Row> rows = jdbc.sql(
                            "SELECT id, topic, message_key, type, payload, traceparent FROM outbox ORDER BY id LIMIT :n")
                    .param("n", BATCH)
                    .query(Row.class)
                    .list();
            if (rows.isEmpty()) {
                return 0;
            }
            var acks = rows.stream().map(r -> kafka.send(toRecord(r))).toArray(CompletableFuture[]::new);
            kafka.flush();
            CompletableFuture.allOf(acks).orTimeout(15, TimeUnit.SECONDS).join();
            jdbc.sql("DELETE FROM outbox WHERE id = ANY(:ids)")
                    .param("ids", rows.stream().map(Row::id).toArray(Long[]::new))
                    .update();
            return rows.size();
        });
        return sent == null ? 0 : sent;
    }

    private static ProducerRecord<String, String> toRecord(Row row) {
        var record = new ProducerRecord<>(row.topic(), row.messageKey(), row.payload());
        record.headers().add(MessageCodec.TYPE_HEADER, row.type().getBytes(StandardCharsets.UTF_8));
        if (row.traceparent() != null) {
            record.headers().add("traceparent", row.traceparent().getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }

    private double pending() {
        try {
            return jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single();
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    @Override
    public void start() {
        worker = Thread.ofPlatform().name("outbox-relay").daemon().unstarted(this::run);
        worker.start();
    }

    @Override
    public void stop() {
        Thread current = worker;
        worker = null;
        if (current != null) {
            try {
                // Даём текущей пачке завершиться: прерывание посреди отправки лишь создаст дубли
                current.join(Duration.ofSeconds(5));
                current.interrupt();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return worker != null;
    }
}
