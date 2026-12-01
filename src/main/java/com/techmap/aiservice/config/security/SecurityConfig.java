package com.techmap.aiservice.config.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;

@Configuration
@EnableMethodSecurity
@EnableWebSecurity
@Slf4j
public class SecurityConfig {
    private final String[] PUBLIC_ENDPOINTS = {
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/api-docs",
            "/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/swagger-ui/index.html",
            "/actuator",
            "/actuator/**",
            // N8n callbacks — authenticated by X-Callback-Secret, not JWT
            "/callback/**"
    };

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity httpSecurity) throws Exception {
        httpSecurity
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeHttpRequests(request -> request
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll().anyRequest().authenticated());

        // Config oauth2 — gateway relays Authorization header, no cookie resolver
        // needed
        httpSecurity.oauth2ResourceServer(oauth2 -> oauth2
                .bearerTokenResolver(sseAwareBearerTokenResolver())
                .jwt(jwtConfigurer -> jwtConfigurer.jwtAuthenticationConverter(jwtAuthenticationConverter())));

        // Disable csrf
        httpSecurity.csrf(AbstractHttpConfigurer::disable);
        return httpSecurity.build();
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new CustomAuthoritiesConverter());
        return converter;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        // Allow all origins — CORS is enforced at the API Gateway level
        configuration.setAllowedOriginPatterns(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("*"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        log.info("CORS allowed origin patterns: {}", configuration.getAllowedOriginPatterns());
        log.info("CORS allowed methods: {}", configuration.getAllowedMethods());

        return source;
    }

    /**
     * Verifies every token here as well as at the gateway: signature against the realm keys, issuer, lifetime and
     * the claims this service relies on. Keys are fetched lazily, so startup does not depend on Keycloak being up.
     */
    @Bean
    public JwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri:}") String jwkSetUri) {
        requireConfigured("spring.security.oauth2.resourceserver.jwt.issuer-uri (KEYCLOAK_ISSUER_URI)", issuer);
        requireConfigured("spring.security.oauth2.resourceserver.jwt.jwk-set-uri (KEYCLOAK_JWK_SET_URI)", jwkSetUri);
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        // The default validators accept a token without exp; a caller identity also needs a subject.
        OAuth2TokenValidator<Jwt> identity = jwt -> jwt.getExpiresAt() != null && StringUtils.hasText(jwt.getSubject())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token needs exp and sub", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), identity));
        return decoder;
    }

    private static void requireConfigured(String property, String value) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException("Missing required configuration: " + property);
        }
    }

    @Bean
    public BearerTokenResolver sseAwareBearerTokenResolver() {
        return (HttpServletRequest request) -> {
            // Allow ?token= query param for EventSource (browser cannot set Authorization header)
            if (request.getRequestURI().contains("/stream")) {
                String token = request.getParameter("token");
                if (StringUtils.hasText(token)) {
                    return token;
                }
            }
            // Fall back to standard Authorization: Bearer header
            String header = request.getHeader("Authorization");
            if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
                return header.substring(7);
            }
            return null;
        };
    }
}
