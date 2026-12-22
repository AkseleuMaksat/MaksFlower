package kz.maksflower.ai.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Эмбеддинги без нейросети: каждая основа слова попадает в свою ячейку вектора. Близки тексты с общими словами, синонимов
 * модель не понимает. Для тестов этого хватает, и результат всегда одинаковый.
 */
class HashEmbeddingModel implements EmbeddingModel {
    private static final int DIMENSIONS = 1024;
    private static final int STEM = 4;
    private static final Set<String> STOP = Set.of(
            "как", "что", "это", "для", "или", "если", "при", "они", "его", "мне", "вас", "нас", "вам", "есть", "уже",
            "можно", "нужно", "надо", "чтобы", "когда", "какие", "какой", "какая", "сколько", "букет", "букета",
            "букеты");

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> result = new ArrayList<>();
        for (String text : request.getInstructions()) {
            result.add(new Embedding(vector(text), result.size()));
        }
        return new EmbeddingResponse(result);
    }

    @Override
    public float[] embed(Document document) {
        return vector(document.getText());
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    private static float[] vector(String text) {
        float[] v = new float[DIMENSIONS];
        for (String word : text.toLowerCase(Locale.ROOT).replace('ё', 'е').split("[^\\p{L}\\p{N}]+")) {

            if ((word.length() > 2 || Character.isDigit(word.charAt(0))) && !STOP.contains(word)) {
                String stem = word.length() > STEM ? word.substring(0, STEM) : word;
                v[Math.floorMod(stem.hashCode() * 0x9E3779B9, DIMENSIONS)] += 1;
            }
        }
        double norm = 0;
        for (float x : v) {
            norm += x * x;
        }
        if (norm == 0) {
            v[0] = 1; // Косинус с нулевым вектором не определён
            return v;
        }
        for (int i = 0; i < v.length; i++) {
            v[i] /= (float) Math.sqrt(norm);
        }
        return v;
    }
}
