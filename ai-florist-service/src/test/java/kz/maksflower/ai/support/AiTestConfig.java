package kz.maksflower.ai.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class AiTestConfig {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> pgvector() {
        return new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    }

    @Bean
    ShopStub shop() {
        return new ShopStub();
    }

    @Bean
    DynamicPropertyRegistrar shopUrls(ShopStub shop) {
        return registry -> {
            registry.add("maksflower.ai.catalog-url", shop::url);
            registry.add("maksflower.ai.order-url", shop::url);
        };
    }
}
