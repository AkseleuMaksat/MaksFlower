package kz.maksflower.ai.rag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kz.maksflower.ai.shop.CatalogClient;
import kz.maksflower.common.messaging.CatalogEvent;
import kz.maksflower.common.messaging.MessageCodec;
import kz.maksflower.common.messaging.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * ETL базы знаний. Периодическая сверка сама чинит всё пропущенное: каталог или модель могли быть недоступны на
 * старте. Эмбеддинги считаются только для изменившихся кусков.
 */
@Component
public class KnowledgeIndexer {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeIndexer.class);
    private static final Map<String, String> CATEGORIES = Map.of(
            "ROSES",
            "розы",
            "PEONIES",
            "пионы",
            "TULIPS",
            "тюльпаны",
            "MIXED",
            "смешанный букет",
            "EXOTIC",
            "орхидеи, экзотика");

    private final VectorStore vectors;
    private final JdbcClient jdbc;
    private final CatalogClient catalog;
    private final MessageCodec codec;
    private final Resource[] files;
    private final String embeddingModel;

    KnowledgeIndexer(
            VectorStore vectors,
            JdbcClient jdbc,
            CatalogClient catalog,
            MessageCodec codec,
            @Value("classpath:knowledge-base/*.md") Resource[] files,
            @Value("${maksflower.ai.provider}:${spring.ai.ollama.embedding.options.model}:"
                            + "${spring.ai.openai.embedding.options.model}")
                    String embeddingModel) {
        this.vectors = vectors;
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.codec = codec;
        this.files = files;
        this.embeddingModel = embeddingModel;
    }

    @Scheduled(fixedDelayString = "${maksflower.ai.sync-interval}")
    public void sync() {
        attempt("docs", () -> index(KnowledgeBase.DOC, docs()));
        attempt(
                "bouquets",
                () -> index(
                        KnowledgeBase.BOUQUET,
                        catalog.all().stream()
                                .map(b -> bouquet(b.id(), b.name(), b.description(), b.category()))
                                .toList()));
    }

    @KafkaListener(topics = Topics.CATALOG_EVENTS)
    void onCatalogEvent(ConsumerRecord<String, String> record) {
        switch (codec.decode(record, CatalogEvent.class)) {
            case CatalogEvent.BouquetChanged b ->
                upsert(List.of(bouquet(b.bouquetId(), b.name(), b.description(), b.category())));
        }
    }

    /** Приводит индекс к списку: новое и изменённое добавляет, исчезнувшее удаляет. */
    private void index(String type, List<Document> wanted) {
        upsert(wanted);
        Set<String> ids = wanted.stream().map(Document::getId).collect(Collectors.toSet());
        List<String> stale = jdbc
                .sql("SELECT id::text FROM vector_store WHERE metadata->>'type' = :type")
                .param("type", type)
                .query(String.class)
                .list()
                .stream()
                .filter(id -> !ids.contains(id))
                .toList();
        if (!stale.isEmpty()) {
            vectors.delete(stale);
        }
    }

    private void upsert(List<Document> documents) {
        Set<String> known = jdbc.sql("SELECT metadata->>'hash' FROM vector_store").query(String.class).list().stream()
                .collect(Collectors.toSet());
        List<Document> changed = documents.stream()
                .filter(d -> !known.contains((String) d.getMetadata().get(KnowledgeBase.HASH)))
                .toList();
        if (!changed.isEmpty()) {
            vectors.add(changed);
            log.info("Indexed {} chunks", changed.size());
        }
    }

    private List<Document> docs() {
        List<Document> result = new ArrayList<>();
        for (Resource file : files) {
            for (var section : MarkdownSplitter.split(read(file))) {
                result.add(document(KnowledgeBase.DOC, file.getFilename(), section.title(), section.text()));
            }
        }
        return result;
    }

    private Document bouquet(UUID id, String name, String description, String category) {
        String text = name + ". " + description + " Тип: " + CATEGORIES.getOrDefault(category, category) + ".";
        return document(KnowledgeBase.BOUQUET, id.toString(), "", text);
    }

    private Document document(String type, String source, String title, String text) {
        UUID id = KnowledgeBase.chunkId(type, source, title);
        // id в отпечатке: одинаковый текст в двух местах — это два куска
        String hash = sha256(id + "|" + embeddingModel + "|" + text);
        return new Document(
                id.toString(),
                text,
                Map.of(
                        KnowledgeBase.TYPE, type,
                        KnowledgeBase.SOURCE, source,
                        KnowledgeBase.TITLE, title,
                        KnowledgeBase.HASH, hash));
    }

    private static void attempt(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            log.warn("Cannot index {}, will retry: {}", what, e.toString());
        }
    }

    private static String read(Resource file) {
        try {
            return file.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of()
                    .formatHex(java.security.MessageDigest.getInstance("SHA-256")
                            .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
