//package com.techmap.aiservice.controller;
//
//import com.techmap.aiservice.dto.request.GenerateRoadmapRequest;
//import com.techmap.aiservice.dto.response.GenerateRoadmapResponse;
//import com.techmap.aiservice.service.RoadmapGeneratorService;
//import io.swagger.v3.oas.annotations.Operation;
//import io.swagger.v3.oas.annotations.Parameter;
//import io.swagger.v3.oas.annotations.media.Content;
//import io.swagger.v3.oas.annotations.media.ExampleObject;
//import io.swagger.v3.oas.annotations.media.Schema;
//import io.swagger.v3.oas.annotations.responses.ApiResponse;
//import io.swagger.v3.oas.annotations.responses.ApiResponses;
//import io.swagger.v3.oas.annotations.tags.Tag;
//import lombok.RequiredArgsConstructor;
//import org.springframework.http.ResponseEntity;
//import org.springframework.web.bind.annotation.*;
//
//@RestController
//@RequiredArgsConstructor
//@RequestMapping("/roadmap")
//@Tag(name = "Roadmap Generator", description = "APIs for generating roadmap structures using AI")
//public class RoadmapGeneratorController {
//
//  private final RoadmapGeneratorService roadmapGeneratorService;
//
//  @Operation(summary = "Generate roadmap structure", description = "Generate a complete roadmap structure with nodes and edges based on the given topic using AI")
//  @ApiResponses(value = {
//      @ApiResponse(responseCode = "200", description = "Successfully generated roadmap structure", content = @Content(schema = @Schema(implementation = GenerateRoadmapResponse.class))),
//      @ApiResponse(responseCode = "400", description = "Invalid request"),
//      @ApiResponse(responseCode = "500", description = "AI service error")
//  })
//  @PostMapping("/generate")
//  public ResponseEntity<GenerateRoadmapResponse> generateRoadmap(
//      @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Request body for roadmap generation", required = true, content = @Content(schema = @Schema(implementation = GenerateRoadmapRequest.class), examples = @ExampleObject(name = "Example", value = """
//          {
//            "topic": "Java Backend Developer",
//            "description": "Lộ trình học Java từ cơ bản đến làm việc thực tế",
//            "maxNodes": 15,
//            "difficulty": "BEGINNER"
//          }
//          """))) @RequestBody GenerateRoadmapRequest request) {
//    GenerateRoadmapResponse response = roadmapGeneratorService.generateRoadmap(request);
//    return ResponseEntity.ok(response);
//  }
//
//  @Operation(summary = "Generate roadmap by topic (GET)", description = "Quick generate a roadmap structure by providing only the topic")
//  @ApiResponses(value = {
//      @ApiResponse(responseCode = "200", description = "Successfully generated roadmap structure", content = @Content(schema = @Schema(implementation = GenerateRoadmapResponse.class))),
//      @ApiResponse(responseCode = "400", description = "Invalid request"),
//      @ApiResponse(responseCode = "500", description = "AI service error")
//  })
//  @GetMapping("/generate")
//  public ResponseEntity<GenerateRoadmapResponse> generateRoadmapByTopic(
//      @Parameter(description = "The topic for the roadmap", required = true, example = "React Frontend Developer") @RequestParam String topic,
//      @Parameter(description = "Maximum number of nodes", example = "15") @RequestParam(required = false, defaultValue = "15") Integer maxNodes,
//      @Parameter(description = "Difficulty level: BEGINNER, INTERMEDIATE, ADVANCED", example = "INTERMEDIATE") @RequestParam(required = false, defaultValue = "INTERMEDIATE") String difficulty) {
//
//    GenerateRoadmapRequest request = GenerateRoadmapRequest.builder()
//        .topic(topic)
//        .maxNodes(maxNodes)
//        .difficulty(difficulty)
//        .build();
//
//    GenerateRoadmapResponse response = roadmapGeneratorService.generateRoadmap(request);
//    return ResponseEntity.ok(response);
//  }
//}
