package com.techmap.aiservice.entity.chat;

import com.techmap.aiservice.enums.EMessageRole;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(name = "chat_messages",
        indexes = {
                @Index(name = "idx_message_session", columnList = "session_id")
        })
public class ChatMessage extends BaseEntity{

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "session_id", nullable = false)
  ChatSession chatSession;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  EMessageRole role;

  @Column(columnDefinition = "TEXT", nullable = false)
  String content;

  Integer tokenCount;

}
