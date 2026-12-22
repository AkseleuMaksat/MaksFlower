package kz.maksflower.catalog.catalog;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Cache-Aside для готового JSON каталога.
 *
 * <p>TTL короткий, потому что в ответе есть остаток. Это только витрина: решение о продаже принимает БД. При промахе в базу
 * идёт один поток на ключ, остальные ждут его результат — иначе каждую секунду база получала бы лавину одинаковых запросов.
 */
@Component
public class CatalogCache {
    private static final Logger log = LoggerFactory.getLogger(CatalogCache.class);
    private static final String GENERATION_KEY = "catalog:generation";
    /** После сбоя Redis не трогаем его некоторое время, чтобы не ждать таймаут в каждом запросе. */
    private static final long FAILURE_PAUSE_NANOS = Duration.ofSeconds(5).toNanos();

    private final StringRedisTemplate redis;
    private final MeterRegistry metrics;
    private final boolean enabled;
    private final Duration ttl;
    private final Map<String, CompletableFuture<String>> inFlight = new ConcurrentHashMap<>();
    private volatile long redisDisabledSince = System.nanoTime() - FAILURE_PAUSE_NANOS;

    CatalogCache(
            StringRedisTemplate redis,
            MeterRegistry metrics,
            @Value("${maksflower.catalog.cache.enabled}") boolean enabled,
            @Value("${maksflower.catalog.cache.ttl}") Duration ttl) {
        this.redis = redis;
        this.metrics = metrics;
        this.enabled = enabled;
        this.ttl = ttl;
    }

    public enum Source {
        HIT,
        MISS,
        BYPASS
    }

    public record Cached(String json, Source source) {}

    public Cached get(String name, Supplier<String> loader) {
        if (!enabled || redisPaused()) {
            count("bypass");
            return new Cached(loader.get(), Source.BYPASS);
        }
        String key;
        try {
            var values = redis.opsForValue().multiGet(java.util.List.of(GENERATION_KEY, "catalog:latest:" + name));
            String generation = values.get(0) == null ? "0" : values.get(0);
            String cached = values.get(1);
            // Запись помечена поколением: правка флориста увеличивает его и разом обесценивает весь кэш,
            // включая значение, которое параллельный читатель запишет уже после сброса
            if (cached != null && cached.startsWith(generation + "|")) {
                count("hit");
                return new Cached(cached.substring(generation.length() + 1), Source.HIT);
            }
            count("miss");
            key = generation;
        } catch (RuntimeException e) {
            onRedisFailure(e);
            return new Cached(loadOnce(name, loader, null), Source.BYPASS);
        }
        return new Cached(loadOnce(name, loader, key), Source.MISS);
    }

    public void evictAll() {
        if (!enabled) {
            return;
        }
        try {
            redis.opsForValue().increment(GENERATION_KEY);
        } catch (RuntimeException e) {
            onRedisFailure(e); // Не страшно: запись устареет сама через TTL
        }
    }

    private String loadOnce(String name, Supplier<String> loader, String generation) {
        String flight = generation + "/" + name;
        var mine = new CompletableFuture<String>();
        var running = inFlight.putIfAbsent(flight, mine);
        if (running != null) {
            try {
                return running.join();
            } catch (CompletionException e) {
                throw e.getCause() instanceof RuntimeException cause ? cause : e;
            }
        }
        try {
            String json = loader.get();
            if (generation != null) {
                store(name, generation, json);
            }
            mine.complete(json);
            return json;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(flight);
        }
    }

    private void store(String name, String generation, String json) {
        try {
            redis.opsForValue().set("catalog:latest:" + name, generation + "|" + json, ttl);
        } catch (RuntimeException e) {
            onRedisFailure(e);
        }
    }

    private boolean redisPaused() {
        return System.nanoTime() - redisDisabledSince < FAILURE_PAUSE_NANOS;
    }

    private void onRedisFailure(RuntimeException e) {
        redisDisabledSince = System.nanoTime();
        count("error");
        log.warn("Redis unavailable, catalog is served from the database: {}", e.toString());
    }

    private void count(String result) {
        metrics.counter("maksflower.catalog.cache", "result", result).increment();
    }
}
