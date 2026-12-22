package kz.maksflower.common.outbox;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.time.Duration;
import kz.maksflower.common.messaging.BatchProcessor;
import kz.maksflower.common.messaging.MessageCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.liquibase.LiquibaseAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfiguration(
        after = {
            JdbcClientAutoConfiguration.class,
            KafkaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            LiquibaseAutoConfiguration.class
        })
public class OutboxConfig {

    @Bean
    OutboxWriter outboxWriter(
            JdbcClient jdbc, MessageCodec codec, ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        return new OutboxWriter(jdbc, codec, tracer.getIfAvailable(), propagator.getIfAvailable());
    }

    @Bean
    BatchProcessor batchProcessor(
            PlatformTransactionManager txManager,
            ObjectProvider<Tracer> tracer,
            ObjectProvider<Propagator> propagator) {
        return new BatchProcessor(
                new TransactionTemplate(txManager), tracer.getIfAvailable(), propagator.getIfAvailable());
    }

    @Bean
    OutboxRelay outboxRelay(
            JdbcClient jdbc,
            PlatformTransactionManager txManager,
            KafkaTemplate<String, String> kafka,
            @Value("${maksflower.outbox.poll-interval:50ms}") Duration pollInterval,
            MeterRegistry metrics) {
        return new OutboxRelay(jdbc, new TransactionTemplate(txManager), kafka, pollInterval, metrics);
    }
}
