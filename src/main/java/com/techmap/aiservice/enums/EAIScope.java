package com.techmap.aiservice.enums;

import java.util.Set;

public enum EAIScope {
    NODE(Set.of(EAIMode.CHAT, EAIMode.GENERATE)),
    ROADMAP(Set.of(EAIMode.CHAT, EAIMode.SUMMARY, EAIMode.QUIZ, EAIMode.GENERATE)),
    LEARNING(Set.of(EAIMode.QUIZ)),
    GLOBAL(Set.of(EAIMode.CHAT));
    private  final Set<EAIMode> supportModes;
    private EAIScope(Set<EAIMode> supportModes) {
        this.supportModes = supportModes;
    }

    public boolean supports(EAIMode mode) {
        return supportModes.contains(mode);
    }
}
