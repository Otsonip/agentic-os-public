package fi.otsonip.agentic.core.version;

import java.util.List;

/**
 * The difference between two versions, expressed in the only vocabulary the model and the human
 * share: component ids. A diff that says "layout changed" cannot be acted on; "+ m.p90" can.
 */
public record DiffEntry(Change change, String componentId, String detail) {

    public enum Change {ADDED, MODIFIED, REMOVED}

    public static List<DiffEntry> empty() {
        return List.of();
    }

    public String symbol() {
        return switch (change) {
            case ADDED -> "+";
            case MODIFIED -> "~";
            case REMOVED -> "-";
        };
    }
}
