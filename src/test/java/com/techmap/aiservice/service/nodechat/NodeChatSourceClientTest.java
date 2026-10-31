package com.techmap.aiservice.service.nodechat;

import com.techmap.aiservice.exception.*;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.List;

class NodeChatSourceClientTest {
    RestTemplate rest = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(rest).build();
    NodeChatSourceClient client = new NodeChatSourceClient(rest, "http://roadmap/road-map");
    @BeforeEach void setup() { SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
            Jwt.withTokenValue("unit-fake").header("alg", "none").subject("user").build(), List.of())); }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void usesAuthorizedApiAndExactNodeRatherThanAiMongo() {
        server.expect(requestTo("http://roadmap/road-map/api/roadmap/r/nodes/n/chat-source"))
                .andExpect(header("Authorization", "Bearer unit-fake")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"code\":1000,\"result\":{\"roadmapId\":\"r\",\"nodeId\":\"n\",\"revision\":\"rev1\",\"plainText\":\"HashMap\"}}", MediaType.APPLICATION_JSON));
        assertThat(client.load("r", "n").plainText()).isEqualTo("HashMap"); server.verify();
    }
    @Test void mapsUpstreamErrorsSafelyAndDoesNotFallback() {
        for (var status : List.of(HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND, HttpStatus.INTERNAL_SERVER_ERROR)) {
            server.reset(); server.expect(anything()).andRespond(withStatus(status).body("private upstream data"));
            assertThatThrownBy(() -> client.load("r", "n")).isInstanceOfSatisfying(AppException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(status == HttpStatus.FORBIDDEN ? ErrorCode.NODE_CHAT_FORBIDDEN
                            : status == HttpStatus.NOT_FOUND ? ErrorCode.NODE_CHAT_SOURCE_NOT_FOUND : ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE));
        }
        server.reset(); server.expect(anything()).andRespond(withException(new java.net.SocketTimeoutException("private")));
        assertThatThrownBy(() -> client.load("r", "n")).hasMessage(ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE.getMessage());
    }
    @Test void wrongSourceAndMissingAuthenticationNeverBecomeValidContent() {
        server.expect(anything()).andRespond(withSuccess("{\"code\":1000,\"result\":{\"roadmapId\":\"other\",\"nodeId\":\"n\",\"revision\":\"r\",\"plainText\":\"secret\"}}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.load("r", "n")).isInstanceOf(AppException.class);
        SecurityContextHolder.clearContext();
        assertThatThrownBy(() -> client.load("r", "n")).hasMessage(ErrorCode.NODE_CHAT_FORBIDDEN.getMessage());
    }
    @Test void malformedEndpointAndOversizedSourceFailClosed() throws Exception {
        var invalid = new NodeChatSourceClient(rest, ":// malformed endpoint");
        assertThatThrownBy(() -> invalid.load("r", "n")).hasMessage(ErrorCode.NODE_CHAT_SOURCE_UNAVAILABLE.getMessage());
        var body = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(new NodeChatSourceClient.Envelope(1000,
                new NodeChatSourceClient.Source("r", "n", "rev", "x".repeat(120001))));
        server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.load("r", "n")).hasMessage(ErrorCode.NODE_CHAT_SOURCE_TOO_LARGE.getMessage());
    }

}
