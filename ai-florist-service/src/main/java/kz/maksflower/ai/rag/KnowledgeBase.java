package kz.maksflower.ai.rag;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import kz.maksflower.ai.AiProperties;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

/** Поиск по смыслу. Документы и описания букетов лежат в одной таблице, их разделяет метаданное {@code type}. */
@Component
public class KnowledgeBase {
    public static final String TYPE = "type";
    public static final String DOC = "DOC";
    public static final String BOUQUET = "BOUQUET";
    public static final String SOURCE = "source";
    public static final String TITLE = "title";
    static final String HASH = "hash";

    private final VectorStore vectors;
    private final AiProperties properties;

    KnowledgeBase(VectorStore vectors, AiProperties properties) {
        this.vectors = vectors;
        this.properties = properties;
    }

    public List<Document> findDocs(String question) {
        return search(question, DOC, properties.rag().topK(), properties.similarityThreshold());
    }

    /** Букеты по близости к поводу. Порога нет: это порядок показа, а не отбор. */
    public List<UUID> rankBouquets(String occasion) {
        return search(occasion, BOUQUET, 50, SearchRequest.SIMILARITY_THRESHOLD_ACCEPT_ALL).stream()
                .map(d -> UUID.fromString((String) d.getMetadata().get(SOURCE)))
                .toList();
    }

    private List<Document> search(String query, String type, int topK, double threshold) {
        return vectors.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression(TYPE + " == '" + type + "'")
                .build());
    }

    public static String asPrompt(List<Document> docs) {
        if (docs.isEmpty()) {
            return "(по этому вопросу в базе знаний ничего нет)";
        }
        return docs.stream()
                .map(d -> "[" + d.getMetadata().get(SOURCE) + "] " + d.getText())
                .collect(Collectors.joining("\n\n"));
    }

    static UUID chunkId(String type, String source, String title) {
        return UUID.nameUUIDFromBytes((type + '|' + source + '|' + title).getBytes(StandardCharsets.UTF_8));
    }
}
