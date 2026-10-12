package com.techmap.aiservice.dto.request;

import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AIRequest {
    EAIScope scope;   // NODE / ROADMAP / GLOBAL
    EAIMode mode;     // CHAT / SUMMARY / QUIZ...
    String userPrompt;
    Object options;
}
