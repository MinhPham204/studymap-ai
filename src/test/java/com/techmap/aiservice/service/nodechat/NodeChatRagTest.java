package com.techmap.aiservice.service.nodechat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.service.impl.AIChatExecutorImpl;
import com.techmap.aiservice.exception.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.*;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.preretrieval.query.transformation.QueryTransformer;
import org.springframework.ai.vectorstore.*;

class NodeChatRagTest {
    final NodeChatSourceClient.Source source = new NodeChatSourceClient.Source("r", "n", "rev", "HashMap maps unique keys to values. Replacing a key updates its value.");
    @Test void twoTurnsUseRealMemoryAdvisorsAndHistoryRewriteBeforeRetrievalWithStubModels() {
        var vectors = mock(VectorStore.class); when(vectors.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        var rewrite = mock(ChatModel.class);
        when(rewrite.call(any(Prompt.class))).thenAnswer(inv -> {
            Prompt prompt = inv.getArgument(0);
            assertThat(prompt.getContents()).contains("HashMap", "Cho ví dụ về cái đó");
            return answer("Cho ví dụ về HashMap trong Java");
        });
        var factory = new NodeChatRagFactory(vectors, org.springframework.ai.rag.preretrieval.query.transformation.CompressionQueryTransformer.builder().chatClientBuilder(ChatClient.builder(rewrite)).build(), null, 0);
        var model = mock(ChatModel.class);
        var prompts = new ArrayList<Prompt>();
        when(model.call(any(Prompt.class))).thenAnswer(inv -> {
            Prompt prompt = inv.getArgument(0); prompts.add(prompt);
            assertThat(prompt.getUserMessage().getText()).contains(source.plainText());
            return answer(prompts.size() == 1 ? "HashMap maps keys to values." : "Ví dụ HashMap: put key then get value.");
        });
        var memory = MessageWindowChatMemory.builder().chatMemoryRepository(new InMemoryChatMemoryRepository()).maxMessages(10).build();
        var client = ChatClient.builder(model).defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build()).build();
        var executor = new AIChatExecutorImpl(client, new ObjectMapper());
        String first = executor.executeMemoryChat("context-A", "Only answer from current node documents.", "HashMap là gì?", factory.build(source));
        verify(rewrite, never()).call(any(Prompt.class));
        String second = executor.executeMemoryChat("context-A", "Only answer from current node documents.", "Cho ví dụ về cái đó", factory.build(source));
        assertThat(first).contains("HashMap"); assertThat(second).contains("Ví dụ HashMap");
        var search = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectors, times(2)).similaritySearch(search.capture());
        assertThat(search.getAllValues().getLast().getQuery()).contains("HashMap").isNotEqualTo("Cho ví dụ về cái đó");
        assertThat(prompts.getLast().getUserMessage().getText()).contains("Cho ví dụ về cái đó");
        assertThat(prompts.getLast().getInstructions().stream().map(Message::getText).toList()).contains("HashMap là gì?", first);
        executor.executeMemoryChat("context-B", "Only answer from current node documents.", "Câu mới", factory.build(source));
        verify(rewrite, times(1)).call(any(Prompt.class)); // another context has no user history
    }
    @Test void staleForeignAndMissingRevisionVectorsAreExcludedAndFallbackIsBounded() {
        var store = mock(VectorStore.class);
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("secret", Map.of("roadmapId", "other", "nodeId", "n", "sourceRevision", "rev")),
                new Document("old text", Map.of("roadmapId", "r", "nodeId", "n", "sourceRevision", "old")),
                new Document("unversioned", Map.of("roadmapId", "r", "nodeId", "n"))));
        var rag = new NodeChatRagFactory(store, (QueryTransformer) q -> q, null, 0);
        assertThat(rag.retrieve(source, "HashMap")).extracting(Document::getText).containsExactly(source.plainText());
        var query = ArgumentCaptor.forClass(SearchRequest.class); verify(store).similaritySearch(query.capture());
        assertThat(query.getValue().getFilterExpression().toString()).contains("roadmapId", "nodeId", "sourceRevision");
        when(store.similaritySearch(any(SearchRequest.class))).thenThrow(new RuntimeException("store down"));
        var large = new NodeChatSourceClient.Source("r", "n", "rev", "HashMap ".repeat(3000));
        var docs = rag.retrieve(large, "HashMap");
        assertThat(docs).hasSizeLessThanOrEqualTo(5); assertThat(docs).allSatisfy(d -> assertThat(d.getText().length()).isLessThanOrEqualTo(1800));
        verify(store, never()).add(anyList());
    }
    @Test void currentVectorCanBeUsedAndRewriteFailureIsSafe() {
        var store = mock(VectorStore.class);
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(new Document(source.plainText(),
                Map.of("roadmapId", "r", "nodeId", "n", "sourceRevision", "rev"))));
        var rag = new NodeChatRagFactory(store, (QueryTransformer) q -> { throw new RuntimeException("private"); }, null, 0);
        assertThat(rag.retrieve(source, "HashMap")).hasSize(1);
        // Rewrite failure no longer fails the chat: the original follow-up question is used for retrieval.
        var followUp = Query.builder().text("cái đó").history(new UserMessage("HashMap"), new AssistantMessage("keys and values")).build();
        assertThat(rag.contextualize(followUp)).isSameAs(followUp);
    }
    @Test void rewriteTimeoutOrBlankResultFallsBackToTheOriginalQuestionAndLogsOnlyASafeCode() {
        var appender = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>(); appender.start();
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(NodeChatRagFactory.class); logger.addAppender(appender);
        try {
            var store = mock(VectorStore.class);
            var history = List.<Message>of(new UserMessage("BÍ MẬT lịch sử HashMap"), new AssistantMessage("trả lời trước"));
            var secretQuestion = Query.builder().text("câu hỏi riêng tư cái đó").history(history).build();
            var timeout = new NodeChatRagFactory(store, (QueryTransformer) q -> { throw new IllegalStateException("socket timeout: BÍ MẬT lịch sử HashMap"); });
            assertThat(timeout.contextualize(secretQuestion)).isSameAs(secretQuestion);
            var blank = new NodeChatRagFactory(store, (QueryTransformer) q -> Query.builder().text("   ").build());
            assertThat(blank.contextualize(secretQuestion)).isSameAs(secretQuestion);
            var nullResult = new NodeChatRagFactory(store, (QueryTransformer) q -> null);
            assertThat(nullResult.contextualize(secretQuestion)).isSameAs(secretQuestion);
            assertThat(appender.list).hasSize(3).allSatisfy(e -> {
                assertThat(e.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
                assertThat(e.getFormattedMessage()).startsWith(NodeChatRagFactory.REWRITE_FALLBACK_CODE)
                        .doesNotContain("BÍ MẬT").doesNotContain("câu hỏi riêng tư").doesNotContain("timeout");
                assertThat(e.getThrowableProxy()).isNull(); // no stack trace that could carry provider/prompt text
            });
        } finally { logger.detachAppender(appender); }
    }
    @Test void questionWithoutUserHistoryNeverCallsTheRewriter() {
        var rewrite = mock(QueryTransformer.class);
        var query = Query.builder().text("HashMap là gì?").build();
        assertThat(new NodeChatRagFactory(mock(VectorStore.class), rewrite).contextualize(query)).isSameAs(query);
        verifyNoInteractions(rewrite);
    }
    @Test void outsideSourceStubSeesGroundingConstraintAndCurrentDocuments() {
        var store = mock(VectorStore.class); when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        var model = mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenAnswer(inv -> {
            Prompt prompt = inv.getArgument(0);
            assertThat(prompt.getContents()).contains("Only answer from current node", "HashMap", "thời tiết");
            return answer("Tôi chưa tìm thấy thông tin này trong nội dung của node hiện tại.");
        });
        var executor = new AIChatExecutorImpl(ChatClient.builder(model).build(), new ObjectMapper());
        var rag = new NodeChatRagFactory(store, (QueryTransformer) q -> q);
        assertThat(executor.executeMemoryChat("ctx", "Only answer from current node", "Dự báo thời tiết?", rag.build(source))).contains("chưa tìm thấy");
    }
    @Test void liveRetrievalFailureFallsBackToSourceWithoutReadingLegacy() {
        var store = mock(VectorStore.class);
        var live = mock(EmbeddingLiveRetriever.class);
        when(live.search(source, "HashMap")).thenThrow(new IllegalStateException("unavailable"));
        var rag = new NodeChatRagFactory(store, (QueryTransformer) q -> q, live, 0);
        assertThat(rag.retrieve(source, "HashMap")).extracting(Document::getText).containsExactly(source.plainText());
        verifyNoInteractions(store);
    }
    @Test void shortNodeIsSentWholeWithoutVectorSearchOrQueryEmbedding() {
        var store = mock(VectorStore.class); var live = mock(EmbeddingLiveRetriever.class);
        var text = "Intro về Map. " + "Chi tiết không trùng từ khóa. ".repeat(50) + "Kết luận cuối bài về Set.";
        var node = new NodeChatSourceClient.Source("r", "n", "rev", text);
        var docs = new NodeChatRagFactory(store, (QueryTransformer) q -> q, live, 12_000).retrieve(node, "câu hỏi hoàn toàn khác");
        assertThat(docs).hasSize(1);
        assertThat(docs.getFirst().getText()).isEqualTo(text);
        assertThat(docs.getFirst().getMetadata()).containsEntry("roadmapId", "r").containsEntry("nodeId", "n").containsEntry("sourceRevision", "rev");
        verifyNoInteractions(store, live);
    }
    @Test void nodeLongerThanBudgetUsesBoundedChunksThatAreSubstringsOfTheCurrentSource() {
        var store = mock(VectorStore.class); when(store.similaritySearch(any(SearchRequest.class))).thenThrow(new RuntimeException("down"));
        var text = ("Đoạn học về HashMap và key. Một câu khác nói về Set. ").repeat(400); // ~21 000 chars
        var node = new NodeChatSourceClient.Source("r", "n", "rev", text);
        int budget = 6_000;
        var docs = new NodeChatRagFactory(store, (QueryTransformer) q -> q, null, budget).retrieve(node, "HashMap");
        assertThat(docs).isNotEmpty().hasSizeLessThanOrEqualTo(NodeChatRagFactory.MAX_CHUNKS);
        assertThat(docs.stream().mapToInt(d -> d.getText().length()).sum()).isLessThanOrEqualTo(budget);
        assertThat(docs).allSatisfy(d -> { assertThat(text).contains(d.getText()); assertThat(d.getText().length()).isLessThanOrEqualTo(NodeChatRagFactory.CHUNK_CHARS); });
    }
    @Test void blankNodeProducesNoDocumentsAndNegativeOrZeroBudgetDisablesWholeNodeContext() {
        var store = mock(VectorStore.class); when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        assertThat(new NodeChatRagFactory(store, (QueryTransformer) q -> q).retrieve(new NodeChatSourceClient.Source("r", "n", "rev", "   "), "x")).isEmpty();
        var text = "HashMap giữ cặp key value.";
        for (int disabled : new int[] {0, -5}) {
            var docs = new NodeChatRagFactory(store, (QueryTransformer) q -> q, null, disabled).retrieve(new NodeChatSourceClient.Source("r", "n", "rev", text), "HashMap");
            assertThat(docs).extracting(Document::getText).containsExactly(text); // via fallback chunks, vector store was consulted
        }
        // one lookup for the blank node (NodeChatService never reaches here for blank text) + one per disabled budget
        verify(store, times(3)).similaritySearch(any(SearchRequest.class));
    }
    @Test void budgetAboveTheHardCeilingIsClamped() {
        var store = mock(VectorStore.class); when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        var huge = "a ".repeat(20_000); // 40 000 chars > 30 000 ceiling even if 1 000 000 is requested
        var docs = new NodeChatRagFactory(store, (QueryTransformer) q -> q, null, 1_000_000).retrieve(new NodeChatSourceClient.Source("r", "n", "rev", huge), "a");
        assertThat(docs).hasSizeLessThanOrEqualTo(NodeChatRagFactory.MAX_CHUNKS);
        assertThat(docs).allSatisfy(d -> assertThat(d.getText().length()).isLessThan(huge.length()));
    }
    @Test void overlappingChunksOverlapPreferSentenceEndsAndNeverSplitSurrogates() {
        var sentence = "Đây là một câu khá dài để kiểm tra việc cắt đoạn theo ranh giới câu. ";
        var text = (sentence.repeat(60)) + "😀".repeat(1500) + " kết thúc.";
        var chunks = NodeChatRagFactory.overlappingChunks(text);
        assertThat(chunks.size()).isGreaterThan(2);
        for (var c : chunks) {
            assertThat(text).contains(c);
            assertThat(c.length()).isLessThanOrEqualTo(NodeChatRagFactory.CHUNK_CHARS);
            assertThat(Character.isLowSurrogate(c.charAt(0))).isFalse();
            assertThat(Character.isHighSurrogate(c.charAt(c.length() - 1))).isFalse();
        }
        assertThat(chunks.getFirst()).endsWith("."); // sentence boundary chosen inside the last quarter of the window
        // Consecutive text chunks share an overlapping tail/head.
        String tail = chunks.get(0).substring(chunks.get(0).length() - 40);
        assertThat(chunks.get(1)).containsAnyOf(tail.substring(20), tail.substring(30));
        assertThat(NodeChatRagFactory.overlappingChunks("ngắn")).containsExactly("ngắn");
    }
    @Test void documentsNeverMixAnotherNodeOrRevisionFromTheSourceObject() {
        var store = mock(VectorStore.class); when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        var docs = new NodeChatRagFactory(store, (QueryTransformer) q -> q).retrieve(new NodeChatSourceClient.Source("roadmapA", "nodeA", "revA", "nội dung A"), "A");
        assertThat(docs).allSatisfy(d -> assertThat(d.getMetadata()).containsEntry("roadmapId", "roadmapA").containsEntry("nodeId", "nodeA").containsEntry("sourceRevision", "revA"));
    }
    static ChatResponse answer(String text) { return new ChatResponse(List.of(new Generation(new AssistantMessage(text)))); }
}
