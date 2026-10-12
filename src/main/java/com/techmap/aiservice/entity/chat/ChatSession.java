package com.techmap.aiservice.entity.chat;

import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.enums.EChatSessionStatus;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(name = "chat_sessions",
  indexes = {
          @Index(name = "idx_chat_user", columnList = "user_id"),
          @Index(name = "idx_chat_context", columnList = "context_id")
  })
public class ChatSession extends BaseEntity {

  String title;

  // ID của đối tượng context (roadmapId, nodeId,...)
  @Column(name = "context_id")
  String contextId;

  @Column(name = "user_id", nullable = false)
  String userId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  EAIScope scope;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  EChatSessionStatus sessionStatus;

  @Builder.Default
  @OneToMany(
          mappedBy = "chatSession",
          cascade = CascadeType.ALL,
          orphanRemoval = true
  )
  List<ChatMessage> messages = new ArrayList<>();
}
