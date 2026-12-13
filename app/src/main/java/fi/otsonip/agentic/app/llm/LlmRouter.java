package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.auth.CurrentUser;
import fi.otsonip.agentic.app.auth.KeyVault;
import fi.otsonip.agentic.app.auth.UserStore;
import fi.otsonip.agentic.app.llm.Llm.LlmException;
import fi.otsonip.agentic.app.llm.Llm.Message;
import fi.otsonip.agentic.app.llm.Llm.ToolSpec;
import fi.otsonip.agentic.app.llm.Llm.Turn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One {@link Llm.Client} that stands for a chain of models.
 *
 * <p>This is where "free by default, never dead" lives. The loop, the tools and every existing test
 * keep talking to a single client; the failover, cooldowns and per-user keys are transport
 * concerns and stay here.
 *
 * <p>Failure policy: 429 (rate limit), 402 (credits), 5xx and transport errors move to the next
 * model and cool the failed one down for five minutes. 400/401 are not retried — a bad request or a
 * bad key will fail the same way on every model, and burning the whole chain on it only hides the
 * real message.
 */
public final class LlmRouter implements Llm.Client {

    private static final Logger log = LoggerFactory.getLogger(LlmRouter.class);
    /** A stale catalog can hold many dead entries; cap the walk so one turn cannot stall for minutes. */
    private static final int MAX_ATTEMPTS = 6;

    private final ObjectMapper mapper;
    private final ModelCatalog catalog;
    private final UserStore users;
    private final KeyVault vault;
    private final CurrentUser currentUser;
    private final String envKey;
    private final String baseUrl;
    private final Llm.Client fallback;
    private final Duration cooldown;

    private final Map<String, Instant> cooling = new ConcurrentHashMap<>();
    /** Last model that actually answered — this is what the UI should show. */
    private volatile String lastUsed = "none";
    /** (model, key) → client. A seam for tests; production always builds the HTTP client. */
    private final java.util.function.BiFunction<String, String, Llm.Client> clientFactory;

    public LlmRouter(ObjectMapper mapper, ModelCatalog catalog, UserStore users, KeyVault vault,
                     CurrentUser currentUser, String envKey, String baseUrl, Llm.Client fallback,
                     Duration cooldown) {
        this(catalog, users, vault, currentUser, envKey, fallback, cooldown,
                (model, key) -> new OpenAiCompatibleLlmClient(mapper, baseUrl, key, model));
    }

    LlmRouter(ModelCatalog catalog, UserStore users, KeyVault vault, CurrentUser currentUser,
              String envKey, Llm.Client fallback, Duration cooldown,
              java.util.function.BiFunction<String, String, Llm.Client> clientFactory) {
        this.mapper = new ObjectMapper();
        this.catalog = catalog;
        this.users = users;
        this.vault = vault;
        this.currentUser = currentUser;
        this.envKey = envKey;
        this.baseUrl = "https://openrouter.ai/api/v1";
        this.fallback = fallback;
        this.cooldown = cooldown;
        this.clientFactory = clientFactory;
    }

    /** What the chain resolved to for this request. Exposed for diagnostics and tests. */
    public record Resolution(String userId, String key, String mode, List<String> models) {
    }

    public Resolution resolve() {
        String username = currentUser.username();
        String userId = null;
        String mode = "AUTO";
        String modelId = null;
        String cipher = null;
        if (username != null) {
            var user = users.byUsername(username).orElse(null);
            if (user != null) {
                userId = user.id();
                var settings = users.settings(user.id());
                mode = settings.mode() == null ? "AUTO" : settings.mode();
                modelId = settings.modelId();
                cipher = settings.keyCiphertext();
            }
        }
        String key = null;
        if (cipher != null && !cipher.isBlank()) {
            try {
                key = vault.decrypt(userId, cipher);
            } catch (RuntimeException e) {
                log.warn("stored key for {} could not be decrypted: {}", username, e.getMessage());
            }
        }
        if (key == null || key.isBlank()) {
            key = envKey;
        }
        List<String> chain = new ArrayList<>();
        // A pinned model means exactly that model: the free chain is for AUTO, where the point is to
        // survive a busy endpoint. Appending the chain to a pinned choice silently turns a decision
        // ("answer with this model") back into a lottery ("answer with something free").
        boolean pinned = !"AUTO".equalsIgnoreCase(mode) && modelId != null && !modelId.isBlank();
        if (pinned) {
            chain.add(modelId.trim());
        } else {
            for (ModelCatalog.Model m : catalog.freeToolModels()) {
                if (!chain.contains(m.id())) {
                    chain.add(m.id());
                }
            }
        }
        return new Resolution(userId, key, mode, List.copyOf(chain));
    }

