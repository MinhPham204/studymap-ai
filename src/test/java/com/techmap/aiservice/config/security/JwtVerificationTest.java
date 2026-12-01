package com.techmap.aiservice.config.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.techmap.aiservice.exception.GlobalExceptionHandler;
import com.techmap.aiservice.repository.AiCreditChargeRepository;
import com.techmap.aiservice.service.AIChatExecutor;
import com.techmap.aiservice.service.credit.AiCreditGate;
import com.techmap.aiservice.service.credit.AiCreditProperties;
import com.techmap.aiservice.service.credit.PaymentCreditClient;
import com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckContent;
import com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckInternalController;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The real security chain and decoder against a local key set: only tokens signed by the realm are trusted. */
class JwtVerificationTest {
    private static final String ISSUER = "https://issuer.example/realms/demo";
    private static final String ISSUER_PROPERTY = "spring.security.oauth2.resourceserver.jwt.issuer-uri";
    private static final String JWKS_PROPERTY = "spring.security.oauth2.resourceserver.jwt.jwk-set-uri";

    private static RSAKey realmKey;
    private static RSAKey otherKey;
    private static HttpServer jwks;
    private static String jwksUri;

    @RestController
    static class Probe {
        final AtomicInteger calls = new AtomicInteger();

        @GetMapping("/probe")
        String probe(Authentication authentication) {
            calls.incrementAndGet();
            return authentication.getName() + " " + authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority).toList();
        }

