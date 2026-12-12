package fi.otsonip.agentic.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Harness configuration. Everything has a safe default so the app boots with no configuration at
 * all (stub model, local workspace).
 */
@ConfigurationProperties(prefix = "agentic")
public record AgenticProperties(
        String workspaceRoot,
        String model,
        String baseUrl,
        String apiKey,
        Integer iterations,
        Long seed,
        Integer maxTurns,
        Integer repairAttempts,
        String llm,
        List<String> demoGraphs) {

    /**
     * The key from configuration, or from a project-local {@code .env} when configuration has none.
     *
     * <p>Passing the key as {@code -Dagentic.api-key=...} puts it in shell history and in the process
     * list; a gitignored {@code .env} keeps it in one place and lets {@code java -jar} just work.
     * The property still wins when both exist, so a deployment can override the file.
     */
    @Override
    public String apiKey() {
        if (apiKey != null && !apiKey.isBlank()) {
            return apiKey;
        }
        String file = System.getProperty("agentic.env-file", ".env");
        return DotEnv.value(file, "OPENROUTER_API_KEY");
    }

    public String workspaceRootOr() {
        return workspaceRoot == null || workspaceRoot.isBlank() ? "./workspace" : workspaceRoot;
    }

    public String modelOr() {
        return model == null || model.isBlank() ? "deepseek/deepseek-v4.1-flash-1017" : model;
    }

    public String baseUrlOr() {
        return baseUrl == null || baseUrl.isBlank() ? "https://openrouter.ai/api/v1" : baseUrl;
    }

    public int iterationsOr() {
        return iterations == null || iterations <= 0 ? 5000 : iterations;
    }

    public long seedOr() {
        return seed == null ? 20261108L : seed;
    }

    public int maxTurnsOr() {
        return maxTurns == null || maxTurns <= 0 ? 14 : maxTurns;
    }

    /**
     * How many times a turn may be corrected after a tool refused its arguments. Separate from
     * maxTurns on purpose: repairing a bad call must not eat the budget of the conversation.
     */
    public int repairAttemptsOr() {
        if (repairAttempts == null) {
            return 4;
        }
        return Math.max(1, Math.min(5, repairAttempts));
    }

    /**
     * {@code auto} (default) uses a key when there is one and refuses when there is not; {@code stub}
     * runs the deterministic demo; {@code live} is auto without the demo fallback, which is what a
     * production deployment wants to say out loud.
     */
    public String llmModeOr() {
        return llm == null || llm.isBlank() ? "auto" : llm.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public List<String> demoGraphsOr() {
        return demoGraphs == null || demoGraphs.isEmpty() ? List.of("huoltajuus", "tuotanto", "architecture", "lifecycle") : demoGraphs;
    }

    public boolean hasKey() {
        String key = apiKey();
        return key != null && !key.isBlank();
    }
}
