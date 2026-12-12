package fi.otsonip.agentic.app.decision;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.List;

/**
 * Records a decision into {@code docs/FEATURES.md}: removes the row from the queue (§10) and appends
 * a line to the append-only log (§10.1).
 *
 * <p>Two rules make this safe to expose to an agent:
 * <ul>
 *   <li><b>Idempotent.</b> The key is {@code (id, date)}: a retry after a timeout cannot write the
 *       decision twice, and the caller is told it was already recorded.</li>
 *   <li><b>Atomic.</b> The file is written to a sibling temp file and moved into place, so a crash
 *       never leaves half a table behind.</li>
 * </ul>
 *
 * <p>It refuses rather than guesses: an unknown id, or a file without the two sections, is an error
 * the caller can fix — not something to work around.
 */
public final class DecisionLog {

    public record Result(boolean ok, boolean already, String message) {
        public static Result recorded(String message) {
            return new Result(true, false, message);
        }

        public static Result already(String message) {
            return new Result(true, true, message);
        }

        public static Result refused(String message) {
            return new Result(false, false, message);
        }
    }

    /**
     * The section is found by its number, never by its title.
     *
     * <p>A heading is prose, and prose gets rewritten: a parser that keys on the title
     * that matches the prose stops recording the day the prose is translated — and the failure is a refusal
     * that reads like a missing section, which is exactly how it went unnoticed once.
     */
    private static final java.util.regex.Pattern QUEUE =
            java.util.regex.Pattern.compile("^##\\s+10\\.(\\s|$)");
    private static final java.util.regex.Pattern LOG =
            java.util.regex.Pattern.compile("^###\\s+10\\.1(\\s|\\.|$)");

    private final Path features;

    public DecisionLog(Path features) {
        this.features = features;
    }

    public Result record(String id, String option, String why, String by, LocalDate date) {
        if (id == null || id.isBlank() || option == null || option.isBlank()) {
            return Result.refused("id and option are required");
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(features, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return Result.refused("cannot read " + features + ": " + e.getMessage());
        }

        int queueStart = indexOf(lines, QUEUE);
        int logStart = indexOf(lines, LOG);
        if (queueStart < 0 || logStart < 0) {
            return Result.refused("FEATURES.md is missing §10 or §10.1");
        }

        String day = date.toString();
        if (alreadyLogged(lines, logStart, id, day)) {
            return Result.already(id + " was already recorded on " + day);
        }

        int row = queueRow(lines, queueStart, id);
        if (row < 0) {
            return Result.refused("unknown decision: " + id + " is not in the queue");
        }

        String removed = lines.remove(row);
        int insertAt = lastTableRow(lines, logStart);
        if (insertAt < 0) {
            return Result.refused("§10.1 log table not found");
        }
        String user = by == null || by.isBlank() ? "a person" : by;
        String whyText = why == null || why.isBlank() ? "—" : why.replace("|", "/");
        lines.add(insertAt + 1, "| " + day + " | " + id + " | " + option.replace("|", "/")
                + " | " + whyText + " | " + user + " |");

        try {
            writeAtomically(lines);
        } catch (IOException e) {
            return Result.refused("cannot write " + features + ": " + e.getMessage());
        }
        return Result.recorded(id + " → " + option + " (" + removed.trim() + ")");
    }

    private void writeAtomically(List<String> lines) throws IOException {
        Path tmp = features.resolveSibling(features.getFileName() + ".tmp");
        Files.write(tmp, lines, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, features, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, features, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static int indexOf(List<String> lines, java.util.regex.Pattern heading) {
        for (int i = 0; i < lines.size(); i++) {
            if (heading.matcher(lines.get(i).trim()).find()) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOf(List<String> lines, String heading) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(heading)) {
                return i;
            }
        }
        return -1;
    }

    /** The queue row for {@code id}: a table line whose first cell is the id. */
    private static int queueRow(List<String> lines, int queueStart, String id) {
        for (int i = queueStart + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("## ") || line.startsWith("### ")) {
                return -1;
            }
            if (!line.startsWith("|")) {
                continue;
            }
            String first = line.strip().replaceFirst("^\\|", "").split("\\|", 2)[0]
                    .replace("*", "").trim();
            if (first.equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean alreadyLogged(List<String> lines, int logStart, String id, String day) {
        boolean inTable = false;
        for (int i = logStart + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("## ")) {
                return false;
            }
            if (!line.startsWith("|")) {
                continue;
            }
            if (line.contains("Päivä") || line.startsWith("|---")) {
                inTable = true;
                continue;
            }
            if (!inTable) {
                continue;
            }
            String[] cells = line.split("\\|");
            if (cells.length > 3 && cells[1].trim().equals(day) && cells[2].trim().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Last line of the log table, so the new row lands inside it and before any trailing prose. */
    private static int lastTableRow(List<String> lines, int logStart) {
        int last = -1;
        for (int i = logStart + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("## ")) {
                break;
            }
            if (line.startsWith("|")) {
                last = i;
            }
        }
        return last;
    }
}
