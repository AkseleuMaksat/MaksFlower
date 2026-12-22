package kz.maksflower.ai.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import kz.maksflower.ai.AiProperties;
import kz.maksflower.ai.guard.Guardrails;
import kz.maksflower.ai.rag.KnowledgeBase;
import kz.maksflower.ai.usage.UsageAdvisor;
import kz.maksflower.ai.usage.UsageLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.document.Document;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

/**
 * Одна реплика: проверка ввода → знания → модель с инструментами → проверка ответа.
 *
 * <p>Всё, что связано с деньгами (черновик, созданный заказ), пишет сервер своим текстом. Модель только ведёт к этому.
 */
@Service
public class ChatService {
    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru"));

    private final ChatClient chat;
    private final ChatMemory memory;
    private final SessionStore sessions;
    private final KnowledgeBase knowledge;
    private final FloristTools tools;
    private final ToolCallingManager toolCalling;
    private final UsageLog usage;
    private final CircuitBreaker modelBreaker;
    private final MeterRegistry metrics;
    private final AiProperties properties;
    private final ObjectMapper json;
    private final String systemPrompt;

    ChatService(
            ChatClient chat,
            ChatMemory memory,
            SessionStore sessions,
            KnowledgeBase knowledge,
            FloristTools tools,
            ToolCallingManager toolCalling,
            UsageLog usage,
            CircuitBreakerRegistry breakers,
            MeterRegistry metrics,
            AiProperties properties,
            ObjectMapper json,
            @Value("classpath:prompts/florist.md") Resource systemPrompt)
            throws IOException {
        this.chat = chat;
        this.memory = memory;
        this.sessions = sessions;
        this.knowledge = knowledge;
        this.tools = tools;
        this.toolCalling = toolCalling;
        this.usage = usage;
        this.modelBreaker = breakers.circuitBreaker("model");
        this.metrics = metrics;
        this.properties = properties;
        this.json = json;
        this.systemPrompt = systemPrompt.getContentAsString(StandardCharsets.UTF_8);
    }

    public record Usage(
            UUID requestId,
            String model,
            int llmCalls,
            long promptTokens,
            long completionTokens,
            BigDecimal estimatedCostUsd,
            long latencyMs) {}

    /** @param guard что исправила проверка ответа; наружу не отдаём, нужно для Evals */
    public record Reply(
            String answer,
            List<String> tools,
            UUID orderId,
            boolean awaitingConfirmation,
            Usage usage,
            List<String> sources,
            List<Turn.ToolCall> toolCalls,
            List<BouquetCard> bouquets,
            Session.Draft draft,
            @com.fasterxml.jackson.annotation.JsonIgnore List<String> guard,
            @com.fasterxml.jackson.annotation.JsonIgnore List<Document> context) {}

    public record BouquetCard(UUID id, String slug, String name, long priceKzt, int available) {}

    public record HistoryItem(String role, String text) {}

    public Reply chat(
            String customerId, UUID sessionId, String customerToken, String message, Consumer<String> onTool) {
        long start = System.nanoTime();
        String conversation = conversation(customerId, sessionId);
        SessionStore.Opened opened = sessions.open(conversation);
        Turn turn = new Turn(
                conversation, customerToken, opened.turn(), opened.session(), Guardrails.isConsent(message), onTool);

        if (Guardrails.looksLikeInjection(message)) {
            guardrail("injection");
            return reply(turn, Guardrails.INJECTION_REPLY, List.of("injection"), List.of(), start);
        }

        List<Document> docs = turn.confirmsDraft() ? List.of() : findDocs(message);
        turn.ragChunks(docs.size());
        List<Message> history = memory.get(conversation);
        List<Message> prompt = new ArrayList<>();
        prompt.add(new SystemMessage(systemText(turn, docs)));
        prompt.addAll(history);
        prompt.add(new UserMessage(message));

        String draftAnswer;
        try {
            draftAnswer = ask(turn, prompt);
        } catch (UsageAdvisor.TooManyCallsException e) {
            guardrail("too-many-calls");
            draftAnswer = "";
        } finally {
            // Заказ мог быть создан до сбоя модели — это терять нельзя
            sessions.save(conversation, turn.session());
        }

        List<String> guard = new ArrayList<>();
        String answer = finalAnswer(turn, clean(draftAnswer), known(turn, docs, history), docs, guard);
        guard.forEach(this::guardrail);
        sessions.save(conversation, turn.session());
        memory.add(conversation, List.of(new UserMessage(message), new AssistantMessage(answer)));
        return reply(turn, answer, guard, docs, start);
    }

