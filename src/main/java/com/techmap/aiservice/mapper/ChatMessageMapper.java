package com.techmap.aiservice.mapper;

import com.techmap.aiservice.dto.response.ChatMessageResponse;
import com.techmap.aiservice.entity.chat.ChatMessage;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ChatMessageMapper {
    @Mapping(source = "id", target = "id")
    @Mapping(source = "createdAt", target = "createdAt")
    @Mapping(source = "updatedAt", target = "updatedAt")
    ChatMessageResponse toResponse(ChatMessage chatMessage);
}
