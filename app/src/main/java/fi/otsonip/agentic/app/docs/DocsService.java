package fi.otsonip.agentic.app.docs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Serves the repository's own documentation from inside the app.
 *
 * <p>Documentation that does not live next to the running system drifts within a week. Serving
 * {@code README.md} and {@code docs/*.md} from the running harness means the page a user reads is
 * the file on disk, not a copy in a wiki.
 */
public final class DocsService {

    private static final Logger log = LoggerFactory.getLogger(DocsService.class);
    private static final long MAX_BYTES = 512 * 1024;

    public record Doc(String slug, String title, String body, String section) {
    }

    private final Path repoRoot;
    private final Path docsRoot;
    private final Path readme;

    public DocsService(Path repoRoot) {
        this.repoRoot = repoRoot.toAbsolutePath().normalize();
        this.docsRoot = this.repoRoot.resolve("docs");
        this.readme = this.repoRoot.resolve("README.md");
    }

    public Path repoRoot() {
        return repoRoot;
    }

    /** All documents, README first, then ADRs, then the rest — stable by filename. */
    public List<Doc> list() {
        List<Doc> out = new ArrayList<>();
        read(readme).ifPresent(d -> out.add(new Doc("readme", d.title(), d.body(), "General")));

        List<Path> files = new ArrayList<>();
        if (Files.isDirectory(docsRoot)) {
            try (Stream<Path> walk = Files.list(docsRoot)) {
                walk.filter(p -> p.toString().endsWith(".md")).forEach(files::add);
            } catch (IOException e) {
                log.warn("cannot list docs: {}", e.getMessage());
            }
        }
        files.sort(Comparator.comparing(p -> p.getFileName().toString()));

        for (Path f : files) {
            String slug = f.getFileName().toString().replaceAll("\\.md$", "");
            read(f).ifPresent(d -> out.add(new Doc(slug, d.title(), d.body(), sectionOf(slug))));
        }
        return out;
    }

    public Optional<Doc> find(String slug) {
        if (slug == null || slug.isBlank()) {
            return list().stream().findFirst();
        }
        return list().stream().filter(d -> d.slug().equalsIgnoreCase(slug)).findFirst();
    }

    /** Grouping shown in the docs sidebar. */
    private static String sectionOf(String slug) {
        String s = slug.toLowerCase();
        if (s.startsWith("adr")) {
            return "Decisions";
        }
        if (s.contains("plan") || s.contains("roadmap") || s.contains("spec")) {
            return "Plans";
        }
        return "Other";
    }

    private record Loaded(String title, String body) {
    }

    private Optional<Loaded> read(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            if (Files.size(path) > MAX_BYTES) {
                return Optional.of(new Loaded(path.getFileName().toString(), "_(file too large to show)_"));
            }
            String body = Files.readString(path, StandardCharsets.UTF_8);
            return Optional.of(new Loaded(titleOf(body, path.getFileName().toString()), body));
        } catch (IOException e) {
            log.warn("cannot read {}: {}", path, e.getMessage());
            return Optional.empty();
        }
    }

    private static String titleOf(String body, String fallback) {
        for (String line : body.split("\n", 40)) {
            if (line.startsWith("# ")) {
                return line.substring(2).trim();
            }
        }
        return fallback.replaceAll("\\.md$", "");
    }

    /** Map view for JSON endpoints. */
    public List<Map<String, Object>> index() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("slug", d.slug());
            m.put("title", d.title());
            m.put("section", d.section());
            m.put("chars", d.body().length());
            out.add(m);
        }
        return out;
    }
}
