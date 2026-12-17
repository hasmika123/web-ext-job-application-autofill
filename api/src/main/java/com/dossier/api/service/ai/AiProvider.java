package com.dossier.api.service.ai;

/**
 * The one seam to an LLM provider for server-side AI (Phase 5.1). A concrete provider (Gemini
 * today; Anthropic/OpenAI later) implements this; selecting one is config, not a code change.
 * Pure data in, {@link AiResult} out — no quota or auth logic here (that lives in the services).
 *
 * <p>Since 13.1a every call names its {@link AiTask} and returns what it consumed, so the
 * services can meter by cost and give each kind of request instructions written for it.
 */
public interface AiProvider {
    /** The drafting system prompt — grounded, concise, no invented facts. */
    String SYSTEM_PROMPT =
        "You write concise, professional, first-person answers to job application questions, " +
        "grounded ONLY in the candidate background provided. 2-4 sentences. No preamble, no markdown, " +
        "no placeholders, and do not invent employers or facts not present in the background.";

    /**
     * For picks, field mapping and enrichment (13.1a). The extension's prompt already says exactly
     * what to return (one option, a JSON map…); the drafting prompt's "2-4 sentences" fought that,
     * and the caller had to dig the answer out of prose. This one just asks for obedience.
     */
    String INSTRUCTION_SYSTEM_PROMPT =
        "Follow the task instructions exactly and reply ONLY in the format they ask for: no preamble, " +
        "no explanation, no markdown fences. Never invent facts about the candidate.";

    /** The system prompt a task is sent with. */
    static String systemPromptFor(AiTask task) {
        return task == AiTask.DRAFT ? SYSTEM_PROMPT : INSTRUCTION_SYSTEM_PROMPT;
    }

    /** The id of this provider ({@code gemini}); adapters override. {@link AiRouter} is the one bean and reports {@code router}. */
    default String id() {
        return "unknown";
    }

    /** True when a key/model are configured and the provider can actually be called. */
    boolean isConfigured();

    /** The model used when a call doesn't name one ({@code dossier.ai.model}). */
    String defaultModel();

    /**
     * Run one short task on {@code model} (blank = {@link #defaultModel()}; 13.1b routes each task to
     * its own). For {@link AiTask#DRAFT} {@code question} is the application question and
     * {@code context} the candidate background; for the others {@code question} is the full
     * instruction and {@code context} is usually blank.
     *
     * @return the result (text never null/blank on success)
     * @throws AiProviderException on any provider/transport failure
     */
    AiResult generate(AiTask task, String model, String question, String context) throws AiProviderException;

    /**
     * {@link #generate(AiTask, String, String, String)} with an output-token ceiling the caller reads from a
     * setting (Resume Builder R4.1: {@code ai.output_tokens_max.rewrite}). A provider that cannot cap output
     * ignores the ceiling; {@code maxOutputTokens <= 0} means "the provider's own default".
     */
    default AiResult generate(AiTask task, String model, String question, String context, int maxOutputTokens) throws AiProviderException {
        return generate(task, model, question, context);
    }

    /**
     * {@link #generate(AiTask, String, String, String)} on behalf of a caller ({@link AiCallContext}: personal or an organization), so the
     * router's ledger rows keep that attribution. Only {@link AiRouter} (the one bean) uses the context; a provider without a ledger ignores
     * it. On the interface so services depend on {@code AiProvider}, never on the router class (a test that replaces {@code AiProvider}
     * with a mock must still start the application).
     */
    default AiResult generate(AiTask task, String model, String question, String context, AiCallContext callContext) throws AiProviderException {
        return generate(task, model, question, context);
    }

    /**
     * {@link #generate(AiTask, String, String, String, int)} with a per-call HTTP timeout (the router's admin
     * probe uses 15 s). An adapter that cannot set a timeout per call ignores {@code timeoutMs}.
     */
    default AiResult generateWithTimeout(AiTask task, String model, String question, String context, int maxOutputTokens, int timeoutMs) throws AiProviderException {
        return generate(task, model, question, context, maxOutputTokens);
    }

    /** The shared resume-parsing system prompt. The output shape itself is enforced by the
     *  provider's structured-output mechanism (a JSON schema), so this focuses on the
     *  classification rules that heuristics get wrong. */
    String PARSE_SYSTEM_PROMPT =
        "You parse a candidate's resume into structured JSON. Rules: " +
        "Put each job's title and company in SEPARATE fields (never combine them). " +
        "Split date ranges into startDate and endDate; set current=true for present/ongoing roles. " +
        "Personal/side PROJECTS go in projects, NOT in experience. Technical skills/technologies listed under a " +
        "project belong in skills, not in the project. Keep each experience and project bullet as a separate bullets entry. " +
        "The school field is the institution NAME ONLY — put the campus city/state in location and the graduation date in endDate. " +
        "Programming languages (e.g. Python, Java, C++) are skills, NOT spoken languages; only real spoken languages go in languages. " +
        "bio holds the candidate's own contact details from the resume header (name, email, phone, city/state, links). " +
        "Use empty strings/arrays when unknown. Do not invent facts not present in the resume.";

    /**
     * Parse a resume into the canonical structured-resume JSON, on {@code model} (blank = default).
     * Production routing supplies extracted resume text. Original file arguments are retained
     * in the adapter contract for compatibility, but the {@link AiRouter} rejects them before
     * any provider can see the bytes because they cannot be scrubbed safely.
     *
     * @return the result, whose text is the structured resume as a JSON string (never blank)
     * @throws AiProviderException on any provider/transport failure or unusable output
     */
    AiResult parseResume(String model, String text, String fileBase64, String fileMimeType) throws AiProviderException;

    /**
     * {@link #parseResume(String, String, String, String)} with the output-token ceiling the PARSE route sets
     * ({@code maxOutputTokens <= 0} = the provider's own default). An adapter that cannot cap output ignores it.
     */
    default AiResult parseResume(String model, String text, String fileBase64, String fileMimeType, int maxOutputTokens) throws AiProviderException {
        return parseResume(model, text, fileBase64, fileMimeType);
    }
}
