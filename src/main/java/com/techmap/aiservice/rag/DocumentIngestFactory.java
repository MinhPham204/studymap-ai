package com.techmap.aiservice.rag;

import com.techmap.aiservice.entity.roadmap.Node;

public interface DocumentIngestFactory {
    void ingestNode(String roadmapId, Node node);
}
