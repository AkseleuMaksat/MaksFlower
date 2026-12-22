package kz.maksflower.order;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.kafka.KafkaContainer;

/** Склад и платежи играет тест: шлёт события в настоящую Kafka и проверяет ответные команды. */
@SpringBootTest(properties = "maksflower.orders.expiry-scan=200ms")
@AutoConfigureMockMvc
@Import(Infrastructure.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrderSagaTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    KafkaContainer broker;

    KafkaProbe probe;
    final UUID customer = UUID.randomUUID();

    @BeforeAll
    void listen() {
        probe = new KafkaProbe(broker.getBootstrapServers(), Topics.INVENTORY_COMMANDS, Topics.PAYMENT_COMMANDS);
    }

    @AfterAll
    void stop() throws Exception {
        probe.close();
    }

    @Test
    void happyPathSurvivesDuplicatedEvents() throws Exception {
        UUID id = create();
        awaitCommand("ReserveStock", id);

        inventory(id, "StockReserved", ",\"bouquetName\":\"Пионы\",\"unitPriceKzt\":32900");
        inventory(id, "StockReserved", ",\"bouquetName\":\"Пионы\",\"unitPriceKzt\":32900");
        awaitStatus(id, "RESERVED");
        awaitCommand("RequestPayment", id);
        assertThat(probe.find("RequestPayment", id).getFirst().payload()).contains("\"amountKzt\":65800");

        payment(id, "PaymentCaptured", "");
        payment(id, "PaymentCaptured", "");
        awaitCommand("ConfirmStock", id);
        inventory(id, "StockConfirmed", "");
        awaitStatus(id, "CONFIRMED");

        // Запоздавший отказ не может отменить завершённый заказ
        payment(id, "PaymentDeclined", ",\"reason\":\"late\"");
        inventory(id, "StockConfirmed", "");
        Thread.sleep(500);
        assertThat(status(id)).isEqualTo("CONFIRMED");
        assertThat(probe.find("RequestPayment", id)).hasSize(1);
        assertThat(probe.find("ConfirmStock", id)).hasSize(1);
        assertThat(probe.find("ReleaseStock", id)).isEmpty();
        assertThat(JsonPath.<java.util.List<String>>read(body(id), "$.history[*].status"))
                .containsExactly("PENDING", "RESERVED", "PAID", "CONFIRMED");
    }

    @Test
    void soldOutCancelsWithoutTouchingPayments() throws Exception {
        UUID id = create();
        inventory(id, "StockRejected", ",\"reason\":\"OUT_OF_STOCK\"");
        awaitStatus(id, "CANCELLED");
        assertThat(JsonPath.<String>read(body(id), "$.cancelReason")).isEqualTo("OUT_OF_STOCK");
        assertThat(probe.find("RequestPayment", id)).isEmpty();
        assertThat(probe.find("ReleaseStock", id)).isEmpty();
    }

    @Test
    void declinedPaymentReleasesStockOnce() throws Exception {
        UUID id = reserved();
        payment(id, "PaymentDeclined", ",\"reason\":\"card\"");
        payment(id, "PaymentDeclined", ",\"reason\":\"card\"");
        awaitStatus(id, "CANCELLED");
        awaitCommand("ReleaseStock", id);
        Thread.sleep(300);
        assertThat(probe.find("ReleaseStock", id)).hasSize(1);
    }

    @Test
    void customerCancelWaitsForPaymentsToClose() throws Exception {
        UUID id = reserved();
        assertThat(send(post("/api/orders/{id}/cancel", id)).getStatus()).isEqualTo(202);
        assertThat(send(post("/api/orders/{id}/cancel", id)).getStatus()).isEqualTo(202);
        awaitCommand("CancelPayment", id);

        assertThat(status(id)).isEqualTo("RESERVED");
        assertThat(probe.find("ReleaseStock", id)).isEmpty();

        payment(id, "PaymentCancelled", "");
        awaitStatus(id, "CANCELLED");
        awaitCommand("ReleaseStock", id);
        assertThat(probe.find("CancelPayment", id)).hasSize(1);
        assertThat(JsonPath.<String>read(body(id), "$.cancelReason")).isEqualTo("CUSTOMER");
    }

    @Test
    void moneyCapturedBeforeExpiryWins() throws Exception {
        UUID id = reserved();
        jdbc.sql("UPDATE orders SET reserved_until = now() - interval '1 second' WHERE id = ?")
                .params(id)
                .update();
        awaitCommand("CancelPayment", id);

        payment(id, "PaymentCaptured", "");
        awaitStatus(id, "PAID");
        awaitCommand("ConfirmStock", id);
        assertThat(JsonPath.<String>read(body(id), "$.cancelReason")).isNull();
        assertThat(probe.find("ReleaseStock", id)).isEmpty();
    }

    @Test
    void sameIdempotencyKeyCreatesOneOrderEvenInParallel() throws Exception {
        String key = UUID.randomUUID().toString();
        Set<String> ids = new HashSet<>();
        try (var pool = Executors.newFixedThreadPool(16)) {
            Callable<MockHttpServletResponse> call = () -> create(key, 1);
            for (var f :
                    pool.invokeAll(IntStream.range(0, 16).mapToObj(i -> call).toList())) {
                assertThat(f.get().getStatus()).isEqualTo(202);
                ids.add(JsonPath.read(f.get().getContentAsString(), "$.id"));
            }
        }
        assertThat(ids).hasSize(1);
        assertThat(create(key, 3).getStatus()).isEqualTo(422);
    }

    @Test
    void validatesInputAndHidesForeignOrders() throws Exception {
        var invalid = create(UUID.randomUUID().toString(), 11);
        assertThat(invalid.getStatus()).isEqualTo(400);
        assertThat(JsonPath.<String>read(invalid.getContentAsString(), "$.errors.quantity"))
                .isNotBlank();
        assertThat(create(null, 1).getStatus()).isEqualTo(400);

        UUID id = create();
        var foreign = mvc.perform(get("/api/orders/{id}", id)
                        .header("Authorization", "Bearer " + Tokens.customer(UUID.randomUUID())))
                .andReturn()
                .getResponse();
        assertThat(foreign.getStatus()).isEqualTo(404);
        assertThat(send(post("/api/orders/{id}/cancel", id)).getStatus()).isEqualTo(409);
    }

    private UUID create() throws Exception {
        var response = create(UUID.randomUUID().toString(), 2);
        assertThat(response.getStatus()).isEqualTo(202);
        return UUID.fromString(JsonPath.read(response.getContentAsString(), "$.id"));
    }

    private UUID reserved() throws Exception {
        UUID id = create();
        inventory(id, "StockReserved", ",\"bouquetName\":\"Розы\",\"unitPriceKzt\":100");
        awaitStatus(id, "RESERVED");
        return id;
    }

    private MockHttpServletResponse create(String key, int quantity) throws Exception {
        var request = post("/api/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"bouquetId":"0b000000-0000-4000-8000-000000000001","quantity":%d,"recipientName":"Анна",
                         "phone":"+77001234567","address":"Алматы","deliveryDate":"%s"}""".formatted(quantity, LocalDate.now().plusDays(1)));
        return send(key == null ? request : request.header("Idempotency-Key", key));
    }

    private MockHttpServletResponse send(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(request.header("Authorization", "Bearer " + Tokens.customer(customer)))
                .andReturn()
                .getResponse();
        response.setCharacterEncoding("UTF-8");
        return response;
    }

    private String body(UUID id) throws Exception {
        return send(get("/api/orders/{id}", id)).getContentAsString();
    }

    private String status(UUID id) throws Exception {
        return JsonPath.read(body(id), "$.status");
    }

    private void awaitStatus(UUID id, String expected) {
        await().atMost(20, SECONDS).until(() -> status(id).equals(expected));
    }

    private void awaitCommand(String type, UUID id) {
        await().atMost(20, SECONDS).until(() -> !probe.find(type, id).isEmpty());
    }

    private void inventory(UUID id, String type, String extra) {
        KafkaProbe.send(kafka, Topics.INVENTORY_EVENTS, id, type, "{\"orderId\":\"" + id + "\"" + extra + "}");
    }

    private void payment(UUID id, String type, String extra) {
        String payload = "{\"orderId\":\"" + id + "\",\"paymentId\":\"" + UUID.randomUUID() + "\"" + extra + "}";
        KafkaProbe.send(kafka, Topics.PAYMENT_EVENTS, id, type, payload);
    }
}
