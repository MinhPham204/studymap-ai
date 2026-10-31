package com.techmap.aiservice.messaging;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_PG_PORT", matches = "[0-9]+")
class EmbeddingWorkStateIntegrationTest {
    @Test void coalescesEventsAndFencesStaleOrIncompleteGenerations() {
        var source = new PGSimpleDataSource();
        source.setServerNames(new String[] {"127.0.0.1"});
        source.setPortNumbers(new int[] {Integer.parseInt(System.getenv("EMBEDDING_TEST_PG_PORT"))});
        source.setDatabaseName("embedding_isolated_test");
        source.setUser("embedding_test"); source.setPassword("embedding-local-only");
        var db = new JdbcTemplate(source);
        String database = db.queryForObject("SELECT current_database()", String.class);
        if (!"embedding_isolated_test".equals(database) || Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM information_schema.schemata WHERE schema_name = 'node_embedding_sync')", Boolean.class)))
            throw new IllegalStateException("Test requires a fresh disposable database");
        db.execute("CREATE EXTENSION IF NOT EXISTS vector");
        new ResourceDatabasePopulator(new ClassPathResource("db/manual/embedding_sync_v2.sql")).execute(source);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var state = new EmbeddingWorkState(db, tx);
        var generations = new EmbeddingGenerationStore(db, tx);
        state.schedule("r", 5); state.schedule("r", 4);
        var first = state.claim("r", Duration.ofMinutes(1));
        assertThat(first.targetRevision()).isEqualTo(5);
        assertThat(state.claim("r", Duration.ofMinutes(1))).isNull();
        var generation5 = generations.stage(first, java.util.List.of());
        state.schedule("r", 6);
        assertThat(state.activate(first, generation5)).isFalse();
        state.release(first);
        var second = state.claim("r", Duration.ofMinutes(1));
        assertThat(second.fencingToken()).isGreaterThan(first.fencingToken());
        var generation6 = UUID.randomUUID();
        db.update("INSERT INTO node_embedding_sync.generation(generation_id, roadmap_id, source_revision, state) VALUES (?, 'r', 6, 'STAGING')", generation6);
        assertThat(state.activate(second, generation6)).isFalse();
        var invalid = new EmbeddingChunkPlanner.Chunk("", "rev", 0, "bad", "a".repeat(64), new float[] {1, 2});
        assertThatThrownBy(() -> generations.stage(second, java.util.List.of(invalid))).isInstanceOf(RuntimeException.class);
        assertThat(db.queryForObject("SELECT count(*) FROM node_embedding_sync.generation WHERE roadmap_id='r' AND state='STAGING'", Integer.class)).isEqualTo(1);
        var chunk = new EmbeddingChunkPlanner.Chunk("n", "current-r6:test", 0, "text", "a".repeat(64), new float[] {1, 2});
        generation6 = generations.stage(second, java.util.List.of(chunk));
        assertThat(state.activate(second, generation6)).isTrue();
        assertThat(generations.reusableForRoadmap("r")).containsKey("a".repeat(64));
        assertThat(generations.reusableForRoadmap("other")).isEmpty();
        assertThat(state.activate(first, generation5)).isFalse();
        state.schedule("r", 4);
        assertThat(state.claim("r", Duration.ofMinutes(1))).isNull();
        state.schedule("r", 7);
        var expired = state.claim("r", Duration.ofMinutes(1));
        db.update("UPDATE node_embedding_sync.roadmap_state SET lease_until=now()-interval '1 second' WHERE roadmap_id='r'");
        var newest = state.claim("r", Duration.ofMinutes(1));
        state.release(expired);
        var tombstone = UUID.randomUUID();
        db.update("INSERT INTO node_embedding_sync.generation(generation_id, roadmap_id, source_revision, state) VALUES (?, 'r', 7, 'EMPTY')", tombstone);
        assertThat(state.activate(expired, tombstone)).isFalse();
        assertThat(state.activate(newest, tombstone)).isTrue();
        assertThat(db.queryForObject("SELECT generation_id FROM node_embedding_sync.head WHERE roadmap_id='r'", UUID.class)).isEqualTo(tombstone);
        state.schedule("concurrent", 1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate = new java.util.concurrent.CountDownLatch(1);
            var a = pool.submit(() -> { gate.await(); return state.claim("concurrent", Duration.ofMinutes(1)); });
            var b = pool.submit(() -> { gate.await(); return state.claim("concurrent", Duration.ofMinutes(1)); });
            gate.countDown();
            assertThat(java.util.stream.Stream.of(a.get(), b.get()).filter(java.util.Objects::nonNull).count()).isEqualTo(1);
        } catch (Exception failure) { throw new AssertionError(failure); }
        // Exercise candidate creation, metadata-only revision, then tombstone with a stub source/provider.
        var sourceClient = mock(EmbeddingSourceClient.class);
        var model = mock(org.springframework.ai.embedding.EmbeddingModel.class);
        when(model.embed(anyString())).thenReturn(new float[] {1, 2});
        var current = new java.util.concurrent.atomic.AtomicReference<>(new EmbeddingSourceClient.Snapshot("flow", 1L, "ACTIVE",
                java.util.List.of(new EmbeddingSourceClient.SourceNode("node", "current-r1:hash", "hello", "hash"))));
        when(sourceClient.load("flow")).thenAnswer(call -> current.get());
        var reconciler = new EmbeddingReconciler(sourceClient, state, generations,
                new EmbeddingChunkPlanner(model, "model", 2), Duration.ofMinutes(1));
        reconciler.record(pointer("flow", 1));
        assertThat(reconciler.reconcile("flow")).isTrue();
        current.set(new EmbeddingSourceClient.Snapshot("flow", 2L, "ACTIVE",
                java.util.List.of(new EmbeddingSourceClient.SourceNode("node", "current-r2:hash", "hello", "hash"))));
        reconciler.record(pointer("flow", 2));
        assertThat(reconciler.reconcile("flow")).isTrue();
        verify(model, times(1)).embed("hello");
        UUID oldHead = db.queryForObject("SELECT generation_id FROM node_embedding_sync.head WHERE roadmap_id='flow'", UUID.class);
        current.set(new EmbeddingSourceClient.Snapshot("flow", 3L, "ACTIVE",
                java.util.List.of(new EmbeddingSourceClient.SourceNode("node", "current-r3:hash", "changed", "hash"))));
        when(model.embed("changed")).thenThrow(new IllegalStateException("provider failure"));
        reconciler.record(pointer("flow", 3));
        assertThatThrownBy(() -> reconciler.reconcile("flow")).isInstanceOf(IllegalStateException.class);
        assertThat(db.queryForObject("SELECT generation_id FROM node_embedding_sync.head WHERE roadmap_id='flow'", UUID.class)).isEqualTo(oldHead);
        current.set(new EmbeddingSourceClient.Snapshot("flow", 4L, "DELETED", java.util.List.of()));
        reconciler.record(pointer("flow", 4));
        assertThat(reconciler.reconcile("flow")).isTrue();
        assertThat(db.queryForObject("SELECT g.state FROM node_embedding_sync.head h JOIN node_embedding_sync.generation g ON h.generation_id=g.generation_id WHERE h.roadmap_id='flow'", String.class)).isEqualTo("EMPTY");
        reconciler.record(pointer("flow", 2));
        assertThat(reconciler.reconcile("flow")).isFalse();
        verify(model).embed("changed");
        current.set(new EmbeddingSourceClient.Snapshot("flow", 5L, "ACTIVE",
                java.util.List.of(new EmbeddingSourceClient.SourceNode("node", "current-r5:hash", "old text", "hash"))));
        when(model.embed("old text")).thenAnswer(call -> {
            current.set(new EmbeddingSourceClient.Snapshot("flow", 6L, "ACTIVE",
                    java.util.List.of(new EmbeddingSourceClient.SourceNode("node", "current-r6:hash", "new text", "hash"))));
            return new float[] {1, 2};
        });
        reconciler.record(pointer("flow", 5));
        assertThat(reconciler.reconcile("flow")).isFalse();
        assertThat(db.queryForObject("SELECT applied_revision FROM node_embedding_sync.roadmap_state WHERE roadmap_id='flow'", Long.class)).isEqualTo(4L);
        assertThat(reconciler.reconcile("flow")).isTrue();
        assertThat(db.queryForObject("SELECT applied_revision FROM node_embedding_sync.roadmap_state WHERE roadmap_id='flow'", Long.class)).isEqualTo(6L);
        verify(model).embed("old text"); verify(model).embed("new text");
        current.set(new EmbeddingSourceClient.Snapshot("flow", 7L, "ACTIVE", java.util.List.of()));
        reconciler.record(pointer("flow", 7));
        assertThat(reconciler.reconcile("flow")).isTrue();
        assertThat(db.queryForObject("SELECT g.state FROM node_embedding_sync.head h JOIN node_embedding_sync.generation g ON h.generation_id=g.generation_id WHERE h.roadmap_id='flow'", String.class)).isEqualTo("EMPTY");
        current.set(new EmbeddingSourceClient.Snapshot("flow", 8L, "ACTIVE",
                java.util.List.of(new EmbeddingSourceClient.SourceNode("node", "current-r8:hash", "recreated", "hash"))));
        reconciler.record(pointer("flow", 8));
        assertThat(reconciler.reconcile("flow")).isTrue();
        verify(model).embed("recreated");
        var retriever = new com.techmap.aiservice.service.nodechat.EmbeddingLiveRetriever(db, model);
        assertThat(retriever.search(new com.techmap.aiservice.service.nodechat.NodeChatSourceClient.Source("flow", "node", "current-r8:hash", "recreated"), "question"))
                .extracting(org.springframework.ai.document.Document::getText).containsExactly("recreated");
        assertThat(retriever.search(new com.techmap.aiservice.service.nodechat.NodeChatSourceClient.Source("flow", "node", "current-r6:hash", "new text"), "question")).isEmpty();
        assertThat(retriever.search(new com.techmap.aiservice.service.nodechat.NodeChatSourceClient.Source("other", "node", "current-r8:hash", "recreated"), "question")).isEmpty();
        verify(model, times(3)).embed("question");
        verifyNoMoreInteractions(model);
    }

    private static EmbeddingPointer pointer(String roadmap, long revision) {
        return new EmbeddingPointer(UUID.randomUUID().toString(), 2, "CURRENT", roadmap, revision,
                "RECONCILE", "2026-01-01T00:00:00Z");
    }
}
