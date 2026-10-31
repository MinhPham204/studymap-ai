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
    public record Source(String roadmapId, String nodeId, String revision, String plainText) {}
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
