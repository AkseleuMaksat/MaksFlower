package kz.maksflower.gateway;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Сервис лежит или молчит: отвечаем сразу и понятно, не копим висящие запросы. */
@RestController
class FallbackController {
    @RequestMapping("/fallback")
    Mono<Void> fallback(ServerWebExchange exchange) {
        return Problems.UNAVAILABLE.write(exchange.getResponse());
    }
}
