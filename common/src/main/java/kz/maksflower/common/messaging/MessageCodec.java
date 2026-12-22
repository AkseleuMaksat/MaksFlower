package kz.maksflower.common.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.apache.kafka.clients.consumer.ConsumerRecord;

/**
 * Тип сообщения — простое имя record в заголовке {@code event-type}. Допустимые типы берутся из sealed-интерфейса,
 * поэтому получатель разбирает их исчерпывающим switch, а чужой класс из сообщения создать нельзя.
 */
public class MessageCodec {
    public static final String TYPE_HEADER = "event-type";

    private final ObjectMapper mapper;

    public MessageCodec(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public String encode(Object message) {
        try {
            return mapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot serialize " + message.getClass(), e);
        }
    }

    public <T> T decode(ConsumerRecord<String, String> record, Class<T> sealedType) {
        var header = record.headers().lastHeader(TYPE_HEADER);
        if (header == null) {
            throw new UndecodableMessageException("No " + TYPE_HEADER + " header in " + record.topic(), null);
        }
        String type = new String(header.value(), StandardCharsets.UTF_8);
        Class<?> target = Arrays.stream(sealedType.getPermittedSubclasses())
                .filter(c -> c.getSimpleName().equals(type))
                .findFirst()
                .orElseThrow(() -> new UndecodableMessageException("Unexpected type " + type, null));
        try {
            return sealedType.cast(mapper.readValue(record.value(), target));
        } catch (JsonProcessingException e) {
            throw new UndecodableMessageException("Malformed " + type, e);
        }
    }

    /** Повторять бессмысленно: сообщение сразу уходит в DLT. */
    public static class UndecodableMessageException extends RuntimeException {
        public UndecodableMessageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
