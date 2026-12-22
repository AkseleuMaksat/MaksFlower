package kz.maksflower.common.messaging;

import java.util.UUID;

public sealed interface CatalogEvent {

    /** Карточка букета изменилась. Цены и остатка здесь нет намеренно: их надо спрашивать, а не помнить. */
    record BouquetChanged(UUID bouquetId, String name, String description, String category) implements CatalogEvent {}
}
