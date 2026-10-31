package com.techmap.aiservice.service.knowledgecheck;

import static com.techmap.aiservice.service.knowledgecheck.KnowledgeCheckContent.*;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.EnumMap;
import java.util.Set;

public final class KnowledgeCheckValidator {
    private KnowledgeCheckValidator() {}

    public static void validateRequest(Request request) {
        if (request == null || request.source() == null || request.difficulty() == null
                || request.types() == null || request.types().isEmpty()
                || request.types().stream().anyMatch(java.util.Objects::isNull)) {
            throw new GenerationException(Reason.INVALID_REQUEST);
        }
        counts(request);
        Source source = request.source();
        if (blank(source.roadmapId()) || blank(source.nodeId()) || blank(source.revision())) {
            throw new GenerationException(Reason.INVALID_REQUEST);
        }
        if (blank(source.plainText())) throw new GenerationException(Reason.SOURCE_EMPTY);
    }

    public static Map<Type, Integer> counts(Request request) {
        Map<Type, Integer> result = new EnumMap<>(Type.class);
        if (request.counts() == null) request.types().forEach(type -> result.put(type, 1));
        else {
            if (!request.counts().keySet().equals(request.types())) throw new GenerationException(Reason.INVALID_REQUEST);
            for (var entry : request.counts().entrySet()) {
                if (!(entry.getValue() instanceof Integer number) || number < 1 || number > 10)
                    throw new GenerationException(Reason.INVALID_REQUEST);
                result.put(entry.getKey(), number);
            }
        }
        if (result.values().stream().mapToInt(Integer::intValue).sum() > 10) throw new GenerationException(Reason.INVALID_REQUEST);
        return Map.copyOf(result);
    }

    public static List<Item> validate(Payload payload, Map<Type, Integer> counts) {
        List<Item> items = validate(payload, counts.keySet());
        if (items.size() != counts.values().stream().mapToInt(Integer::intValue).sum()
                || counts.entrySet().stream().anyMatch(entry -> items.stream().filter(item -> item.type() == entry.getKey()).count() != entry.getValue())) invalid();
        return items;
    }

    public static List<Item> validate(Payload payload, Set<Type> requested) {
        if (payload == null || payload.items() == null || payload.items().isEmpty()) invalid();
        if (requested == null || requested.isEmpty()) invalid();
        Set<Type> seen = EnumSet.noneOf(Type.class);
        List<Item> items = payload.items().stream().map(item -> {
            if (item == null || item.type() == null || !requested.contains(item.type())
                    || blank(item.prompt()) || blank(item.answer()) || blank(item.explanation())) invalid();
            seen.add(item.type());
            List<Option> options = item.options() == null ? List.of() : item.options();
            boolean choice = item.type() == Type.MULTIPLE_CHOICE || item.type() == Type.TRUE_FALSE;
            if (choice) {
                if (options.size() < 2 || options.size() > 6
                        || (item.type() == Type.TRUE_FALSE && options.size() != 2)) invalid();
                Set<String> ids = new HashSet<>();
                int correctCount = 0;
                for (Option option : options) {
                    if (option == null || blank(option.id()) || blank(option.text())
                            || !option.id().equals(option.id().strip())
                            || option.correct() == null || !ids.add(option.id())) invalid();
                    if (option.correct()) {
                        correctCount++;
                        if (!option.id().equals(item.answer())) invalid();
                    }
                }
                if (correctCount != 1) invalid();
            } else if (!options.isEmpty()) invalid();
            return new Item(item.type(), item.prompt().strip(), item.answer().strip(),
                    item.explanation().strip(), List.copyOf(options));
        }).toList();
        if (!seen.equals(requested)) invalid();
        return items;
    }

    private static boolean blank(String value) {
        return value == null || value.replace('\u00a0', ' ').isBlank();
    }

    private static void invalid() { throw new GenerationException(Reason.INVALID_AI_RESPONSE); }
}
