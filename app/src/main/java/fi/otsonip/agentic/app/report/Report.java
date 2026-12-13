package fi.otsonip.agentic.app.report;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One report, from a person or from the agent itself — the same shape either way.
 *
 * <p>The point of a report is not the sentence the author writes; it is the <b>situation</b> around
 * it: which build, which route, which graph, what the last messages were, what the tool calls did.
 * A bug that cannot be reproduced is an anecdote, and an anecdote cannot be fixed twice.
 *
 * <p>{@code source} is the only field that differs between a human report and an agent report. Both
 * land in the same store, the same queue and the same review page on purpose: the pipeline should not
 * care who noticed.
 */
public record Report(
        String id,
        String kind,          // bug | feature | question
        String source,        // human | agent
        Instant createdAt,
        String title,
        String body,
        String area,          // surface | chat | artifacts | agents | integration | other
        Build build,
        String route,
        Viewport viewport,
        String shot,          // file name inside data/reports, null when there is no picture
        Region region,        // the part of the screenshot the author circled, optional
        Run run,
        List<Step> trace,
        Map<String, Object> state,
        List<String> repro) {

    public record Build(String gitSha, String version, String locale) {
    }

    public record Viewport(int w, int h) {
    }

    public record Region(int x, int y, int w, int h) {
        public boolean valid() {
            return x >= 0 && y >= 0 && w > 0 && h > 0;
        }
    }

    public record Run(String sessionId, String graphId, String surfaceId, String lastUserMessage,
                      int turns) {
    }

    public record Step(String name, boolean ok, double ms, String result) {
    }

    public static final List<String> KINDS = List.of("bug", "feature", "question");
    public static final List<String> SOURCES = List.of("human", "agent");

    /** The fields that must be there before a report is worth storing. */
    public List<String> problems() {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        if (kind == null || !KINDS.contains(kind)) {
            out.add("kind must be one of " + KINDS);
        }
        if (source == null || !SOURCES.contains(source)) {
            out.add("source must be one of " + SOURCES);
        }
        if (title == null || title.isBlank()) {
            out.add("title is required");
        } else if (title.length() > 200) {
            out.add("title is longer than 200 characters");
        }
        if (body != null && body.length() > 8000) {
            out.add("body is longer than 8000 characters");
        }
        if (region != null && !region.valid()) {
            out.add("region must have a positive width and height");
        }
        return out;
    }

    public Report withId(String newId, Instant when, String shotName) {
        return new Report(newId, kind, source, when, title, body, area, build, route, viewport,
                shotName, region, run, trace, state, repro);
    }
}
