package kz.maksflower.order;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

record OrderView(
        UUID id,
        UUID bouquetId,
        String bouquetName,
        int quantity,
        Long unitPriceKzt,
        Long totalKzt,
        OrderStatus status,
        boolean cancelRequested,
        CancelReason cancelReason,
        Instant reservedUntil,
        String recipientName,
        String phone,
        String address,
        LocalDate deliveryDate,
        String cardMessage,
        Instant createdAt,
        List<OrderJournal.Entry> history) {

    static OrderView of(Order o, List<OrderJournal.Entry> history) {
        return new OrderView(
                o.id(),
                o.bouquetId(),
                o.bouquetName(),
                o.quantity(),
                o.unitPriceKzt(),
                o.totalKzt(),
                o.status(),
                o.cancelRequested(),
                o.cancelReason(),
                o.reservedUntil(),
                o.recipientName(),
                o.phone(),
                o.address(),
                o.deliveryDate(),
                o.cardMessage(),
                o.createdAt(),
                history);
    }
}
