package kz.maksflower.payment.bank;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/lab/bank")
@ConditionalOnProperty(name = "maksflower.lab.enabled", havingValue = "true")
class BankLabController {
    private final BankMode mode;
    private final CircuitBreaker breaker;

    BankLabController(BankMode mode, CircuitBreakerRegistry breakers) {
        this.mode = mode;
        this.breaker = breakers.circuitBreaker("bank");
    }

    record ModeRequest(@NotNull(message = "Выберите режим") BankMode.Mode mode) {}

    record View(BankMode.Mode mode, long secondsLeft, String breaker, float failureRate, long notPermitted) {}

    @GetMapping
    View view() {
        var metrics = breaker.getMetrics();
        return new View(
                mode.current(),
                mode.secondsLeft(),
                breaker.getState().name(),
                metrics.getFailureRate(),
                metrics.getNumberOfNotPermittedCalls());
    }

    @PutMapping
    View change(@Valid @RequestBody ModeRequest request) {
        mode.set(request.mode());
        return view();
    }
}