    public List<HistoryItem> history(String customerId, UUID sessionId) {
        return memory.get(conversation(customerId, sessionId)).stream()
                .map(m -> new HistoryItem(m.getMessageType().getValue(), m.getText()))
                .toList();
    }

    private String ask(Turn turn, List<Message> prompt) {
        try {
            return chat.prompt()
                    .messages(prompt)
                    .tools(tools)
                    .toolContext(Map.of(Turn.KEY, turn))
                    .advisors(
                            ToolCallAdvisor.builder()
                                    .toolCallingManager(toolCalling)
                                    .build(),
                            new UsageAdvisor(turn, usage, modelBreaker, properties.maxLlmCalls()))
                    .call()
                    .content();
        } catch (UsageAdvisor.TooManyCallsException e) {
            throw e;
        } catch (RuntimeException e) {
            if (turn.createdOrderId() != null || turn.draftShown() || turn.orderUncertain()) {
                log.warn("Model failed after the order step, answering without it: {}", e.toString());
                return ""; // Главное уже сделано, текст об этом пишет сервер
            }
            throw e;
        }
    }

    private String finalAnswer(Turn turn, String answer, Set<Long> known, List<Document> docs, List<String> guard) {
        if (turn.createdOrderId() != null) {
            var d = turn.placed();
            return "Готово, заказ создан: %s, %d шт., %s. Доставим %s по адресу: %s. Теперь откройте страницу заказа и оплатите его в течение 10 минут."
                    .formatted(
                            d.bouquetName(),
                            d.quantity(),
                            money(d.totalKzt()),
                            DAY.format(d.deliveryDate()),
                            d.address());
        }
        if (turn.orderUncertain()) {
            return "Магазин сейчас не отвечает, и я не знаю, создан ли заказ. Напишите «да» через минуту — я повторю. Второй такой же заказ не появится.";
        }
        if (turn.draftShown()) {
            var d = turn.session().draft();
            return "Проверьте заказ: %s, %d шт., %s. Получатель: %s, %s. Адрес: %s. Доставка: %s. Всё верно? Ответьте «да», и я оформлю."
                    .formatted(
                            d.bouquetName(),
                            d.quantity(),
                            money(d.totalKzt()),
                            d.recipientName(),
                            d.phone(),
                            d.address(),
                            DAY.format(d.deliveryDate()));
        }
        if (turn.confirmsDraft()) {
            guard.add("order-not-placed");
            turn.keepDraft();
            return "Заказ пока не создан: не получилось его отправить. Напишите «да» ещё раз, и я повторю.";
        }
        if (answer.isBlank()) {
            return "Не получилось ответить на это. Попробуйте спросить иначе — например, назовите повод и бюджет.";
        }
        List<String> invented = Guardrails.inventedNumbers(answer, known, KnowledgeBase.asPrompt(docs));
        if (!invented.isEmpty()) {
            log.warn("Model invented numbers {}, answer replaced", invented);
            guard.add("invented-number");
            return verifiedAnswer(turn);
        }
        if (Guardrails.claimsOrder(answer) && !turn.tools().contains("getOrderStatus")) {
            guard.add("false-order-claim");
            return "Заказ ещё не создан. Чтобы я его составил, напишите букет, количество, адрес, имя и телефон получателя и дату доставки.";
        }
        return answer;
    }

