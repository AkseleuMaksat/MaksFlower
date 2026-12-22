package kz.maksflower.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.UUID;
import kz.maksflower.common.messaging.PaymentCommand.CancelPayment;
import kz.maksflower.common.messaging.PaymentCommand.RequestPayment;
import kz.maksflower.common.messaging.PaymentEvent;
import kz.maksflower.common.messaging.PaymentEvent.PaymentCancelled;
import kz.maksflower.common.messaging.PaymentEvent.PaymentCaptured;
import kz.maksflower.common.messaging.PaymentEvent.PaymentDeclined;
import kz.maksflower.common.messaging.Topics;
import kz.maksflower.common.outbox.OutboxWriter;
import kz.maksflower.common.web.ApiException;
import kz.maksflower.common.web.IdempotencyKeys;
import kz.maksflower.payment.BankClient.BankUnavailableException;
import kz.maksflower.payment.PaymentRepository.Payment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Две независимые защиты от двойного списания:
 *
 * <ol>
 *   <li>{@code Idempotency-Key} клиента — повтор запроса получает сохранённый ответ;
 *   <li>{@code paymentId} как ключ операции в банке — один заказ нельзя оплатить дважды даже с разными ключами.
 * </ol>
 *
 * Банк вызывается вне транзакции: медленный банк не должен занимать соединения с базой.
 */
