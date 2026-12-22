package kz.maksflower.ai.chat;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** То, что нельзя доверить памяти модели: показанные букеты, черновик заказа, последний заказ. */
public record Session(List<Shown> shown, Draft draft, UUID lastOrderId) {
    public static final Session EMPTY = new Session(List.of(), null, null);

    public record Shown(UUID bouquetId, String name, long priceKzt) {}

    /** @param turn номер реплики, в которой покупателю показали черновик */
    public record Draft(
            UUID bouquetId,
            String bouquetName,
            int quantity,
            long unitPriceKzt,
            String address,
            String recipientName,
            String phone,
            LocalDate deliveryDate,
            String idempotencyKey,
            int turn) {

        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public long totalKzt() {
            return unitPriceKzt * quantity;
        }

        Draft atTurn(int newTurn) {
            return new Draft(
                    bouquetId,
                    bouquetName,
                    quantity,
                    unitPriceKzt,
                    address,
                    recipientName,
                    phone,
                    deliveryDate,
                    idempotencyKey,
                    newTurn);
        }
    }
}
