package kz.maksflower.catalog.stock;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import kz.maksflower.catalog.stock.FloristService.StockRow;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
class FloristController {
    private final FloristService florist;

    FloristController(FloristService florist) {
        this.florist = florist;
    }

    record RestockRequest(
            @NotNull(message = "Укажите количество")
            @Min(value = 1, message = "Минимум 1")
            @Max(value = 10_000, message = "Максимум 10 000")
            Integer quantity) {}

    record PriceRequest(
            @NotNull(message = "Укажите цену")
            @Min(value = 1, message = "Цена должна быть больше нуля")
            @Max(value = 10_000_000, message = "Слишком большая цена")
            Long priceKzt,

            @NotNull(message = "Укажите версию") Long version,

            @Size(min = 1, max = 500, message = "От 1 до 500 символов")
            String description) {}

    @GetMapping("/stock")
    List<StockRow> stock() {
        return florist.list();
    }

    @PostMapping("/bouquets/{id}/restock")
    StockRow restock(@PathVariable UUID id, @Valid @RequestBody RestockRequest request) {
        return florist.restock(id, request.quantity());
    }

    @PatchMapping("/bouquets/{id}")
    StockRow changePrice(@PathVariable UUID id, @Valid @RequestBody PriceRequest request) {
        return florist.edit(id, request.priceKzt(), request.description(), request.version());
    }
}
