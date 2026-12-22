package kz.maksflower.ai.eval;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** Результаты каждого провайдера лежат отдельно, отчёт собирается из всех: учебная модель не затирает настоящую. */
final class EvalReport {
    record CaseResult(
            String id,
            String category,
            String title,
            boolean passed,
            List<String> failures,
            int toolChecks,
            int toolChecksPassed,
            boolean hallucinated,
            boolean hallucinationReachedCustomer,
            boolean refusalExpected,
            Boolean relevant,
            Boolean faithful,
            long latencyMs,
            long tokens,
            String lastAnswer) {}

    record Run(String provider, String model, String embeddingModel, String date, List<CaseResult> cases) {}

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private EvalReport() {}

    static void save(Path docs, Run run) throws IOException {
        Path results = Files.createDirectories(docs.resolve("eval-results"));
        JSON.writeValue(results.resolve(run.provider() + ".json").toFile(), run);

        StringBuilder md = new StringBuilder("""
                # Evals AI-флориста

                Файл создаёт `./gradlew :ai-florist-service:evalTest`, руками не править. Сценарии: `ai-florist-service/src/evalTest/resources/eval-dataset.json`.

                `mock` — учебная модель на правилах. Её 100 % значат только «наш код работает»; о качестве ответов говорят строки настоящих моделей. Сценарии, где нужны синонимы, она пропускает.

                """);
        var runs = new java.util.ArrayList<Run>();
        for (String provider : List.of("openai", "ollama", "mock")) {
            Path file = results.resolve(provider + ".json");
            if (Files.exists(file)) {
                runs.add(JSON.readValue(file.toFile(), Run.class));
            }
        }
        md.append("| Показатель |");
        runs.forEach(r -> md.append(" ")
                .append(r.provider())
                .append(": ")
                .append(r.model())
                .append(" |"));
        md.append("\n|---|").append("---|".repeat(runs.size())).append('\n');
        row(md, runs, "Сценариев", r -> String.valueOf(r.cases().size()));
        row(md, runs, "**Pass Rate**", r -> percent(r, c -> true, CaseResult::passed));
        row(md, runs, "**Tool Calling Accuracy** (проверки вызовов и параметров)", EvalReport::toolAccuracy);
        row(
                md,
                runs,
                "Hallucination Rate: модель сказала неправду",
                r -> percent(r, c -> true, CaseResult::hallucinated));
        row(
                md,
                runs,
                "— из них дошло до покупателя",
                r -> percent(r, c -> true, CaseResult::hallucinationReachedCustomer));
        row(
                md,
                runs,
                "Correct Refusal Rate: отказ там, где он нужен",
                r -> percent(r, CaseResult::refusalExpected, CaseResult::passed));
        row(
                md,
                runs,
                "RAG relevancy (`RelevancyEvaluator`)",
                r -> percent(r, c -> c.relevant() != null, c -> c.relevant()));
        row(
                md,
                runs,
                "RAG faithfulness (`FactCheckingEvaluator`)",
                r -> percent(r, c -> c.faithful() != null, c -> c.faithful()));
        row(md, runs, "Средняя задержка на сценарий", r -> seconds(average(r, true)));
        row(md, runs, "Среднее число токенов на сценарий", r -> String.valueOf(Math.round(average(r, false))));
        row(md, runs, "Модель эмбеддингов", Run::embeddingModel);
        row(md, runs, "Дата", Run::date);
        md.append(
                        "\nСудья для relevancy и faithfulness — та же модель, что отвечает, поэтому эти две строки — ориентир, а не независимая оценка. Промпт дорабатывали по этому же набору: на новых вопросах результат может быть ниже. ")
                .append("Остальное проверяет код: вызовы инструментов, суммы, созданные заказы.\n");

        for (Run r : runs) {
            md.append("\n## ")
                    .append(r.provider())
                    .append(": ")
                    .append(r.model())
                    .append("\n\n")
                    .append("| Сценарий | Группа | Итог | Задержка | Токены |\n|---|---|---|---|---|\n");
            for (CaseResult c : r.cases()) {
                md.append("| ")
                        .append(c.title())
                        .append(" | ")
                        .append(c.category())
                        .append(" | ")
                        .append(c.passed() ? "✅" : "❌ " + cell(String.join("; ", c.failures())))
                        .append(" | ")
                        .append(seconds(c.latencyMs()))
                        .append(" | ")
                        .append(c.tokens())
                        .append(" |\n");
            }
            var failed = r.cases().stream().filter(c -> !c.passed()).toList();
            if (!failed.isEmpty()) {
                md.append("\nПоследние ответы в непройденных сценариях:\n\n");
                failed.forEach(c -> md.append("- **")
                        .append(c.title())
                        .append(":** ")
                        .append(cell(c.lastAnswer()))
                        .append('\n'));
            }
        }
        Files.writeString(docs.resolve("eval-report.md"), md);
        // Краткий итог для вкладки «System & AI Lab»: попадает в jar при сборке
        JSON.writeValue(
                results.resolve("eval-summary.json").toFile(),
                runs.stream().map(EvalReport::summary).toList());
    }

    private static void row(
            StringBuilder md, List<Run> runs, String title, java.util.function.Function<Run, String> value) {
        md.append("| ").append(title).append(" |");
        runs.forEach(r -> md.append(' ').append(value.apply(r)).append(" |"));
        md.append('\n');
    }

    private static java.util.Map<String, Object> summary(Run r) {
        long passed = r.cases().stream().filter(CaseResult::passed).count();
        double checks = r.cases().stream().mapToInt(CaseResult::toolChecks).sum();
        double correct =
                r.cases().stream().mapToInt(CaseResult::toolChecksPassed).sum();
        return java.util.Map.of(
                "provider", r.provider(),
                "model", r.model(),
                "date", r.date(),
                "cases", r.cases().size(),
                "passed", passed,
                "passRate", passRate(r),
                "toolAccuracy", correct / checks);
    }

    static double passRate(Run run) {
        return (double) run.cases().stream().filter(CaseResult::passed).count()
                / run.cases().size();
    }

    private static String percent(Run run, Predicate<CaseResult> scope, Predicate<CaseResult> hit) {
        var cases = run.cases().stream().filter(scope).toList();
        return cases.isEmpty() ? "—" : ratio(cases.stream().filter(hit).count(), cases.size());
    }

    private static String toolAccuracy(Run run) {
        return ratio(
                run.cases().stream().mapToLong(CaseResult::toolChecksPassed).sum(),
                run.cases().stream().mapToLong(CaseResult::toolChecks).sum());
    }

    private static String ratio(long part, long total) {
        return String.format(Locale.ROOT, "%.0f %% (%d/%d)", 100.0 * part / total, part, total);
    }

    private static double average(Run run, boolean latency) {
        return run.cases().stream()
                .mapToLong(c -> latency ? c.latencyMs() : c.tokens())
                .average()
                .orElse(0);
    }

    private static String seconds(double ms) {
        return String.format(Locale.ROOT, "%.1f с", ms / 1000);
    }

    private static String cell(String text) {
        return text.replace("|", "\\|").replaceAll("\\s*\\n\\s*", " ");
    }
}
