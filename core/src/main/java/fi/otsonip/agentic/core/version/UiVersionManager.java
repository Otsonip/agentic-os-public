package fi.otsonip.agentic.core.version;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * The version history of every generated view: an immutable DAG, an active-version pointer and the
 * live interaction state that belongs to the pointer rather than to a version.
 *
 * <p>Three rules, and everything else follows:
 *
 * <ol>
 *   <li><b>A version is created only when the surface changes.</b> Sliders, clicks and typing move
 *       {@code revision}, not {@code version} — otherwise history is unusable after thirty seconds
 *       of use.</li>
 *   <li><b>Checking out never destroys anything.</b> The active pointer moves; later versions stay
 *       in the DAG, and editing from an old version forks a new child (v2 → v4) instead of
 *       overwriting the line.</li>
 *   <li><b>Versions are immutable.</b> State resolved by a checkout lives on the window, so the
 *       snapshot a diff or a test reads can never change underneath it.</li>
 * </ol>
 *
 * <p>Pure: no Spring, no I/O, no clock beyond {@link Instant#now()} for the stamp. Persistence is
 * the app layer's job ({@code VersionStore}).
 */
public final class UiVersionManager {

    public static final int DEFAULT_MAX_VERSIONS = 50;

    /** What happens to the input state when a version is created or checked out. */
    public enum StateTransfer {
        /** Keep the values whose key still addresses an existing component or input name. */
        PRESERVE_MATCHING,
        /** Clear everything; the version renders with its own defaults. */
        RESET
    }

    /** A read-only view of one window: its versions, the active pointer and the live state. */
    public record Window(String viewId, int activeVersion, int headVersion, int revision,
                         Map<String, Object> state, List<UiVersion> versions, Surface surface) {

        public Window {
            state = state == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(state));
            versions = versions == null ? List.of() : List.copyOf(versions);
        }

        public Window(String viewId, int activeVersion, int headVersion, int revision,
                      Map<String, Object> state, List<UiVersion> versions) {
            this(viewId, activeVersion, headVersion, revision, state, versions, null);
        }

        /** What should be on screen now: the live surface if an event rebuilt it, else the version's. */
        public Surface rendered() {
            return surface != null ? surface : active().map(UiVersion::surface).orElse(null);
        }

        public Optional<UiVersion> version(int number) {
            return versions.stream().filter(v -> v.version() == number).findFirst();
        }

        public Optional<UiVersion> active() {
            return version(activeVersion);
        }

        /** The active version's ancestors, oldest first. This is what a time-travel bar walks. */
        public List<Integer> lineage() {
            List<Integer> chain = new ArrayList<>();
            UiVersion cursor = active().orElse(null);
            Set<Integer> guard = new HashSet<>();
            while (cursor != null && guard.add(cursor.version())) {
                chain.add(0, cursor.version());
                cursor = cursor.parentVersion() == null ? null : version(cursor.parentVersion()).orElse(null);
            }
            return chain;
        }

        public boolean isLatest() {
            return activeVersion == headVersion;
        }
    }

    private final int maxVersions;
    private final Map<String, MutableWindow> windows = new LinkedHashMap<>();

    public UiVersionManager() {
        this(DEFAULT_MAX_VERSIONS);
    }

    public UiVersionManager(int maxVersions) {
        this.maxVersions = Math.max(2, maxVersions);
    }

    // ------------------------------------------------------------------ writes

    /** Creates the next version and makes it active. */
    public synchronized Window create(String viewId, Surface surface, UiVersion.Author author,
                                      String reason, Integer parentVersion, StateTransfer transfer) {
        return create(viewId, surface, author, reason, parentVersion, transfer, null);
    }

    /** Creates the next version, optionally remembering the Lua module it came from. */
    public synchronized Window create(String viewId, Surface surface, UiVersion.Author author,
                                      String reason, Integer parentVersion, StateTransfer transfer,
                                      String luaSource) {
        return create(viewId, surface, author, reason, parentVersion, transfer, luaSource, null);
    }

    /**
     * Creates the next version with the fingerprint of the simulation input it was built from.
     * A diff between two versions with the same fingerprint but different numbers is a bug, and
     * that claim is only checkable if the fingerprint is stored.
     */
    public synchronized Window create(String viewId, Surface surface, UiVersion.Author author,
                                      String reason, Integer parentVersion, StateTransfer transfer,
                                      String luaSource, String inputFingerprint) {
        require(viewId, surface);
        MutableWindow w = windows.computeIfAbsent(viewId, MutableWindow::new);

        Integer parent = parentVersion != null ? parentVersion
                : (w.hasActive() ? Integer.valueOf(w.active) : null);
        if (parent != null && w.version(parent).isEmpty()) {
            throw new IllegalArgumentException("parent version " + parent + " does not exist in " + viewId);
        }

        Map<String, Object> base = Map.of();
        if (transfer == StateTransfer.PRESERVE_MATCHING && parent != null) {
            Map<String, Object> source = parent == w.active
                    ? w.state
                    : w.version(parent).map(UiVersion::state).orElse(Map.of());
            base = matching(source, surface);
        }

        int number = w.head + 1;
        UiVersion version = new UiVersion(viewId, number, parent, Instant.now(),
                author == null ? UiVersion.Author.ai("agent") : author,
                reason == null || reason.isBlank() ? "—" : reason,
                surface, base, luaSource, inputFingerprint);

        w.versions.put(number, version);
        w.head = number;
        w.active = number;
        w.state = new LinkedHashMap<>(base);
        w.revision = 0;
        w.surface = surface;
        prune(w);
        return w.snapshot();
    }

    /** Moves the active pointer. Later versions are untouched. */
    public synchronized Window checkout(String viewId, int targetVersion, StateTransfer transfer) {
        MutableWindow w = windowOrThrow(viewId);
        UiVersion target = w.version(targetVersion)
                .orElseThrow(() -> new IllegalArgumentException("unknown version " + targetVersion + " in " + viewId));

        Map<String, Object> next = transfer == StateTransfer.PRESERVE_MATCHING
                ? matching(w.state, target.surface())
                : new LinkedHashMap<>();
        w.active = targetVersion;
        w.state = next;
        w.revision = 0;
        w.surface = target.surface();
        return w.snapshot();
    }

    /** A user interaction: same version, new revision. Never grows the history. */
    public synchronized Window applyState(String viewId, String action, Map<String, Object> inputs) {
        return applyState(viewId, action, inputs, null);
    }

    /**
     * A user interaction that also rebuilt the surface (Lua {@code on_event}): the state and the
     * picture move together, and the version number does not.
     */
    public synchronized Window applyState(String viewId, String action, Map<String, Object> inputs,
                                          Surface rebuilt) {
        MutableWindow w = windowOrThrow(viewId);
        if (!w.hasActive()) {
            throw new IllegalStateException("no active version in " + viewId);
        }
        Map<String, Object> next = new LinkedHashMap<>(w.state);
        if (inputs != null) {
            inputs.forEach((k, v) -> {
                if (k != null && !k.isBlank()) {
                    if (v == null) {
                        next.remove(k);
                    } else {
                        next.put(k, v);
                    }
                }
            });
        }
        w.state = next;
        w.revision++;
        if (rebuilt != null) {
            w.surface = rebuilt;
        }
        return w.snapshot();
    }

    // ------------------------------------------------------------------ reads

    public synchronized Optional<Window> window(String viewId) {
        MutableWindow w = viewId == null ? null : windows.get(viewId);
        return w == null ? Optional.empty() : Optional.of(w.snapshot());
    }

    public synchronized List<Window> windows() {
        List<Window> out = new ArrayList<>();
        windows.values().forEach(w -> out.add(w.snapshot()));
        return out;
    }

    public synchronized boolean knows(String viewId) {
        return viewId != null && windows.containsKey(viewId);
    }

    /** Component-level difference, sorted by id so two runs always read the same. */
    public synchronized List<DiffEntry> diff(String viewId, int from, int to) {
        MutableWindow w = windowOrThrow(viewId);
        UiVersion a = w.version(from).orElseThrow(() -> new IllegalArgumentException("unknown version " + from));
        UiVersion b = w.version(to).orElseThrow(() -> new IllegalArgumentException("unknown version " + to));

        Map<String, Component> before = index(a.surface());
        Map<String, Component> after = index(b.surface());

        List<DiffEntry> out = new ArrayList<>();
        for (String id : new TreeSet<>(after.keySet())) {
            Component next = after.get(id);
            Component prev = before.get(id);
            if (prev == null) {
                out.add(new DiffEntry(DiffEntry.Change.ADDED, id, next.type()));
            } else if (!Objects.equals(prev, next)) {
                out.add(new DiffEntry(DiffEntry.Change.MODIFIED, id, next.type()));
            }
        }
        for (String id : new TreeSet<>(before.keySet())) {
            if (!after.containsKey(id)) {
                out.add(new DiffEntry(DiffEntry.Change.REMOVED, id, before.get(id).type()));
            }
        }
        out.sort(Comparator.comparing(DiffEntry::componentId));
        return List.copyOf(out);
    }

    // ------------------------------------------------------------------ persistence hook

    /** Rehydrates a window read from disk. Versions are taken as-is; the DAG is not re-derived. */
    public synchronized void restore(Window window) {
        if (window == null || window.viewId() == null || window.versions().isEmpty()) {
            return;
        }
        MutableWindow w = new MutableWindow(window.viewId());
        for (UiVersion v : window.versions()) {
            w.versions.put(v.version(), v);
        }
        w.head = Math.max(window.headVersion(), w.versions.keySet().stream().mapToInt(Integer::intValue).max().orElse(1));
        w.active = window.version(window.activeVersion()).isPresent() ? window.activeVersion() : w.head;
        w.state = new LinkedHashMap<>(window.state());
        w.revision = window.revision();
        w.surface = window.surface();
        windows.put(window.viewId(), w);
    }

    // ------------------------------------------------------------------ internals

    private static Map<String, Component> index(Surface surface) {
        Map<String, Component> out = new HashMap<>();
        if (surface != null) {
            surface.components().forEach((id, c) -> out.put(id, c));
        }
        return out;
    }

    /**
     * Key transfer rule: a value survives if its key still addresses something in the new surface —
     * a component id or the {@code name} of an input. Anything else would resurrect a value that
     * nothing on screen can explain.
     */
    private static Map<String, Object> matching(Map<String, Object> state, Surface surface) {
        if (state == null || state.isEmpty() || surface == null) {
            return Map.of();
        }
        Set<String> addressable = new HashSet<>();
        for (Component c : surface.components().values()) {
            addressable.add(c.id());
            Object name = c.props().get("name");
            if (name instanceof String s && !s.isBlank()) {
                addressable.add(s);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        state.forEach((k, v) -> {
            if (addressable.contains(k)) {
                out.put(k, v);
            }
        });
        return out;
    }

    /**
     * Bounds memory without lying about history: the newest {@code maxVersions} versions of the
     * active line survive, older ancestors and abandoned branches are dropped. A survivor whose
     * parent was cut keeps its parent number — the lineage simply stops there, which is the honest
     * rendering of "this is as far back as we kept".
     */
    private void prune(MutableWindow w) {
        if (w.versions.size() <= maxVersions) {
            return;
        }
        List<Integer> lineage = w.lineage();
        Set<Integer> keep = new HashSet<>(lineage.subList(Math.max(0, lineage.size() - maxVersions), lineage.size()));
        keep.add(w.active);
        List<Integer> removable = new ArrayList<>(w.versions.keySet());
        removable.removeAll(keep);
        removable.sort(Comparator.naturalOrder());
        for (Integer version : removable) {
            if (w.versions.size() <= maxVersions) {
                break;
            }
            w.versions.remove(version);
        }
    }

    private MutableWindow windowOrThrow(String viewId) {
        MutableWindow w = viewId == null ? null : windows.get(viewId);
        if (w == null || !w.hasActive()) {
            throw new IllegalArgumentException("no window '" + viewId + "'");
        }
        return w;
    }

    private static void require(String viewId, Surface surface) {
        if (viewId == null || viewId.isBlank()) {
            throw new IllegalArgumentException("viewId is required");
        }
        if (surface == null || surface.components().isEmpty()) {
            throw new IllegalArgumentException("surface is empty");
        }
    }

    /** Mutable bookkeeping; never leaves this class. */
    private static final class MutableWindow {
        private final String viewId;
        private final LinkedHashMap<Integer, UiVersion> versions = new LinkedHashMap<>();
        private int active;
        private int head;
        private int revision;
        private Map<String, Object> state = Map.of();
        private Surface surface;

        private MutableWindow(String viewId) {
            this.viewId = viewId;
        }

        private boolean hasActive() {
            return active > 0 && versions.containsKey(active);
        }

        private Optional<UiVersion> version(int number) {
            return Optional.ofNullable(versions.get(number));
        }

        private List<Integer> lineage() {
            List<Integer> chain = new ArrayList<>();
            UiVersion cursor = versions.get(active);
            Set<Integer> guard = new HashSet<>();
            while (cursor != null && guard.add(cursor.version())) {
                chain.add(0, cursor.version());
                cursor = cursor.parentVersion() == null ? null : versions.get(cursor.parentVersion());
            }
            return chain;
        }

        private Window snapshot() {
            List<UiVersion> ordered = new ArrayList<>(versions.values());
            ordered.sort(Comparator.comparingInt(UiVersion::version));
            return new Window(viewId, active, head, revision, state, ordered, surface);
        }
    }
}
