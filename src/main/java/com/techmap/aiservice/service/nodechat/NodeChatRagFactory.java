package com.techmap.aiservice.service.nodechat;

import com.techmap.aiservice.exception.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.preretrieval.query.transformation.*;
import org.springframework.ai.vectorstore.*;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import java.util.*;

@Component
public class NodeChatRagFactory {
    private final VectorStore vectors;
    private final QueryTransformer rewriter;
    private final EmbeddingLiveRetriever live;
    private final int fullContextMaxChars;

    public static final int DEFAULT_FULL_CONTEXT_MAX_CHARS = 12_000;
    public static final int MAX_FULL_CONTEXT_CHARS = 30_000;
    static final int CHUNK_CHARS = 1_800;
    static final int CHUNK_OVERLAP = 200;
    static final int MAX_CHUNKS = 5;
    static final String REWRITE_FALLBACK_CODE = "NODE_CHAT_REWRITE_FALLBACK";
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(NodeChatRagFactory.class);

    @Autowired
    public NodeChatRagFactory(VectorStore vectors, ChatModel model, ObjectProvider<EmbeddingLiveRetriever> live,
            @Value("${app.node-chat.full-context-max-chars:" + DEFAULT_FULL_CONTEXT_MAX_CHARS + "}") int fullContextMaxChars) {
        // Independent client: no default chat memory or RAG advisors, avoiding recursive retrieval/shared default memory.
        this(vectors, CompressionQueryTransformer.builder().chatClientBuilder(ChatClient.builder(model)).build(), live.getIfAvailable(), fullContextMaxChars);
    }
    public NodeChatRagFactory(VectorStore vectors, ChatModel model) {
        this(vectors, CompressionQueryTransformer.builder().chatClientBuilder(ChatClient.builder(model)).build(), null, DEFAULT_FULL_CONTEXT_MAX_CHARS);
    }
    public NodeChatRagFactory(VectorStore vectors, QueryTransformer rewriter) { this(vectors, rewriter, null, DEFAULT_FULL_CONTEXT_MAX_CHARS); }
    public NodeChatRagFactory(VectorStore vectors, QueryTransformer rewriter, EmbeddingLiveRetriever live) { this(vectors, rewriter, live, DEFAULT_FULL_CONTEXT_MAX_CHARS); }
    /** {@code fullContextMaxChars}: 0 disables whole-node context; values are clamped to [0, {@value #MAX_FULL_CONTEXT_CHARS}]. */
    public NodeChatRagFactory(VectorStore vectors, QueryTransformer rewriter, EmbeddingLiveRetriever live, int fullContextMaxChars) {
        this.vectors = vectors; this.rewriter = rewriter; this.live = live;
        this.fullContextMaxChars = Math.max(0, Math.min(MAX_FULL_CONTEXT_CHARS, fullContextMaxChars));
    }

