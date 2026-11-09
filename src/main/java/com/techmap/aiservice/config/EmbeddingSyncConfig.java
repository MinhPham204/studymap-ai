package com.techmap.aiservice.config;

import com.techmap.aiservice.messaging.*;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Wires the v2 worker. Needs the manual schema (db/manual/embedding_sync_v2.sql) on a reviewed database. */
@Configuration
@ConditionalOnProperty(name = "app.embedding-sync.enabled", havingValue = "true")
public class EmbeddingSyncConfig {
    @Bean EmbeddingWorkState embeddingWorkState(DataSource dataSource) {
        return new EmbeddingWorkState(new JdbcTemplate(dataSource), tx(dataSource));
    }
    @Bean EmbeddingGenerationStore embeddingGenerationStore(DataSource dataSource) {
        return new EmbeddingGenerationStore(new JdbcTemplate(dataSource), tx(dataSource));
    }
    @Bean EmbeddingChunkPlanner embeddingChunkPlanner(EmbeddingModel model,
            @Value("${spring.ai.openai.embedding.options.model:text-embedding-3-small}") String modelName,
            @Value("${app.embedding-sync.dimensions:1536}") int dimensions) {
        return new EmbeddingChunkPlanner(model, modelName, dimensions);
    }
    @Bean EmbeddingReconciler embeddingReconciler(EmbeddingSourceClient source, EmbeddingWorkState state,
            EmbeddingGenerationStore generations, EmbeddingChunkPlanner planner,
            @Value("${app.embedding-sync.worker-lease-ms:300000}") long leaseMs) {
        return new EmbeddingReconciler(source, state, generations, planner, Duration.ofMillis(leaseMs));
    }
    @Bean EmbeddingSyncCoordinator embeddingSyncCoordinator(EmbeddingReconciler reconciler, EmbeddingWorkState state,
            @Value("${app.embedding-sync.max-passes:5}") int maxPasses) {
        return new EmbeddingSyncCoordinator(reconciler, state, maxPasses);
    }
    private static TransactionTemplate tx(DataSource dataSource) {
        return new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }
}
