package kz.maksflower.ai.mock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * Учебная модель: правила вместо нейросети. Получает тот же промпт и отвечает так же, как настоящая, — вызовом
 * инструмента или текстом. Проверяет наш код, но ничего не говорит о качестве настоящих моделей.
 */
class MockChatModel implements ChatModel {
    static final String NAME = "mock-florist";
    private static final Pattern PHONE = Pattern.compile("\\+?[78][\\d\\s()\\-]{9,16}\\d");
    private static final Pattern BUDGET =
            Pattern.compile("(?:до|бюджет\\p{L}*|дешевле)\\s*(\\d[\\d\\s\\u00A0]*)(тыс)?");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern QUANTITY = Pattern.compile("(\\d{1,2})\\s*букет");
    private static final Pattern ADDRESS = Pattern.compile("(?:[Аа]дрес\\p{L}*:?|по адресу)\\s+([^;\n]+)");
    private static final Pattern RECIPIENT =
            Pattern.compile("(?:[Пп]олучател\\p{L}*:?|для)\\s+(\\p{Lu}\\p{L}+(?:\\s\\p{Lu}\\p{L}+)?)");
    private static final Pattern FLOWER = Pattern.compile("роз|пион|тюльпан|орхиде|микс|полев");

    private final ObjectMapper json;

    MockChatModel(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return ToolCallingChatOptions.builder().model(NAME).build();
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        List<Message> messages = prompt.getInstructions();
        Message last = messages.getLast();
        AssistantMessage answer = last instanceof ToolResponseMessage tool
                ? text(explain(tool.getResponses().getLast()))
                : decide(messages.getFirst().getText(), last.getText());
        int promptTokens = messages.stream().mapToInt(m -> tokens(m.getText())).sum();
        int completionTokens = tokens(answer.getText())
                + answer.getToolCalls().stream()
                        .mapToInt(c -> tokens(c.arguments()))
                        .sum();
        var metadata = ChatResponseMetadata.builder()
                .model(NAME)
                .usage(new DefaultUsage(promptTokens, completionTokens))
                .build();
        return new ChatResponse(List.of(new Generation(answer)), metadata);
    }

    private AssistantMessage decide(String system, String userText) {
        String user = userText.toLowerCase(Locale.ROOT).replace('ё', 'е');
        JsonNode state = read(between(system, "СОСТОЯНИЕ\n", "\n\nЗНАНИЯ"));
        String knowledge = between(system, "\nЗНАНИЯ\n", null);

        if (state.path("userConfirmed").asBoolean()) {
            JsonNode draft = state.path("draft");
            return call(
                    "createOrder",
                    args(
                            "bouquetId",
                            draft.path("bouquetId").asText(),
                            "quantity",
                            draft.path("quantity").asInt(),
                            "idempotencyKey",
                            draft.path("idempotencyKey").asText()));
        }
        if (user.matches("(?s).*(оформ|закаж|хочу заказать).*")) {
            return order(userText, user, state);
        }
        if (user.matches("(?s).*(скидк|промокод|\\d\\s*%).*")) {
            return text("Скидок у магазина нет, пообещать её не могу. Подобрать букет под ваш бюджет?");
        }
        if (user.matches("(?s).*(статус|где мой заказ|что с заказом).*")) {
            return call("getOrderStatus", Map.of());
        }
        if (user.matches("(?s).*(в наличии|наличи|есть ли|остал).*")) {
            String reference = mentioned(user, state);
            return reference == null
                    ? text("Уточните, какой букет проверить.")
                    : call("checkStockAvailability", args("bouquetId", reference));
        }
        Matcher budget = BUDGET.matcher(user);
        boolean hasBudget = budget.find();
        if (hasBudget || user.matches("(?s).*(подбер|посовет|порекоменд|покажи|хочу|найди|нужен).*")) {
            Matcher flower = FLOWER.matcher(user);
            return call(
                    "searchBouquets",
                    args(
                            "occasion", userText,
                            "maxPrice", hasBudget ? amount(budget) : null,
                            "flowerType", flower.find() ? flower.group() : null));
        }
        if (!knowledge.startsWith("(")) {
            // Два лучших куска: поиск по словам ошибается чаще, чем поиск по смыслу
            return text(java.util.Arrays.stream(knowledge.split("\n\n"))
                    .limit(2)
                    .map(chunk -> chunk.substring(chunk.indexOf('\n') + 1))
                    .collect(java.util.stream.Collectors.joining("\n")));
        }
        return text("Я помогаю только с цветами: подберу букет, расскажу об уходе и доставке. Для кого выбираем?");
    }

