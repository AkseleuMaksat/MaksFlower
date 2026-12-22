package kz.maksflower.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import kz.maksflower.common.web.IdempotencyKeys;
import kz.maksflower.payment.PaymentService.PayRequest;
import kz.maksflower.payment.PaymentService.PaymentInfo;
import kz.maksflower.payment.PaymentService.PaymentResult;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
class PaymentController {
    private final PaymentService payments;

    PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    record PayBody(
            @NotNull(message = "Укажите заказ") UUID orderId,
            @NotNull(message = "Выберите карту") Card card) {}

    @PostMapping
    ResponseEntity<PaymentResult> pay(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = IdempotencyKeys.HEADER, required = false) String key,
            @Valid @RequestBody PayBody body) {
        var response =
                payments.pay(customer(jwt), IdempotencyKeys.validate(key), new PayRequest(body.orderId(), body.card()));
        var builder = ResponseEntity.ok();
        if (response.replayed()) {
            builder.header("Idempotent-Replayed", "true");
        }
        return builder.body(response.result());
    }

    @GetMapping("/{orderId}")
    PaymentInfo info(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId) {
        return payments.info(customer(jwt), orderId);
    }

    private static UUID customer(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