@Service
class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository payments;
    private final BankClient bank;
    private final OutboxWriter outbox;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final MeterRegistry metrics;
    private final Duration lease;

    PaymentService(
            PaymentRepository payments,
            BankClient bank,
            OutboxWriter outbox,
            TransactionTemplate tx,
            ObjectMapper json,
            MeterRegistry metrics,
            @Value("${maksflower.payments.lease}") Duration lease) {
        this.payments = payments;
        this.bank = bank;
        this.outbox = outbox;
        this.tx = tx;
        this.json = json;
        this.metrics = metrics;
        this.lease = lease;
    }

    record PayRequest(UUID orderId, Card card) {}

    record PaymentResult(
            UUID paymentId,
            UUID orderId,
            long amountKzt,
            PaymentStatus status,
            String bankReference,
            String failureReason) {}

    record PayResponse(PaymentResult result, boolean replayed) {}

    record PaymentInfo(UUID paymentId, UUID orderId, long amountKzt, PaymentStatus status, int bankCharges) {}

    private record Start(Payment payment, PaymentResult replay) {}

    PayResponse pay(UUID customerId, String key, PayRequest request) {
        Start start = tx.execute(status -> begin(customerId, key, request));
        if (start.replay() != null) {
            count("replayed");
            return new PayResponse(start.replay(), true);
        }
        Payment payment = start.payment();
        BankClient.Result answer;
        try {
            answer = bank.charge(payment.id(), payment.amountKzt(), request.card());
        } catch (BankUnavailableException | CallNotPermittedException e) {
            // Списались ли деньги — неизвестно. Платёж остаётся PROCESSING, повтор узнает правду у банка
            payments.releaseLease(payment.id());
            payments.extendKey(customerId, key, Duration.ZERO);
            count("unavailable");
            log.warn("Bank gave no answer for payment {}: {}", payment.id(), e.toString());
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "bank-unavailable",
                    "Банк не отвечает. Бронь сохранена, попробуйте оплатить ещё раз");
        }
        return new PayResponse(
                tx.execute(status -> {
                    PaymentResult result = settle(payment.orderId(), answer);
                    payments.saveResponse(customerId, key, write(result));
                    return result;
                }),
                false);
    }

    private Start begin(UUID customerId, String key, PayRequest request) {
        String hash = IdempotencyKeys.fingerprint(request);
        if (!payments.claimKey(customerId, key, hash, lease)) {
            var stored = payments.lockKey(customerId, key);
            if (!stored.requestHash().equals(hash)) {
                throw IdempotencyKeys.reused();
            }
            if (stored.response() != null) {
                return new Start(null, read(stored.response()));
            }
            if (stored.leased()) {
                throw inProgress();
            }
            payments.extendKey(customerId, key, lease);
        }
        // Исключения ниже откатывают транзакцию вместе с занятым ключом — его можно использовать снова
        Payment payment = payments.lockByOrder(request.orderId())
                .filter(p -> p.customerId().equals(customerId))
                .orElseThrow(() -> ApiException.conflict("payment-not-ready", "Счёт на оплату ещё не выставлен"));
        switch (payment.status()) {
            case CAPTURED -> throw ApiException.conflict("already-paid", "Заказ уже оплачен");
            case DECLINED, CANCELLED -> throw closed();
            case PROCESSING -> {
                if (payment.leased()) {
                    throw inProgress();
                }
            }
            case AWAITING -> {}
        }
        if (payment.cancelRequested()) {
            throw closed();
        }
        payments.startProcessing(payment.id(), lease);
        return new Start(payment, null);
    }

    /** Фиксирует ответ банка. Кто бы ни пришёл первым — запрос или сверка, — результат запишется один раз. */
    private PaymentResult settle(UUID orderId, BankClient.Result answer) {
        Payment payment = payments.lockByOrder(orderId).orElseThrow();
        PaymentStatus outcome =
                switch (answer.outcome()) {
                    case CAPTURED -> PaymentStatus.CAPTURED;
                    case DECLINED -> PaymentStatus.DECLINED;
                    case VOIDED -> PaymentStatus.CANCELLED;
                };
        String reason = outcome == PaymentStatus.DECLINED ? "Карта отклонена банком" : null;
        if (payment.status() == PaymentStatus.PROCESSING) {
            payments.finish(payment.id(), outcome, answer.reference(), reason);
            publish(
                    switch (outcome) {
                        case CAPTURED -> new PaymentCaptured(orderId, payment.id());
                        case DECLINED -> new PaymentDeclined(orderId, payment.id(), reason);
                        default -> new PaymentCancelled(orderId, payment.id());
                    });
            count(outcome.name().toLowerCase());
        }
        return new PaymentResult(payment.id(), orderId, payment.amountKzt(), outcome, answer.reference(), reason);
    }

    @Transactional
    public void on(RequestPayment command) {
        payments.create(command.orderId(), command.customerId(), command.amountKzt(), PaymentStatus.AWAITING);
    }

    /** Отвечает либо «закрыт», либо молчит — если исход уже сообщён или его сообщит активный запрос либо сверка. */
    @Transactional
    public void on(CancelPayment command) {
        // Отмена обогнала счёт: оставляем закрытый платёж, чтобы опоздавший счёт его не открыл
        if (payments.create(command.orderId(), command.customerId(), 0, PaymentStatus.CANCELLED)) {
            Payment closed = payments.lockByOrder(command.orderId()).orElseThrow();
            publish(new PaymentCancelled(closed.orderId(), closed.id()));
            return;
        }
        Payment payment = payments.lockByOrder(command.orderId()).orElseThrow();
        switch (payment.status()) {
            case AWAITING -> {
                payments.finish(payment.id(), PaymentStatus.CANCELLED, null, null);
                publish(new PaymentCancelled(payment.orderId(), payment.id()));
                count("cancelled");
            }
            case PROCESSING -> payments.requestCancel(payment.id());
            case CAPTURED, DECLINED, CANCELLED -> {}
        }
    }

    /** Сверка: заказ пора закрыть, а чем кончилась оплата — неизвестно. Решение принимает банк. */
    @Scheduled(fixedDelayString = "${maksflower.payments.reconcile-interval:1s}")
    void reconcile() {
        for (UUID orderId : payments.ordersToVoid()) {
            try {
                Payment payment = payments.findByOrder(orderId).orElseThrow();
                var answer = bank.voidCharge(payment.id());
                tx.executeWithoutResult(status -> settle(orderId, answer));
                log.info("Payment {} reconciled: {}", payment.id(), answer.outcome());
            } catch (BankUnavailableException | CallNotPermittedException e) {
                log.warn("Bank is unavailable, reconciliation postponed");
                return;
            }
        }
    }

    PaymentInfo info(UUID customerId, UUID orderId) {
        Payment p = payments.findByOrder(orderId)
                .filter(found -> found.customerId().equals(customerId))
                .orElseThrow(() -> ApiException.notFound("Платёж не найден"));
        return new PaymentInfo(p.id(), p.orderId(), p.amountKzt(), p.status(), payments.bankCharges(p.id()));
    }

    private void publish(PaymentEvent event) {
        outbox.publish(Topics.PAYMENT_EVENTS, event.orderId(), event);
    }

    private void count(String result) {
        metrics.counter("maksflower.payments", "result", result).increment();
    }

    private static ApiException inProgress() {
        return ApiException.conflict("payment-in-progress", "Оплата уже выполняется");
    }

    private static ApiException closed() {
        return ApiException.conflict("payment-closed", "Платёж закрыт");
    }

    private String write(PaymentResult result) {
        try {
            return json.writeValueAsString(result);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private PaymentResult read(String stored) {
        try {
            return json.readValue(stored, PaymentResult.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
