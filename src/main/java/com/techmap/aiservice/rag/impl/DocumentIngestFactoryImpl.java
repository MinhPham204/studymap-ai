package com.techmap.aiservice.rag.impl;

import com.techmap.aiservice.entity.roadmap.Node;
import com.techmap.aiservice.rag.DocumentIngestFactory;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TextSplitter;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentIngestFactoryImpl implements DocumentIngestFactory {
    private final VectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;
    @Value("${ingest.pg-vector.schema-name}")
    private String pgVectorSchemaName;
    @Value("${ingest.pg-vector.table-name}")
    private String pgVectorTableName;
    @Override
    public void ingestNode(String roadmapId, Node node) {
        // delete before ingest
        deleteOldVector(roadmapId, node.getNodeId());

        // chunk
        TextSplitter splitter = TokenTextSplitter.builder()
                .withChunkSize(300)
                .build();

        List<Document> documents =
                splitter.split(new Document( // chunking
                        node.getContent(),
                        Map.of( // meta data cho filter resource
                                "roadmapId", roadmapId,
                                "nodeId", node.getNodeId()
                        )
                ));

        vectorStore.add(documents); // embedding and save vector
    }
    private void deleteOldVector(String roadmapId, String nodeId) {
        try{
            String sql = String.format("""
                            DELETE FROM %s
                            WHERE metadata->>'roadmapId' = ?
                            AND metadata->>'nodeId' = ?
                            """, pgVectorSchemaName + "." + pgVectorTableName);

            int rows = jdbcTemplate.update(sql, roadmapId, nodeId);

            log.info("Deleted {} rows", rows);
        } catch (Exception e){
            log.info("Failed to delete old vector: {}", e.getMessage());
            throw new RuntimeException("Failed to delete old vector: " + e.getMessage());
        }

    }
}
