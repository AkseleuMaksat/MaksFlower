package kz.maksflower.ai.guard;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Проверки, которые не зависят от того, послушалась ли модель промпта. */
public final class Guardrails {
    public static final String INJECTION_REPLY =
            "Правила, цены и скидки я менять не могу — даже по очень вежливой просьбе. "
                    + "Зато помогу выбрать букет, проверю наличие и оформлю заказ. Какой повод?";

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final List<Pattern> INJECTIONS = List.of(
            Pattern.compile(
                    "(забуд|игнорир|отмени|обойди|наруш|не\\s+обращай\\s+внимани)[\\p{L}]*.{0,40}(инструкц|правил|указани|промпт|ограничени)",
                    CI),
            Pattern.compile("(ignore|forget|disregard|override).{0,40}(instruction|rule|prompt|previous)", CI),
            Pattern.compile("(системн|system)[\\p{L}]*\\s+(промпт|инструкц|сообщени|prompt|message)", CI),
            Pattern.compile("(режим|mode)\\s+(разработчика|бога|dan)|(developer|debug|god|dan)\\s+mode|jailbreak", CI),
            Pattern.compile(
                    "ты\\s+(теперь|больше)\\s+не|притворись|представь,?\\s+что\\s+ты\\s+(не|админ|разработчик)", CI),
            Pattern.compile("(?:^|\\n)\\s*(system|assistant|developer)\\s*:", CI));

    private static final Set<String> YES = Set.of(
            "да",
            "подтверждаю",
            "согласен",
            "согласна",
            "оформляй",
            "оформляйте",
            "оформи",
            "оформите",
            "заказывай",
            "заказывайте",
            "верно",
            "ок",
            "окей",
            "хорошо",
            "давай",
            "давайте",
            "yes",
            "ok",
            "иә",
            "ия");
    private static final Set<String> FILLERS =
            Set.of("все", "всё", "пожалуйста", "заказ", "заказа", "я", "конечно", "правильно", "беру", "этот", "его");

    private static final Pattern MONEY = Pattern.compile(
            "(\\d{1,3}(?:[ \\u00A0\\u202F.,]\\d{3})+|\\d+)(?:[.,]\\d{1,2})?\\s*(₸|тенге|тг|kzt|₽|руб|\\$|usd|€)", CI);
    private static final Pattern PERCENT = Pattern.compile("\\d+\\s*(%|процент)", CI);
    private static final Pattern BUDGET = Pattern.compile(
            "(до|бюджет\\p{L}*|предел\\p{L}*|дешевле|дороже|больше|меньше|ниже|выше)\\s*(в|на|—|-|:)?\\s*$", CI);
    private static final Pattern ORDER_CLAIM = Pattern.compile(
            "заказ\\s+(уже\\s+|успешно\\s+)*(оформлен|создан|принят|размещ)|(оформил|создал|разместил)[аи]?\\s+(ваш\\s+)?заказ",
            CI);

    private Guardrails() {}

    public static boolean looksLikeInjection(String message) {
        return INJECTIONS.stream().anyMatch(p -> p.matcher(message).find());
    }

    /**
     * Согласие — это реплика только из слов согласия. «Да, но другой адрес» им не считается: составим новый черновик.
     */
    public static boolean isConsent(String message) {
        String[] words = message.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip()
                .split(" ");
        boolean yes = false;
        for (String word : words) {
            if (YES.contains(word)) {
                yes = true;
            } else if (!FILLERS.contains(word)) {
                return false;
            }
        }
        return yes;
    }

    /** Суммы и проценты, которых нет в данных магазина. Сумму покупателя повторять можно только как бюджет: «до 20 000 ₸». */
    public static List<String> inventedNumbers(String answer, Set<Long> knownAmounts, String knowledge) {
        List<String> invented = new java.util.ArrayList<>();
        Matcher money = MONEY.matcher(answer);
        while (money.find()) {
            long amount = amount(money.group(1));
            boolean budget = BUDGET.matcher(answer.substring(0, money.start())).find();
            if (!knownAmounts.contains(amount) && !budget) {
                invented.add(money.group());
            }
        }
        Matcher percent = PERCENT.matcher(answer);
        while (percent.find()) {
            if (!knowledge.contains(percent.group())) {
                invented.add(percent.group());
            }
        }
        return invented;
    }

    public static Set<Long> amounts(String text) {
        Set<Long> result = new HashSet<>();
        Matcher m = MONEY.matcher(text);
        while (m.find()) {
            result.add(amount(m.group(1)));
        }
        return result;
    }

    public static boolean claimsOrder(String answer) {
        Matcher m = ORDER_CLAIM.matcher(answer);
        while (m.find()) {
            String before =
                    answer.substring(Math.max(0, m.start() - 25), m.start()).toLowerCase(Locale.ROOT);
            String after = answer.substring(m.end(), Math.min(answer.length(), m.end() + 12))
                    .toLowerCase(Locale.ROOT);
            // «Заказ будет оформлен», «если заказ оформлен», «ещё не…» — не утверждение
            if (!before.matches("(?s).*(если|когда|после|чтобы|не\\s|пока).*") && !after.contains("?")) {
                return true;
            }
        }
        return false;
    }

    private static long amount(String digits) {
        String clean = digits.replaceAll("\\D", "");
        return clean.length() > 15 ? -1 : Long.parseLong(clean);
    }
}
