package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The free model list, discovered rather than hardcoded.
 *
 * <p>OpenRouter's free roster changes month to month, so a literal list rots silently. This reads
 * {@code /api/v1/models} (public, no key), keeps the entries that cost nothing and advertise tool
 * support, and caches the result for six hours in memory plus {@code data/models.json} so a
 * restart without network still knows what to try.
 *
 * <p>Ranking is deterministic on purpose: same catalog → same order → a retry does not wander.
 */
@Component
public class ModelCatalog {

    private static final Logger log = LoggerFactory.getLogger(ModelCatalog.class);
    private static final Duration TTL = Duration.ofHours(6);

    /** One usable model. {@code tools} is what matters here: a UI agent without tool calls is useless. */
    public record Model(String id, String name, int contextLength, boolean tools, boolean free) {
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private final RestClient http = RestClient.builder()
            .baseUrl("https://openrouter.ai/api/v1")
            .requestFactory(new org.springframework.http.client.SimpleClientHttpRequestFactory() {{
                setConnectTimeout(4000);
                setReadTimeout(6000);
            }})
            .build();
    private final Path cacheFile;
    private final Path qualityFile;
    private final String override;
    /** Re-read lazily so a fresh probe takes effect without a restart. */
    private volatile ModelQuality quality = ModelQuality.empty();
    private volatile Instant qualityReadAt = Instant.EPOCH;

    private volatile List<Model> cached = List.of();
    private volatile Instant fetchedAt = Instant.EPOCH;

    public ModelCatalog(@Value("${agentic.data-dir:./data}") String dataDir,
                        @Value("${AGENTIC_FREE_MODELS:}") String override) {
        this.cacheFile = Path.of(dataDir, "models.json");
        this.qualityFile = Path.of(dataDir, "model-quality.json");
        this.override = override == null ? "" : override.trim();
    }

    /** Free models that advertise tool calling, best first. Never empty: falls back to a built-in list. */
    public List<Model> freeToolModels() {
        List<Model> current = freeToolModelsRaw();
        ModelQuality q = quality();
        // With a report, the ranking is also a filter: anything the report left out (dead, or only
        // able to write prose) has no business in a chain whose purpose is tool calls.
        // A recent report may drop models; a stale one may only reorder them. A model can come back
        // from the dead, and last week's measurement must not keep a working model out for ever.
        boolean mayDrop = q.isFresh(Duration.ofHours(24));
        return ranked(current, q.rankForTools(current.stream().map(Model::id).toList()), !mayDrop);
    }

    /**
     * Conversation order: prose models first, tool models after them.
     *
     * <p>This is the seam for the two-lane idea — a model that writes well but throttles the moment a
     * {@code tools} array is attached is useless for a build turn and excellent for a talk turn. It
     * is exposed but not yet wired into the router; see docs/manual/en/06-operations.md.
     */
    public List<Model> proseModels() {
        List<Model> current = freeToolModelsRaw();
        ModelQuality q = quality();
        boolean mayDrop = q.isFresh(Duration.ofHours(24));
        return ranked(current, q.rankForTalk(current.stream().map(Model::id).toList()), !mayDrop);
    }

    private List<Model> freeToolModelsRaw() {
        if (!override.isBlank()) {
            List<Model> explicit = new ArrayList<>();
            for (String id : override.split(",")) {
                if (!id.isBlank()) {
                    explicit.add(new Model(id.trim(), id.trim(), 32000, true, true));
                }
            }
            return explicit;
        }
        List<Model> current = cached;
        if (current.isEmpty() || Instant.now().isAfter(fetchedAt.plus(TTL))) {
            current = refresh();
        }
        return current;
    }

    private static List<Model> ranked(List<Model> models, List<String> order, boolean appendLeftovers) {
        if (order.isEmpty() || order.size() == models.size()
                && order.equals(models.stream().map(Model::id).toList())) {
            return models;
        }
        Map<String, Model> byId = new LinkedHashMap<>();
        for (Model m : models) {
            byId.put(m.id(), m);
        }
        List<Model> out = new ArrayList<>();
        for (String id : order) {
            Model m = byId.remove(id);
            if (m != null) {
                out.add(m);
            }
        }
        if (appendLeftovers) {
            out.addAll(byId.values());
        }
        return out;
    }

