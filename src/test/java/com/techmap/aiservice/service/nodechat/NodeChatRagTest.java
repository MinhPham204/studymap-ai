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
        var factory = new NodeChatRagFactory(vectors, rewrite);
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
        var rag = new NodeChatRagFactory(store, (QueryTransformer) q -> q);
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
        var rag = new NodeChatRagFactory(store, (QueryTransformer) q -> { throw new RuntimeException("private"); });
        assertThat(rag.retrieve(source, "HashMap")).hasSize(1);
        assertThatThrownBy(() -> rag.contextualize(Query.builder().text("cái đó")
                .history(new UserMessage("HashMap"), new AssistantMessage("keys and values")).build()))
                .hasMessage(ErrorCode.NODE_CHAT_UNAVAILABLE.getMessage());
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
        var rag = new NodeChatRagFactory(store, (QueryTransformer) q -> q, live);
        assertThat(rag.retrieve(source, "HashMap")).extracting(Document::getText).containsExactly(source.plainText());
        verifyNoInteractions(store);
    }
    static ChatResponse answer(String text) { return new ChatResponse(List.of(new Generation(new AssistantMessage(text)))); }
}
