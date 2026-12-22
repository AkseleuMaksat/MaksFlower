# Один файл на все Java-сервисы: SERVICE выбирает, какой jar попадёт в образ.
# Стадия build общая, Docker соберёт её один раз.
FROM gradle:8.14.9-jdk21 AS build
WORKDIR /src
COPY gradle/libs.versions.toml gradle/
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY common common
COPY api-gateway api-gateway
COPY catalog-inventory-service catalog-inventory-service
COPY order-service order-service
COPY payment-service payment-service
COPY ai-florist-service ai-florist-service
COPY docs/knowledge-base docs/knowledge-base
COPY docs/eval-results docs/eval-results
RUN --mount=type=cache,target=/home/gradle/.gradle/caches gradle bootJar --no-daemon -q

FROM eclipse-temurin:21-jre-alpine
ARG SERVICE
RUN adduser -D app
USER app
WORKDIR /app
COPY --from=build /src/${SERVICE}/build/libs/${SERVICE}-1.0.0.jar app.jar
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
