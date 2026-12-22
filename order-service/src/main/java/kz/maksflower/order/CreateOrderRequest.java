package kz.maksflower.order;

import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

record CreateOrderRequest(
        @NotNull(message = "Выберите букет") UUID bouquetId,

        @NotNull(message = "Укажите количество")
        @Min(value = 1, message = "Минимум 1 букет")
        @Max(value = 10, message = "Не больше 10 букетов в одном заказе")
        Integer quantity,

        @NotBlank(message = "Укажите имя получателя") @Size(max = 100, message = "Не длиннее 100 символов")
        String recipientName,

        @NotNull(message = "Укажите телефон")
        @Pattern(regexp = "^\\+?[0-9]{10,15}$", message = "Телефон в формате +77001234567")
        String phone,

        @NotBlank(message = "Укажите адрес") @Size(max = 300, message = "Не длиннее 300 символов")
        String address,

        @NotNull(message = "Укажите дату доставки") @FutureOrPresent(message = "Дата доставки уже прошла")
        LocalDate deliveryDate,

        @Size(max = 300, message = "Не длиннее 300 символов")
        String cardMessage) {}
