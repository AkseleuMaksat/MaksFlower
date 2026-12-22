package kz.maksflower.gateway;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Сервис лежит или молчит: отвечаем сразу и понятно, не копим висящие запросы. */
@RestController
class FallbackController {
    private static final Logger log = LoggerFactory.getLogger(FallbackController.class);

    @RequestMapping("/fallback")
    Mono<Void> fallback(ServerWebExchange exchange) {
        Throwable cause = exchange.getAttribute(ServerWebExchangeUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR);
        // Отказы разомкнутого предохранителя не логируем: их тысячи, а причина уже записана раньше
        if (!(cause instanceof CallNotPermittedException)) {
            Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
            log.warn("Route {} failed: {}", route == null ? "?" : route.getId(), String.valueOf(cause));
        }
        return Problems.UNAVAILABLE.write(exchange.getResponse());
    }
}
