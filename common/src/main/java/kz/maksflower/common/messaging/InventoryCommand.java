package kz.maksflower.common.messaging;

import java.util.UUID;

/** Команды складу. Ключ сообщения — bouquetId: команды по одному букету идут строго по очереди. */
public sealed interface InventoryCommand {
    UUID orderId();

    UUID bouquetId();

    record ReserveStock(UUID orderId, UUID bouquetId, int quantity) implements InventoryCommand {}

    record ConfirmStock(UUID orderId, UUID bouquetId) implements InventoryCommand {}

    record ReleaseStock(UUID orderId, UUID bouquetId) implements InventoryCommand {}
}
