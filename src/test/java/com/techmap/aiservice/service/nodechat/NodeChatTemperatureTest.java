package com.techmap.aiservice.service.nodechat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.config.AIConfig;
import com.techmap.aiservice.service.impl.AIChatExecutorImpl;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.vectorstore.*;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.*;
import org.springframework.web.client.RestClient;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class NodeChatTemperatureTest {
    @Test void productionConfigurationSendsSupportedTemperatureForAnswerAndFollowupRewrite() {
        // Real SDK defaults are 0.7: binding the saved YAML must override them without loading an app/DB context.
        var props = new OpenAiChatProperties();
        assertThat(props.getOptions().getTemperature()).isEqualTo(0.7);
        var yaml = new YamlPropertiesFactoryBean(); yaml.setResources(new ClassPathResource("application.yaml"));
        new Binder(new MapConfigurationPropertySource(yaml.getObject()))
                .bind("spring.ai.openai.chat", Bindable.ofInstance(props));
        assertThat(props.getOptions().getTemperature()).isEqualTo(1.0);
        props.getOptions().setModel("unit-model"); // fake model identifier, no provider request
        var rest = RestClient.builder();
        var server = MockRestServiceServer.bindTo(rest).build();
        server.expect(ExpectedCount.times(3), requestTo("http://model-stub/v1/chat/completions"))
                .andExpect(jsonPath("$.temperature").value(1.0))
                .andExpect(jsonPath("$.model").value("unit-model"))
                .andRespond(withSuccess("{\"id\":\"unit\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"unit-model\","
                        + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"HashMap maps keys to values.\"},\"finish_reason\":\"stop\"}]}", MediaType.APPLICATION_JSON));
        var api = OpenAiApi.builder().baseUrl("http://model-stub").apiKey("unit-fake-key").restClientBuilder(rest).build();
        var model = OpenAiChatModel.builder().openAiApi(api).defaultOptions(props.getOptions()).build();
        var config = new AIConfig(new InMemoryChatMemoryRepository());
        var executor = new AIChatExecutorImpl(config.chatClient(ChatClient.builder(model)), new ObjectMapper());
        var vector = mock(VectorStore.class); when(vector.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        var rag = new NodeChatRagFactory(vector, model);
        var source = new NodeChatSourceClient.Source("r", "n", "rev", "HashMap maps keys to values.");
        var key = NodeChatService.memoryKey("user", UUID.randomUUID(), source);
        assertThat(executor.executeMemoryChat(key, "Use current node documents.", "HashMap là gì?", rag.build(source))).contains("HashMap");
        assertThat(executor.executeMemoryChat(key, "Use current node documents.", "Cho ví dụ về cái đó", rag.build(source))).contains("HashMap");
        server.verify(); // exactly first answer + rewrite + follow-up answer, all local HTTP mocks
    }
}
