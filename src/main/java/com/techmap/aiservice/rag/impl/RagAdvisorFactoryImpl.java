package com.techmap.aiservice.rag.impl;

import com.techmap.aiservice.rag.RagAdvisorFactory;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Component;

@Component
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequiredArgsConstructor
public class RagAdvisorFactoryImpl implements RagAdvisorFactory {
    VectorStore vectorStore;

    @Override
    public Advisor buildNodeAdvisor(String nodeId) {
        // filter expression
        var filterExpression = new Filter.Expression(Filter.ExpressionType.EQ, new Filter.Key("nodeId"), new Filter.Value(nodeId));

        // Build retrieval advisor for RAG
       return RetrievalAugmentationAdvisor.builder()
                .documentRetriever(
                        VectorStoreDocumentRetriever.builder()
                                .vectorStore(vectorStore)
                                .topK(5)
                                .similarityThreshold(0.3) // ngưỡng tương đồng
                                .filterExpression(filterExpression)
                                .build())
                .build();
    }
}