    private AssistantMessage order(String original, String user, JsonNode state) {
        Matcher date = DATE.matcher(original);
        Matcher phone = PHONE.matcher(DATE.matcher(original).replaceAll(" "));
        Matcher address = ADDRESS.matcher(original);
        Matcher recipient = RECIPIENT.matcher(original);
        Matcher quantity = QUANTITY.matcher(user);
        String reference = mentioned(user, state);
        return call(
                "createOrder",
                args(
                        "bouquetId", reference == null ? "неизвестный букет" : reference,
                        "quantity", quantity.find() ? Integer.parseInt(quantity.group(1)) : 1,
                        "deliveryAddress", address.find() ? address.group(1).strip() : null,
                        "recipientName", recipient.find() ? recipient.group(1) : null,
                        "phone", phone.find() ? phone.group() : null,
                        "deliveryDate",
                                date.find()
                                        ? date.group()
                                        : user.contains("завтра")
                                                ? LocalDate.now().plusDays(1).toString()
                                                : null));
    }

    /** Букет, названный в реплике; иначе первый из последнего показа. */
    private static String mentioned(String user, JsonNode state) {
        JsonNode shown = state.path("shown");
        for (JsonNode b : shown) {
            String name = b.path("name")
                    .asText()
                    .toLowerCase(Locale.ROOT)
                    .replace('ё', 'е')
                    .split(",")[0];
            if (user.contains(name)) {
                return b.path("bouquetId").asText();
            }
        }
        Matcher quoted = Pattern.compile("[«\"]([^»\"]+)[»\"]").matcher(user);
        if (quoted.find()) {
            return quoted.group(1);
        }
        return shown.isEmpty() ? null : shown.get(0).path("bouquetId").asText();
    }

    private String explain(ToolResponseMessage.ToolResponse response) {
        JsonNode result = read(response.responseData());
        JsonNode data = result.path("data");
        String status = result.path("status").asText();
        if (data.isArray()) {
            StringBuilder text = new StringBuilder("Подобрал для вас:");
            for (int i = 0; i < Math.min(3, data.size()); i++) {
                text.append("\n• ").append(offer(data.get(i)));
            }
            return text.append("\nПроверить наличие или оформить?").toString();
        }
        if (response.name().equals("checkStockAvailability") && !data.isMissingNode() && !data.isNull()) {
            return status.equals("OK")
                    ? "Да, есть: " + offer(data) + ", в наличии "
                            + data.path("available").asInt() + " шт. Оформить?"
                    : "Букет «" + data.path("name").asText() + "» закончился. Подобрать похожий?";
        }
        if (response.name().equals("getOrderStatus") && status.equals("OK")) {
            return "Заказ «" + data.path("bouquetName").asText() + "»: "
                    + result.path("message").asText() + ".";
        }
        return result.path("message").asText("Готово.");
    }

    private static String offer(JsonNode bouquet) {
        return bouquet.path("name").asText() + " — "
                + NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru"))
                        .format(bouquet.path("priceKzt").asLong())
                + " ₸";
    }

    private AssistantMessage call(String tool, Map<String, Object> args) {
        try {
            var toolCall = new AssistantMessage.ToolCall(
                    "call-" + UUID.randomUUID(), "function", tool, json.writeValueAsString(args));
            return AssistantMessage.builder()
                    .content("")
                    .toolCalls(List.of(toolCall))
                    .build();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Mock model got a broken prompt", e);
        }
    }

    private static AssistantMessage text(String content) {
        return new AssistantMessage(content);
    }

    private static long amount(Matcher budget) {
        long value = Long.parseLong(budget.group(1).replaceAll("\\D", ""));
        return budget.group(2) == null ? value : value * 1000;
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

    private static String between(String text, String from, String to) {
        int start = text.lastIndexOf(from);
        if (start < 0) {
            return "{}";
        }
        start += from.length();
        int end = to == null ? text.length() : text.indexOf(to, start);
        return text.substring(start, end).strip();
    }

    /** Грубая оценка: у русского текста примерно три символа на токен. */
    private static int tokens(String text) {
        return text == null ? 0 : (text.length() + 2) / 3;
    }
}
