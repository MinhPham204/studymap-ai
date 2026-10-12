package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.dto.request.AIRequest;
import com.techmap.aiservice.dto.response.AIResponse;
import com.techmap.aiservice.enums.EAIMode;
import com.techmap.aiservice.enums.EAIScope;
import com.techmap.aiservice.service.AIOrchestrator;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ai")
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AIController {
    AIOrchestrator orchestrator;

    @PostMapping
    public ResponseEntity<ApiResponse<AIResponse>> process(@Valid @RequestBody AIRequest request) {
        AIResponse response = orchestrator.process(request);
        ApiResponse<AIResponse> apiResponse = ApiResponse.<AIResponse>builder()
                .message("success")
                .result(response)
                .build();

        // Return HTTP 202 (Accepted) for async ROADMAP:GENERATE requests
        if (EAIScope.ROADMAP.equals(request.getScope()) && EAIMode.GENERATE.equals(request.getMode())) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(apiResponse);
        }

        return ResponseEntity.ok(apiResponse);
    }
}
