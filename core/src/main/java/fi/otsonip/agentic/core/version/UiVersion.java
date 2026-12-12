package fi.otsonip.agentic.core.version;

import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One immutable snapshot of a generated view.
 *
 * <p>A version is created when the <em>surface</em> changes (the model renders, patches or a human
 * edits), never when a slider moves — a parameter change is a revision of the active version, not a
 * new point in history. That distinction is what keeps the timeline readable after a minute of use.
 *
 * @param state the state the version was born with; the live state lives on the window
 */
public record UiVersion(
        String viewId,
        int version,
        Integer parentVersion,
        Instant createdAt,
        Author author,
        String reason,
        Surface surface,
        Map<String, Object> state,
        String luaSource,
        String inputFingerprint) {

    public UiVersion {
        state = state == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(state));
    }

    /** JSON-door versions carry no source; the Lua door does. */
    public UiVersion(String viewId, int version, Integer parentVersion, Instant createdAt,
                     Author author, String reason, Surface surface, Map<String, Object> state) {
        this(viewId, version, parentVersion, createdAt, author, reason, surface, state, null, null);
    }

    /** A version without a recorded input: the surface changed, the simulation did not run. */
    public UiVersion(String viewId, int version, Integer parentVersion, Instant createdAt,
                     Author author, String reason, Surface surface, Map<String, Object> state,
                     String luaSource) {
        this(viewId, version, parentVersion, createdAt, author, reason, surface, state, luaSource, null);
    }

    public boolean isLua() {
        return luaSource != null && !luaSource.isBlank();
    }

    /** Who wrote this version: the agent or a human. Both appear on the timeline. */
    public record Author(String type, String id) {
        public static Author ai(String id) {
            return new Author("ai", id == null || id.isBlank() ? "agent" : id);
        }

        public static Author human(String id) {
            return new Author("human", id == null || id.isBlank() ? "human" : id);
        }

        public boolean isAi() {
            return "ai".equals(type);
        }
    }
}
