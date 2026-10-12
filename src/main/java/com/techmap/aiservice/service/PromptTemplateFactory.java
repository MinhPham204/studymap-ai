package com.techmap.aiservice.service;

public interface PromptTemplateFactory {
    String buildNodeSystemPrompt();
    String buildGenRoadmapQuizPrompt();
    String buildGenContentNodePrompt();
    String buildRoadmapStructurePrompt();
    String buildRoadmapLayoutPrompt();
    String buildNodeContentExpansionPrompt();
}
