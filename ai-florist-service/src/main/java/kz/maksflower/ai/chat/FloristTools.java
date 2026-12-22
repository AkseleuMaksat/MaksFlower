package kz.maksflower.ai.chat;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import kz.maksflower.ai.rag.KnowledgeBase;
import kz.maksflower.ai.shop.CatalogClient;
import kz.maksflower.ai.shop.CatalogClient.Bouquet;
import kz.maksflower.ai.shop.OrderClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Инструменты модели. Аргументы пришли от модели, поэтому каждый проверяется как ввод из интернета. Ошибка возвращается
 * текстом: модель должна объяснить её покупателю, а не упасть.
 */
@Component
public class FloristTools {
    static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private static final Logger log = LoggerFactory.getLogger(FloristTools.class);
    private static final int MAX_FOUND = 5;
    private static final Map<String, List<String>> FLOWERS = Map.of(
            "ROSES", List.of("rose", "роз"),
            "PEONIES", List.of("peon", "пион"),
            "TULIPS", List.of("tulip", "тюльпан"),
            "MIXED", List.of("mix", "микс", "сборн", "полев"),
            "EXOTIC", List.of("exotic", "orchid", "орхиде", "экзот"));

    private final CatalogClient catalog;
    private final OrderClient orders;
    private final KnowledgeBase knowledge;
    private final MeterRegistry metrics;

    FloristTools(CatalogClient catalog, OrderClient orders, KnowledgeBase knowledge, MeterRegistry metrics) {
        this.catalog = catalog;
        this.orders = orders;
        this.knowledge = knowledge;
        this.metrics = metrics;
    }

    record Found(UUID bouquetId, String name, String description, long priceKzt, int available) {
        static Found of(Bouquet b) {
            return new Found(b.id(), b.name(), b.description(), b.priceKzt(), b.available());
        }
    }

    record Result(String status, String message, Object data) {}

    @Tool(description = "Найти букеты, которые есть в наличии. Все параметры необязательные, пустые не передавай.")
    Result searchBouquets(
            @ToolParam(required = false, description = "Повод или пожелание, например «маме на день рождения»")
                    String occasion,
            @ToolParam(required = false, description = "Максимальная цена в тенге, целое число") Long maxPrice,
            @ToolParam(required = false, description = "Вид цветов: ROSES, PEONIES, TULIPS, MIXED или EXOTIC")
                    String flowerType,
            ToolContext context) {
        return run(
                "searchBouquets",
                args("occasion", occasion, "maxPrice", maxPrice, "flowerType", flowerType),
                context,
                turn -> {
                    String category = category(flowerType);
                    List<UUID> rank = rank(occasion);
                    List<Bouquet> found = catalog.all().stream()
                            .filter(b -> b.available() > 0)
                            .filter(b -> maxPrice == null || maxPrice <= 0 || b.priceKzt() <= maxPrice)
                            .filter(b -> category == null || b.category().equals(category))
                            .sorted(Comparator.comparingInt((Bouquet b) -> position(rank, b.id()))
                                    .thenComparingLong(Bouquet::priceKzt))
                            .limit(MAX_FOUND)
                            .toList();
                    found.forEach(turn::saw);
                    return found.isEmpty()
                            ? new Result(
                                    "NOT_FOUND",
                                    "Подходящих букетов в наличии нет. Предложи изменить бюджет или вид",
                                    null)
                            : new Result(
                                    "OK", null, found.stream().map(Found::of).toList());
                });
    }

    @Tool(description = "Узнать цену и сколько штук букета есть на складе прямо сейчас.")
    Result checkStockAvailability(
            @ToolParam(description = "bouquetId из СОСТОЯНИЯ или searchBouquets; если id нет — название букета")
                    String bouquetId,
            ToolContext context) {
        return run("checkStockAvailability", args("bouquetId", bouquetId), context, turn -> {
            Optional<Bouquet> bouquet = resolve(bouquetId);
            if (bouquet.isEmpty()) {
                return unknownBouquet();
            }
            turn.saw(bouquet.get());
            return bouquet.get().available() > 0
                    ? new Result("OK", null, Found.of(bouquet.get()))
                    : new Result("OUT_OF_STOCK", "Букет закончился. Предложи замену", Found.of(bouquet.get()));
        });
    }

