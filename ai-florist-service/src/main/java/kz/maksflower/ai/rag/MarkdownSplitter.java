package kz.maksflower.ai.rag;

import java.util.ArrayList;
import java.util.List;

/** Режет документ по заголовкам «##»: раздел — законченная мысль, это лучше, чем куски по числу символов. */
final class MarkdownSplitter {
    record Section(String title, String text) {}

    private MarkdownSplitter() {}

    static List<Section> split(String markdown) {
        List<Section> sections = new ArrayList<>();
        String document = "";
        for (String part : markdown.strip().split("(?m)^(?=#{1,2} )")) {
            String[] lines = part.strip().split("\\R", 2);
            String heading = lines[0].replaceFirst("^#+ ", "").strip();
            String body = lines.length > 1 ? lines[1].strip() : "";
            if (lines[0].startsWith("# ")) {
                document = heading;
            }
            if (!body.isEmpty()) {
                // Название документа внутри куска помогает поиску: «Доставка. В праздники…»
                sections.add(new Section(heading, document + ". " + heading + "\n" + body));
            }
        }
        return sections;
    }
}
