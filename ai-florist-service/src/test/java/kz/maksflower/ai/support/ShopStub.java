package kz.maksflower.ai.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Каталог и заказы вместо настоящих сервисов: предсказуемые цены и остатки, все заказы на виду. */
public class ShopStub {
    public static final UUID RED_ROSES = id(1);
    public static final UUID TULIPS = id(3);
    public static final UUID SOLD_OUT = id(5);

    public record Placed(UUID id, String key, String token, JsonNode body) {}

    private final ObjectMapper json = new ObjectMapper();
    private final HttpServer server;
    private final Map<String, Placed> orders = new LinkedHashMap<>();
    private final AtomicInteger failOrders = new AtomicInteger();
    private volatile boolean catalogDown;

    public ShopStub() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 128);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/api/bouquets", this::catalog);
        server.createContext("/api/orders", this::orders);
        server.start();
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public synchronized List<Placed> placed() {
        return new ArrayList<>(orders.values());
    }

    public synchronized void reset() {
        orders.clear();
        failOrders.set(0);
        catalogDown = false;
    }

    public void catalogDown() {
        catalogDown = true;
    }

    /** Заказ принят, но ответ не дошёл — самый неприятный сбой. */
    public void loseNextOrderResponses(int count) {
        failOrders.set(count);
    }

    private static UUID id(int n) {
        return UUID.fromString("0b000000-0000-4000-8000-00000000000" + n);
    }

    private static Map<String, Object> bouquet(
            int n, String name, String text, String type, long price, int available) {
        return Map.of(
                "id",
                id(n),
                "slug",
                "b" + n,
                "name",
                name,
                "description",
                text,
                "category",
                type,
                "priceKzt",
                price,
                "available",
                available);
    }

    private static final List<Map<String, Object>> CATALOG = List.of(
            bouquet(
                    1,
                    "Красные розы, 25 шт.",
                    "Классика без лишних слов: бархатные бутоны на высоком стебле.",
                    "ROSES",
                    27900,
                    40),
            bouquet(
                    2,
                    "Розовые пионы",
                    "Пышные ароматные шапки. Сезон короткий, запас маленький.",
                    "PEONIES",
                    32900,
                    8),
            bouquet(3, "Весенние тюльпаны, 51 шт.", "Главный букет 8 Марта.", "TULIPS", 24900, 500),
            bouquet(4, "Жёлтые тюльпаны, 25 шт.", "Немного солнца в пасмурный день.", "TULIPS", 13900, 60),
            bouquet(5, "Коралловые пионы", "Меняют цвет от кораллового к кремовому.", "PEONIES", 34900, 0),
            bouquet(6, "Луговой микс", "Полевые цветы, как будто собрали сами.", "MIXED", 15900, 25),
            bouquet(
                    7,
                    "Орхидеи в вазе",
                    "Стоят до месяца. Подарок, который не вянет к выходным.",
                    "EXOTIC",
                    38900,
                    10));

    private void catalog(HttpExchange exchange) throws IOException {
        if (catalogDown) {
            respond(exchange, 503, Map.of());
            return;
        }
        String id = exchange.getRequestURI().getPath().replaceFirst("^/api/bouquets/?", "");
        if (id.isEmpty()) {
            respond(exchange, 200, CATALOG);
            return;
        }
        var found =
                CATALOG.stream().filter(b -> b.get("id").toString().equals(id)).findFirst();
        respond(exchange, found.isPresent() ? 200 : 404, found.orElse(Map.of()));
    }

    private void orders(HttpExchange exchange) throws IOException {
        String token = exchange.getRequestHeaders().getFirst("Authorization");
        if (exchange.getRequestMethod().equals("GET")) {
            String id = exchange.getRequestURI().getPath().replaceFirst("^/api/orders/?", "");
            var own = placed().stream()
                    .filter(o -> o.token().equals(token))
                    .map(this::view)
                    .toList();
            if (id.isEmpty()) {
                respond(exchange, 200, own.reversed());
                return;
            }
            var found =
                    own.stream().filter(o -> o.get("id").toString().equals(id)).findFirst();
            respond(exchange, found.isPresent() ? 200 : 404, found.orElse(Map.of()));
            return;
        }
        JsonNode body = json.readTree(exchange.getRequestBody());
        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
        Placed order;
        synchronized (this) {
            order = orders.computeIfAbsent(key, k -> new Placed(UUID.randomUUID(), k, token, body));
        }
        if (failOrders.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            respond(exchange, 503, Map.of());
            return;
        }
        respond(exchange, 202, view(order));
    }

    private Map<String, Object> view(Placed o) {
        var bouquet = CATALOG.stream()
                .filter(b ->
                        b.get("id").toString().equals(o.body().path("bouquetId").asText()))
                .findFirst()
                .orElseThrow();
        int quantity = o.body().path("quantity").asInt();
        return Map.of(
                "id",
                o.id(),
                "bouquetName",
                bouquet.get("name"),
                "quantity",
                quantity,
                "totalKzt",
                (long) bouquet.get("priceKzt") * quantity,
                "status",
                "RESERVED",
                "deliveryDate",
                o.body().path("deliveryDate").asText());
    }

    private void respond(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
