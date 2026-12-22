package kz.maksflower.gateway;

import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.publisher.Mono;

/** Ошибки шлюза в том же формате problem+json, что и у сервисов. */
enum Problems {
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "unauthorized", "Нужен действующий токен"),
    BAD_CREDENTIALS(HttpStatus.UNAUTHORIZED, "bad-credentials", "Неверный логин или пароль"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "forbidden", "Недостаточно прав"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "rate-limited", "Слишком много запросов, подождите секунду"),
    UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable", "Сервис временно недоступен, попробуйте позже");

    private final HttpStatus status;
    private final byte[] body;

    Problems(HttpStatus status, String code, String detail) {
        this.status = status;
        this.body = """
                {"type":"about:blank","title":"%s","status":%d,"code":"%s","detail":"%s"}""".formatted(status.getReasonPhrase(), status.value(), code, detail)
                .getBytes(StandardCharsets.UTF_8);
    }

    Mono<Void> write(ServerHttpResponse response) {
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        response.getHeaders().setContentLength(body.length);
        return response.writeWith(
                Mono.fromSupplier(() -> response.bufferFactory().wrap(body)));
    }
}
