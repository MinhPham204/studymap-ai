package com.techmap.aiservice.grpc.client;

import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class RoadmapGrpcClient {

    @GrpcClient("roadmap-service")
    private RoadmapLookupServiceGrpc.RoadmapLookupServiceBlockingStub stub;

    public String getRoadmapName(String id) {
        GetRoadmapNameRequest request = GetRoadmapNameRequest.newBuilder()
                .setRoadmapId(id)
                .build();

        try {
            RoadmapNameResponse response = stub.getRoadmapName(request);
            if (response.getFound()) {
                return response.getName();
            }
            return null;
        } catch (StatusRuntimeException e) {
            log.error("gRPC getRoadmapName failed for id={}: {} {}", id, e.getStatus().getCode(), e.getMessage());
            return null;
        }
    }
}