    @Tool(
            description = "Подготовить заказ. Вызывай, как только названы все данные. Первый вызов безопасен: "
                    + "он только составляет черновик (status=NEEDS_CONFIRMATION). "
                    + "Вызов после согласия покупателя создаёт заказ (status=CREATED).")
    Result createOrder(
            @ToolParam(description = "bouquetId или название букета") String bouquetId,
            @ToolParam(description = "Количество букетов, от 1 до 10") Integer quantity,
            @ToolParam(required = false, description = "Адрес доставки") String deliveryAddress,
            @ToolParam(required = false, description = "Имя получателя") String recipientName,
            @ToolParam(required = false, description = "Телефон получателя") String phone,
            @ToolParam(required = false, description = "Дата доставки, YYYY-MM-DD") String deliveryDate,
            @ToolParam(required = false, description = "Из черновика. При первом вызове не передавай")
                    String idempotencyKey,
            ToolContext context) {
        return run(
                "createOrder",
                args(
                        "bouquetId",
                        bouquetId,
                        "quantity",
                        quantity,
                        "deliveryAddress",
                        deliveryAddress,
                        "recipientName",
                        recipientName,
                        "phone",
                        phone,
                        "deliveryDate",
                        deliveryDate,
                        "idempotencyKey",
                        idempotencyKey),
                context,
                turn -> {
                    if (turn.createdOrderId() != null) {
                        return new Result(
                                "CREATED",
                                "Заказ уже создан, второй не нужен",
                                Map.of("orderId", turn.createdOrderId()));
                    }
                    // Покупатель согласился с тем, что видел. Поэтому берём черновик, а не свежие аргументы модели
                    return turn.confirmsDraft()
                            ? place(turn)
                            : draft(turn, bouquetId, quantity, deliveryAddress, recipientName, phone, deliveryDate);
                });
    }

    @Tool(description = "Узнать статус заказа покупателя.")
    Result getOrderStatus(
            @ToolParam(required = false, description = "Номер заказа. Не известен — не передавай, вернётся последний")
                    String orderId,
            ToolContext context) {
        return run("getOrderStatus", args("orderId", orderId), context, turn -> {
            Optional<UUID> id = uuid(orderId);
            Optional<OrderClient.Order> order = id.isPresent()
                    ? orders.find(turn.customerToken(), id.get())
                    : orders.list(turn.customerToken()).stream().findFirst();
            order.ifPresent(o -> turn.knowsAmount(o.totalKzt()));
            return order.map(o -> new Result("OK", meaning(o.status()), o))
                    .orElseGet(() -> new Result("NOT_FOUND", "Такого заказа у этого покупателя нет", null));
        });
    }

    private Result draft(
            Turn turn,
            String bouquetId,
            Integer quantity,
            String address,
            String recipient,
            String phone,
            String date) {
        if (turn.draftShown()) {
            return new Result("NEEDS_CONFIRMATION", "Черновик уже составлен. Дождись ответа покупателя", null);
        }
        List<String> problems = new ArrayList<>();
        int count = quantity == null ? 1 : quantity;
        if (count < 1 || count > 10) {
            problems.add("количество от 1 до 10");
        }
        if (blank(address, 5, 300)) {
            problems.add("адрес доставки");
        }
        if (blank(recipient, 2, 100)) {
            problems.add("имя получателя");
        }
        String digits = phone == null ? "" : phone.replaceAll("[\\s()\\-]", "");
        if (!digits.matches("\\+?[0-9]{10,15}")) {
            problems.add("телефон получателя");
        }
        LocalDate day = date(date);
        if (day == null || day.isBefore(LocalDate.now(ALMATY))) {
            problems.add("дата доставки, не раньше сегодня");
        }
        if (!problems.isEmpty()) {
            return new Result("MISSING_DATA", "Спроси у покупателя: " + String.join(", ", problems), null);
        }
        Optional<Bouquet> found = resolve(bouquetId);
        if (found.isEmpty()) {
            return unknownBouquet();
        }
        Bouquet bouquet = found.get();
        turn.saw(bouquet);
        if (bouquet.available() < count) {
            return new Result(
                    "OUT_OF_STOCK", "Столько нет. В наличии: " + bouquet.available() + " шт.", Found.of(bouquet));
        }
        var draft = new Session.Draft(
                bouquet.id(),
                bouquet.name(),
                count,
                bouquet.priceKzt(),
                address.strip(),
                recipient.strip(),
                digits,
                day,
                UUID.randomUUID().toString(),
                turn.number());
        turn.draft(draft);
        return new Result("NEEDS_CONFIRMATION", "Заказ ещё НЕ создан. Попроси покупателя подтвердить", draft);
    }

