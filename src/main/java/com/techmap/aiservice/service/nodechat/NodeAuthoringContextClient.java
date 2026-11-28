package com.techmap.aiservice.service.nodechat;

import com.techmap.aiservice.exception.AppException;
import com.techmap.aiservice.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;

/**
 * Asks roadmap-service, with the caller's own token, whether they may author a node. A successful answer is the
 * only proof of edit permission this service accepts; it never decides from its own copy of the roadmap.
 */
@Component
public class NodeAuthoringContextClient {
    public record AuthoringContext(String roadmapId, String nodeId, String roadmapName, String roadmapDescription,
            String nodeLabel) {}
    public record Envelope(Integer code, AuthoringContext result) {}

    private final RestTemplate rest;
    private final String base;

    @Autowired
    public NodeAuthoringContextClient(RestTemplateBuilder builder,
            @Value("${app.node-chat.roadmap-base-url:${ROADMAP_SERVICE_URL:http://roadmap-service:8083/road-map}}") String base) {
        this(builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(10)).build(), base);
    }

    public NodeAuthoringContextClient(RestTemplate rest, String base) {
        this.rest = rest;
        this.base = base;
    }

    public AuthoringContext load(String roadmapId, String nodeId) {
        if (roadmapId == null || roadmapId.isBlank() || nodeId == null || nodeId.isBlank())
            throw new AppException(ErrorCode.INVALID_REQUEST);
        var headers = new HttpHeaders();
        headers.setBearerAuth(NodeChatAuth.jwt().getTokenValue());
        try {
            var uri = UriComponentsBuilder.fromUriString(base.replaceAll("/+$", ""))
                    .pathSegment("api", "roadmap", "{roadmap}", "nodes", "{node}", "authoring-context")
                    .encode().buildAndExpand(roadmapId, nodeId).toUri();
            var response = rest.exchange(uri, HttpMethod.GET, new HttpEntity<Void>(headers), Envelope.class);
            var body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null || !Integer.valueOf(1000).equals(body.code())
                    || body.result() == null || !roadmapId.equals(body.result().roadmapId())
                    || !nodeId.equals(body.result().nodeId()))
                throw new AppException(ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE);
            return body.result();
        } catch (HttpStatusCodeException failure) {
            throw new AppException(switch (failure.getStatusCode().value()) {
                case 401, 403 -> ErrorCode.NODE_CHAT_FORBIDDEN;
                case 404 -> ErrorCode.NODE_CHAT_SOURCE_NOT_FOUND;
                default -> ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE;
            });
        } catch (AppException safe) {
            throw safe;
        } catch (RuntimeException failure) {
            throw new AppException(ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE);
        }
    }
}
