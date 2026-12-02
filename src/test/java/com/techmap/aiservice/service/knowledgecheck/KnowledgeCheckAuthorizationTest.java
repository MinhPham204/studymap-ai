package com.techmap.aiservice.service.knowledgecheck;

import static com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckContent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.config.security.SecurityConfig;
import com.techmap.aiservice.exception.GlobalExceptionHandler;
import com.techmap.aiservice.service.AIChatExecutor;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class KnowledgeCheckAuthorizationTest {
    private final AIChatExecutor executor = mock(AIChatExecutor.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final Request request = new Request(new Source("r", "n", "rev", "Lesson"),
            Set.of(Type.SHORT_ANSWER), Difficulty.EASY);

    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    private void authenticate(Object realm) {
        var jwt = Jwt.withTokenValue("test-token").header("alg", "none").subject("teacher")
                .claim("realm_access", realm).build();
        SecurityContextHolder.getContext().setAuthentication(new SecurityConfig().jwtAuthenticationConverter().convert(jwt));
    }

    private org.springframework.test.web.servlet.MockMvc mvc() {
        var factory = new ProxyFactory(new KnowledgeCheckInternalController(executor, mapper, "test-only-key", com.techmap.aiservice.service.credit.UnmeteredGate.create()));
        factory.setProxyTargetClass(true);
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return MockMvcBuilders.standaloneSetup(factory.getProxy())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void teacherRoleVariantsPassActualMethodSecurity() throws Exception {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenReturn(new Payload(List.of(new Item(Type.SHORT_ANSWER, "Q", "A", "Why", List.of()))));
        for (String role : List.of("TEACHER", "teacher", "ROLE_TEACHER")) {
            authenticate(Map.of("roles", List.of(role)));
            mvc().perform(post("/internal/knowledge-check/generate").header("X-Knowledge-Check-Key", "test-only-key")
                    .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result.revision").value("rev"));
        }
        verify(executor, times(3)).executeForEntity(anyString(), anyString(), eq(Payload.class));
    }

    @Test void studentAndMalformedRolesReturn403BeforeProvider() throws Exception {
        for (Object realm : List.of(Map.of("roles", List.of("STUDENT")), Map.of(), "invalid", Map.of("roles", List.of(1)))) {
            authenticate(realm);
            mvc().perform(post("/internal/knowledge-check/generate").header("X-Knowledge-Check-Key", "test-only-key")
                    .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("Access denied."));
        }
        verifyNoInteractions(executor);
    }

    @Test void teacherStillNeedsServiceKey() throws Exception {
        authenticate(Map.of("roles", List.of("TEACHER")));
        mvc().perform(post("/internal/knowledge-check/generate").header("X-Knowledge-Check-Key", "wrong")
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(executor);
    }

    @Test void missingRealmGrantsNothingAndDuplicateRolesAreNormalized() {
        var converter = new SecurityConfig().jwtAuthenticationConverter();
        var noRealm = Jwt.withTokenValue("test").header("alg", "none").subject("user").build();
        assertThat(converter.convert(noRealm).getAuthorities()).isEmpty();
        authenticate(Map.of("roles", List.of("teacher", "ROLE_TEACHER", " TEACHER ", "", 1)));
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority").containsExactly("ROLE_TEACHER");
    }
}
