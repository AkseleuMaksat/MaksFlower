package kz.maksflower.ai.chat;

import jakarta.annotation.PreDestroy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import kz.maksflower.ai.AiProperties;
import kz.maksflower.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/ai/chat")
class ChatController {
    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final long TIMEOUT_MS = 180_000;
    private static final Map<String, String> LABELS = Map.of(
            "searchBouquets", "Подбираю букеты…",
            "checkStockAvailability", "Проверяю наличие на складе…",
            "createOrder", "Оформляю заказ…",
            "getOrderStatus", "Смотрю статус заказа…");

    private final ChatService chat;
    private final Semaphore slots;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    ChatController(ChatService chat, AiProperties properties) {
        this.chat = chat;
        this.slots = new Semaphore(properties.maxConcurrentChats());
    }

    record ChatRequest(
            @NotNull(message = "Нужен номер разговора") UUID sessionId,

            @NotBlank(message = "Напишите сообщение") @Size(max = 1000, message = "Не длиннее 1000 символов")
            String message) {}

    record ToolEvent(String name, String label) {}

    record ErrorEvent(String code, String detail) {}

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter send(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChatRequest request) {
        if (!slots.tryAcquire()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE, "ai-busy", "Флорист сейчас занят. Попробуйте через минуту");
        }
        var emitter = new SseEmitter(TIMEOUT_MS);
        try {
            executor.submit(() -> {
                try {
                    answer(emitter, jwt, request);
                } finally {
                    slots.release();
                }
            });
        } catch (RuntimeException e) {
            slots.release();
            throw e;
        }
        return emitter;
    }

    @GetMapping("/{sessionId}")
    List<ChatService.HistoryItem> history(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        return chat.history(jwt.getSubject(), sessionId);
    }

    private void answer(SseEmitter emitter, Jwt jwt, ChatRequest request) {
        try {
            emitter.send(SseEmitter.event().comment("ok")); // Заголовки уходят сразу: прокси не ждёт в тишине
            var reply = chat.chat(
                    jwt.getSubject(),
                    request.sessionId(),
                    jwt.getTokenValue(),
                    request.message().strip(),
                    tool -> notify(emitter, tool));
            emitter.send(SseEmitter.event().name("done").data(reply, MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (IOException | IllegalStateException e) {
            log.info("Customer left the chat before the answer: {}", e.toString());
            emitter.complete();
        } catch (RuntimeException e) {
            log.warn("AI chat failed: {}", e.toString());
            fail(emitter);
        }
    }

    /** Покупатель закрыл вкладку — это не повод бросать начатый заказ. */
    private static void notify(SseEmitter emitter, String tool) {
        try {
            emitter.send(SseEmitter.event()
                    .name("tool")
                    .data(new ToolEvent(tool, LABELS.getOrDefault(tool, tool)), MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            log.debug("Cannot notify: {}", e.toString());
        }
    }

    private static void fail(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event()
                    .name("error")
                    .data(
                            new ErrorEvent(
                                    "ai-unavailable",
                                    "AI-флорист сейчас не отвечает. Букет можно выбрать и заказать в каталоге"),
                            MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            log.debug("Cannot report failure: {}", e.toString());
        }
        emitter.complete();
    }

    @PreDestroy
    void stop() {
        executor.shutdown();
    }
}
