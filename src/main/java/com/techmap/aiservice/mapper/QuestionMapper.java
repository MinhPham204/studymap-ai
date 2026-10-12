package com.techmap.aiservice.mapper;

import com.techmap.aiservice.dto.response.QuestionResponseDto;
import com.techmap.aiservice.entity.quiz.Question;

public class QuestionMapper {
  public static QuestionResponseDto toQuestionListResponseDto(Question questions) {
    return QuestionResponseDto.builder()
        .options(questions.getOptions().stream()
            .map(OptionMapper::tOptionResponseDto)
            .toList())
        .questionText(questions.getQuestionText())
        .build();
  }
}
