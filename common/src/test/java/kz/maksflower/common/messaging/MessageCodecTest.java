package kz.maksflower.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

class MessageCodecTest {
    private final MessageCodec codec = new MessageCodec(new ObjectMapper());

    @Test
    void roundTripsBySealedType() {
        var command = new InventoryCommand.ReserveStock(UUID.randomUUID(), UUID.randomUUID(), 2);
        assertThat(codec.decode(message("ReserveStock", codec.encode(command)), InventoryCommand.class))
                .isEqualTo(command);
    }

    @Test
    void rejectsForeignTypeAndBrokenJson() {
        assertThatThrownBy(() -> codec.decode(message("PaymentCaptured", "{}"), InventoryCommand.class))
                .isInstanceOf(MessageCodec.UndecodableMessageException.class);
        assertThatThrownBy(() -> codec.decode(message("ReserveStock", "{oops"), InventoryCommand.class))
                .isInstanceOf(MessageCodec.UndecodableMessageException.class);
    }

    @Test
    void databaseOutageIsNotBlamedOnTheMessage() {
        assertThat(KafkaConfig.isInfrastructureFailure(
                        new RuntimeException(new DataAccessResourceFailureException("db down"))))
                .isTrue();
        assertThat(KafkaConfig.isInfrastructureFailure(new DataIntegrityViolationException("bad data")))
                .isFalse();
    }

    private static ConsumerRecord<String, String> message(String type, String payload) {
        var record = new ConsumerRecord<>("topic", 0, 0, "key", payload);
        record.headers().add(MessageCodec.TYPE_HEADER, type.getBytes());
        return record;
    }
}