        @GetMapping("/jobs/job-1/stream")
        String stream(Authentication authentication) {
            calls.incrementAndGet();
            return authentication.getName();
        }
    }

    @Configuration
    @EnableWebMvc
    static class Web {}

    private final AIChatExecutor executor = mock(AIChatExecutor.class);
    private final PaymentCreditClient payment = mock(PaymentCreditClient.class);
    private final Probe probe = new Probe();
    private GenericWebApplicationContext context;
    private MockMvc mvc;

    @BeforeAll
    static void keys() throws Exception {
        realmKey = new RSAKeyGenerator(2048).keyID("realm").generate();
        // Same key id on purpose: only the signature can tell the two apart.
        otherKey = new RSAKeyGenerator(2048).keyID("realm").generate();
        byte[] body = new JWKSet(realmKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwks.createContext("/certs", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        jwks.start();
        jwksUri = "http://127.0.0.1:" + jwks.getAddress().getPort() + "/certs";
    }

    @AfterAll
    static void stop() { jwks.stop(0); }

    @BeforeEach
    void setup() { mvc = start(ISSUER, jwksUri); }

    @AfterEach
    void close() {
        context.close();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    private MockMvc start(String issuer, String keys) {
        if (context != null) context.close();
        var gate = new AiCreditGate(mock(AiCreditChargeRepository.class), mock(MongoTemplate.class), payment,
                new AiCreditProperties());
        context = new GenericWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                Map.of(ISSUER_PROPERTY, issuer, JWKS_PROPERTY, keys)));
        new AnnotatedBeanDefinitionReader(context).register(Web.class, SecurityConfig.class);
        context.registerBean(Probe.class, () -> probe);
        context.registerBean(GlobalExceptionHandler.class);
        context.registerBean(KnowledgeCheckInternalController.class,
                () -> new KnowledgeCheckInternalController(executor, new ObjectMapper(), "test-only-key", gate));
        context.refresh();
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    // ---- accepted ----

    @Test
    void realmTokenKeepsSubjectAndRoles() throws Exception {
        mvc.perform(probe(sign(realmKey, claims -> {}))).andExpect(status().isOk())
                .andExpect(content().string("teacher-1 [ROLE_TEACHER]"));
    }

    @Test
    void streamAcceptsAVerifiedQueryToken() throws Exception {
        mvc.perform(get("/jobs/job-1/stream").param("token", sign(realmKey, claims -> {})))
                .andExpect(status().isOk()).andExpect(content().string("teacher-1"));
    }

    // ---- refused ----

    @Test
    void aKeyOutsideTheRealmCannotImpersonateAnyone() throws Exception {
        refuse(sign(otherKey, claims -> claims.subject("victim")));
    }

    @Test
    void wrongIssuerIsRefused() throws Exception {
        refuse(sign(realmKey, claims -> claims.issuer("https://issuer.example/realms/other")));
    }

    @Test
    void expiredTokenIsRefused() throws Exception {
        refuse(sign(realmKey, claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(300)))));
    }

    @Test
    void tokenWithoutExpiryIsRefused() throws Exception {
        refuse(sign(realmKey, claims -> claims.expirationTime(null)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void blankSubjectIsRefused(String subject) throws Exception {
        refuse(sign(realmKey, claims -> claims.subject(subject)));
    }

    @Test
    void missingSubjectIsRefused() throws Exception {
        refuse(sign(realmKey, claims -> claims.subject(null)));
    }

    @Test
    void unsignedTokenIsRefused() throws Exception {
        refuse(new PlainJWT(defaults().build()).serialize());
    }

    @Test
    void symmetricSignatureIsRefused() throws Exception {
        var forged = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("realm").build(), defaults().build());
        forged.sign(new MACSigner(new byte[32]));
        refuse(forged.serialize());
    }

    @Test
    void payloadChangedAfterSigningIsRefused() throws Exception {
        var parts = sign(realmKey, claims -> {}).split("\\.");
        var payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replace("teacher-1", "victim-01");
        refuse(parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2]);
    }

    @Test
    void streamRefusesAForgedQueryToken() throws Exception {
        mvc.perform(get("/jobs/job-1/stream").param("token", sign(otherKey, claims -> {})))
                .andExpect(status().isUnauthorized());
        assertThat(probe.calls).hasValue(0);
    }

    @Test
    void queryTokenIsIgnoredOutsideStreams() throws Exception {
        mvc.perform(get("/probe").param("token", sign(realmKey, claims -> {}))).andExpect(status().isUnauthorized());
        assertThat(probe.calls).hasValue(0);
    }

    // ---- forwarded token on the internal boundary ----

    @Test
    void internalKnowledgeCheckChargesNobodyForAForgedToken() throws Exception {
        mvc.perform(knowledgeCheck(sign(otherKey, claims -> claims.subject("victim")))).andExpect(status().isUnauthorized());

        verifyNoInteractions(payment, executor);
    }

    @Test
    void internalKnowledgeCheckChargesTheVerifiedTeacher() throws Exception {
        var item = new KnowledgeCheckContent.Item(KnowledgeCheckContent.Type.SHORT_ANSWER, "Q", "A", "Why", List.of());
        when(executor.executeForEntity(anyString(), anyString(), eq(KnowledgeCheckContent.Payload.class)))
                .thenReturn(new KnowledgeCheckContent.Payload(new ArrayList<>(List.of(item))));

        mvc.perform(knowledgeCheck(sign(realmKey, claims -> {}))).andExpect(status().isOk());

        verify(payment).consume(eq("teacher-1"), anyString(), anyLong(), anyString(), anyString());
    }

    // ---- failing closed ----

    @Test
    void unreachableKeySetRefusesTheRequest() throws Exception {
        int closedPort;
        try (var socket = new ServerSocket(0)) { closedPort = socket.getLocalPort(); }
        var offline = start(ISSUER, "http://127.0.0.1:" + closedPort + "/certs");
        String token = sign(realmKey, claims -> {});

        int outcome;
        try {
            outcome = offline.perform(probe(token)).andReturn().getResponse().getStatus();
        } catch (Exception propagatedByTheFilter) {
            outcome = 500;
        }

        assertThat(outcome).isGreaterThanOrEqualTo(400);
        assertThat(probe.calls).hasValue(0);
    }

    @Test
    void emptyIssuerStopsStartup() {
        assertThatThrownBy(() -> start("", jwksUri)).rootCause().hasMessageContaining("KEYCLOAK_ISSUER_URI");
    }

    @Test
    void emptyKeySetUriStopsStartup() {
        assertThatThrownBy(() -> start(ISSUER, " ")).rootCause().hasMessageContaining("KEYCLOAK_JWK_SET_URI");
    }

    @Test
    void applicationYamlTakesBothValuesFromTheEnvironment() throws IOException {
        var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("env",
                Map.of("KEYCLOAK_ISSUER_URI", "https://id.example/realms/x", "KEYCLOAK_JWK_SET_URI", "https://id.example/certs")));
        new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yaml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty(ISSUER_PROPERTY)).isEqualTo("https://id.example/realms/x");
        assertThat(environment.getProperty(JWKS_PROPERTY)).isEqualTo("https://id.example/certs");
    }

    // ---- helpers ----

    private void refuse(String token) throws Exception {
        mvc.perform(probe(token)).andExpect(status().isUnauthorized());
        assertThat(probe.calls).hasValue(0);
    }

    private static MockHttpServletRequestBuilder probe(String token) {
        return get("/probe").header("Authorization", "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder knowledgeCheck(String token) throws IOException {
        var request = new KnowledgeCheckContent.Request(new KnowledgeCheckContent.Source("r", "n", "rev", "Lesson"),
                Set.of(KnowledgeCheckContent.Type.SHORT_ANSWER), KnowledgeCheckContent.Difficulty.EASY);
        return post("/internal/knowledge-check/generate").header("Authorization", "Bearer " + token)
                .header("X-Knowledge-Check-Key", "test-only-key").contentType(MediaType.APPLICATION_JSON)
                .content(new ObjectMapper().writeValueAsString(request));
    }

    private static JWTClaimsSet.Builder defaults() {
        return new JWTClaimsSet.Builder().issuer(ISSUER).subject("teacher-1")
                .issueTime(Date.from(Instant.now())).expirationTime(Date.from(Instant.now().plusSeconds(120)))
                .claim("realm_access", Map.of("roles", List.of("TEACHER")));
    }

    private static String sign(RSAKey key, Consumer<JWTClaimsSet.Builder> change) throws JOSEException {
        var claims = defaults();
        change.accept(claims);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
