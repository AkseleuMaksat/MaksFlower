package kz.maksflower.ai.usage;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.time.Duration;
import java.util.List;
import kz.maksflower.ai.chat.Turn;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.core.Ordered;

/** Стоит внутри цикла инструментов, поэтому видит каждое обращение к модели, а не только последнее. */
public class UsageAdvisor implements CallAdvisor {
    private final Turn turn;
    private final UsageLog usage;
    private final CircuitBreaker breaker;
    private final int maxCalls;

    public UsageAdvisor(Turn turn, UsageLog usage, CircuitBreaker breaker, int maxCalls) {
        this.turn = turn;
        this.usage = usage;
        this.breaker = breaker;
        this.maxCalls = maxCalls;
    }

    /** Модель зациклилась на инструментах. Останавливаем, пока она не потратила бюджет. */
    public static class TooManyCallsException extends RuntimeException {
        TooManyCallsException(int limit) {
            super("More than " + limit + " LLM calls in one turn");
        }
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        if (turn.nextLlmCall() > maxCalls) {
            throw new TooManyCallsException(maxCalls);
        }
        long start = System.nanoTime();
        String requested = request.prompt().getOptions() == null
                ? "unknown"
                : String.valueOf(request.prompt().getOptions().getModel());
        try {
            ChatClientResponse response = breaker.executeSupplier(() -> chain.nextCall(request));
            var chat = response.chatResponse();
            var tokens = chat.getMetadata().getUsage();
            List<String> tools = chat.getResults().stream()
                    .flatMap(g -> g.getOutput().getToolCalls().stream())
                    .map(AssistantMessage.ToolCall::name)
                    .toList();
            String model = chat.getMetadata().getModel() == null
                            || chat.getMetadata().getModel().isBlank()
                    ? requested
                    : chat.getMetadata().getModel();
            turn.llmAnswered(model, tokens.getPromptTokens(), tokens.getCompletionTokens());
            usage.record(
                    turn,
                    new UsageLog.Call(
                            model, tokens.getPromptTokens(), tokens.getCompletionTokens(), since(start), tools, null));
            return response;
        } catch (RuntimeException e) {
            usage.record(turn, new UsageLog.Call(requested, 0, 0, since(start), List.of(), e.toString()));
            throw e;
        }
    }

    private static Duration since(long start) {
        return Duration.ofNanos(System.nanoTime() - start);
    }

    @Override
    public String getName() {
        return "usage";
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 100;
    }
}
