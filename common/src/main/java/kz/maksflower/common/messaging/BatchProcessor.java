package kz.maksflower.common.messaging;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Пачка сообщений в одной транзакции: одна запись на диск вместо сотни. Нужна там, где много сообщений про одну строку
 * и распараллелить их нельзя — например, заказы на один популярный букет.
 *
 * <p>Если пачка не прошла, она откатывается целиком и обрабатывается по одному: ошибка достанется только виновнику.
 */
public class BatchProcessor {
    private static final Logger log = LoggerFactory.getLogger(BatchProcessor.class);

    private final TransactionTemplate tx;
    private final Tracer tracer;
    private final Propagator propagator;

    public BatchProcessor(TransactionTemplate tx, Tracer tracer, Propagator propagator) {
        this.tx = tx;
        this.tracer = tracer;
        this.propagator = propagator;
    }

    public void process(
            List<ConsumerRecord<String, String>> records, Consumer<ConsumerRecord<String, String>> handler) {
        try {
            tx.executeWithoutResult(status -> records.forEach(r -> traced(r, handler)));
        } catch (RuntimeException e) {
            log.warn("Batch of {} failed, retrying one by one: {}", records.size(), e.toString());
            for (var record : records) {
                try {
                    tx.executeWithoutResult(status -> traced(record, handler));
                } catch (RuntimeException single) {
                    throw new BatchListenerFailedException("Cannot process " + record.topic(), single, record);
                }
            }
        }
    }

    /** Spring Kafka не ведёт трассировку пачек, поэтому продолжаем трассу каждого сообщения сами. */
    private void traced(ConsumerRecord<String, String> record, Consumer<ConsumerRecord<String, String>> handler) {
        if (tracer == null || propagator == null) {
            handler.accept(record);
            return;
        }
        Span span = propagator
                .extract(record, BatchProcessor::header)
                .kind(Span.Kind.CONSUMER)
                .name(record.topic() + " process")
                .start();
        try (var scope = tracer.withSpan(span)) {
            handler.accept(record);
        } catch (RuntimeException e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