    public Advisor build(NodeChatSourceClient.Source source) {
        return RetrievalAugmentationAdvisor.builder().order(0)
                .queryTransformers(this::contextualize)
                .queryAugmenter(new NodeChatQueryAugmenter(source))
                .documentRetriever(query -> retrieve(source, query.text())).build();
    }
    Query contextualize(Query query) {
        var history = new ArrayList<>(query.history().stream().filter(m -> m.getMessageType() == MessageType.USER
                || m.getMessageType() == MessageType.ASSISTANT).toList());
        if (!history.isEmpty() && history.getLast().getMessageType() == MessageType.USER
                && Objects.equals(history.getLast().getText(), query.text())) history.removeLast();
        if (history.stream().noneMatch(m -> m.getMessageType() == MessageType.USER)) return query;
        if (history.size() > 10) history = new ArrayList<>(history.subList(history.size() - 10, history.size()));
        try {
            Query rewritten = rewriter.transform(Query.builder().text(query.text()).history(history).context(query.context()).build());
            if (rewritten == null || rewritten.text() == null || rewritten.text().isBlank()) throw new IllegalStateException();
            return rewritten;
        } catch (RuntimeException failure) {
            // The rewrite only improves retrieval of follow-ups. If it fails, answer from the original question instead of
            // failing the whole chat. Log a safe code and the exception type only: never the question, history or message.
            log.warn("{} reason={}", REWRITE_FALLBACK_CODE, failure.getClass().getSimpleName());
            return query;
        }
    }
    List<Document> retrieve(NodeChatSourceClient.Source source, String question) {
        // A short node is simply handed to the model whole: no retrieval can miss text that is not keyword-similar to the question.
        if (fullContextMaxChars > 0 && !source.plainText().isBlank() && source.plainText().length() <= fullContextMaxChars)
            return List.of(document(source, source.plainText()));
        var f = new FilterExpressionBuilder();
        var filter = f.and(f.eq("roadmapId", source.roadmapId()),
                f.and(f.eq("nodeId", source.nodeId()), f.eq("sourceRevision", source.revision()))).build();
        try {
            var found = live != null ? live.search(source, question)
                    : vectors.similaritySearch(SearchRequest.builder().query(question).topK(5).similarityThreshold(0.3).filterExpression(filter).build());
            if (found != null) {
                var current = found.stream().filter(d -> d != null && source.roadmapId().equals(d.getMetadata().get("roadmapId"))
                        && source.nodeId().equals(d.getMetadata().get("nodeId")) && source.revision().equals(d.getMetadata().get("sourceRevision"))
                        && d.getText() != null && !d.getText().isBlank() && source.plainText().contains(d.getText()))
                        .limit(5).map(d -> document(source, d.getText().substring(0, Math.min(1800, d.getText().length())))).toList();
                if (!current.isEmpty()) return current;
            }
        } catch (RuntimeException unavailable) { /* Read-only fallback below: no provider retry, embedding or DB writes. */ }
        var chunks = overlappingChunks(source.plainText());
        var words = Arrays.stream(question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_]+"))
                .filter(w -> w.length() > 1).distinct().toList();
        chunks.sort(Comparator.comparingLong((String c) -> words.stream().filter(c.toLowerCase(Locale.ROOT)::contains).count()).reversed());
        var picked = new ArrayList<Document>();
        int used = 0;
        for (String chunk : chunks) {
            if (picked.size() >= MAX_CHUNKS) break;
            if (fullContextMaxChars > 0 && used + chunk.length() > fullContextMaxChars) break;
            used += chunk.length();
            picked.add(document(source, chunk));
        }
        return picked;
    }

    /**
     * Windows of about {@value #CHUNK_CHARS} characters that overlap by about {@value #CHUNK_OVERLAP}, preferring to
     * end on a sentence or whitespace and never splitting a surrogate pair. Every chunk is a substring of the input.
     */
    static List<String> overlappingChunks(String text) {
        var chunks = new ArrayList<String>();
        int length = text.length();
        int start = 0;
        while (start < length) {
            int end = Math.min(start + CHUNK_CHARS, length);
            if (end < length) {
                int cut = boundary(text, start + CHUNK_CHARS * 3 / 4, end);
                if (cut > start) end = cut;
            }
            if (end < length && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            String part = text.substring(start, end).strip();
            if (!part.isEmpty()) chunks.add(part);
            if (end >= length) break;
            int next = end - CHUNK_OVERLAP;
            if (next <= start) next = end;
            // Start the next window on a word boundary and outside a surrogate pair.
            while (next < end && next < length && (Character.isLowSurrogate(text.charAt(next))
                    || (next > 0 && !Character.isWhitespace(text.charAt(next - 1)) && next - (end - CHUNK_OVERLAP) < 60))) next++;
            start = Math.max(next, start + 1);
        }
        return chunks;
    }

    private static int boundary(String text, int from, int to) {
        for (int i = to - 1; i >= from; i--) {
            char c = text.charAt(i);
            if ((c == '.' || c == '!' || c == '?' || c == '\n') && (i + 1 >= text.length() || Character.isWhitespace(text.charAt(i + 1)))) return i + 1;
        }
        for (int i = to - 1; i >= from; i--) if (Character.isWhitespace(text.charAt(i))) return i;
        return -1;
    }
    private Document document(NodeChatSourceClient.Source source, String text) {
        return new Document(text, Map.of("roadmapId", source.roadmapId(), "nodeId", source.nodeId(), "sourceRevision", source.revision()));
    }
}
