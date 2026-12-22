package kz.maksflower.order;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kz.maksflower.common.web.IdempotencyKeys;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
class OrderController {
    private final OrderService orders;

    OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    OrderView create(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = IdempotencyKeys.HEADER, required = false) String key,
            @Valid @RequestBody CreateOrderRequest request) {
        return orders.create(customer(jwt), IdempotencyKeys.validate(key), request);
    }

    @GetMapping
    List<OrderView> list(@AuthenticationPrincipal Jwt jwt) {
        return orders.list(customer(jwt));
    }

    @GetMapping("/{id}")
    OrderView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return orders.get(customer(jwt), id);
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.ACCEPTED)
    OrderView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return orders.cancel(customer(jwt), id);
    }

    private static UUID customer(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
