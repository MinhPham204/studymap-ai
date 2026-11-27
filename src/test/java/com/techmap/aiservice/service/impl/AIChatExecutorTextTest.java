package com.techmap.aiservice.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Node content is HTML, not JSON: it must come back as written, including the braces inside code examples. */
class AIChatExecutorTextTest {
    private final ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
    private final AIChatExecutorImpl executor = new AIChatExecutorImpl(client, new ObjectMapper());

    private void modelAnswers(String answer) {
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn(answer);
    }

    @Test
    void returnsHtmlWithCodeBracesUnchanged() {
        String html = "<h2>Java</h2><pre><code>class A { void run() {} }</code></pre><p>Done</p>";
        modelAnswers(html);

        assertThat(executor.executeForText("system", "user")).isEqualTo(html);
    }

    @Test
    void removesAMarkdownFenceAroundTheAnswer() {
        modelAnswers("```html\n<h2>Title</h2>\n<p>Body</p>\n```");

        assertThat(executor.executeForText("system", "user")).isEqualTo("<h2>Title</h2>\n<p>Body</p>");
    }

    @Test
    void keepsAFencedExampleThatIsOnlyPartOfTheAnswer() {
        String html = "<p>Intro</p>\n```\ncode\n```";
        modelAnswers(html);

        assertThat(executor.executeForText("system", "user")).isEqualTo(html);
    }

    @Test
    void anEmptyAnswerFailsSoTheCreditIsReturned() {
        for (String empty : new String[]{null, "", "   ", "```html\n```"}) {
            modelAnswers(empty);
            assertThatThrownBy(() -> executor.executeForText("system", "user"))
                    .as("answer %s", empty).isInstanceOf(RuntimeException.class);
        }
    }
}
