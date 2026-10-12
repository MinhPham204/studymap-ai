package com.techmap.aiservice.controller;

import com.techmap.aiservice.grpc.client.RoadmapGrpcClient;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/test/grpc")
@RequiredArgsConstructor
public class TestRoadmapGrpcController {
    private final RoadmapGrpcClient roadmapGrpcClient;


    @GetMapping("/roadmap/{id}")
    public String getRoadmapName(@PathVariable String id) {
        return roadmapGrpcClient.getRoadmapName(id);
    }
}
