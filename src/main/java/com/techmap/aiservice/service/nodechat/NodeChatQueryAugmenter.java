package com.techmap.aiservice.service.nodechat;

import java.util.List;
import java.util.Objects;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.generation.augmentation.QueryAugmenter;

/**
 * Builds the user message for node chat from three separate blocks: the lesson text, optional roadmap orientation and
 * the answering policy. It replaces Spring AI's default augmenter, whose template says "no prior knowledge" and
 * "if the answer is not in the context, say you don't know" right next to the question.
 *
 * <p>Plain string assembly is used instead of a template so that braces in lesson text (code samples) can never be
 * interpreted as template placeholders.
 */
public final class NodeChatQueryAugmenter implements QueryAugmenter {
    static final String LESSON_HEADER = "NỘI DUNG BÀI HỌC (node hiện tại — nguồn chính để trả lời):";
    static final String ROADMAP_HEADER = "NGỮ CẢNH ROADMAP (chỉ để định hướng, KHÔNG phải nội dung bài học của node hiện tại):";
    static final String POLICY_HEADER = "CÁCH TRẢ LỜI:";
    static final String QUESTION_HEADER = "Câu hỏi của người học:";
    static final String NO_LESSON_TEXT = "(Không có đoạn nào của bài học phù hợp với câu hỏi này.)";
    private static final String RULE = "---------------------";

    private final NodeChatSourceClient.Source source;

    public NodeChatQueryAugmenter(NodeChatSourceClient.Source source) { this.source = Objects.requireNonNull(source); }

    @Override
    public Query augment(Query query, List<Document> documents) {
        var text = new StringBuilder();
        text.append(LESSON_HEADER).append('\n').append(RULE).append('\n');
        List<String> lesson = documents == null ? List.of() : documents.stream()
                .map(Document::getText).filter(t -> t != null && !t.isBlank()).toList();
        text.append(lesson.isEmpty() ? NO_LESSON_TEXT : String.join("\n\n", lesson)).append('\n').append(RULE).append("\n\n");
        appendRoadmapContext(text);
        text.append(POLICY_HEADER).append('\n')
                .append("1. Nếu bài học có thông tin trả lời câu hỏi, hãy trả lời theo bài học và không mâu thuẫn với nó.\n")
                .append("2. Nếu câu hỏi cùng chủ đề của node hoặc roadmap nhưng bài học chưa đủ, hãy vẫn giúp người học bằng kiến thức nền và ")
                .append("nói rõ bằng một câu ngắn rằng phần đó không có trong bài học hiện tại. Không trình bày kiến thức nền như thể nằm trong bài học.\n")
                .append("3. Nếu dùng thông tin từ bài trước hoặc bài sau, hãy nói rõ đó là bài khác trong roadmap.\n")
                .append("4. Chỉ khi câu hỏi hoàn toàn không liên quan tới chủ đề của node hoặc roadmap mới từ chối ngắn gọn và gợi ý quay lại nội dung bài học.\n\n")
                .append(QUESTION_HEADER).append(' ').append(query.text());
        return query.mutate().text(text.toString()).build();
    }

    private void appendRoadmapContext(StringBuilder text) {
        boolean hasName = notBlank(source.roadmapName()), hasLabel = notBlank(source.nodeLabel());
        var neighbors = source.neighbors();
        if (!hasName && !hasLabel && neighbors.isEmpty()) return; // older roadmap-service: lesson-only context
        text.append(ROADMAP_HEADER).append('\n').append(RULE).append('\n');
        if (hasName) text.append("- Roadmap: ").append(one(source.roadmapName())).append('\n');
        if (hasLabel) text.append("- Node hiện tại: ").append(one(source.nodeLabel())).append('\n');
        for (var n : neighbors) {
            if (n == null || !notBlank(n.label())) continue;
            text.append("- ").append("NEXT".equals(n.relation()) ? "Bài sau" : "Bài trước").append(": ").append(one(n.label()));
            if (notBlank(n.excerpt())) text.append(" — ").append(one(n.excerpt()));
            text.append('\n');
        }
        text.append(RULE).append("\n\n");
    }

    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }
    /** Orientation text is single-line so a node title can never forge a new block header. */
    private static String one(String s) { return s.replaceAll("\\s+", " ").strip(); }
}