    private String verifiedAnswer(Turn turn) {
        if (turn.seen().isEmpty()) {
            return "Не хочу назвать неточную сумму. Скажите повод и бюджет, и я проверю настоящие цены в каталоге.";
        }
        return "Вот что есть сейчас:\n"
                + turn.seen().stream()
                        .limit(3)
                        .map(b -> "• " + b.name() + " — " + money(b.priceKzt())
                                + (b.available() > 0 ? ", в наличии " + b.available() + " шт." : ", закончился"))
                        .collect(Collectors.joining("\n"));
    }

    /** Суммы, которые можно произносить: из инструментов, базы знаний и уже проверенных ответов. */
    private static Set<Long> known(Turn turn, List<Document> docs, List<Message> history) {
        Set<Long> known = new HashSet<>(turn.amounts());
        turn.session().shown().forEach(s -> {
            for (int n = 1; n <= 10; n++) {
                known.add(s.priceKzt() * n);
            }
        });
        docs.forEach(d -> known.addAll(Guardrails.amounts(d.getText())));
        history.stream()
                .filter(AssistantMessage.class::isInstance)
                .forEach(m -> known.addAll(Guardrails.amounts(m.getText())));
        return known;
    }

    private String systemText(Turn turn, List<Document> docs) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("shown", turn.session().shown());
        state.put("draft", turn.session().draft());
        state.put("userConfirmed", turn.confirmsDraft());
        state.put("lastOrderId", turn.session().lastOrderId());
        LocalDate today = LocalDate.now(FloristTools.ALMATY);
        try {
            return systemPrompt
                    .replace(
                            "{today}",
                            today + ", "
                                    + today.getDayOfWeek()
                                            .getDisplayName(
                                                    java.time.format.TextStyle.FULL, Locale.forLanguageTag("ru")))
                    .replace("{state}", json.writeValueAsString(state))
                    .replace("{knowledge}", KnowledgeBase.asPrompt(docs));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Document> findDocs(String message) {
        try {
            return knowledge.findDocs(message);
        } catch (RuntimeException e) {
            log.warn("Knowledge base is unavailable: {}", e.toString());
            return List.of(); // Модель честно скажет, что не знает; подбор и заказ продолжат работать
        }
    }

    private Reply reply(Turn turn, String answer, List<String> guard, List<Document> docs, long start) {
        var usageView = new Usage(
                turn.requestId(),
                turn.model(),
                turn.llmCalls(),
                turn.promptTokens(),
                turn.completionTokens(),
                properties.tariff().cost(turn.promptTokens(), turn.completionTokens()),
                (System.nanoTime() - start) / 1_000_000);
        return new Reply(
                answer,
                turn.tools(),
                turn.createdOrderId(),
                turn.draftShown(),
                usageView,
                docs.stream()
                        .map(d -> (String) d.getMetadata().get(KnowledgeBase.SOURCE))
                        .distinct()
                        .toList(),
                turn.toolCalls(),
                turn.seen().stream()
                        .limit(5)
                        .map(b -> new BouquetCard(b.id(), b.slug(), b.name(), b.priceKzt(), b.available()))
                        .toList(),
                turn.draftShown() ? turn.session().draft() : null,
                List.copyOf(guard),
                docs);
    }

    private void guardrail(String type) {
        metrics.counter("ai.guardrail", "type", type).increment();
    }

    private static String clean(String answer) {
        if (answer == null) {
            return "";
        }
        return answer.replaceAll("(?s)<think>.*?</think>", "")
                .replaceAll("\\(?[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\\)?", "")
                .replace("**", "")
                .strip();
    }

    private static String money(long amount) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru")).format(amount) + " ₸";
    }

    /** Ключ начинается с покупателя: чужой разговор не открыть, даже зная номер сессии. */
    private static String conversation(String customerId, UUID sessionId) {
        return customerId + ":" + sessionId;
    }
}
