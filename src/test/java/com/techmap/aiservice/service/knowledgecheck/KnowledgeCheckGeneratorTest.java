package com.techmap.aiservice.service.knowledgecheck;

import static com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckContent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.aiservice.service.AIChatExecutor;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class KnowledgeCheckGeneratorTest {
    @Mock AIChatExecutor executor;
    private final ObjectMapper mapper = new ObjectMapper();

    private KnowledgeCheckGenerator generator() { return new KnowledgeCheckGenerator(executor, mapper); }
    private Request request(Set<Type> types) {
        return new Request(new Source("roadmap", "node", "r7", "String is immutable."), types, Difficulty.HARD);
    }

    private Item item(Type type) {
        boolean choice = type == Type.MULTIPLE_CHOICE || type == Type.TRUE_FALSE;
        return new Item(type, "String is immutable?", choice ? "a" : "Immutable", "The lesson says so.",
                choice ? List.of(new Option("a", "Yes", true), new Option("b", "No", false)) : List.of());
    }

    @ParameterizedTest
    @EnumSource(Type.class)
    void generatesEachRequestedTypeWithServerSource(Type type) {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenReturn(new Payload(List.of(item(type))));
        Generated result = generator().generate(request(Set.of(type)));
        assertThat(result.revision()).isEqualTo("r7");
        assertThat(result.nodeId()).isEqualTo("node");
        assertThat(result.items()).extracting(Item::type).containsExactly(type);
        assertThatThrownBy(() -> result.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void sendsLessonAndDifficultyAsStructuredDataAndCoversFourTypes() throws Exception {
        Set<Type> types = EnumSet.allOf(Type.class);
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenReturn(new Payload(types.stream().map(this::item).toList()));
        assertThat(generator().generate(request(types)).items()).hasSize(4);
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(executor).executeForEntity(anyString(), prompt.capture(), eq(Payload.class));
        var json = mapper.readTree(prompt.getValue());
        assertThat(json.path("source").path("plainText").asText()).isEqualTo("String is immutable.");
        assertThat(json.path("difficulty").asText()).isEqualTo("HARD");
        assertThat(json.path("requestedTypes")).hasSize(4);
    }

    @Test
    void countsAreSentToStubAndResultMustMatch() throws Exception {
        var selected = Set.of(Type.FLASHCARD);
        var req = new Request(request(selected).source(), selected, Difficulty.EASY, Map.of(Type.FLASHCARD, 2));
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenReturn(new Payload(List.of(item(Type.FLASHCARD), item(Type.FLASHCARD))))
                .thenReturn(new Payload(List.of(item(Type.FLASHCARD))));
        assertThat(generator().generate(req).items()).hasSize(2);
        assertReason(() -> generator().generate(req), Reason.INVALID_AI_RESPONSE);
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(executor, times(2)).executeForEntity(anyString(), prompt.capture(), eq(Payload.class));
        assertThat(mapper.readTree(prompt.getValue()).path("counts").path("FLASHCARD").asInt()).isEqualTo(2);
    }

    @Test
    void rejectsInvalidCountBeforeCallingStub() {
        var selected = Set.of(Type.FLASHCARD);
        for (Object invalid : List.of(0, 11, -1, 2.5, "2")) {
            var req = new Request(request(selected).source(), selected, Difficulty.EASY, Map.of(Type.FLASHCARD, invalid));
            assertReason(() -> generator().generate(req), Reason.INVALID_REQUEST);
        }
        verifyNoInteractions(executor);
    }

    @Test
    void refusesEmptySourceBeforeCallingExecutor() {
        Request empty = new Request(new Source("r", "n", "rev", " \u00a0 "), Set.of(Type.SHORT_ANSWER), Difficulty.EASY);
        assertReason(() -> generator().generate(empty), Reason.SOURCE_EMPTY);
        verifyNoInteractions(executor);
    }

    @Test
    void rejectsMissingRevisionOrTypes() {
        assertReason(() -> generator().generate(new Request(new Source("r", "n", "", "Lesson"),
                Set.of(Type.SHORT_ANSWER), Difficulty.EASY)), Reason.INVALID_REQUEST);
        assertReason(() -> generator().generate(request(Set.of())), Reason.INVALID_REQUEST);
        verifyNoInteractions(executor);
    }

    @Test
    void rejectsNullAndEmptyPayloads() {
        assertReason(() -> KnowledgeCheckValidator.validate(null, Set.of(Type.SHORT_ANSWER)), Reason.INVALID_AI_RESPONSE);
        assertReason(() -> KnowledgeCheckValidator.validate(new Payload(List.of()), Set.of(Type.SHORT_ANSWER)), Reason.INVALID_AI_RESPONSE);
    }

    @Test
    void rejectsMissingAndUnrequestedTypes() {
        assertReason(() -> KnowledgeCheckValidator.validate(new Payload(List.of(item(Type.SHORT_ANSWER))),
                Set.of(Type.SHORT_ANSWER, Type.FLASHCARD)), Reason.INVALID_AI_RESPONSE);
        assertReason(() -> KnowledgeCheckValidator.validate(new Payload(List.of(item(Type.FLASHCARD))),
                Set.of(Type.SHORT_ANSWER)), Reason.INVALID_AI_RESPONSE);
    }

    @Test
    void rejectsMultipleCorrectAnswersAndDuplicateOptionIds() {
        Item multiple = new Item(Type.MULTIPLE_CHOICE, "Question", "a", "Explanation",
                List.of(new Option("a", "A", true), new Option("b", "B", true)));
        Item duplicate = new Item(Type.MULTIPLE_CHOICE, "Question", "a", "Explanation",
                List.of(new Option("a", "A", true), new Option("a", "B", false)));
        for (Item bad : List.of(multiple, duplicate)) {
            assertReason(() -> KnowledgeCheckValidator.validate(new Payload(List.of(bad)), Set.of(Type.MULTIPLE_CHOICE)), Reason.INVALID_AI_RESPONSE);
        }
    }

    @Test
    void rejectsAnswerNotMatchingCorrectOption() {
        Item bad = new Item(Type.TRUE_FALSE, "Question", "b", "Explanation",
                List.of(new Option("a", "True", true), new Option("b", "False", false)));
        assertReason(() -> KnowledgeCheckValidator.validate(new Payload(List.of(bad)), Set.of(Type.TRUE_FALSE)), Reason.INVALID_AI_RESPONSE);
    }

    @Test
    void rejectsMissingExplanationAndChoiceOptionsOnFlashcard() {
        assertReason(() -> KnowledgeCheckValidator.validate(new Payload(List.of(
                new Item(Type.SHORT_ANSWER, "Question", "Answer", " ", List.of()))), Set.of(Type.SHORT_ANSWER)), Reason.INVALID_AI_RESPONSE);
        assertReason(() -> KnowledgeCheckValidator.validate(new Payload(List.of(
                new Item(Type.FLASHCARD, "Front", "Back", "Why", item(Type.TRUE_FALSE).options()))), Set.of(Type.FLASHCARD)), Reason.INVALID_AI_RESPONSE);
    }

    @Test
    void makesValidatedOptionsIndependentOfMutableProviderResult() {
        List<Option> options = new ArrayList<>(item(Type.MULTIPLE_CHOICE).options());
        var valid = KnowledgeCheckValidator.validate(new Payload(List.of(new Item(Type.MULTIPLE_CHOICE,
                "Q", "a", "Why", options))), Set.of(Type.MULTIPLE_CHOICE));
        options.clear();
        assertThat(valid.getFirst().options()).hasSize(2);
    }

    @Test
    void mapsTimeoutWithoutExposingProviderMessage() {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenThrow(new RuntimeException("private prompt", new SocketTimeoutException("token")));
        assertReason(() -> generator().generate(request(Set.of(Type.SHORT_ANSWER))), Reason.AI_TIMEOUT);
    }

    @Test
    void mapsInvalidJsonSeparatelyFromProviderFailure() {
        when(executor.executeForEntity(anyString(), anyString(), eq(Payload.class)))
                .thenThrow(new RuntimeException(new JsonParseException(null, "raw private response")))
                .thenThrow(new IllegalStateException("provider credentials"));
        assertReason(() -> generator().generate(request(Set.of(Type.SHORT_ANSWER))), Reason.INVALID_AI_RESPONSE);
        assertReason(() -> generator().generate(request(Set.of(Type.SHORT_ANSWER))), Reason.AI_UNAVAILABLE);
    }

    private void assertReason(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, Reason expected) {
        assertThatThrownBy(action).isInstanceOfSatisfying(GenerationException.class, e -> {
            assertThat(e.reason()).isEqualTo(expected);
            assertThat(e.getMessage()).isEqualTo(expected.name());
            assertThat(e.getCause()).isNull();
        });
    }
}
