package com.techmap.aiservice.service;

import com.techmap.aiservice.dto.request.NodeSummaryRequest;
import com.techmap.aiservice.dto.response.NodeSummaryResponse;
import com.techmap.aiservice.entity.roadmap.Node;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class NodeSummaryService {

  private final ChatClient.Builder chatClientBuilder;
  private final RoadMapService roadMapService;
  private final com.techmap.aiservice.service.credit.AiCreditGate creditGate;

  /**
   * Summarize node content using AI
   * 
   * @param request contains roadmapId and nodeId
   * @return NodeSummaryResponse with summary
   */
  public NodeSummaryResponse summarizeNodeContent(NodeSummaryRequest request) {
    // 1. Get node from roadmap
    Node node = roadMapService.getNodeById(request.getRoadmapId(), request.getNodeId())
        .orElseThrow(() -> new RuntimeException("Node not found with id: " + request.getNodeId()
            + " in roadmap: " + request.getRoadmapId()));

    String content = node.getContent();

    // 2. Check if content is empty
    if (content == null || content.isBlank()) {
      return NodeSummaryResponse.builder()
          .roadmapId(request.getRoadmapId())
          .nodeId(request.getNodeId())
          .nodeLabel(node.getLabel())
          .originalContent(content)
          .summary("Node không có nội dung để tóm tắt.")
          .build();
    }

    // 3. Call AI to summarize
    // Only reached when there is content to summarise, so an empty node costs nothing.
    String summary = creditGate.run(com.techmap.aiservice.service.credit.AiCreditOperation.NODE_SUMMARY, 1,
        () -> callAIForSummary(node.getLabel(), content));

    // 4. Build response
    return NodeSummaryResponse.builder()
        .roadmapId(request.getRoadmapId())
        .nodeId(request.getNodeId())
        .nodeLabel(node.getLabel())
        .originalContent(content)
        .summary(summary)
        .build();
  }

  /**
   * Call AI model to summarize content
   * 
   * @param nodeLabel the label/title of the node
   * @param content   the content to summarize
   * @return summarized content
   */
  private String callAIForSummary(String nodeLabel, String content) {
    ChatClient chatClient = chatClientBuilder.build();

    SystemMessage systemMessage = new SystemMessage(
        """
            Bạn là StudyMap.AI, một trợ lý thông minh chuyên tóm tắt nội dung học tập.

            Nhiệm vụ của bạn là tóm tắt nội dung được cung cấp một cách ngắn gọn, súc tích nhưng vẫn đầy đủ các ý chính.

            Yêu cầu:
            1. Tóm tắt bằng tiếng Việt
            2. Giữ lại các khái niệm quan trọng, định nghĩa chính
            3. Sử dụng bullet points để dễ đọc
            4. Độ dài tóm tắt khoảng 30-50% nội dung gốc
            5. Nếu có code/ví dụ quan trọng, giữ lại phần mô tả ngắn gọn
            6. Trả về nội dung tóm tắt trực tiếp, không cần thêm tiêu đề hay giới thiệu
            """);

    String userPrompt = String.format(
        """
            Hãy tóm tắt nội dung sau đây về chủ đề "%s":

            ---
            %s
            ---
            """, nodeLabel, content);

    UserMessage userMessage = new UserMessage(userPrompt);
    Prompt prompt = new Prompt(systemMessage, userMessage);

    try {
      return chatClient
          .prompt(prompt)
          .call()
          .content();
    } catch (Exception e) {
      log.error("Error calling AI for summary: ", e);
      throw new RuntimeException("Không thể tóm tắt nội dung. Vui lòng thử lại sau.");
    }
  }
}