    /**
     * The same failover, but streaming — with one rule that only shows up here: <em>a turn that has
     * started to speak is not silently answered by another model.</em>
     *
     * <p>Fragments have already reached the user's screen, so failing over would append a second
     * model's words to the first one's. When a model fails after its first fragment the error is
     * raised instead, and the UI replaces the preview with one honest line. Before the first
     * fragment the failover is invisible and therefore allowed.
     */
    @Override
    public Turn chat(List<Message> messages, List<ToolSpec> tools,
                     java.util.function.Consumer<String> onDelta) {
        // Asked before the model walk: a retry spends money too, and the cheapest refusal is the one before
        // the first call.
        String budget = fi.otsonip.agentic.app.ops.SpendBudget.refusal();
        if (budget != null) {
            throw new LlmException(budget, null, 402);
        }
        Resolution r = resolve();
        if (r.key() == null || r.key().isBlank()) {
            return fallback.chat(messages, tools, onDelta);
        }
        Set<String> tried = new LinkedHashSet<>();
        int attempts = 0;
        for (String model : r.models()) {
            if (cooling.containsKey(model)) {
                tried.add(model + " (cooldown)");
                continue;
            }
            if (attempts++ >= MAX_ATTEMPTS) {
                break;
            }
            boolean[] spoke = {false};
            try {
                Llm.Client client = clientFor(model, r.key());
                Turn turn = client.chat(messages, tools, delta -> {
                    spoke[0] = true;
                    onDelta.accept(delta);
                });
                if (turn.toolCalls().isEmpty() && (turn.content() == null || turn.content().isBlank())) {
                    throw new LlmException("empty completion", null, 502);
                }
                lastUsed = model;
                if (r.userId() != null) {
                    int tokens = client instanceof OpenAiCompatibleLlmClient httpClient
                            ? httpClient.lastTokens() : 0;
                    users.recordUsage(r.userId(), tokens, 1);
                }
                return turn;
            } catch (LlmException e) {
                if (!retryable(e.status())) {
                    throw e;
                }
                if (spoke[0]) {
                    throw new LlmException("the model stopped mid-answer: " + e.getMessage(), e, e.status());
                }
                cooling.put(model, Instant.now().plus(cooldown));
                tried.add(model + " " + (e.status() > 0 ? String.valueOf(e.status()) : "transport"));
                log.warn("model {} failed ({}), trying next", model, e.status());
            }
        }
        throw new LlmException("Every model is busy or failed. Try again in a moment. ("
                + String.join(", ", tried) + ")", null, 429);
    }

    @Override
    public Turn chat(List<Message> messages, List<ToolSpec> tools) {
        // Asked before the model walk: a retry spends money too, and the cheapest refusal is the one before
        // the first call.
        String budget = fi.otsonip.agentic.app.ops.SpendBudget.refusal();
        if (budget != null) {
            throw new LlmException(budget, null, 402);
        }
        Resolution r = resolve();
        if (r.key() == null || r.key().isBlank()) {
            return fallback.chat(messages, tools);
        }
        Set<String> tried = new LinkedHashSet<>();
        int attempts = 0;
        for (String model : r.models()) {
            if (cooling.containsKey(model)) {
                tried.add(model + " (cooldown)");
                continue;
            }
            if (attempts++ >= MAX_ATTEMPTS) {
                break;
            }
            try {
                Llm.Client client = clientFor(model, r.key());
                Turn turn = client.chat(messages, tools);
                if (turn.toolCalls().isEmpty() && (turn.content() == null || turn.content().isBlank())) {
                    throw new LlmException("empty completion", null, 502);
                }
                lastUsed = model;
                if (r.userId() != null) {
                    int tokens = client instanceof OpenAiCompatibleLlmClient httpClient
                            ? httpClient.lastTokens() : 0;
                    users.recordUsage(r.userId(), tokens, 1);
                }
                return turn;
            } catch (LlmException e) {
                if (!retryable(e.status())) {
                    throw e;
                }
                cooling.put(model, Instant.now().plus(cooldown));
                tried.add(model + " " + (e.status() > 0 ? String.valueOf(e.status()) : "transport"));
                log.warn("model {} failed ({}), trying next", model, e.status());
            }
        }
        throw new LlmException("Every model is busy or failed. Try again in a moment. ("
                + String.join(", ", tried) + ")", null, 429);
    }

    @Override
    public String provider() {
        return "auto·free·" + lastUsed;
    }

    private Llm.Client clientFor(String model, String key) {
        return clientFactory.apply(model, key);
    }

    private static boolean retryable(int status) {
        // 404 is OpenRouter's "this model has no endpoints / is no longer free" — a stale catalog
        // entry, which is precisely what the next model in the chain is for.
        return status == 429 || status == 402 || status == 404 || status == 502 || status >= 500 || status < 0;
    }

    /** Test seam: clears cooldowns so one test does not poison the next. */
    void resetCooldowns() {
        cooling.clear();
    }

    Map<String, Instant> cooldowns() {
        return new LinkedHashMap<>(cooling);
    }
}
