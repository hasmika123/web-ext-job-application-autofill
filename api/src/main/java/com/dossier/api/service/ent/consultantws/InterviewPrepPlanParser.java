package com.dossier.api.service.ent.consultantws;

import com.dossier.api.service.ent.consultantws.InterviewPrepDTO.AiPlan;
import com.dossier.api.service.ent.consultantws.InterviewPrepDTO.AiQuestion;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Validates the closed response returned by the PREP provider task before it is stored or shown. */
public final class InterviewPrepPlanParser {

    public static final int MAX_FOCUS = 8;
    public static final int MAX_QUESTIONS = 10;
    public static final int MAX_STORIES = 5;
    public static final int MAX_RED_FLAGS = 5;
    public static final int MAX_ITEM_LENGTH = 300;

    private static final Set<String> KEYS = Set.of("focus", "questions", "stories_to_prepare", "red_flags_to_avoid");
    private final ObjectMapper mapper;

    public InterviewPrepPlanParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public AiPlan parse(String raw) {
        JsonNode root;
        try {
            root = mapper.readTree(jsonPart(raw));
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new IllegalArgumentException("AI returned invalid interview prep JSON", e);
        }
        if (root == null || !root.isObject()) throw invalid("response must be an object");
        Iterator<String> names = root.fieldNames();
        while (names.hasNext()) if (!KEYS.contains(names.next())) throw invalid("response contains an unknown field");
        for (String key : KEYS) if (!root.has(key) || !root.get(key).isArray()) throw invalid(key + " must be an array");

        return new AiPlan(
            strings(root.get("focus"), MAX_FOCUS, "focus"),
            questions(root.get("questions")),
            strings(root.get("stories_to_prepare"), MAX_STORIES, "stories_to_prepare"),
            strings(root.get("red_flags_to_avoid"), MAX_RED_FLAGS, "red_flags_to_avoid")
        );
    }

    private List<String> strings(JsonNode node, int maxItems, String field) {
        if (node.size() > maxItems) throw invalid(field + " has too many items");
        List<String> out = new ArrayList<>();
        for (JsonNode item : node) out.add(text(item, field));
        return List.copyOf(out);
    }

    private List<AiQuestion> questions(JsonNode node) {
        if (node.size() > MAX_QUESTIONS) throw invalid("questions has too many items");
        List<AiQuestion> out = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isObject()) throw invalid("questions must contain objects");
            Set<String> fields = new LinkedHashSet<>();
            item.fieldNames().forEachRemaining(fields::add);
            if (!fields.equals(Set.of("q", "why", "star_hint"))) throw invalid("question has an unexpected field");
            out.add(new AiQuestion(text(item.get("q"), "questions.q"), text(item.get("why"), "questions.why"), text(item.get("star_hint"), "questions.star_hint")));
        }
        return List.copyOf(out);
    }

    private String text(JsonNode node, String field) {
        if (node == null || !node.isTextual()) throw invalid(field + " must be text");
        String value = node.asText().strip();
        if (value.isEmpty() || value.length() > MAX_ITEM_LENGTH) throw invalid(field + " has an invalid length");
        return value;
    }

    private static String jsonPart(String raw) {
        if (raw == null || raw.isBlank()) throw invalid("response is empty");
        String value = raw.strip();
        int first = value.indexOf('{');
        int last = value.lastIndexOf('}');
        if (first < 0 || last < first) throw invalid("response is not JSON");
        return value.substring(first, last + 1);
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
