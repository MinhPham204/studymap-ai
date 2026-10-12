package com.techmap.aiservice.rag;

import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.stereotype.Component;

@Component
public interface RagAdvisorFactory {
    Advisor buildNodeAdvisor(String nodeId);
}
