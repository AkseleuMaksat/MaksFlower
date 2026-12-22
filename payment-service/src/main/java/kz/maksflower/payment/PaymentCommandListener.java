package kz.maksflower.payment;

import kz.maksflower.common.messaging.MessageCodec;
import kz.maksflower.common.messaging.PaymentCommand;
import kz.maksflower.common.messaging.PaymentCommand.CancelPayment;
import kz.maksflower.common.messaging.PaymentCommand.RequestPayment;
import kz.maksflower.common.messaging.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class PaymentCommandListener {
    private final PaymentService payments;
    private final MessageCodec codec;

    PaymentCommandListener(PaymentService payments, MessageCodec codec) {
        this.payments = payments;
        this.codec = codec;
    }

    @KafkaListener(topics = Topics.PAYMENT_COMMANDS)
    void on(ConsumerRecord<String, String> record) {
        switch (codec.decode(record, PaymentCommand.class)) {
            case RequestPayment c -> payments.on(c);
            case CancelPayment c -> payments.on(c);
        }
    }
}
