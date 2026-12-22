package kz.maksflower.common.outbox;

import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import kz.maksflower.common.messaging.MessageCodec;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Кладёт сообщение в outbox. Работает только внутри уже открытой транзакции — вместе с бизнес-изменением. */
public class OutboxWriter {
    private final JdbcClient jdbc;
    private final MessageCodec codec;
    private final Tracer tracer;
    private final Propagator propagator;

    public OutboxWriter(JdbcClient jdbc, MessageCodec codec, Tracer tracer, Propagator propagator) {
        this.jdbc = jdbc;
        this.codec = codec;
        this.tracer = tracer;
        this.propagator = propagator;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(String topic, UUID key, Object message) {
        jdbc.sql("""
                        INSERT INTO outbox (topic, message_key, type, payload, traceparent)
                        VALUES (:topic, :key, :type, :payload, :traceparent)
                        """)
                .param("topic", topic)
                .param("key", key.toString())
                .param("type", message.getClass().getSimpleName())
                .param("payload", codec.encode(message))
                .param("traceparent", currentTraceparent())
                .update();
    }

    private String currentTraceparent() {
        if (tracer == null || propagator == null || tracer.currentSpan() == null) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(tracer.currentSpan().context(), carrier, Map::put);
        return carrier.get("traceparent");
    }
}
