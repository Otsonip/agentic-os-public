package fi.otsonip.agentic.core.trace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the trace annotations a document carries about itself and turns them into a model.
 *
 * <p>Four formats, one contract ({@code docs/TRACE.md}): Gherkin tags, a TLA+ comment block, a
 * process/architecture YAML, and a DAG node's {@code trace} object. The compiler never reads the
 * language it is scanning — it reads the annotation — because a TLA+ parser would be a second
 * source of truth and would drift from TLC.
 *
 * <p>Two outcomes are deliberately different:
 * <ul>
 *   <li><b>gap</b> — a document that is not a trace source yet (no contract line, an unknown tag). It
 *       is reported and does not fail the build.</li>
 *   <li><b>error</b> — a citation that points nowhere ({@code RefMissing}). A claim of provenance
 *       that cannot be checked is worse than no claim, so this throws.</li>
 * </ul>
 */
public final class TraceCompiler {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CONTRACT = "trace: trace@1";
    private static final int LINE_TOLERANCE = 5;

    private final Path root;

    public TraceCompiler(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    /** Compiles the given files (relative to the root) into one model; order does not matter. */
    public TraceModel compile(List<String> files) {
        List<TraceArtifact> artifacts = new ArrayList<>();
        List<TraceModel.Gap> gaps = new ArrayList<>();
        for (String rel : files) {
            Path file = root.resolve(rel);
            String name = rel.toLowerCase();
            if (name.endsWith(".feature")) {
                gherkin(rel, file, artifacts, gaps);
            } else if (name.endsWith(".tla")) {
                tla(rel, file, artifacts, gaps);
            } else if (name.endsWith(".yaml") || name.endsWith(".yml")) {
                yaml(rel, file, artifacts, gaps);
            } else if (name.endsWith(".json")) {
                json(rel, file, artifacts, gaps);
            } else {
                gaps.add(new TraceModel.Gap(rel, "", "unknown format"));
            }
        }
        return new TraceModel(artifacts, gaps);
    }

    /** Stable across runs and machines: sha-256 over the canonical text, sorted by id. */
    public static String hash(TraceModel model) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(model.canonical().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("hashing failed: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ gherkin

    private void gherkin(String rel, Path file, List<TraceArtifact> out, List<TraceModel.Gap> gaps) {
        List<String> lines = read(file);
        Map<String, String> tags = new LinkedHashMap<>();
        int tagLine = 0;
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            if (trimmed.startsWith("@trace.")) {
                if (tags.isEmpty()) {
                    tagLine = i + 1;
                }
                // One line carries several tags; reading only the first would hide the unknown ones.
                for (String token : trimmed.split("\\s+")) {
                    if (!token.startsWith("@trace.")) {
                        continue;
                    }
                    String tag = token.substring("@trace.".length());
                    int colon = tag.indexOf(':');
                    if (colon < 0) {
                        gaps.add(new TraceModel.Gap(rel + ":" + (i + 1), "", "malformed tag: " + tag));
                        continue;
                    }
                    String key = tag.substring(0, colon);
                    String value = tag.substring(colon + 1);
                    if (!List.of("id", "layer", "step", "steps", "status").contains(key)) {
                        gaps.add(new TraceModel.Gap(rel + ":" + (i + 1), tags.getOrDefault("id", ""),
                                "unknown tag: " + key));
                        continue;
                    }
                    tags.put(key, value);
                }
                continue;
            }
            if (trimmed.startsWith("Scenario:") && !tags.isEmpty()) {
                String title = trimmed.substring("Scenario:".length()).trim();
                out.add(new TraceArtifact(tags.get("id"), tags.getOrDefault("layer", "gherkin"),
                        split(tags.getOrDefault("steps", tags.getOrDefault("step", ""))),
                        rel + ":" + tagLine, title, tags.getOrDefault("status", "active"),
                        Map.of(), List.of()));
                tags.clear();
            }
        }
    }

    // ---------------------------------------------------------------------- tla

    private void tla(String rel, Path file, List<TraceArtifact> out, List<TraceModel.Gap> gaps) {
        List<String> lines = read(file);
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).trim().startsWith("\\* @trace ")) {
                continue;
            }
            Map<String, String> kv = new LinkedHashMap<>();
            int start = i + 1;
            while (i < lines.size() && lines.get(i).trim().startsWith("\\* @trace ")) {
                String body = lines.get(i).trim().substring("\\* @trace ".length()).trim();
                for (String part : body.split("\\s+")) {
                    int eq = part.indexOf('=');
                    if (eq > 0) {
                        kv.put(part.substring(0, eq), part.substring(eq + 1));
                    }
                }
                i++;
            }
            String definition = nextDefinition(lines, i);
            String title = kv.getOrDefault("title", kv.getOrDefault("invariant", definition));
            for (String key : kv.keySet()) {
                if (!List.of("id", "layer", "steps", "status", "ref", "invariant", "title").contains(key)) {
                    gaps.add(new TraceModel.Gap(rel + ":" + start, kv.getOrDefault("id", ""),
                            "unknown key: " + key));
                }
            }
            Map<String, Object> data = new LinkedHashMap<>();
            if (kv.containsKey("invariant")) {
                data.put("invariant", kv.get("invariant"));
            }
            List<String> refs = new ArrayList<>();
            if (kv.containsKey("ref")) {
                refs.add(kv.get("ref"));
                validateRef(rel, kv.get("ref"));
            }
            out.add(new TraceArtifact(kv.get("id"), kv.getOrDefault("layer", "tla"),
                    split(kv.getOrDefault("steps", "")), rel + ":" + start,
                    title == null ? "" : title, kv.getOrDefault("status", "assumed"), data, refs));
        }
    }

    private static String nextDefinition(List<String> lines, int from) {
        for (int i = from; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("\\*")) {
                continue;
            }
            int eq = trimmed.indexOf("==");
            return eq > 0 ? trimmed.substring(0, eq).trim() : trimmed;
        }
        return "";
    }

    // --------------------------------------------------------------------- yaml

    private void yaml(String rel, Path file, List<TraceArtifact> out, List<TraceModel.Gap> gaps) {
        List<String> lines = read(file);
        if (lines.stream().noneMatch(l -> l.trim().equals(CONTRACT))) {
            gaps.add(new TraceModel.Gap(rel, "", "not a trace document: missing '" + CONTRACT + "'"));
            return;
        }
        String docId = "";
        String section = "";
        Map<String, String> current = null;
        int sectionStart = 0;
        int itemLine = 0;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int indent = raw.indexOf(trimmed);
            String key = trimmed;
            String value = "";
            int colon = trimmed.indexOf(':');
            if (colon > 0) {
                key = trimmed.substring(0, colon).trim();
                value = trimmed.substring(colon + 1).trim();
            }
            if (indent == 0) {
                if (current != null) {
                    emit(rel, docId, section, current, itemLine, out, gaps);
                    current = null;
                }
                if ("steps".equals(key) || "services".equals(key)) {
                    section = key;
                    sectionStart = i + 2;
                } else if ("id".equals(key)) {
                    docId = value;
                }
                continue;
            }
            if (trimmed.startsWith("- ")) {
                if (current != null) {
                    emit(rel, docId, section, current, itemLine, out, gaps);
                }
                itemLine = i + 1;
                current = new LinkedHashMap<>();
                String first = trimmed.substring(2).trim();
                int c2 = first.indexOf(':');
                if (c2 > 0) {
                    current.put(first.substring(0, c2).trim(), first.substring(c2 + 1).trim());
                }
                continue;
            }
            if (current != null) {
                current.put(key, value);
            }
        }
        if (current != null) {
            emit(rel, docId, section, current, itemLine, out, gaps);
        }
    }

    private void emit(String rel, String docId, String section, Map<String, String> item, int line,
                      List<TraceArtifact> out, List<TraceModel.Gap> gaps) {
        String id = item.getOrDefault("id", "");
        String title = item.getOrDefault("title", "");
        String status = item.getOrDefault("status", "active");
        String steps = item.getOrDefault("steps", "");
        List<String> refs = split(item.getOrDefault("refs", ""));
        String source = item.get("source");
        String where = rel + ":" + line;

        if (source != null && !source.isBlank()) {
            validateRef(rel, source);
            where = source;
        }
        if (id.isBlank()) {
            gaps.add(new TraceModel.Gap(where, "", "entry without id"));
            return;
        }
        String layer = "services".equals(section) ? "arch" : "process";
        List<String> artifactSteps = steps.isBlank()
                ? List.of(section.equals("arch") ? "" : id.substring(id.lastIndexOf('.') + 1))
                : split(steps);
        out.add(new TraceArtifact(id, layer, artifactSteps, where, title, status, Map.of(), refs));
    }

    // ---------------------------------------------------------------------- dag

    private void json(String rel, Path file, List<TraceArtifact> out, List<TraceModel.Gap> gaps) {
        try {
            JsonNode rootNode = MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
            JsonNode nodes = rootNode.has("nodes") ? rootNode.get("nodes") : rootNode;
            if (!nodes.isArray()) {
                gaps.add(new TraceModel.Gap(rel, "", "no nodes array"));
                return;
            }
            for (JsonNode node : nodes) {
                JsonNode trace = node.get("trace");
                if (trace == null || !trace.isObject()) {
                    continue;
                }
                List<String> steps = new ArrayList<>();
                trace.path("steps").forEach(s -> steps.add(s.asText()));
                out.add(new TraceArtifact(node.path("id").asText(""), trace.path("layer").asText("process"),
                        steps, rel, node.path("label").asText(node.path("id").asText("")),
                        trace.path("status").asText("assumed"), Map.of(), List.of()));
            }
        } catch (IOException e) {
            gaps.add(new TraceModel.Gap(rel, "", "unreadable json: " + e.getMessage()));
        }
    }

    // ------------------------------------------------------------------- shared

    private void validateRef(String rel, String ref) {
        int colon = ref.lastIndexOf(':');
        if (colon < 0) {
            throw new IllegalArgumentException("RefMissing: '" + ref + "' in " + rel + " has no :line");
        }
        Path target = root.resolve(ref.substring(0, colon));
        int line;
        try {
            line = Integer.parseInt(ref.substring(colon + 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("RefMissing: '" + ref + "' in " + rel + " has no line number");
        }
        if (!Files.isRegularFile(target)) {
            throw new IllegalArgumentException("RefMissing: '" + ref + "' in " + rel + " — file does not exist");
        }
        try {
            int size = (int) Files.lines(target).count();
            if (line < 1 || line > size + LINE_TOLERANCE) {
                throw new IllegalArgumentException("RefMissing: '" + ref + "' in " + rel + " — file has "
                        + size + " lines");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("RefMissing: cannot read " + ref + ": " + e.getMessage());
        }
    }

    private static List<String> split(String value) {
        List<String> out = new ArrayList<>();
        if (value == null) {
            return out;
        }
        String cleaned = value.replace("[", "").replace("]", "");
        for (String part : cleaned.split(",")) {
            String t = part.trim();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    private static List<String> read(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read " + file + ": " + e.getMessage(), e);
        }
    }
}
