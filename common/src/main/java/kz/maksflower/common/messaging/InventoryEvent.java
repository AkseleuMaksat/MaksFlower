package kz.maksflower.common.messaging;

import java.util.UUID;

public sealed interface InventoryEvent {
    UUID orderId();

    record StockReserved(UUID orderId, String bouquetName, long unitPriceKzt) implements InventoryEvent {}

    record StockRejected(UUID orderId, Reason reason) implements InventoryEvent {}

    record StockConfirmed(UUID orderId) implements InventoryEvent {}

    enum Reason {
        OUT_OF_STOCK,
        UNKNOWN_BOUQUET
    }
}
