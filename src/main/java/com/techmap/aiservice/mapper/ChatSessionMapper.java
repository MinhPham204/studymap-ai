package com.techmap.aiservice.mapper;

import com.techmap.aiservice.dto.response.ChatSessionResponse;
import com.techmap.aiservice.entity.chat.ChatSession;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", uses = ChatMessageMapper.class)
public interface ChatSessionMapper {
    @Mapping(target = "messages", source = "messages")
    ChatSessionResponse toResponse(ChatSession chatSession);
}
