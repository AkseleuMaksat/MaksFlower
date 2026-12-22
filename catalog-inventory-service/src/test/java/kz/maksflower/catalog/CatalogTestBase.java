package kz.maksflower.catalog;

import java.util.UUID;
import kz.maksflower.testing.Infrastructure;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Import({Infrastructure.class, CatalogTestBase.Redis.class})
abstract class CatalogTestBase {
    static class Redis {
        @Bean
        @ServiceConnection(name = "redis")
        GenericContainer<?> redis() {
            return new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
        }
    }

    record Stock(int available, int reserved, int sold, int supplied) {}

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MockMvc mvc;

    UUID bouquet;

    @BeforeEach
    void createBouquet() {
        bouquet = UUID.randomUUID();
        jdbc.sql(
                        "INSERT INTO bouquets (id, slug, name, description, category, price_kzt) VALUES (?, ?, 'Тест', '', 'MIXED', 1000)")
                .params(bouquet, bouquet.toString())
                .update();
        jdbc.sql("INSERT INTO stock (bouquet_id, available, supplied) VALUES (?, 0, 0)")
                .params(bouquet)
                .update();
    }

    void supply(int quantity) {
        jdbc.sql("UPDATE stock SET available = available + :q, supplied = supplied + :q WHERE bouquet_id = :id")
                .param("q", quantity)
                .param("id", bouquet)
                .update();
    }

    Stock stock() {
        return jdbc.sql("SELECT available, reserved, sold, supplied FROM stock WHERE bouquet_id = ?")
                .params(bouquet)
                .query(Stock.class)
                .single();
    }

    long reservations(String status) {
        return jdbc.sql("SELECT count(*) FROM reservations WHERE bouquet_id = ? AND status = ?")
                .params(bouquet, status)
                .query(Long.class)
                .single();
    }
}
