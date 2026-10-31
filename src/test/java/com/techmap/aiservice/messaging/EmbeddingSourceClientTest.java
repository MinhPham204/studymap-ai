package com.techmap.aiservice.messaging;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class EmbeddingSourceClientTest {
    private final RestTemplate rest = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.createServer(rest);
    private final OAuth2AuthorizedClientManager manager = mock(OAuth2AuthorizedClientManager.class);
    private final EmbeddingSourceClient client = new EmbeddingSourceClient(rest, manager, "http://localhost/road-map");
    private void authorize() {
        var authorized = mock(OAuth2AuthorizedClient.class);
        when(authorized.getAccessToken()).thenReturn(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,
                "dummy-test-token", Instant.now(), Instant.now().plusSeconds(60)));
        when(manager.authorize(any())).thenReturn(authorized);
    }
    @Test void loadsVersionedTombstoneWithServiceToken() {
        authorize();
        server.expect(requestTo("http://localhost/road-map/internal/embedding-sources/id"))
                .andExpect(method(HttpMethod.GET)).andExpect(header("Authorization", "Bearer dummy-test-token"))
                .andRespond(withSuccess("{\"roadmapId\":\"id\",\"roadmapRevision\":4,\"state\":\"DELETED\",\"nodes\":[]}", MediaType.APPLICATION_JSON));
        assertThat(client.load("id").state()).isEqualTo("DELETED");
        server.verify();
    }
    @Test void notFoundIsNotTombstone() {
        authorize();
        server.expect(anything()).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.load("id")).isInstanceOf(EmbeddingSourceClient.SourceUnavailableException.class);
    }
    @Test void timeoutIsNotTombstone() {
        authorize();
        server.expect(anything()).andRespond(request -> { throw new java.net.SocketTimeoutException("test timeout"); });
        assertThatThrownBy(() -> client.load("id")).isInstanceOf(EmbeddingSourceClient.SourceUnavailableException.class);
    }
    @Test void acceptsCanonicalActiveSnapshot() {
        authorize();
        String hash = "b".repeat(64);
        server.expect(anything()).andRespond(withSuccess("{\"roadmapId\":\"id\",\"roadmapRevision\":4,\"state\":\"ACTIVE\",\"nodes\":[{\"nodeId\":\"n\",\"sourceRevision\":\"current-r4:" + hash + "\",\"rawContentHash\":\"" + hash + "\",\"plainText\":\"text\"}]}", MediaType.APPLICATION_JSON));
        assertThat(client.load("id").nodes()).hasSize(1);
    }
    @Test void rejectsMismatchedNodeRevision() {
        authorize();
        String hash = "a".repeat(64);
        server.expect(anything()).andRespond(withSuccess("{\"roadmapId\":\"id\",\"roadmapRevision\":4,\"state\":\"ACTIVE\",\"nodes\":[{\"nodeId\":\"n\",\"sourceRevision\":\"current-r3:" + hash + "\",\"rawContentHash\":\"" + hash + "\",\"plainText\":\"text\"}]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.load("id")).isInstanceOf(EmbeddingSourceClient.SourceUnavailableException.class);
    }
    @Test void refusesWithoutServiceIdentity() {
        when(manager.authorize(any())).thenReturn(null);
        assertThatThrownBy(() -> client.load("id")).isInstanceOf(EmbeddingSourceClient.SourceUnavailableException.class);
    }
}
