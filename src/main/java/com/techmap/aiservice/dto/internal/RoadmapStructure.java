package com.techmap.aiservice.dto.internal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RoadmapStructure {
    String name;
    String description;
    String roadmapCategoryId;
    List<Topic> topics;
    List<Connection> connections;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Topic {
        String id;
        String title;
        String content;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Connection {
        String from;
        String to;
        String sourceHandle;
        String targetHandle;
    }
}
