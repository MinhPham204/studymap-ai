package com.techmap.aiservice.service.nodechat;

import com.techmap.aiservice.exception.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.web.client.*;
import org.springframework.http.*;
import org.springframework.web.util.UriComponentsBuilder;
import java.time.Duration;

@Component
public class NodeChatSourceClient {
    /**
     * The first four fields identify and carry the lesson text. The rest is optional orientation added by newer
     * roadmap-service versions; an older response simply leaves it null/empty and chat still works.
     */
    public record Source(String roadmapId, String nodeId, String revision, String plainText,
            String roadmapName, String nodeLabel, java.util.List<Neighbor> neighbors) {
        public Source {
            neighbors = neighbors == null ? java.util.List.of() : java.util.List.copyOf(neighbors);
        }
        public Source(String roadmapId, String nodeId, String revision, String plainText) {
            this(roadmapId, nodeId, revision, plainText, null, null, null);
        }
        /** True when both describe the same lesson text of the same node revision; orientation fields are ignored. */
        public boolean sameLesson(Source other) {
            return other != null && java.util.Objects.equals(roadmapId, other.roadmapId) && java.util.Objects.equals(nodeId, other.nodeId)
                    && java.util.Objects.equals(revision, other.revision) && java.util.Objects.equals(plainText, other.plainText);
        }
    }
    public record Neighbor(String nodeId, String label, String relation, String excerpt) {}
    public record Envelope(Integer code, Source result) {}
    private final RestTemplate rest;
    private final String base;
    @Autowired
    public NodeChatSourceClient(RestTemplateBuilder builder,
            @Value("${app.node-chat.roadmap-base-url:${ROADMAP_SERVICE_URL:http://roadmap-service:8083/road-map}}") String base) {
        this(builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(10)).build(), base);
    }
    public NodeChatSourceClient(RestTemplate rest, String base) { this.rest = rest; this.base = base; }
    public Source load(String roadmapId, String nodeId) {
        if (roadmapId == null || roadmapId.isBlank() || nodeId == null || nodeId.isBlank()) throw new AppException(ErrorCode.INVALID_REQUEST);
        var headers = new HttpHeaders(); headers.setBearerAuth(NodeChatAuth.jwt().getTokenValue());
        try {
            var uri = UriComponentsBuilder.fromUriString(base.replaceAll("/+$", ""))
                    .pathSegment("api", "roadmap", "{roadmap}", "nodes", "{node}", "chat-source")
                    .queryParam("published", "true")
                    .encode().buildAndExpand(roadmapId, nodeId).toUri();
            var response = rest.exchange(uri, HttpMethod.GET, new HttpEntity<Void>(headers), Envelope.class);
            var body = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || body == null || !Integer.valueOf(1000).equals(body.code()) || body.result() == null)
                throw new AppException(ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE);
            var source = body.result();
            if (!roadmapId.equals(source.roadmapId()) || !nodeId.equals(source.nodeId()) || source.revision() == null
                    || source.revision().isBlank() || source.plainText() == null) throw new AppException(ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE);
            if (source.plainText().length() > 120_000) throw new AppException(ErrorCode.NODE_CHAT_SOURCE_TOO_LARGE);
            return source;
        } catch (HttpStatusCodeException failure) {
            throw new AppException(switch (failure.getStatusCode().value()) {
                case 401, 403 -> ErrorCode.NODE_CHAT_FORBIDDEN;
                case 404 -> ErrorCode.NODE_CHAT_SOURCE_NOT_FOUND;
                default -> ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE;
            });
        } catch (AppException safe) { throw safe; }
        catch (RuntimeException failure) { throw new AppException(ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE); }
    }
}
