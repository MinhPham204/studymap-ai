package com.techmap.aiservice.service.quizgrading;

import java.util.List;

/** Internal grading transport. Learner answers are untrusted data and never instructions. */
public final class QuizGradingContent {
    private QuizGradingContent() {}
    public record Item(String questionId, String question, String referenceAnswer, String learnerAnswer) {}
    public record Request(List<Item> items) {}
    public record Result(String questionId, Boolean correct, String feedback) {}
    public record Payload(List<Result> results) {}
    public record Envelope(Payload result) {}
}
