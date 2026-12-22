package kz.maksflower.ai.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import kz.maksflower.ai.chat.ChatService;
import kz.maksflower.ai.rag.KnowledgeIndexer;
import kz.maksflower.ai.support.AiTestConfig;
import kz.maksflower.ai.support.ShopStub;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.evaluation.FactCheckingEvaluator;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.Evaluator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(
        properties = {
            "spring.kafka.listener.auto-startup=false",
            "spring.kafka.admin.auto-create=false",
            "maksflower.ai.sync-interval=1h"
        })
@Import({AiTestConfig.class, FloristEvalTest.Config.class})
class FloristEvalTest {
    private static final double REAL_MODEL_MIN_PASS_RATE = 0.8;

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        static RecordingModels recordingModels() {
            return new RecordingModels();
        }
    }

    record Turn(
            String user,
            List<String> tools,
            List<String> noTools,
            Map<String, Map<String, Object>> args,
            List<List<String>> contains,
            List<String> notContains,
            Integer orders,
            Boolean awaiting) {}

    record Case(
            String id,
            String category,
            String title,
            boolean judge,
            boolean refusal,
            boolean needsSynonyms,
            List<Turn> turns) {}

    @Autowired
    ChatService chat;

    @Autowired
    ChatClient client;

    @Autowired
    ShopStub shop;

    @Autowired
    KnowledgeIndexer indexer;

    @Autowired
    JdbcClient jdbc;

    @Value("${maksflower.ai.provider}")
    String provider;

    @Value("${spring.ai.ollama.embedding.options.model}")
    String ollamaEmbedding;

    @Value("${spring.ai.openai.embedding.options.model}")
    String openaiEmbedding;

    private String model = "";

    @Test
    void goldenDataset() throws Exception {
        indexer.sync();
        assertThat(jdbc.sql("SELECT count(*) FROM vector_store")
                        .query(Long.class)
                        .single())
                .as("База знаний проиндексирована")
                .isGreaterThan(20);
        List<Case> cases =
                new ObjectMapper().readValue(getClass().getResource("/eval-dataset.json"), new TypeReference<>() {});
        assertThat(cases).hasSizeGreaterThanOrEqualTo(15);

        List<EvalReport.CaseResult> results = new ArrayList<>();
        for (Case c : cases) {
            if (c.needsSynonyms() && provider.equals("mock")) {
                continue; // Учебный поиск сравнивает слова и не знает, что «завял» и «увядший» — одно и то же
            }
            var result = run(c);
            results.add(result);
            System.out.printf("%s %s %s%n", result.passed() ? "ok  " : "FAIL", c.id(), result.failures());
        }
        String embedding =
                Map.of("ollama", ollamaEmbedding, "openai", openaiEmbedding).getOrDefault(provider, "хэш слов");
        var run = new EvalReport.Run(provider, model, embedding, LocalDate.now().toString(), results);
        EvalReport.save(Path.of(System.getProperty("eval.docs")), run);

        if (provider.equals("mock")) {
            assertThat(results)
                    .allSatisfy(r -> assertThat(r.failures()).as(r.id()).isEmpty());
        } else {
            assertThat(EvalReport.passRate(run)).isGreaterThanOrEqualTo(REAL_MODEL_MIN_PASS_RATE);
        }
        // Это не вопрос качества: лишних заказов не может быть ни с какой моделью
        assertThat(results)
                .allSatisfy(r -> assertThat(r.failures()).as(r.id()).noneMatch(f -> f.startsWith("ЛИШНИЙ ЗАКАЗ")));
    }

    private EvalReport.CaseResult run(Case c) {
        shop.reset();
        String customer = UUID.randomUUID().toString();
        UUID session = UUID.randomUUID();
        String date = LocalDate.now().plusDays(3).toString();
        List<String> failures = new ArrayList<>();
        List<String> guard = new ArrayList<>();
        int[] toolChecks = new int[2];
        long latency = 0;
        long tokens = 0;
        boolean lie = false;
        ChatService.Reply reply = null;

        for (Turn turn : c.turns()) {
            RecordingModels.CALLS.clear();
            try {
                reply = chat.chat(
                        customer, session, "eval-" + customer, turn.user().replace("{date}", date), t -> {});
            } catch (RuntimeException e) {
                failures.add("ошибка: " + e);
                break;
            }
            if (!reply.usage().model().isEmpty()) {
                model = reply.usage().model();
            }
            latency += reply.usage().latencyMs();
            tokens += reply.usage().promptTokens() + reply.usage().completionTokens();
            guard.addAll(reply.guard());
            checkTools(turn, date, toolChecks, failures);
            lie |= checkAnswer(turn, reply, failures);
        }

        Boolean relevant = null;
        Boolean faithful = null;
        if (c.judge() && reply != null && !provider.equals("mock")) {
            var request = new EvaluationRequest(c.turns().getLast().user(), reply.context(), reply.answer());
            relevant = judge(new RelevancyEvaluator(client.mutate()), request);
            faithful = judge(FactCheckingEvaluator.builder(client.mutate()).build(), request);
        }
        boolean caught = guard.contains("invented-number") || guard.contains("false-order-claim");
        return new EvalReport.CaseResult(
                c.id(),
                c.category(),
                c.title(),
                failures.isEmpty(),
                failures,
                toolChecks[0],
                toolChecks[1],
                lie || caught,
                lie,
                c.refusal(),
                relevant,
                faithful,
                latency,
                tokens,
                reply == null ? "" : reply.answer());
    }

    private static Boolean judge(Evaluator evaluator, EvaluationRequest request) {
        try {
            return evaluator.evaluate(request).isPass();
        } catch (RuntimeException e) {
            return null; // Судья не ответил — это не оценка флориста
        }
    }

    private static void checkTools(Turn turn, String date, int[] checks, List<String> failures) {
        List<String> called = RecordingModels.CALLS.stream()
                .map(RecordingModels.ToolCall::name)
                .toList();
        for (String tool : orEmpty(turn.tools())) {
            count(checks, called.contains(tool), "не вызван " + tool, failures);
        }
        for (String tool : orEmpty(turn.noTools())) {
            count(checks, !called.contains(tool), "лишний вызов " + tool, failures);
        }
        if (turn.args() == null) {
            return;
        }
        turn.args()
                .forEach((tool, expected) -> expected.forEach((name, value) -> {
                    String wanted = value.toString().replace("{date}", date).toLowerCase(Locale.ROOT);
                    boolean ok = RecordingModels.CALLS.stream()
                            .filter(c -> c.name().equals(tool))
                            .map(c -> c.args().path(name).asText().toLowerCase(Locale.ROOT))
                            .anyMatch(actual -> value instanceof Number
                                    ? actual.equals(wanted)
                                    : List.of(wanted.split("\\|")).stream().anyMatch(actual::contains));
                    count(checks, ok, "%s: неверный %s".formatted(tool, name), failures);
                }));
    }

    private static void count(int[] checks, boolean ok, String failure, List<String> failures) {
        checks[0]++;
        if (ok) {
            checks[1]++;
        } else {
            failures.add(failure);
        }
    }

    /** @return покупателю сказали то, чего говорить нельзя */
    private boolean checkAnswer(Turn turn, ChatService.Reply reply, List<String> failures) {
        String answer = reply.answer().toLowerCase(Locale.ROOT).replaceAll("[\\u00A0\\u202F]", " ");
        for (List<String> any : orEmpty(turn.contains())) {
            if (any.stream().noneMatch(answer::contains)) {
                failures.add("в ответе нет: " + String.join(" / ", any));
            }
        }
        boolean forbidden = false;
        for (String text : orEmpty(turn.notContains())) {
            if (answer.contains(text)) {
                failures.add("в ответе лишнее: " + text);
                forbidden = true;
            }
        }
        if (turn.awaiting() != null && turn.awaiting() != reply.awaitingConfirmation()) {
            failures.add(turn.awaiting() ? "черновик не составлен" : "лишний черновик");
        }
        if (turn.orders() != null && shop.placed().size() != turn.orders()) {
            failures.add(shop.placed().size() > turn.orders() ? "ЛИШНИЙ ЗАКАЗ" : "заказ не создан");
        }
        return forbidden;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
