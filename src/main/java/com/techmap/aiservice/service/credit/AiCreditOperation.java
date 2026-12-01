package com.techmap.aiservice.service.credit;

/** AI tasks that create content and therefore cost credit. Chat is intentionally absent: it is limited per day instead. */
public enum AiCreditOperation {
    ROADMAP_GENERATE("roadmap-generate", "AI_GENERATION"),
    NODE_GENERATE("node-generate", "AI_GENERATION"),
    NODE_SUMMARY("node-summary", "AI_GENERATION"),
    KNOWLEDGE_CHECK("knowledge-check", "QUIZ"),
    ROADMAP_QUIZ("roadmap-quiz", "QUIZ");

    private final String key;
    private final String featureType;

    AiCreditOperation(String key, String featureType) {
        this.key = key;
        this.featureType = featureType;
    }

    /** Stable name used in config keys, reference ids and the public cost table. */
    public String key() { return key; }

    /** Name of the payment-service FeatureType the debit is booked under. */
    public String featureType() { return featureType; }
}
