package com.techmap.aiservice.dto.response;

import com.techmap.aiservice.entity.chat.ChatSession;
import com.techmap.aiservice.enums.EMessageRole;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ChatMessageResponse {
    UUID id;
    EMessageRole role;
    String content;
    Instant createdAt;
    Instant updatedAt;
}
