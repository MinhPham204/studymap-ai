package com.techmap.aiservice.service.credit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Credit prices per AI task. The defaults are placeholders: the real prices are still an open product decision,
 * so every value is configuration and nothing else depends on a specific number.
 */
@Component
@ConfigurationProperties(prefix = "ai.credit")
public class AiCreditProperties {
    private boolean enabled = true;
    private final Cost cost = new Cost();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Cost getCost() { return cost; }

    /** Cost of one run; units is the number of items for per-item priced tasks and ignored otherwise. */
    public long costOf(AiCreditOperation operation, long units) {
        long base = switch (operation) {
            case ROADMAP_GENERATE -> cost.roadmapGenerate;
            case NODE_GENERATE -> cost.nodeGenerate;
            case NODE_SUMMARY -> cost.nodeSummary;
            case KNOWLEDGE_CHECK -> cost.knowledgeCheck;
            case ROADMAP_QUIZ -> cost.roadmapQuiz;
        };
        if (operation == AiCreditOperation.KNOWLEDGE_CHECK) base += cost.knowledgeCheckPerItem * Math.max(0, units);
        return Math.max(0, base);
    }

    public static class Cost {
        private long roadmapGenerate = 10;
        private long nodeGenerate = 2;
        private long nodeSummary = 1;
        private long knowledgeCheck = 3;
        private long knowledgeCheckPerItem = 0;
        private long roadmapQuiz = 3;

        public long getRoadmapGenerate() { return roadmapGenerate; }
        public void setRoadmapGenerate(long value) { this.roadmapGenerate = value; }
        public long getNodeGenerate() { return nodeGenerate; }
        public void setNodeGenerate(long value) { this.nodeGenerate = value; }
        public long getNodeSummary() { return nodeSummary; }
        public void setNodeSummary(long value) { this.nodeSummary = value; }
        public long getKnowledgeCheck() { return knowledgeCheck; }
        public void setKnowledgeCheck(long value) { this.knowledgeCheck = value; }
        public long getKnowledgeCheckPerItem() { return knowledgeCheckPerItem; }
        public void setKnowledgeCheckPerItem(long value) { this.knowledgeCheckPerItem = value; }
        public long getRoadmapQuiz() { return roadmapQuiz; }
        public void setRoadmapQuiz(long value) { this.roadmapQuiz = value; }
    }
}
