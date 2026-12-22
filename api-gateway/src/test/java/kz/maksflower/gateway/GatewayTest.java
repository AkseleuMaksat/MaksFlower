package kz.maksflower.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "RATE_LIMIT_CATALOG_BURST=1000",
            "RATE_LIMIT_ORDERS=1",
            "RATE_LIMIT_ORDERS_BURST=3",
            "RATE_LIMIT_AUTH_BURST=100"
        })
class GatewayTest {
    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    static HttpServer upstream;

    @DynamicPropertySource
    static void upstreams(DynamicPropertyRegistry registry) throws IOException {
        upstream = HttpServer.create(new InetSocketAddress("localhost", 0), 128);
        upstream.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        upstream.createContext("/", exchange -> {
            sleep(100);
            byte[] body = ("{\"path\":\"" + exchange.getRequestURI() + "\"}").getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        upstream.start();
        String url = "http://localhost:" + upstream.getAddress().getPort();
        registry.add("CATALOG_URL", () -> url);
        registry.add("ORDER_URL", () -> url);
        registry.add("AI_URL", () -> url);
        registry.add("PAYMENT_URL", () -> "http://localhost:1"); // сервис «лежит»
    }

    @AfterAll
    static void stop() {
        upstream.stop(0);
    }

    @Autowired
    WebTestClient client;

    WebTestClient http;

    @BeforeEach
    void timeout() {
        http = client.mutate().responseTimeout(Duration.ofSeconds(20)).build();
    }

    @Test
    void catalogIsPublicAndUnknownPathsAreClosed() {
        http.get()
                .uri("/api/bouquets?category=ROSES")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.path")
                .isEqualTo("/api/bouquets?category=ROSES");
        status("/internal/bank/charges", guest(), 403);
        status("/fallback", guest(), 403);
    }

    @Test
    void rolesAreSeparated() {
        http.get()
                .uri("/api/orders")
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.code")
                .isEqualTo("unauthorized");
        status("/api/orders", "garbage", 401);
        status("/api/orders", guest(), 200);
        status("/api/admin/stock", guest(), 403);
        String florist = token("/api/auth/login", Map.of("username", "florist", "password", "flowers2027"));
        status("/api/admin/stock", florist, 200);
        status("/api/orders", florist, 403);
        status("/api/v1/ai/chat/1", florist, 403);
        status("/api/v1/ai/chat/1", guest(), 200);
        status("/api/v1/ai/metrics/summary", florist, 200);
        status("/api/lab/race/1", guest(), 200);
        http.get().uri("/api/lab/bank").exchange().expectStatus().isUnauthorized();
        http.post()
                .uri("/api/auth/login")
                .bodyValue(Map.of("username", "florist", "password", "wrong"))
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.code")
                .isEqualTo("bad-credentials");
    }

    @Test
    void limitsEachCustomerSeparately() {
        String greedy = guest();
        List<Integer> statuses =
                IntStream.range(0, 8).mapToObj(i -> get("/api/orders", greedy)).toList();
        assertThat(statuses).contains(200, 429);
        http.get()
                .uri("/api/orders")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + greedy)
                .exchange()
                .expectStatus()
                .isEqualTo(429)
                .expectBody()
                .jsonPath("$.code")
                .isEqualTo("rate-limited");
        status("/api/orders", guest(), 200);
    }

    @Test
    void deadServiceGives503AndDoesNotAffectOthers() {
        http.get()
                .uri("/api/payments/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + guest())
                .exchange()
                .expectStatus()
                .isEqualTo(503)
                .expectBody()
                .jsonPath("$.code")
                .isEqualTo("service-unavailable");
        status("/api/orders", guest(), 200);
    }

    /** Регрессия: предел bulkhead по умолчанию (25) размыкал предохранитель здорового сервиса. */
    @Test
    void healthyServiceSurvivesCrowd() throws Exception {
        String token = guest();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Integer> call = () -> get("/api/bouquets", token);
            var results = pool.invokeAll(Collections.nCopies(100, call));
            for (var result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void status(String path, String token, int expected) {
        assertThat(get(path, token)).as(path).isEqualTo(expected);
    }

    private int get(String path, String token) {
        return http.get()
                .uri(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .returnResult(Void.class)
                .getStatus()
                .value();
    }

    private String guest() {
        return token("/api/auth/guest", Map.of());
    }

    @SuppressWarnings("unchecked")
    private String token(String path, Object body) {
        return (String) http.post()
                .uri(path)
                .bodyValue(body)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody()
                .get("accessToken");
    }
}
