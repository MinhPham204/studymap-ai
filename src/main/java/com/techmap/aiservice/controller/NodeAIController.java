package com.techmap.aiservice.controller;

import com.techmap.aiservice.dto.request.NodeSummaryRequest;
import com.techmap.aiservice.dto.response.NodeSummaryResponse;
import com.techmap.aiservice.service.NodeSummaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/node")
@Tag(name = "Node AI Operations", description = "APIs for AI-powered node operations like summarization and Q&A")
public class NodeAIController {

  private final NodeSummaryService nodeSummaryService;

  @Operation(summary = "Summarize node content", description = "Get node by roadmapId and nodeId, then use AI to summarize the content into concise bullet points")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Successfully summarized node content", content = @Content(schema = @Schema(implementation = NodeSummaryResponse.class))),
      @ApiResponse(responseCode = "404", description = "Node or Roadmap not found"),
      @ApiResponse(responseCode = "500", description = "AI service error")
  })
  @PostMapping("/summary")
  public ResponseEntity<NodeSummaryResponse> summarizeNode(
      @Parameter(description = "Request containing roadmapId and nodeId") @RequestBody NodeSummaryRequest request) {
    NodeSummaryResponse response = nodeSummaryService.summarizeNodeContent(request);
    return ResponseEntity.ok(response);
  }

  @Operation(summary = "Summarize node content (GET)", description = "Get node by roadmapId and nodeId from path, then use AI to summarize the content")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Successfully summarized node content", content = @Content(schema = @Schema(implementation = NodeSummaryResponse.class))),
      @ApiResponse(responseCode = "404", description = "Node or Roadmap not found"),
      @ApiResponse(responseCode = "500", description = "AI service error")
  })
  @GetMapping("/summary/{roadmapId}/{nodeId}")
  public ResponseEntity<NodeSummaryResponse> summarizeNodeByPath(
      @Parameter(description = "The ID of the roadmap", required = true) @PathVariable String roadmapId,
      @Parameter(description = "The ID of the node within the roadmap", required = true) @PathVariable String nodeId) {
    NodeSummaryRequest request = NodeSummaryRequest.builder()
        .roadmapId(roadmapId)
        .nodeId(nodeId)
        .build();
    NodeSummaryResponse response = nodeSummaryService.summarizeNodeContent(request);
    return ResponseEntity.ok(response);
  }
}
