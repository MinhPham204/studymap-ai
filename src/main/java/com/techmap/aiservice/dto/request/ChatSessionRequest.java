package com.techmap.aiservice.dto.request;

import com.techmap.aiservice.enums.EAIScope;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Builder
@Data
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ChatSessionRequest {
    EAIScope scope;
    String contextId;
}
