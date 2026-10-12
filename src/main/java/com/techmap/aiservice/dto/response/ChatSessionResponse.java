package com.techmap.aiservice.dto.response;

import com.techmap.aiservice.entity.chat.ChatMessage;
import jakarta.persistence.Column;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Builder
@Data
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ChatSessionResponse {
    UUID id;
    String title;
    String contextId;
    List<ChatMessageResponse> messages;
    Instant createdAt;
    Instant updatedAt;
}
