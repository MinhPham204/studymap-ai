package com.techmap.aiservice.service.quizgrading;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.service.AIChatExecutor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/quiz-grading")
@PreAuthorize("hasRole('STUDENT')")
public class QuizGradingInternalController {
    private final QuizGradingService grading;
    private final String key;
    public QuizGradingInternalController(AIChatExecutor executor, ObjectMapper mapper,
            @Value("${app.knowledge-check.internal-api-key:}") String key) {
        this.grading = new QuizGradingService(executor, mapper); this.key = key;
    }
    @PostMapping
    public ResponseEntity<ApiResponse<QuizGradingContent.Payload>> grade(
            @RequestHeader(value = "X-Knowledge-Check-Key", defaultValue = "") String provided,
            @RequestBody QuizGradingContent.Request request) {
        if (key.isBlank()) return ResponseEntity.status(503).body(ApiResponse.<QuizGradingContent.Payload>builder().message("AI_UNAVAILABLE").build());
        if (!MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8)))
            return ResponseEntity.status(403).body(ApiResponse.<QuizGradingContent.Payload>builder().message("FORBIDDEN").build());
        try {
            return ResponseEntity.ok(ApiResponse.<QuizGradingContent.Payload>builder().result(grading.grade(request)).build());
        } catch (IllegalArgumentException failure) {
            int status = "INVALID_REQUEST".equals(failure.getMessage()) ? 400 : 422;
            return ResponseEntity.status(status).body(ApiResponse.<QuizGradingContent.Payload>builder().message(failure.getMessage()).build());
        } catch (RuntimeException failure) {
            return ResponseEntity.status(503).body(ApiResponse.<QuizGradingContent.Payload>builder().message("AI_UNAVAILABLE").build());
        }
    }
}
