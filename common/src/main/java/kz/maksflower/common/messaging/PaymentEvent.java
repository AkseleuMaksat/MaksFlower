package kz.maksflower.common.messaging;

import java.util.UUID;

public sealed interface PaymentEvent {
    UUID orderId();

    record PaymentCaptured(UUID orderId, UUID paymentId) implements PaymentEvent {}

    record PaymentDeclined(UUID orderId, UUID paymentId, String reason) implements PaymentEvent {}

    record PaymentCancelled(UUID orderId, UUID paymentId) implements PaymentEvent {}
}
