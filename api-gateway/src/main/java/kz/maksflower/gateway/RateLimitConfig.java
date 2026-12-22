package kz.maksflower.gateway;

import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;

@Configuration
class RateLimitConfig {
    /** Перед шлюзом один прокси — nginx витрины, он записывает настоящий адрес последним. */
    private static final XForwardedRemoteAddressResolver ADDRESS = XForwardedRemoteAddressResolver.maxTrustedIndex(1);

    @Bean
    @Primary
    KeyResolver clientIp() {
        return exchange -> Mono.just(ip(exchange));
    }

    @Bean
    KeyResolver customer() {
        return exchange ->
                exchange.getPrincipal().map(java.security.Principal::getName).defaultIfEmpty(ip(exchange));
    }

    /** /api/auth обслуживает сам шлюз, фильтры маршрутов на него не действуют. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 10)
    WebFilter authRateLimit(
            RedisRateLimiter limiter,
            @Value("${maksflower.auth-rate-limit.replenish}") int replenish,
            @Value("${maksflower.auth-rate-limit.burst}") int burst) {
        limiter.getConfig()
                .put(
                        "auth",
                        new RedisRateLimiter.Config()
                                .setReplenishRate(replenish)
                                .setBurstCapacity(burst));
        return (exchange, chain) -> {
            if (!exchange.getRequest().getPath().value().startsWith("/api/auth/")) {
                return chain.filter(exchange);
            }
            return limiter.isAllowed("auth", ip(exchange))
                    .flatMap(result -> result.isAllowed()
                            ? chain.filter(exchange)
                            : Problems.RATE_LIMITED.write(exchange.getResponse()));
        };
    }

    /** Штатный лимитер отвечает 429 без тела — добавляем понятное описание. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 20)
    WebFilter rateLimitBody() {
        return (exchange, chain) -> {
            ServerHttpResponse original = exchange.getResponse();
            var decorated = new ServerHttpResponseDecorator(original) {
                @Override
                public Mono<Void> setComplete() {
                    return !isCommitted() && getStatusCode() == HttpStatus.TOO_MANY_REQUESTS
                            ? Problems.RATE_LIMITED.write(original)
                            : super.setComplete();
                }
            };
            return chain.filter(exchange.mutate().response(decorated).build());
        };
    }

    private static String ip(ServerWebExchange exchange) {
        return Optional.ofNullable(ADDRESS.resolve(exchange))
                .map(address -> address.getAddress() == null
                        ? address.getHostString()
                        : address.getAddress().getHostAddress())
                .orElse("unknown");
    }
}
