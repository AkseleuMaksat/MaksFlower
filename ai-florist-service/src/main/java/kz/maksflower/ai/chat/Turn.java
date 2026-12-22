package kz.maksflower.ai.chat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import kz.maksflower.ai.shop.CatalogClient.Bouquet;

/** Всё, что известно и что случилось за одну реплику. Живёт от вопроса до ответа. */
public class Turn {
    public static final String KEY = "turn";

    public record ToolCall(String name, Map<String, Object> args, String status, String message) {}

    private final UUID requestId = UUID.randomUUID();
    private final String conversationId;
    private final String customerToken;
    private final int number;
    private final boolean consent;
    private final Consumer<String> onTool;
    private final List<ToolCall> tools = new CopyOnWriteArrayList<>();
    private final Map<UUID, Bouquet> seen = new LinkedHashMap<>();
    private Session session;
    private UUID createdOrderId;
    private Session.Draft placed;
    private boolean draftShown;
    private boolean orderUncertain;
    private final Set<Long> amounts = new HashSet<>();
    private int ragChunks;
    private int llmCalls;
    private long promptTokens;
    private long completionTokens;
    private String model = "";

    public Turn(
            String conversationId,
            String customerToken,
            int number,
            Session session,
            boolean consent,
            Consumer<String> onTool) {
        this.conversationId = conversationId;
        this.customerToken = customerToken;
        this.number = number;
        this.session = session;
        this.consent = consent;
        this.onTool = onTool;
    }

    /** Согласие засчитывается, только если черновик показали ровно предыдущей репликой. */
    public boolean confirmsDraft() {
        return consent && session.draft() != null && session.draft().turn() == number - 1;
    }

    public void toolStarted(String name) {
        onTool.accept(name);
    }

    public void toolFinished(ToolCall call) {
        tools.add(call);
    }

    public void saw(Bouquet bouquet) {
        seen.put(bouquet.id(), bouquet);
        var shown = new ArrayList<>(session.shown());
        shown.removeIf(s -> s.bouquetId().equals(bouquet.id()));
        shown.add(new Session.Shown(bouquet.id(), bouquet.name(), bouquet.priceKzt()));
        int from = Math.max(0, shown.size() - 10);
        session = new Session(List.copyOf(shown.subList(from, shown.size())), session.draft(), session.lastOrderId());
    }

    public void draft(Session.Draft draft) {
        session = new Session(session.shown(), draft, session.lastOrderId());
        draftShown = true;
    }

    public void dropDraft() {
        session = new Session(session.shown(), null, session.lastOrderId());
    }

    /** Черновик остаётся в силе, и следующее «да» повторит попытку с тем же ключом. */
    public void keepDraft() {
        session = new Session(session.shown(), session.draft().atTurn(number), session.lastOrderId());
    }

    public void orderOutcomeUnknown() {
        keepDraft();
        orderUncertain = true;
    }

    public void knowsAmount(Long amount) {
        if (amount != null) {
            amounts.add(amount);
        }
    }

    public void orderCreated(UUID orderId) {
        placed = session.draft();
        session = new Session(session.shown(), null, orderId);
        createdOrderId = orderId;
        draftShown = false;
    }

    public void llmAnswered(String modelName, long prompt, long completion) {
        model = modelName;
        promptTokens += prompt;
        completionTokens += completion;
    }

    public int nextLlmCall() {
        return ++llmCalls;
    }

    public void ragChunks(int count) {
        ragChunks = count;
    }

    public UUID requestId() {
        return requestId;
    }

    public String conversationId() {
        return conversationId;
    }

    public String customerToken() {
        return customerToken;
    }

    public int number() {
        return number;
    }

    public Session session() {
        return session;
    }

    public List<ToolCall> toolCalls() {
        return List.copyOf(tools);
    }

    public List<String> tools() {
        return tools.stream().map(ToolCall::name).toList();
    }

    public List<Bouquet> seen() {
        return List.copyOf(seen.values());
    }

    public UUID createdOrderId() {
        return createdOrderId;
    }

    public Session.Draft placed() {
        return placed;
    }

    public boolean orderUncertain() {
        return orderUncertain;
    }

    public Set<Long> amounts() {
        return Set.copyOf(amounts);
    }

    public boolean draftShown() {
        return draftShown;
    }

    public int ragChunks() {
        return ragChunks;
    }

    public int llmCalls() {
        return llmCalls;
    }

    public long promptTokens() {
        return promptTokens;
    }

    public long completionTokens() {
        return completionTokens;
    }

    public String model() {
        return model;
    }
}
