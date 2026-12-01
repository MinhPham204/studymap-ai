package com.techmap.aiservice.service.knowledgecheck;

import static com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckContent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.service.AIChatExecutor;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class KnowledgeCheckInternalControllerTest {
    private final AIChatExecutor executor = mock(AIChatExecutor.class);
    private final Request request = new Request(new Source("roadmap", "node", "r1", "Lesson"), Set.of(Type.SHORT_ANSWER), Difficulty.EASY);

    @Test void missingOrWrongServiceKeyNeverCallsProvider() {
        var disabled = new KnowledgeCheckInternalController(executor, new ObjectMapper(), "", com.techmap.aiservice.service.credit.UnmeteredGate.create());
        assertThat(disabled.generate("", request).getStatusCode().value()).isEqualTo(503);
        var enabled = new KnowledgeCheckInternalController(executor, new ObjectMapper(), "test-only-key", com.techmap.aiservice.service.credit.UnmeteredGate.create());
        assertThat(enabled.generate("wrong", request).getStatusCode().value()).isEqualTo(403);
        verifyNoInteractions(executor);
    }

    @Test void validInternalRequestUsesExecutorAndReturnsValidatedSourceMetadata() {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenReturn(new Payload(List.of(new Item(Type.SHORT_ANSWER, "Q", "A", "Why", List.of()))));
        var controller = new KnowledgeCheckInternalController(executor, new ObjectMapper(), "test-only-key", com.techmap.aiservice.service.credit.UnmeteredGate.create());
        var response = controller.generate("test-only-key", request);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().getResult().revision()).isEqualTo("r1");
        assertThat(response.getBody().getResult().items()).hasSize(1);
    }
}
