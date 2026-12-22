plugins { `java-test-fixtures` }

dependencies {
    api("org.springframework.boot:spring-boot-starter-web")
    api("org.springframework.boot:spring-boot-starter-validation")
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    api("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    api("org.springframework.boot:spring-boot-starter-actuator")
    api("org.springframework.kafka:spring-kafka")
    api("org.liquibase:liquibase-core")
    api("io.micrometer:micrometer-registry-prometheus")
    api("io.micrometer:micrometer-tracing-bridge-otel")
    api("io.opentelemetry:opentelemetry-exporter-otlp")
    api(libs.springdoc.webmvc.ui)
    runtimeOnly("org.postgresql:postgresql")

    testFixturesApi(platform(libs.spring.boot.bom))
    testFixturesApi(platform(libs.testcontainers.bom))
    testFixturesApi("org.springframework.boot:spring-boot-starter-test")
    testFixturesApi("org.springframework.boot:spring-boot-testcontainers")
    testFixturesApi("org.springframework.kafka:spring-kafka")
    testFixturesApi("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    testFixturesApi("org.testcontainers:junit-jupiter")
    testFixturesApi("org.testcontainers:postgresql")
    testFixturesApi("org.testcontainers:kafka")
    testFixturesApi("org.awaitility:awaitility")
}
