package kz.maksflower.payment.bank;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Учебный банк. Как настоящий эквайер, помнит ключ операции и на повтор отвечает прежним результатом. */
@RestController
@RequestMapping("/internal/bank/charges")
class BankSimulator {
    record ChargeRequest(UUID key, long amountKzt, String card) {}

    record ChargeResult(String outcome, String reference) {}

    private final JdbcClient jdbc;
    private final BankMode mode;
    private final Duration latency;
    private final Duration hang;
    private final Set<UUID> blinked = ConcurrentHashMap.newKeySet();

    BankSimulator(
            JdbcClient jdbc,
            BankMode mode,
            @Value("${maksflower.bank.simulator.latency}") Duration latency,
            @Value("${maksflower.bank.simulator.hang}") Duration hang) {
        this.jdbc = jdbc;
        this.mode = mode;
        this.latency = latency;
        this.hang = hang;
    }

    @PostMapping
    ChargeResult charge(@RequestBody ChargeRequest request) throws InterruptedException {
        Thread.sleep(latency);
        String card =
                switch (mode.current()) {
                    case NORMAL -> request.card();
                    case SLOW -> "TIMEOUT";
                    case DECLINE -> "DECLINE";
                    case DOWN -> "DOWN";
                };
        boolean slow = mode.current() == BankMode.Mode.SLOW;
        switch (card) {
            case "DOWN" -> throw unavailable();
            case "FLAKY" -> {
                if (blinked.add(request.key())) {
                    throw unavailable();
                }
                blinked.remove(request.key());
            }
            default -> {}
        }
        boolean first = write(request.key(), request.amountKzt(), card.equals("DECLINE") ? "DECLINED" : "CAPTURED");
        if (slow || first && card.equals("TIMEOUT")) {
            Thread.sleep(hang); // Деньги уже списаны, а клиент ответа не дождётся
        }
        return read(request.key());
    }

    /** Закрывает операцию: если списания не было, его уже никогда не будет. */
    @PostMapping("/{key}/void")
    ChargeResult voidCharge(@PathVariable UUID key) {
        if (mode.current() == BankMode.Mode.DOWN) {
            throw unavailable();
        }
        write(key, 0, "VOIDED");
        return read(key);
    }

    private boolean write(UUID key, long amountKzt, String outcome) {
        return jdbc.sql("""
                                INSERT INTO bank_ledger (charge_key, amount_kzt, outcome, reference)
                                VALUES (:key, :amount, :outcome, :reference) ON CONFLICT (charge_key) DO NOTHING
                                """)
                        .param("key", key)
                        .param("amount", amountKzt)
                        .param("outcome", outcome)
                        .param(
                                "reference",
                                "BNK-"
                                        + UUID.randomUUID()
                                                .toString()
                                                .substring(0, 8)
                                                .toUpperCase())
                        .update()
                == 1;
    }

    private ChargeResult read(UUID key) {
        return jdbc.sql("SELECT outcome, reference FROM bank_ledger WHERE charge_key = :key")
                .param("key", key)
                .query(ChargeResult.class)
                .single();
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