    private Result place(Turn turn) {
        Session.Draft draft = turn.session().draft();
        try {
            var order = orders.create(
                    turn.customerToken(),
                    draft.idempotencyKey(),
                    new OrderClient.NewOrder(
                            draft.bouquetId(),
                            draft.quantity(),
                            draft.recipientName(),
                            draft.phone(),
                            draft.address(),
                            draft.deliveryDate(),
                            null));
            turn.orderCreated(order.id());
            return new Result(
                    "CREATED",
                    "Заказ создан, склад бронирует букет. Оплата — на странице заказа, на неё 10 минут",
                    order);
        } catch (HttpClientErrorException e) {
            turn.dropDraft();
            log.warn("Order rejected: {}", e.getStatusCode());
            return new Result("REJECTED", "Магазин не принял данные заказа. Составь черновик заново", null);
        } catch (RestClientException | CallNotPermittedException e) {
            // Исход неизвестен. Ключ прежний, поэтому следующее «да» не создаст второй заказ
            turn.orderOutcomeUnknown();
            throw e;
        }
    }

    private Result run(
            String name,
            Map<String, Object> args,
            ToolContext context,
            java.util.function.Function<Turn, Result> action) {
        Turn turn = (Turn) context.getContext().get(Turn.KEY);
        turn.toolStarted(name);
        Result result = attempt(name, () -> action.apply(turn));
        turn.toolFinished(new Turn.ToolCall(name, args, result.status(), result.message()));
        metrics.counter("ai.tool.calls", "tool", name, "status", result.status())
                .increment();
        return result;
    }

    private static Map<String, Object> args(Object... pairs) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i + 1] != null) {
                args.put((String) pairs[i], pairs[i + 1]);
            }
        }
        return args;
    }

    private static Result attempt(String name, Supplier<Result> action) {
        try {
            return action.get();
        } catch (RestClientException | CallNotPermittedException e) {
            log.warn("Tool {} failed: {}", name, e.toString());
            return new Result(
                    "UNAVAILABLE", "Сервис магазина сейчас не отвечает. Предложи повторить через минуту", null);
        }
    }

    /** Маленькие модели портят UUID, поэтому принимаем и название — но только точное совпадение с каталогом. */
    private Optional<Bouquet> resolve(String reference) {
        Optional<UUID> id = uuid(reference);
        if (id.isPresent()) {
            return catalog.find(id.get());
        }
        String name = normalize(reference);
        if (name.length() < 4) {
            return Optional.empty();
        }
        List<Bouquet> matches = catalog.all().stream()
                .filter(b -> normalize(b.name()).equals(name)
                        || normalize(b.name()).startsWith(name + " ")
                        || b.slug().equals(reference.strip()))
                .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    private List<UUID> rank(String occasion) {
        if (occasion == null || occasion.isBlank()) {
            return List.of();
        }
        try {
            return knowledge.rankBouquets(occasion);
        } catch (RuntimeException e) {
            log.warn("Semantic ranking is unavailable: {}", e.toString());
            return List.of(); // Порядок по цене хуже, чем по смыслу, но лучше, чем ошибка
        }
    }

    private static int position(List<UUID> rank, UUID id) {
        int index = rank.indexOf(id);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    private static String category(String flowerType) {
        if (flowerType == null) {
            return null;
        }
        String wanted = flowerType.toLowerCase(Locale.ROOT);
        return FLOWERS.entrySet().stream()
                .filter(e -> e.getValue().stream().anyMatch(wanted::contains))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(null);
    }

    static String normalize(String text) {
        return text == null
                ? ""
                : text.toLowerCase(Locale.ROOT)
                        .replace('ё', 'е')
                        .replaceAll("[^\\p{L}\\p{N}]+", " ")
                        .strip();
    }

    private static Result unknownBouquet() {
        return new Result("NOT_FOUND", "Такого букета в магазине нет. Найди похожий через searchBouquets", null);
    }

    private static String meaning(String status) {
        return switch (status) {
            case "PENDING" -> "Склад бронирует букет";
            case "RESERVED" -> "Букет забронирован, ждёт оплаты на странице заказа";
            case "PAID" -> "Оплачен, передаём флористу";
            case "CONFIRMED" -> "Подтверждён, доставим в выбранный день";
            case "CANCELLED" -> "Отменён";
            default -> status;
        };
    }

    private static boolean blank(String value, int min, int max) {
        return value == null || value.strip().length() < min || value.strip().length() > max;
    }

    private static Optional<UUID> uuid(String value) {
        try {
            return value == null ? Optional.empty() : Optional.of(UUID.fromString(value.strip()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static LocalDate date(String value) {
        try {
            return value == null ? null : LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
