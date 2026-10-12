package com.techmap.aiservice.service.impl;

import com.techmap.aiservice.service.TavilySearchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class TavilySearchServiceImpl implements TavilySearchService {

    private final WebClient webClient;
    private final String apiKey;

    public TavilySearchServiceImpl(WebClient webClient,
                                   @Value("${tavily.api-key}") String apiKey,
                                   @Value("${tavily.timeout-seconds:10}") int timeoutSeconds) {
        this.webClient = webClient.mutate()
                .baseUrl("https://api.tavily.com")
                .build();
        this.apiKey = apiKey;
    }

    @Override
    public List<String> search(String query) {
        try {
            Map<String, Object> response = webClient.post()
                    .uri("/search")
                    .bodyValue(Map.of(
                            "api_key", apiKey,
                            "query", query,
                            "max_results", 5
                    ))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();

            if (response == null) {
                log.warn("Tavily search returned null response for query: {}", query);
                return Collections.emptyList();
            }

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> results = (List<Map<String, Object>>) response.get("results");
            if (results == null) {
                return Collections.emptyList();
            }

            return results.stream()
                    .map(r -> (String) r.getOrDefault("content", ""))
                    .toList();
        } catch (Exception e) {
            log.warn("Tavily search failed for query '{}': {}", query, e.getMessage());
            return Collections.emptyList();
        }
    }
}
