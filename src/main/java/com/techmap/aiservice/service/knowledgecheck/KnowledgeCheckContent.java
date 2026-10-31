package com.techmap.aiservice.service.knowledgecheck;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Internal generation transport; never a learner API or the roadmap writer/version model. */
public final class KnowledgeCheckContent {
    private KnowledgeCheckContent() {}

    public enum Type { MULTIPLE_CHOICE, TRUE_FALSE, SHORT_ANSWER, FLASHCARD }
    public enum Difficulty { EASY, MEDIUM, HARD }
    public enum Reason { INVALID_REQUEST, SOURCE_EMPTY, INVALID_AI_RESPONSE, AI_TIMEOUT, AI_UNAVAILABLE }

    /** Supplied by an authorized source boundary; never directly trusted from UI input. */
    public record Source(String roadmapId, String nodeId, String revision, String plainText) {}
    public record Request(Source source, Set<Type> types, Difficulty difficulty, Map<Type, Object> counts) {
        public Request(Source source, Set<Type> types, Difficulty difficulty) { this(source, types, difficulty, null); }
    }
    public record Option(String id, String text, Boolean correct) {}
    /** prompt/answer map to front/back for flashcards; choice answers contain an option ID. */
    public record Item(Type type, String prompt, String answer, String explanation, List<Option> options) {}
    public record Payload(List<Item> items) {}
    public record Generated(String roadmapId, String nodeId, String revision, List<Item> items) {}

    public static final class GenerationException extends RuntimeException {
        private final Reason reason;

        public GenerationException(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }

        public Reason reason() { return reason; }
    }
}
