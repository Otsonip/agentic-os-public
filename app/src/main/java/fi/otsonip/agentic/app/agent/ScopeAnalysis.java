package fi.otsonip.agentic.app.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Is this piece of work too big to start?
 *
 * <p>Complexity does not arrive as one large request; it arrives as a reasonable-looking request that
 * happens to touch twelve files in three areas. By the time that is obvious the work is half done and
 * the review is a rewrite. This is the measurement that can be taken *before* the first write: how many
 * files, how many areas, which of them already exist.
 *
 * <p>The verdict is deliberately not a veto. {@code split} and {@code too_big} both mean "say this out
 * loud and propose the batches"; the agent may still proceed if the user says so. The value is that
 * nobody can claim afterwards that the size was invisible.
 */
public final class ScopeAnalysis {

    public record Batch(String area, List<String> files) {
    }

    public record Result(String verdict, int files, int areas, Map<String, List<String>> byArea,
                         List<String> existing, List<String> missing, List<Batch> batches,
                         String advice) {
    }

    public static final String OK = "ok";
    public static final String SPLIT = "split";
    public static final String TOO_BIG = "too_big";

    private ScopeAnalysis() {
    }

    public static Result analyze(List<String> files, int maxFiles, int maxAreas) {
        List<String> cleaned = clean(files);
        Map<String, List<String>> byArea = new LinkedHashMap<>();
        for (String file : cleaned) {
            byArea.computeIfAbsent(area(file), k -> new ArrayList<>()).add(file);
        }
        int count = cleaned.size();
        int areas = byArea.size();

        List<Batch> batches = new ArrayList<>();
        for (var entry : byArea.entrySet()) {
            batches.add(new Batch(entry.getKey(), entry.getValue()));
        }

        String verdict;
        String advice;
        if (count <= maxFiles && areas <= maxAreas) {
            verdict = OK;
            advice = "Small enough to do in one pass: " + count + " file(s) in " + areas + " area(s).";
        } else if (areas > 1 && (areas > maxAreas || count > maxFiles)) {
            verdict = SPLIT;
            advice = "This touches " + count + " files across " + areas + " areas (" + maxFiles + " files / "
                    + maxAreas + " areas allowed). Propose these batches to the user before writing, and do"
                    + " one batch at a time: " + batchLine(batches);
        } else {
            // One area, but too many files: the split has to happen inside the area, which is a
            // different conversation — it needs the user to choose what matters.
            verdict = TOO_BIG;
            advice = "This touches " + count + " files inside a single area ('"
                    + byArea.keySet().iterator().next() + "'). That is one big job, not several small ones."
                    + " Ask the user which part matters first; do not start writing.";
        }

        return new Result(verdict, count, areas, byArea, List.of(), List.of(), batches, advice);
    }

    /** Same analysis, with the workspace asked which of the files already exist. */
    public static Result analyze(List<String> files, int maxFiles, int maxAreas,
                                 java.util.function.Predicate<String> exists) {
        Result base = analyze(files, maxFiles, maxAreas);
        List<String> existing = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String file : clean(files)) {
            if (exists.test(file)) {
                existing.add(file);
            } else {
                missing.add(file);
            }
        }
        return new Result(base.verdict(), base.files(), base.areas(), base.byArea(), existing, missing,
                base.batches(), base.advice());
    }

    static List<String> clean(List<String> files) {
        Set<String> out = new LinkedHashSet<>();
        if (files == null) {
            return List.of();
        }
        for (String raw : files) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String path = raw.replace('\\', '/').trim();
            while (path.startsWith("./")) {
                path = path.substring(2);
            }
            if (path.startsWith("/")) {
                continue;   // absolute paths are not workspace paths; the caller will refuse them anyway
            }
            out.add(path);
        }
        return new ArrayList<>(out);
    }

    static String area(String file) {
        int slash = file.indexOf('/');
        return slash > 0 ? file.substring(0, slash) : "(root)";
    }

    private static String batchLine(List<Batch> batches) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < batches.size(); i++) {
            b.append(i == 0 ? "" : "; ").append(i + 1).append(") ").append(batches.get(i).area())
                    .append(" (").append(batches.get(i).files().size()).append(" files)");
        }
        return b.toString();
    }
}
