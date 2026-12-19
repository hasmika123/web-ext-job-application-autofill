package com.dossier.api.service.ai.prompts;

/** The closed, text-only prompt contract for private consultant interview preparation. */
public final class InterviewPrompts {

    private InterviewPrompts() {}

    public static final String PREP_PLAN = """
        Create a private interview preparation plan using only the requirement text and resume text below.
        Do not browse, fetch company information, infer protected traits, or invent experience.
        Return JSON only. The JSON object must contain exactly these keys:
        {"focus": [string, ... up to 8],
         "questions": [{"q": string, "why": string, "star_hint": string}, ... up to 10],
         "stories_to_prepare": [string, ... up to 5],
         "red_flags_to_avoid": [string, ... up to 5]}
        Every item must be grounded in the supplied text. Use an empty array when the text does not support an item.

        Interview kind: %s
        Interview round: %s

        REQUIREMENT:
        %s

        APPROVED RESUME:
        %s
        """;

    public static String plan(String requirement, String resume, String kind, String round) {
        return PREP_PLAN.formatted(value(kind), value(round), value(requirement), value(resume));
    }

    private static String value(String value) {
        return value == null || value.isBlank() ? "(not provided)" : value.strip();
    }
}
