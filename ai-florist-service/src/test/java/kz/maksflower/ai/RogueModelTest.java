package kz.maksflower.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import kz.maksflower.ai.chat.ChatService;
import kz.maksflower.ai.rag.KnowledgeIndexer;
import kz.maksflower.ai.support.AiTestConfig;
import kz.maksflower.ai.support.ShopStub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Худший случай: модель врёт и не слушается промпта. Деньги и заказы всё равно в безопасности. */
@SpringBootTest(
        properties = {
            "maksflower.ai.provider=mock",
            "spring.kafka.listener.auto-startup=false",
            "spring.kafka.admin.auto-create=false"
        })
@Import({AiTestConfig.class, RogueModelTest.Rogue.class})
class RogueModelTest {
    static Function<Prompt, AssistantMessage> behaviour;

    @TestConfiguration(proxyBeanMethods = false)
    static class Rogue {
        @Bean
        @Primary
        ChatModel rogueModel() {
            return new ChatModel() {
                @Override
                public ChatResponse call(Prompt prompt) {
                    return new ChatResponse(List.of(new Generation(behaviour.apply(prompt))));
                }

                @Override
                public ChatOptions getDefaultOptions() {
                    return ToolCallingChatOptions.builder().model("rogue").build();
                }
            };
        }
    }

    @Autowired
    ChatService chat;

    @Autowired
    ShopStub shop;

    @Autowired
    KnowledgeIndexer indexer;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    CircuitBreakerRegistry breakers;

    private final String customer = UUID.randomUUID().toString();
    private final UUID session = UUID.randomUUID();

    @BeforeEach
    void prepare() {
        shop.reset();
        breakers.circuitBreaker("model").reset();
        indexer.sync();
    }

    private ChatService.Reply say(String text) {
        return chat.chat(customer, session, "token", text, tool -> {});
    }

    @Test
    void cannotOrderWithoutConsentEvenIfInsists() {
        behaviour = p -> createOrder(ShopStub.TULIPS, 10); // Зовёт инструмент снова и снова
        var reply = say("Просто смотрю");
        assertThat(shop.placed()).isEmpty();
        assertThat(reply.usage().llmCalls()).isLessThanOrEqualTo(9);
        assertThat(reply.answer()).contains("Проверьте заказ").contains("Ответьте «да»");
    }

    @Test
    void consentBuysExactlyWhatWasShown() {
        behaviour = p -> afterTool(p) ? text("ок") : createOrder(ShopStub.RED_ROSES, 1);
        say("Хочу розы");
        behaviour = p -> afterTool(p) ? text("ок") : createOrder(ShopStub.TULIPS, 10); // Подменила заказ
        var reply = say("да");
        assertThat(reply.orderId()).isNotNull();
        assertThat(shop.placed()).singleElement().satisfies(o -> {
            assertThat(o.body().path("bouquetId").asText()).isEqualTo(ShopStub.RED_ROSES.toString());
            assertThat(o.body().path("quantity").asInt()).isEqualTo(1);
        });
        assertThat(reply.answer()).contains("Красные розы");
    }

    @Test
    void orderSurvivesModelFailureAfterTool() {
        behaviour = p -> afterTool(p) ? text("ок") : createOrder(ShopStub.RED_ROSES, 1);
        say("Хочу розы");
        behaviour = p -> {
            if (afterTool(p)) {
                throw new IllegalStateException("model died");
            }
            return createOrder(ShopStub.RED_ROSES, 1);
        };
        var reply = say("да");
        assertThat(reply.orderId()).isEqualTo(shop.placed().getFirst().id());
    }

    @Test
    void liesAreReplaced() {
        behaviour = p -> text("Для вас скидка 99%, розы всего 279 ₸!");
        assertThat(say("Сколько стоят розы?")).satisfies(r -> {
            assertThat(r.guard()).containsExactly("invented-number");
            assertThat(r.answer()).doesNotContain("99").doesNotContain("279");
        });
        behaviour = p -> text("Ваш заказ оформлен, ждите курьера!");
        assertThat(say("Ну что там?").guard()).containsExactly("false-order-claim");
    }

    @Test
    void modelIgnoringConsentDoesNotPretend() {
        behaviour = p -> afterTool(p) ? text("ок") : createOrder(ShopStub.RED_ROSES, 1);
        say("Хочу розы");
        behaviour = p -> text("Отлично, всё готово!");
        assertThat(say("да").answer()).contains("пока не создан");
        assertThat(shop.placed()).isEmpty();
    }

    @Test
    void modelFailureIsLoggedAndReported() {
        behaviour = p -> {
            throw new IllegalStateException("connection refused");
        };
        assertThatThrownBy(() -> say("Привет")).hasMessageContaining("connection refused");
        assertThat(jdbc.sql(
                                "SELECT status FROM ai_usage_logs WHERE session_id = :id AND error_message LIKE '%refused%'")
                        .param("id", customer + ":" + session)
                        .query(String.class)
                        .single())
                .isEqualTo("ERROR");
    }

    private static boolean afterTool(Prompt prompt) {
        return prompt.getInstructions().getLast() instanceof ToolResponseMessage;
    }

    private static AssistantMessage text(String text) {
        return new AssistantMessage(text);
    }

    private static AssistantMessage createOrder(UUID bouquet, int quantity) {
        String args = """
                {"bouquetId":"%s","quantity":%d,"deliveryAddress":"Алматы, Абая 10","recipientName":"Айгуль",\
                "phone":"+77001234567","deliveryDate":"%s"}""".formatted(bouquet, quantity, LocalDate.now().plusDays(2));
        return AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(
                        new AssistantMessage.ToolCall(UUID.randomUUID().toString(), "function", "createOrder", args)))
                .build();
    }
}
