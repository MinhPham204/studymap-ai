package com.techmap.aiservice.dto.response;

import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import jakarta.annotation.security.DenyAll;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AIResponse {
    EAIScope scope;
    EAIMode mode;

    Object data;

    Instant createdAt;
}
