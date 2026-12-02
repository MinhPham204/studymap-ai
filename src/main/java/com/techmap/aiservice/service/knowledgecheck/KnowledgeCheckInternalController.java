package com.techmap.aiservice.service.knowledgecheck;

import static com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckContent.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.service.AIChatExecutor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Authenticated internal boundary: forwarded teacher JWT plus a separate service-only key. */
@RestController
@RequestMapping("/internal/knowledge-check")
@PreAuthorize("hasRole('TEACHER')")
public class KnowledgeCheckInternalController {
    private final KnowledgeCheckGenerator generator;
    private final String key;
    private final com.techmap.aiservice.service.credit.AiCreditGate creditGate;
    public KnowledgeCheckInternalController(AIChatExecutor executor, ObjectMapper mapper,
            @Value("${app.knowledge-check.internal-api-key:}") String key,
            com.techmap.aiservice.service.credit.AiCreditGate creditGate) {
        this.generator = new KnowledgeCheckGenerator(executor, mapper); this.key = key; this.creditGate = creditGate;
    }
    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<Generated>> generate(
            @RequestHeader(value = "X-Knowledge-Check-Key", defaultValue = "") String provided,
            @RequestBody Request request) {
        if (key.isBlank()) return ResponseEntity.status(503).body(ApiResponse.<Generated>builder().message("AI_UNAVAILABLE").build());
        if (!MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(403).body(ApiResponse.<Generated>builder().message("FORBIDDEN").build());
        }
        // Validate first so a malformed request is never charged; the price may depend on the number of items.
        int items = KnowledgeCheckValidator.counts(request).values().stream().mapToInt(Integer::intValue).sum();
        // The forwarded teacher JWT identifies who pays; the credit is returned if generation fails.
        var generated = creditGate.run(com.techmap.aiservice.service.credit.AiCreditOperation.KNOWLEDGE_CHECK, items,
                () -> generator.generate(request));
        return ResponseEntity.ok(ApiResponse.<Generated>builder().result(generated).build());
    }
    @ExceptionHandler(GenerationException.class)
    ResponseEntity<ApiResponse<Void>> failure(GenerationException failure) {
        int status = switch (failure.reason()) {
            case AI_TIMEOUT -> 504;
            case AI_UNAVAILABLE -> 503;
            case INVALID_AI_RESPONSE -> 422;
            default -> 400;
        };
        return ResponseEntity.status(status).body(ApiResponse.<Void>builder().message(failure.reason().name()).build());
    }
}
