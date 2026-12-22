package kz.maksflower.common.messaging;

import java.util.UUID;

public sealed interface PaymentCommand {
    UUID orderId();

    record RequestPayment(UUID orderId, UUID customerId, long amountKzt) implements PaymentCommand {}

    record CancelPayment(UUID orderId, UUID customerId) implements PaymentCommand {}
}
