package com.techmap.aiservice.messaging;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/** Loads authoritative snapshots using a dedicated client-credentials identity. */
@Component
@ConditionalOnProperty(name = "app.embedding-sync.enabled", havingValue = "true")
public class EmbeddingSourceClient {
    public record SourceNode(String nodeId, String sourceRevision, String plainText, String rawContentHash) {}
    public record Snapshot(String roadmapId, Long roadmapRevision, String state, List<SourceNode> nodes) {}
    public static class SourceUnavailableException extends RuntimeException {
        public SourceUnavailableException() { super("Embedding source unavailable or invalid"); }
    }
    private final RestTemplate rest;
    private final OAuth2AuthorizedClientManager clients;
    private final String base;

    @Autowired
    public EmbeddingSourceClient(RestTemplateBuilder builder, @Qualifier("embeddingAuthorizedClientManager") OAuth2AuthorizedClientManager clients,
            @Value("${app.embedding-sync.source-url}") String base) {
        this(builder.connectTimeout(java.time.Duration.ofSeconds(5)).readTimeout(java.time.Duration.ofSeconds(10)).build(), clients, base);
    }
    public EmbeddingSourceClient(RestTemplate rest, OAuth2AuthorizedClientManager clients, String base) {
        this.rest = rest; this.clients = clients; this.base = base;
    }
    public Snapshot load(String roadmapId) {
        if (roadmapId == null || roadmapId.isBlank()) throw new SourceUnavailableException();
        try {
            var client = clients.authorize(OAuth2AuthorizeRequest.withClientRegistrationId("embedding-sync")
                    .principal("embedding-sync-service").build());
            if (client == null || client.getAccessToken() == null) throw new SourceUnavailableException();
            var headers = new HttpHeaders();
            headers.setBearerAuth(client.getAccessToken().getTokenValue());
            var uri = UriComponentsBuilder.fromUriString(base.replaceAll("/+$", ""))
                    .pathSegment("internal", "embedding-sources", "{id}").encode().buildAndExpand(roadmapId).toUri();
            var result = rest.exchange(uri, HttpMethod.GET, new HttpEntity<Void>(headers), Snapshot.class).getBody();
            if (result == null || !roadmapId.equals(result.roadmapId()) || result.roadmapRevision() == null
                    || result.roadmapRevision() < 0 || result.nodes() == null
                    || !("ACTIVE".equals(result.state()) || "DELETED".equals(result.state()))
                    || ("DELETED".equals(result.state()) && !result.nodes().isEmpty())) throw new SourceUnavailableException();
            var ids = new java.util.HashSet<String>();
            for (var node : result.nodes()) {
                if (node == null || node.nodeId() == null || node.nodeId().isBlank() || !ids.add(node.nodeId())
                        || node.plainText() == null || node.rawContentHash() == null
                        || !node.rawContentHash().matches("[0-9a-f]{64}")
                        || !("current-r" + result.roadmapRevision() + ":" + node.rawContentHash()).equals(node.sourceRevision())) {
                    throw new SourceUnavailableException();
                }
            }
            return result;
        } catch (RestClientException | IllegalArgumentException failure) {
            // In particular a 404 is not proof of a deletion: only a versioned tombstone is.
            throw new SourceUnavailableException();
        }
    }
}
