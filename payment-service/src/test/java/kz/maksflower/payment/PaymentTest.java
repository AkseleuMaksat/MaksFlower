package kz.maksflower.payment;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import kz.maksflower.common.messaging.Topics;
import kz.maksflower.testing.Infrastructure;
import kz.maksflower.testing.KafkaProbe;
import kz.maksflower.testing.Tokens;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;

/** Банк вызывается по настоящему HTTP, поэтому таймауты и потерянные ответы здесь реальные. */
@SpringBootTest(
        webEnvironment = WebEnvironment.DEFINED_PORT,
        properties = {
            "server.port=18083",
            "maksflower.bank.timeout=300ms",
            "maksflower.bank.simulator.latency=20ms",
            "maksflower.bank.simulator.hang=1s",
            "maksflower.payments.reconcile-interval=200ms"
        })
@Import(Infrastructure.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PaymentTest {
    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    KafkaContainer broker;

    @Autowired
    CircuitBreakerRegistry breakers;

    KafkaProbe probe;
    final UUID customer = UUID.randomUUID();

    @BeforeAll
    void listen() {
        probe = new KafkaProbe(broker.getBootstrapServers(), Topics.PAYMENT_EVENTS);
    }

    @AfterAll
    void stop() throws Exception {
        probe.close();
    }

    @BeforeEach
    void closeBreaker() {
        bankMode("NORMAL");
        breakers.circuitBreaker("bank").reset();
    }

    @Test
    void replayReturnsSameAnswerAndChargesOnce() {
        UUID order = invoiced();
        String key = key();
        var first = pay(order, key, "SUCCESS");
        var second = pay(order, key, "SUCCESS");

        assertThat(first.getStatusCode().value()).isEqualTo(200);
        assertThat(first.getHeaders()).doesNotContainKey("Idempotent-Replayed");
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.getBody()).isEqualTo(first.getBody());
        assertThat(this.<Integer>read(first, "$.amountKzt")).isEqualTo(32900);
        assertCapturedOnce(order);

        assertThat(code(pay(order, key, "DECLINE"))).isEqualTo("idempotency-key-reused");
        assertThat(code(pay(order, key(), "SUCCESS"))).isEqualTo("already-paid");
    }

    @Test
    void twentyParallelRequestsWithSameKeyChargeOnce() throws Exception {
        UUID order = invoiced();
        String key = key();
        assertThat(parallel(20, () -> pay(order, key, "SUCCESS"))).allMatch(s -> s == 200 || s == 409);
        assertCapturedOnce(order);
    }

    @Test
    void twentyParallelRequestsWithDifferentKeysChargeOnce() throws Exception {
        UUID order = invoiced();
        assertThat(parallel(20, () -> pay(order, key(), "SUCCESS"))).containsOnlyOnce(200);
        assertCapturedOnce(order);
    }

    @Test
    void lostBankAnswerIsRecoveredByRetryWithoutSecondCharge() {
        UUID order = invoiced();
        assertThat(this.<String>read(pay(order, key(), "TIMEOUT"), "$.status")).isEqualTo("CAPTURED");
        assertCapturedOnce(order);
    }

    @Test
    void labModesBreakEveryCardAndOpenBreaker() {
        bankMode("DECLINE");
        assertThat(this.<String>read(pay(invoiced(), key(), "SUCCESS"), "$.status"))
                .isEqualTo("DECLINED");

        String view = bankMode("SLOW");
        assertThat(JsonPath.<Integer>read(view, "$.secondsLeft")).isPositive();
        UUID stuck = invoiced();
        for (int i = 0; i < 4; i++) {
            assertThat(code(pay(stuck, key(), "SUCCESS"))).isEqualTo("bank-unavailable");
        }
        assertThat(JsonPath.<String>read(bankMode("SLOW"), "$.breaker")).isEqualTo("OPEN");

        // Банк починили: списание, о котором мы не узнали, находится и второго не происходит
        bankMode("NORMAL");
        breakers.circuitBreaker("bank").reset();
        assertThat(this.<String>read(pay(stuck, key(), "SUCCESS"), "$.status")).isEqualTo("CAPTURED");
        assertCapturedOnce(stuck);
    }

    private String bankMode(String mode) {
        return http.exchange(
                        "/api/lab/bank",
                        org.springframework.http.HttpMethod.PUT,
                        new HttpEntity<>("{\"mode\":\"" + mode + "\"}", headers(customer)),
                        String.class)
                .getBody();
    }

    @Test
    void flakyBankIsRetried() {
        UUID order = invoiced();
        assertThat(this.<String>read(pay(order, key(), "FLAKY"), "$.status")).isEqualTo("CAPTURED");
        assertCapturedOnce(order);
    }

    @Test
    void declineClosesPayment() {
        UUID order = invoiced();
        assertThat(this.<String>read(pay(order, key(), "DECLINE"), "$.status")).isEqualTo("DECLINED");
        awaitEvent("PaymentDeclined", order);
        assertThat(code(pay(order, key(), "SUCCESS"))).isEqualTo("payment-closed");
        assertThat(charges(order)).isZero();
    }

    @Test
    void bankOutageKeepsPaymentOpenAndSameKeyMayRetry() {
        UUID order = invoiced();
        String key = key();
        assertThat(code(pay(order, key, "DOWN"))).isEqualTo("bank-unavailable");
        assertThat(code(pay(order, key, "DOWN"))).isEqualTo("bank-unavailable");
        assertThat(this.<String>read(pay(order, key(), "SUCCESS"), "$.status")).isEqualTo("CAPTURED");
        assertCapturedOnce(order);
    }

    @Test
    void cancelWithUnknownOutcomeIsResolvedByBank() {
        UUID neverCharged = invoiced();
        pay(neverCharged, key(), "DOWN");
        command(neverCharged, "CancelPayment", "");
        awaitEvent("PaymentCancelled", neverCharged);
        assertThat(code(pay(neverCharged, key(), "SUCCESS"))).isEqualTo("payment-closed");
        assertThat(charges(neverCharged)).isZero();

        // Деньги списаны, но сервис упал, не успев это записать
        UUID charged = invoiced();
        UUID paymentId = paymentId(charged);
        jdbc.sql("INSERT INTO bank_ledger (charge_key, amount_kzt, outcome, reference) VALUES (?, 1, 'CAPTURED', 'X')")
                .params(paymentId)
                .update();
        jdbc.sql("UPDATE payments SET status = 'PROCESSING' WHERE id = ?")
                .params(paymentId)
                .update();
        command(charged, "CancelPayment", "");
        assertCapturedOnce(charged);
        assertThat(probe.find("PaymentCancelled", charged)).isEmpty();
    }

    @Test
    void cancelBeforeInvoiceLeavesPaymentClosed() throws Exception {
        UUID order = UUID.randomUUID();
        command(order, "CancelPayment", "");
        awaitEvent("PaymentCancelled", order);
        command(order, "RequestPayment", ",\"amountKzt\":100");
        Thread.sleep(500);
        assertThat(code(pay(order, key(), "SUCCESS"))).isEqualTo("payment-closed");
    }

    @Test
    void breakerOpensAndFailsFast() {
        var breaker = breakers.circuitBreaker("bank");
        for (int i = 0; i < 6 && breaker.getState() != CircuitBreaker.State.OPEN; i++) {
            pay(invoiced(), key(), "DOWN");
        }
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        UUID order = invoiced();
        Instant start = Instant.now();
        assertThat(code(pay(order, key(), "SUCCESS"))).isEqualTo("bank-unavailable");
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofMillis(300));
        assertThat(charges(order)).isZero();
    }

    @Test
    void foreignOrderCannotBePaidOrSeen() {
        UUID order = invoiced();
        var stranger = headers(UUID.randomUUID());
        stranger.set("Idempotency-Key", key());
        var response = http.exchange(
                "/api/payments",
                HttpMethod.POST,
                new HttpEntity<>("{\"orderId\":\"" + order + "\",\"card\":\"SUCCESS\"}", stranger),
                String.class);
        assertThat(code(response)).isEqualTo("payment-not-ready");
        assertThat(http.exchange("/api/payments/" + order, HttpMethod.GET, new HttpEntity<>(stranger), String.class)
                        .getStatusCode()
                        .value())
                .isEqualTo(404);
        assertThat(charges(order)).isZero();
    }

    private UUID invoiced() {
        UUID order = UUID.randomUUID();
        command(order, "RequestPayment", ",\"amountKzt\":32900");
        command(order, "RequestPayment", ",\"amountKzt\":32900");
        await().atMost(20, SECONDS)
                .until(() -> jdbc.sql("SELECT count(*) FROM payments WHERE order_id = ?")
                                .params(order)
                                .query(Long.class)
                                .single()
                        == 1);
        return order;
    }

    private void command(UUID order, String type, String extra) {
        KafkaProbe.send(
                kafka,
                Topics.PAYMENT_COMMANDS,
                order,
                type,
                "{\"orderId\":\"" + order + "\",\"customerId\":\"" + customer + "\"" + extra + "}");
    }

    private ResponseEntity<String> pay(UUID order, String key, String card) {
        var headers = headers(customer);
        headers.set("Idempotency-Key", key);
        String body = "{\"orderId\":\"" + order + "\",\"card\":\"" + card + "\"}";
        return http.postForEntity("/api/payments", new HttpEntity<>(body, headers), String.class);
    }

    private static HttpHeaders headers(UUID who) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(Tokens.customer(who));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    private List<Integer> parallel(int n, Callable<ResponseEntity<String>> call) throws Exception {
        try (var pool = Executors.newFixedThreadPool(n)) {
            return pool.invokeAll(IntStream.range(0, n).mapToObj(i -> call).toList()).stream()
                    .map(f -> {
                        try {
                            return f.get().getStatusCode().value();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .toList();
        }
    }

    private void assertCapturedOnce(UUID order) {
        awaitEvent("PaymentCaptured", order);
        assertThat(probe.find("PaymentCaptured", order)).hasSize(1);
        assertThat(charges(order)).isEqualTo(1);
    }

    private void awaitEvent(String type, UUID order) {
        await().atMost(20, SECONDS).until(() -> !probe.find(type, order).isEmpty());
    }

    private long charges(UUID order) {
        return jdbc.sql("SELECT count(*) FROM bank_ledger WHERE charge_key = ? AND outcome = 'CAPTURED'")
                .params(paymentId(order))
                .query(Long.class)
                .single();
    }

    private UUID paymentId(UUID order) {
        return jdbc.sql("SELECT id FROM payments WHERE order_id = ?")
                .params(order)
                .query(UUID.class)
                .single();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private <T> T read(ResponseEntity<String> response, String path) {
        return JsonPath.read(response.getBody(), path);
    }

    private String code(ResponseEntity<String> response) {
        return read(response, "$.code");
    }
}
