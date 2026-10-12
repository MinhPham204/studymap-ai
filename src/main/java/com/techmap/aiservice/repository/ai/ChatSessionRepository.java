package com.techmap.aiservice.repository.ai;

import com.techmap.aiservice.entity.chat.ChatSession;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.enums.EChatSessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ChatSessionRepository extends JpaRepository<ChatSession, String> {
    Optional<ChatSession> findById(UUID id);
    Optional<ChatSession> findByUserIdAndContextIdAndScopeAndSessionStatus(String userId, String contextId, EAIScope scope, EChatSessionStatus sessionStatus);
}
