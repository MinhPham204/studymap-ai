package com.techmap.aiservice.service.nodechat;

import com.techmap.aiservice.exception.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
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
    @Autowired
    public NodeChatRagFactory(VectorStore vectors, ChatModel model, ObjectProvider<EmbeddingLiveRetriever> live) {
        // Independent client: no default chat memory or RAG advisors, avoiding recursive retrieval/shared default memory.
        this(vectors, CompressionQueryTransformer.builder().chatClientBuilder(ChatClient.builder(model)).build(), live.getIfAvailable());
    }
    public NodeChatRagFactory(VectorStore vectors, ChatModel model) {
        this(vectors, CompressionQueryTransformer.builder().chatClientBuilder(ChatClient.builder(model)).build(), null);
    }
    public NodeChatRagFactory(VectorStore vectors, QueryTransformer rewriter) { this(vectors, rewriter, null); }
    public NodeChatRagFactory(VectorStore vectors, QueryTransformer rewriter, EmbeddingLiveRetriever live) { this.vectors = vectors; this.rewriter = rewriter; this.live = live; }

    public Advisor build(NodeChatSourceClient.Source source) {
        return RetrievalAugmentationAdvisor.builder().order(0)
                .queryTransformers(this::contextualize)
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
        } catch (RuntimeException failure) { throw new AppException(ErrorCode.NODE_CHAT_UNAVAILABLE); }
    }
    List<Document> retrieve(NodeChatSourceClient.Source source, String question) {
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
        var chunks = new ArrayList<String>();
        for (int start = 0; start < source.plainText().length();) {
            int end = Math.min(start + 1800, source.plainText().length());
            if (end < source.plainText().length() && Character.isHighSurrogate(source.plainText().charAt(end - 1))) end--;
            String chunk = source.plainText().substring(start, end).strip();
            if (!chunk.isEmpty()) chunks.add(chunk);
            start = end;
        }
        var words = Arrays.stream(question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_]+"))
                .filter(w -> w.length() > 1).distinct().toList();
        chunks.sort(Comparator.comparingLong((String c) -> words.stream().filter(c.toLowerCase(Locale.ROOT)::contains).count()).reversed());
        return chunks.stream().limit(5).map(c -> document(source, c)).toList();
    }
    private Document document(NodeChatSourceClient.Source source, String text) {
        return new Document(text, Map.of("roadmapId", source.roadmapId(), "nodeId", source.nodeId(), "sourceRevision", source.revision()));
    }
}