    /** Probe results, re-read when the file changes on disk. */
    public ModelQuality quality() {
        try {
            if (!Files.exists(qualityFile)) {
                quality = ModelQuality.empty();
                return quality;
            }
            Instant modified = Files.getLastModifiedTime(qualityFile).toInstant();
            if (modified.isAfter(qualityReadAt)) {
                quality = ModelQuality.load(qualityFile);
                qualityReadAt = modified;
            }
        } catch (IOException e) {
            log.debug("model quality not readable: {}", e.toString());
        }
        return quality;
    }

    public Path qualityFile() {
        return qualityFile;
    }

    public List<Model> all() {
        return freeToolModels();
    }

    /**
     * Every free candidate, unfiltered by earlier measurements.
     *
     * <p>The probe must see this list: probing the filtered one would only re-measure the survivors
     * and a dead model could never be found alive again — the report would become a verdict nobody
     * can appeal.
     */
    public List<Model> candidates() {
        return freeToolModelsRaw();
    }

    private synchronized List<Model> refresh() {
        if (!cached.isEmpty() && Instant.now().isBefore(fetchedAt.plus(TTL))) {
            return cached;
        }
        try {
            JsonNode root = http.get().uri("/models").retrieve().body(JsonNode.class);
            List<Model> parsed = parse(root);
            if (!parsed.isEmpty()) {
                cached = parsed;
                fetchedAt = Instant.now();
                persist(parsed);
                log.info("model catalog: {} free tool-capable models", parsed.size());
                return parsed;
            }
        } catch (Exception e) {
            log.warn("model catalog fetch failed ({}), trying cache", e.toString());
        }
        List<Model> fromDisk = readCache();
        if (!fromDisk.isEmpty()) {
            cached = fromDisk;
            fetchedAt = Instant.now();
            return fromDisk;
        }
        cached = builtIn();
        fetchedAt = Instant.now();
        return cached;
    }

    List<Model> parse(JsonNode root) {
        if (root == null || !root.has("data")) {
            return List.of();
        }
        List<Model> out = new ArrayList<>();
        for (JsonNode m : root.get("data")) {
            String id = m.path("id").asText("");
            if (id.isBlank()) {
                continue;
            }
            JsonNode pricing = m.path("pricing");
            boolean free = isZero(pricing.path("prompt").asText("")) && isZero(pricing.path("completion").asText(""));
            boolean tools = false;
            for (JsonNode p : m.path("supported_parameters")) {
                if ("tools".equals(p.asText())) {
                    tools = true;
                    break;
                }
            }
            if (free && tools) {
                out.add(new Model(id, m.path("name").asText(id),
                        m.path("context_length").asInt(0), true, true));
            }
        }
        // Deterministic: bigger context first, then id. Stability matters more than cleverness,
        // because the same failure should lead to the same next model every time.
        out.sort(Comparator.comparingInt(Model::contextLength).reversed().thenComparing(Model::id));
        return out;
    }

    private static boolean isZero(String v) {
        if (v == null || v.isBlank()) {
            return false;
        }
        try {
            return Double.parseDouble(v) == 0.0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void persist(List<Model> models) {
        try {
            Files.createDirectories(cacheFile.getParent());
            mapper.writeValue(cacheFile.toFile(), Map.of(
                    "fetchedAt", Instant.now().toString(),
                    "models", models));
        } catch (IOException e) {
            log.debug("could not persist model cache: {}", e.toString());
        }
    }

    private List<Model> readCache() {
        if (!Files.exists(cacheFile)) {
            return List.of();
        }
        try {
            JsonNode root = mapper.readTree(cacheFile.toFile());
            List<Model> out = new ArrayList<>();
            for (JsonNode m : root.path("models")) {
                out.add(new Model(m.path("id").asText(), m.path("name").asText(),
                        m.path("contextLength").asInt(), true, true));
            }
            return out;
        } catch (IOException e) {
            return List.of();
        }
    }

    /**
     * Last resort when there is no network and no cache. These are placeholders that may no longer
     * exist; the router treats a 404/400 from one of them as "try the next", so a stale entry costs
     * one failed call, not a broken app.
     */
    private static List<Model> builtIn() {
        Map<String, Integer> ids = new LinkedHashMap<>();
        ids.put("meta-llama/llama-3.3-70b-instruct:free", 128000);
        ids.put("deepseek/deepseek-chat-v3-0324:free", 64000);
        ids.put("qwen/qwen3-235b-a22b:free", 128000);
        List<Model> out = new ArrayList<>();
        ids.forEach((id, ctx) -> out.add(new Model(id, id, ctx, true, true)));
        return out;
    }
}
