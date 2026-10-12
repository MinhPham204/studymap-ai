package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.ApiResponse;
import com.techmap.aiservice.dto.request.ChatSessionRequest;
import com.techmap.aiservice.dto.response.ChatSessionResponse;
import com.techmap.aiservice.service.ChatSessionService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("/chat/sessions")
public class ChatSessionController {
    ChatSessionService chatSessionService;

    @PostMapping("/query")
    public ApiResponse<ChatSessionResponse> getChatSession(@RequestBody ChatSessionRequest request) {
        ChatSessionResponse response = chatSessionService.getChatSession(request);
        return ApiResponse.<ChatSessionResponse>builder()
                .result(response)
                .message("Success")
                        .build();
    }
}
