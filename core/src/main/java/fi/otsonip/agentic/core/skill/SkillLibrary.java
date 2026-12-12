package fi.otsonip.agentic.core.skill;

import fi.otsonip.agentic.core.tool.ToolIndex;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Skills are procedures on disk, indexed by their frontmatter, loaded only when asked for.
 *
 * <p>The same rule as the tool catalog, for the same reason: a repository accumulates knowledge faster
 * than a prompt can hold it. A skill's <i>description</i> is searchable; its <i>body</i> is not in anyone's
 * context until {@code skill.load} is called. That is what lets the folder grow without the prompt growing.
 *
 * <p>The format is deliberately boring — YAML frontmatter, markdown body — because the thing that writes
 * skills is a person, and the thing that reads them is a model that has seen a million of these.
 */
public final class SkillLibrary {

    public record Skill(String name, String description, Set<String> tags, String body, Path file,
                        int bytes) {
    }

    private final List<Skill> skills;

    public SkillLibrary(Path root) {
        this.skills = load(root);
    }

    public static SkillLibrary empty() {
        return new SkillLibrary(null);
    }

    public int size() {
        return skills.size();
    }

    public List<Skill> all() {
        return skills;
    }

    public Optional<Skill> get(String name) {
        if (name == null) {
            return Optional.empty();
        }
        for (Skill s : skills) {
            if (s.name().equalsIgnoreCase(name.trim())) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    /**
     * Ranks by where the words appear and how rare they are across the library, then returns the whole
     * skill — description first, body only through {@link #get}. No match returns nothing: a listing is
     * what this exists to avoid.
     */
    public List<Skill> search(String query, int limit) {
        Set<String> terms = ToolIndex.terms(query == null ? "" : query);
        if (terms.isEmpty() || limit <= 0) {
            return List.of();
        }
        Map<String, Integer> df = new LinkedHashMap<>();
        for (Skill s : skills) {
            for (String t : wordsOf(s)) {
                df.merge(t, 1, Integer::sum);
            }
        }
        record Scored(Skill skill, double score) {
        }
        List<Scored> scored = new ArrayList<>();
        for (Skill s : skills) {
            Set<String> nameWords = ToolIndex.terms(s.name());
            Set<String> tagWords = new LinkedHashSet<>();
            s.tags().forEach(t -> tagWords.addAll(ToolIndex.terms(t)));
            Set<String> bodyWords = ToolIndex.terms(s.description() == null ? "" : s.description());
            double score = 0;
            for (String t : terms) {
                double idf = Math.log(1 + (skills.size() + 0.5) / (df.getOrDefault(t, 0) + 0.5));
                if (nameWords.contains(t)) {
                    score += 3 * idf;
                }
                if (tagWords.contains(t)) {
                    score += 2 * idf;
                }
                if (bodyWords.contains(t)) {
                    score += idf;
                }
            }
            if (score > 0) {
                scored.add(new Scored(s, score));
            }
        }
        scored.sort((a, b) -> Double.compare(b.score(), a.score()));
        return scored.stream().limit(limit).map(Scored::skill).toList();
    }

    private static Set<String> wordsOf(Skill s) {
        Set<String> out = new LinkedHashSet<>(ToolIndex.terms(s.name()));
        out.addAll(ToolIndex.terms(s.description() == null ? "" : s.description()));
        for (String tag : s.tags()) {
            out.addAll(ToolIndex.terms(tag));
        }
        return out;
    }

    // ---- loading -------------------------------------------------------------------------------

    private static List<Skill> load(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return List.of();
        }
        List<Skill> out = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(root)) {
            for (Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
                Path md = dir.resolve("SKILL.md");
                if (!Files.isRegularFile(md)) {
                    continue;
                }
                try {
                    String text = Files.readString(md, StandardCharsets.UTF_8);
                    out.add(parse(text, md));
                } catch (IOException | RuntimeException e) {
                    // A broken skill is skipped, not fatal: one bad file must not empty the library.
                }
            }
        } catch (IOException e) {
            return List.of();
        }
        return List.copyOf(out);
    }

    /** Frontmatter is read line by line; anything it does not understand is ignored on purpose. */
    static Skill parse(String text, Path file) {
        String name = file.getParent().getFileName().toString();
        String description = "";
        Set<String> tags = new LinkedHashSet<>();
        String body = text;
        if (text.startsWith("---")) {
            int end = text.indexOf("\n---", 3);
            if (end > 0) {
                String front = text.substring(3, end);
                body = text.substring(text.indexOf('\n', end + 1) + 1);
                for (String line : front.split("\n")) {
                    String l = line.trim();
                    if (l.isEmpty() || l.startsWith("#")) {
                        continue;
                    }
                    int colon = l.indexOf(':');
                    if (colon < 0) {
                        continue;
                    }
                    String key = l.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String value = unquote(l.substring(colon + 1).trim());
                    switch (key) {
                        case "name" -> {
                            if (!value.isBlank()) {
                                name = value;
                            }
                        }
                        case "description" -> description = value;
                        case "tags" -> {
                            for (String tag : value.replace("[", "").replace("]", "").split(",")) {
                                if (!tag.isBlank()) {
                                    tags.add(tag.trim());
                                }
                            }
                        }
                        default -> {
                        }
                    }
                }
            }
        }
        return new Skill(name, description, tags, body.strip(), file, text.getBytes(StandardCharsets.UTF_8).length);
    }

    private static String unquote(String v) {
        if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\""))
                || (v.startsWith("'") && v.endsWith("'")))) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }
}
