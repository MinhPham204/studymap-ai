package com.techmap.aiservice.mapper;

import com.techmap.aiservice.dto.response.OptionResponseDto;
import com.techmap.aiservice.entity.quiz.Option;

public class OptionMapper {
  public static OptionResponseDto tOptionResponseDto(Option option) {
    return OptionResponseDto.builder()
        .id(option.getId())
        .text(option.getText())
        .correct(option.isCorrect())
        .build();
  }
}
