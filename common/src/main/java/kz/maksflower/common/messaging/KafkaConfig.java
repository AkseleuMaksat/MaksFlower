package kz.maksflower.common.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.NonTransientDataAccessResourceException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.util.backoff.FixedBackOff;

@AutoConfiguration(before = KafkaAutoConfiguration.class)
public class KafkaConfig {
    private static final int PARTITIONS = 6;

    /** База недоступна: проблема не в сообщении, ждём её возвращения и не выбрасываем заказы в DLT. */
    private static final List<Class<? extends Exception>> INFRASTRUCTURE_FAILURES = List.of(
            TransientDataAccessException.class,
            RecoverableDataAccessException.class,
            NonTransientDataAccessResourceException.class,
            CannotCreateTransactionException.class,
            TransactionSystemException.class);

    @Bean
    MessageCodec messageCodec(ObjectMapper mapper) {
        return new MessageCodec(mapper);
    }

    @Bean
    KafkaAdmin.NewTopics maksflowerTopics() {
        var names = List.of(
                Topics.INVENTORY_COMMANDS,
                Topics.INVENTORY_EVENTS,
                Topics.PAYMENT_COMMANDS,
                Topics.PAYMENT_EVENTS,
                Topics.CATALOG_EVENTS);
        return new KafkaAdmin.NewTopics(names.stream()
                .flatMap(name -> java.util.stream.Stream.of(
                        TopicBuilder.name(name).partitions(PARTITIONS).build(),
                        TopicBuilder.name(name + Topics.DLT_SUFFIX)
                                .partitions(1)
                                .build()))
                .toArray(org.apache.kafka.clients.admin.NewTopic[]::new));
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<?, ?> template) {
        var recoverer = new DeadLetterPublishingRecoverer(
                template, (record, e) -> new TopicPartition(record.topic() + Topics.DLT_SUFFIX, 0));
        var handler = new DefaultErrorHandler(recoverer);
        handler.addNotRetryableExceptions(MessageCodec.UndecodableMessageException.class);
        handler.setBackOffFunction((record, e) -> isInfrastructureFailure(e) ? endless() : new FixedBackOff(300, 3));
        return handler;
    }

    static boolean isInfrastructureFailure(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            for (var type : INFRASTRUCTURE_FAILURES) {
                if (type.isInstance(t)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BackOff endless() {
        var backOff = new ExponentialBackOff(500, 2);
        backOff.setMaxInterval(10_000);
        return backOff;
    }
}
